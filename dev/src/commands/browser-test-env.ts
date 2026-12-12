// bin/run-browser-test-env and bin/remove-browser-test-env: the CiviForm
// server browser tests run against. Host-native Play against the shared
// services on Linux; the Docker Compose stack with --docker, --ci, --azure,
// CIVIFORM_BROWSER_TEST_DOCKER=1 or on other systems.

import {writeFileSync} from 'node:fs'
import {join} from 'node:path'

import {daemonAlive, httpOk, readPid, stopDaemon} from '../lib/daemon.ts'
import {
  compose,
  composeArgs,
  composeOrFail,
  containerRunning,
  inspect,
  progressFlags,
  project,
  projectHasContainers,
  serverContainer,
  setProjectName,
} from '../lib/docker.ts'
import {
  BT_LOG_FILE,
  BT_META_FILE,
  BT_PID_FILE,
  ensureAssetsDist,
  withFrontendLock,
  ensurePortFree,
  nativeServerAvailable,
  parseMeta,
  prepareBuild,
  serverInputsFingerprint,
  staleServerReason,
  startPlayServer,
  waitForHttp,
} from '../lib/native.ts'
import {
  bindAddress,
  bucketEnv,
  ensureDbs,
  ensureLocalstack,
  ensureMockServices,
  ensureOidc,
  localstackReady,
  pullImage,
  sesSender,
  worktreeBucketList,
} from '../lib/shared.ts'
import {readText, removeQuietly} from '../lib/util.ts'
import {wt} from '../lib/worktree.ts'
import {info} from '../lib/context.ts'
import {metaContent} from './run-dev.ts'
import {
  ParseExit,
  azuriteEmulator,
  ensureOnlyOneCloudProvider,
  localstackEmulator,
  parseOrExit,
  startWarmupLoop,
  waitForDockerServer,
  waitForEmulator,
} from '../lib/emulators.ts'
import {borrowSbt, returnSbt} from './sbt-native.ts'

import type {Command, Context, Env} from '../lib/context.ts'
import type {ComposeSet} from '../lib/docker.ts'
import type {Emulator} from '../lib/emulators.ts'

export type BrowserTestEnvOptions = {
  ci: boolean
  bothEmulators: boolean
  local: boolean
  detach: boolean
  forceRestart: boolean
  forceDocker: boolean
  useEmulator: boolean
  waitReady: boolean
  emulator: Emulator
  // BASE_URL for the Docker stack: http://civiform:9000, or this worktree's
  // URL with --local.
  baseUrl: string
}

export function browserTestEnvHelp(url: string): string {
  return `Usage: bin/run-browser-test-env [options]

Run a local CiviForm server for browser tests at ${url}.
On Linux with Java/sbt/Node available, runs the app server natively against
shared Postgres, dev-oidc, and mock-web-services (~450 MiB RAM per worktree).
Pass --docker (or --ci / --azure) to run the full Docker Compose stack.
By default in dev mode, reuses an already-running server if healthy. A native
server is rebuilt and restarted instead when its Java sources, config, build,
public or frontend files, asset build options or listen address (127.0.0.1
unless CIVIFORM_NATIVE_BIND_ADDRESS) changed since it started. A Docker stack
is reused only when its containers match the configuration this run resolves
(--local included); otherwise compose reconciles it. It stores files in this worktree's own S3 buckets in
the shared Localstack.

Options:

--ci           Run the environment in CI mode (Docker Compose, fresh start, logs
               redirected to .dockerlogs).
--docker       Force Docker Compose mode instead of host-native Play server.
--aws          Use Localstack (AWS S3/SES emulator). Default.
--azure        Use Azurite (Azure Blob emulator) + Localstack (implies --docker).
--no-emulator  Skip Localstack. Only for tests that never submit an application,
               upload a file or send email (submitting sends email via SES).
               Localstack is one container shared by all worktrees (~230 MB).
--minimal      Accepted for compatibility; no longer skips Localstack.
--local        Docker mode: set BASE_URL to ${url} and
               expose dev-oidc for bin/run-browser-tests-local.
--detach, -d   Start in the background without attaching (automatic without TTY).
--wait         Wait until ${url} responds (implies --detach).
--restart,
--fresh        Stop and rebuild/restart an already-running server.`
}

// Parses the flags in order like the script: it stops at an empty argument
// and prints help when it reaches --help.
export function parseBrowserTestEnvArgs(
  args: string[],
  env: Env,
): BrowserTestEnvOptions {
  const url = env.CIVIFORM_BROWSER_TEST_URL ?? ''
  const options: BrowserTestEnvOptions = {
    ci: false,
    bothEmulators: false,
    local: false,
    detach: false,
    forceRestart: false,
    forceDocker: false,
    useEmulator: true,
    waitReady: false,
    emulator: localstackEmulator(env),
    baseUrl: 'http://civiform:9000',
  }

  for (const arg of args) {
    if (arg === '') {
      break
    }

    switch (arg) {
      case '--help':
      case '-h':
        throw new ParseExit(0, {stdout: browserTestEnvHelp(url)})
      case '--ci':
        options.ci = true
        options.forceRestart = true
        options.forceDocker = true
        break
      case '--docker':
        options.forceDocker = true
        break
      case '--azure':
        // Azurite runs need Localstack too, for SES email, and run in Docker.
        // Unlike run-dev, the script didn't check for a second cloud flag here.
        options.emulator = azuriteEmulator(env, options.emulator)
        options.bothEmulators = true
        options.forceDocker = true
        break
      case '--aws':
        options.emulator = ensureOnlyOneCloudProvider(options.emulator, 'aws')
        break
      case '--no-emulator':
        options.useEmulator = false
        options.bothEmulators = false
        break
      case '--minimal':
        break
      case '--local':
        options.baseUrl = url
        options.local = true
        break
      case '--detach':
      case '-d':
        options.detach = true
        break
      case '--wait':
        options.waitReady = true
        options.detach = true
        break
      case '--restart':
      case '--fresh':
        options.forceRestart = true
        break
      default:
        throw new ParseExit(1, {stderr: `Unexpected flag value ${arg}`})
    }
  }

  return options
}

export function btJdbcUrl(env: Env): string {
  return `jdbc:postgresql://127.0.0.1:${env.CIVIFORM_SHARED_PG_PORT}/${env.CIVIFORM_BROWSER_TEST_DB_NAME}`
}

function btLocalstackUrl(env: Env): string {
  return `http://localhost.localstack.cloud:${env.CIVIFORM_SHARED_LOCALSTACK_PORT}`
}

// The environment of the native browser-test Play server.
export function browserTestServerEnv(env: Env): Env {
  const oidcBase = `http://dev-oidc:${env.CIVIFORM_SHARED_OIDC_PORT}`
  const discovery = `${oidcBase}/.well-known/openid-configuration`

  return {
    AWS_ACCESS_KEY_ID: 'test',
    AWS_SECRET_ACCESS_KEY: 'test',
    AWS_SESSION_TOKEN: 'test',
    STORAGE_SERVICE_NAME: 's3',
    CIVIFORM_APPLICANT_IDP: 'idcs',
    CIVIFORM_ADMIN_IDP: 'adfs',
    IDCS_CLIENT_ID: 'idcs-fake-oidc-client',
    IDCS_SECRET: 'idcs-fake-oidc-secret',
    IDCS_DISCOVERY_URI: discovery,
    APPLICANT_REGISTER_URI: `${oidcBase}/`,
    APPLICANT_OIDC_CLIENT_ID: 'generic-fake-oidc-client',
    APPLICANT_OIDC_CLIENT_SECRET: 'bar',
    APPLICANT_OIDC_DISCOVERY_URI: discovery,
    APPLICANT_OIDC_LOGOUT_CLIENT_PARAM: 'client_id',
    BASE_URL: env.CIVIFORM_BROWSER_TEST_URL,
    LOCALSTACK_URL: btLocalstackUrl(env),
    BROWSER_TEST_DB_JDBC_STRING: btJdbcUrl(env),
    USE_BUNDLER_DEV_SERVER: 'false',
    // The shared Localstack mailbox holds every worktree's mail; the tests
    // read only mail from this sender (SES_SENDER in the runner).
    SENDER_EMAIL_ADDRESS: sesSender(env, 'bt'),
    // This server's own S3 buckets in the shared Localstack.
    ...bucketEnv(env, 'bt'),
  }
}

// What the native browser-test server's meta file records. A running server
// whose meta differs (changed sources or assets: inputs, another listen
// address: bind_address) is rebuilt and restarted instead of reused. The
// file also records the server's pid once it starts; bin/run-browser-tests
// checks all of it against the running process before testing it.
export function browserTestMeta(
  root: string,
  env: Env,
  inputs: string,
): Record<string, string> {
  return {
    mode: 'native',
    root,
    bind_address: bindAddress(env),
    port: env.CIVIFORM_BROWSER_TEST_HTTP_PORT ?? '',
    base_url: env.CIVIFORM_BROWSER_TEST_URL ?? '',
    localstack_url: btLocalstackUrl(env),
    mock_web_services_url: `http://mock-web-services:${env.CIVIFORM_SHARED_MOCK_PORT}`,
    db_name: env.CIVIFORM_BROWSER_TEST_DB_NAME ?? '',
    ses_sender: sesSender(env, 'bt'),
    inputs,
  }
}

function btPid(ctx: Context): string {
  return String(readPid(join(ctx.root, BT_PID_FILE)) ?? '')
}

export async function runNativeBrowserTestEnv(
  ctx: Context,
  options: BrowserTestEnvOptions,
): Promise<number> {
  const url = wt(ctx, 'CIVIFORM_BROWSER_TEST_URL')
  const pidFile = join(ctx.root, BT_PID_FILE)
  const senders = [sesSender(ctx.env, 'bt')]
  const buckets = worktreeBucketList(ctx.env, 'bt')
  const meta = browserTestMeta(
    ctx.root,
    ctx.env,
    serverInputsFingerprint(ctx.root, true, ctx.env),
  )

  // Fast path: reuse an already-running native server unless --restart or
  // it was built from other sources.
  if (
    !options.forceRestart &&
    daemonAlive(ctx, pidFile) &&
    (await httpOk(ctx, url, {method: 'HEAD'}))
  ) {
    const stale = staleServerReason(
      parseMeta(readText(join(ctx.root, BT_META_FILE))),
      meta,
    )

    if (!stale) {
      // Reconcile what the server depends on before saying ready: the
      // shared daemons' builds (an edited fixture needs a new mock server)
      // and Localstack.
      await ensureOidc(ctx)
      await ensureMockServices(ctx)

      if (options.useEmulator) {
        await ensureLocalstack(ctx, senders, buckets)
      }

      ctx.out.log(
        `Browser test environment already running and ready at ${url} (native, pid ${btPid(ctx)})`,
      )
      return 0
    }

    info(ctx, `Restarting the native browser-test server: ${stale}.`)
  }

  await stopDaemon(ctx, pidFile)
  await ensurePortFree(ctx, url, 'bin/remove-browser-test-env')

  // Shared services plus this worktree's own browser-test database.
  await ensureDbs(ctx, [wt(ctx, 'CIVIFORM_BROWSER_TEST_DB_NAME')], {
    disposable: true,
  })
  await ensureOidc(ctx)
  await ensureMockServices(ctx)

  if (options.useEmulator) {
    await ensureLocalstack(ctx, senders, buckets)
  }

  // Build or restore the frontend assets, compile, and package the
  // web-assets jar, under the checkout's frontend lock so a dev launch here
  // can't swap node_modules or assets/dist in between.
  await withFrontendLock(ctx, async () => {
    await ensureAssetsDist(ctx)

    // An sbt server booted only to compile for this server is stopped once
    // no other launcher in this checkout still builds with it.
    await borrowSbt(ctx)
    try {
      await prepareBuild(ctx, true)
    } finally {
      await returnSbt(ctx)
    }
  })

  const pid = await startPlayServer(ctx, {
    pidFile: BT_PID_FILE,
    logFile: BT_LOG_FILE,
    configFile: 'conf/application.dev-browser-tests.conf',
    httpPort: wt(ctx, 'CIVIFORM_BROWSER_TEST_HTTP_PORT'),
    debugPort: wt(ctx, 'CIVIFORM_BROWSER_TEST_DEBUG_PORT'),
    jdbcUrl: btJdbcUrl(ctx.env),
    env: browserTestServerEnv(ctx.env),
  })

  writeFileSync(
    join(ctx.root, BT_META_FILE),
    metaContent({...meta, pid: String(pid)}),
  )

  if (options.waitReady) {
    await waitForHttp(ctx, BT_PID_FILE, BT_LOG_FILE, url, 120)
    ctx.out.log(
      `Browser test environment ready at ${url} (native, pid ${btPid(ctx)})`,
    )
  } else {
    ctx.out.log(
      `Browser test environment starting in background at ${url} (native, pid ${btPid(ctx)})`,
    )
    ctx.out.log(`Logs: ${BT_LOG_FILE}`)
    ctx.out.log('Stop: bin/remove-browser-test-env')
  }

  return 0
}

// The compose set: the dev overrides (optionally with dev_local) unless CI.
export function browserTestComposeSet(
  useDev: boolean,
  local: boolean,
): ComposeSet {
  if (!useDev) {
    return 'browserTest'
  }

  return local ? 'browserTestDevLocal' : 'browserTestDev'
}

// Why the running Compose project doesn't match the configuration a set and
// profiles resolve to, or undefined when it does: each service `docker
// compose config --hash` lists needs a container whose config-hash label
// (which Compose sets from the same resolved service definition, environment
// and ports included) equals it.
export async function composeConfigDrift(
  ctx: Context,
  set: ComposeSet,
  profileArgs: string[],
): Promise<string | undefined> {
  const wanted = await ctx.runner.capture(
    'docker',
    composeArgs(set, [...profileArgs, 'config', '--hash', '*']),
    {cwd: ctx.root},
  )
  if (wanted.code !== 0) {
    return `docker compose config failed: ${wanted.stderr.trim() || `exit ${wanted.code}`}`
  }

  const running = await ctx.runner.capture('docker', [
    'ps',
    '-a',
    '--filter',
    `label=com.docker.compose.project=${project(ctx)}`,
    '--format',
    '{{.Label "com.docker.compose.service"}} {{.Label "com.docker.compose.config-hash"}}',
  ])
  if (running.code !== 0) {
    return `docker ps failed: ${running.stderr.trim() || `exit ${running.code}`}`
  }

  const hashes = new Map<string, string>()
  for (const line of running.stdout.split('\n')) {
    const [service, hash] = line.trim().split(/\s+/)
    if (service && hash) {
      hashes.set(service, hash)
    }
  }

  for (const line of wanted.stdout.split('\n')) {
    const [service, hash] = line.trim().split(/\s+/)
    if (!service || !hash) {
      continue
    }

    if (hashes.get(service) !== hash) {
      return hashes.has(service)
        ? `the ${service} service's configuration changed`
        : `the ${service} service isn't running`
    }
  }

  return undefined
}

async function runDockerBrowserTestEnv(
  ctx: Context,
  options: BrowserTestEnvOptions,
): Promise<number> {
  await stopDaemon(ctx, join(ctx.root, BT_PID_FILE))
  removeQuietly(join(ctx.root, BT_META_FILE))

  await pullImage(ctx, '--dev', '--oidc-provider', '--mock-web-services')

  const useDev = !options.ci
  const set = browserTestComposeSet(useDev, options.local)
  const progress = progressFlags(ctx.tty)
  const composeBt = (args: string[]) =>
    composeOrFail(ctx, set, [...progress, ...args])

  const {cloudProvider, emulator, emulatorUrl} = options.emulator
  const profileArgs = options.useEmulator ? ['--profile', cloudProvider] : []

  const server = serverContainer(ctx)
  const emulatorContainer = `${project(ctx)}-${emulator}-1`
  const url = wt(ctx, 'CIVIFORM_BROWSER_TEST_URL')
  const localstackUrl = `http://localhost:${wt(ctx, 'CIVIFORM_BROWSER_TEST_LOCALSTACK_PORT')}`

  // Fast path: reuse an already-running, healthy dev stack unless
  // --restart/--ci, and only when every container was created from the
  // configuration this run asks for (a --local run after a plain one, say,
  // needs the overlay's base URL and published OIDC port). Otherwise the
  // compose up below reconciles it.
  if (
    !options.forceRestart &&
    useDev &&
    (await containerRunning(ctx, server)) &&
    (await httpOk(ctx, url, {method: 'HEAD'}))
  ) {
    const emulatorOk =
      !options.useEmulator || (await containerRunning(ctx, emulatorContainer))
    const stale = emulatorOk
      ? await composeConfigDrift(ctx, set, profileArgs)
      : undefined

    if (stale) {
      info(ctx, `Updating the browser test environment: ${stale}.`)
    }

    if (emulatorOk && !stale) {
      ctx.out.log(
        `Browser test environment already running and ready at ${url}`,
      )

      if (!options.detach && ctx.tty.stdin) {
        await ctx.runner.run('docker', ['attach', server])
      }

      return 0
    }
  }

  if (options.forceRestart) {
    await composeBt(['--profile', 'emulator', 'down', '--remove-orphans'])
  }

  if (options.useEmulator) {
    if (
      options.forceRestart ||
      !(await containerRunning(ctx, emulatorContainer))
    ) {
      await composeBt([...profileArgs, 'up', '-d', emulator])
    }

    if (
      emulator !== 'localstack' ||
      !(await localstackReady(ctx, emulatorUrl))
    ) {
      await waitForEmulator(ctx, emulator, emulatorUrl)
    }
  }

  // Azurite runs also need Localstack, for SES email.
  if (options.bothEmulators) {
    if (options.ci) {
      ctx.runner.spawnDetached(
        'docker',
        composeArgs(set, [
          ...progress,
          '--profile',
          'aws',
          'up',
          '-d',
          'localstack',
        ]),
        {
          cwd: ctx.root,
          logFile: join(ctx.root, '.dockerlogs'),
        },
      )
    } else if (!(await containerRunning(ctx, `${project(ctx)}-localstack-1`))) {
      await composeBt(['--profile', 'aws', 'up', '-d', 'localstack'])
    }

    if (!(await localstackReady(ctx, localstackUrl))) {
      await waitForEmulator(ctx, 'localstack', localstackUrl)
    }
  }

  // Start everything else.
  if (options.ci) {
    ctx.runner.spawnDetached(
      'docker',
      composeArgs(set, [...progress, ...profileArgs, 'up']),
      {
        cwd: ctx.root,
        logFile: join(ctx.root, '.dockerlogs'),
      },
    )
  } else {
    await composeBt([...profileArgs, 'up', '--wait', '-d'])
  }

  if (options.waitReady) {
    const logs = async () => {
      await ctx.runner.run('docker', ['logs', '--tail', '40', server], {
        stdout: 'merge',
      })
    }

    await waitForDockerServer(ctx, server, url, {
      stopped: `Container ${server} stopped before becoming ready. Recent logs:`,
      timedOut: `Timed out waiting for CiviForm server at ${url}`,
      onStopped: logs,
      onTimeout: logs,
    })

    ctx.out.log(`Browser test environment ready at ${url}`)
    return 0
  }

  // Request the server until it answers so its lazily loaded resources are
  // ready for the first test.
  startWarmupLoop(ctx, url)

  if (!options.ci) {
    if (!options.detach && ctx.tty.stdin) {
      return ctx.runner.run('docker', ['attach', server])
    }

    ctx.out.log(
      `Browser test environment started in the background (${server}).`,
    )
    ctx.out.log('Wait/verify readiness: bin/run-browser-test-env --wait')
    ctx.out.log(`Follow logs: docker logs -f ${server}`)
    ctx.out.log('Stop: bin/remove-browser-test-env')
  }

  return 0
}

export const runBrowserTestEnv: Command = async (ctx, args) => {
  await setProjectName(ctx, 'browserTests')

  // Default to the Localstack emulator.
  ctx.env.STORAGE_SERVICE_NAME = 's3'

  const options = parseOrExit(ctx, () => parseBrowserTestEnvArgs(args, ctx.env))
  ctx.env.STORAGE_SERVICE_NAME = options.emulator.storageServiceName
  ctx.env.BASE_URL = options.baseUrl

  if (options.ci) {
    // The script set this without exporting it, so compose never saw it.
    ctx.env.COMPOSE_INTERACTIVE_NO_CLI = '1'
  }

  if (ctx.env.CIVIFORM_BROWSER_TEST_DOCKER === '1') {
    options.forceDocker = true
  }

  if (
    !options.forceDocker &&
    !options.ci &&
    (await nativeServerAvailable(ctx))
  ) {
    return runNativeBrowserTestEnv(ctx, options)
  }

  return runDockerBrowserTestEnv(ctx, options)
}

export const removeBrowserTestEnv: Command = async (ctx) => {
  await setProjectName(ctx, 'browserTests')

  // Stop the host-native browser-test server if it's running.
  await stopDaemon(ctx, join(ctx.root, BT_PID_FILE))
  removeQuietly(join(ctx.root, BT_META_FILE))

  // Remove this worktree's persistent runner container before tearing down
  // the network.
  const quiet = {stdout: 'ignore', stderr: 'ignore'} as const
  await ctx.runner.run(
    'docker',
    ['rm', '--volumes', '--force', `${project(ctx)}-runner`],
    quiet,
  )

  // Also clean up the legacy global runner if it's on this project's
  // network.
  const network = ctx.env.DOCKER_NETWORK_NAME ?? ''
  const legacy = await inspect(
    ctx,
    `{{if index .NetworkSettings.Networks "${network}"}}yes{{end}}`,
    'civiform-browser-test-runner',
  )

  if (legacy === 'yes') {
    await ctx.runner.run(
      'docker',
      ['rm', '--volumes', '--force', 'civiform-browser-test-runner'],
      quiet,
    )
  }

  // Tear down the compose stack only if this project has containers.
  if (await projectHasContainers(ctx)) {
    return compose(ctx, 'browserTest', [
      ...progressFlags(ctx.tty),
      '--profile',
      'emulator',
      'down',
      '--remove-orphans',
    ])
  }

  return 0
}
