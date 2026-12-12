// bin/run-dev: the CiviForm dev server. Host-native Play (and Vite) on this
// worktree's ports against the shared services on Linux; Docker Compose
// with --docker, --prod, --keycloak, --azure, CIVIFORM_DEV_DOCKER=1 or on
// other systems.

import {writeFileSync} from 'node:fs'
import {join} from 'node:path'

import {daemonAlive, httpOk, readPid, stopDaemon} from '../lib/daemon.ts'
import {
  checked,
  compose,
  composeOrFail,
  firstLine,
  progressFlags,
  serverContainer,
  serverSbt,
  setProjectName,
} from '../lib/docker.ts'
import {
  DEV_LOG_FILE,
  DEV_META_FILE,
  DEV_PID_FILE,
  VITE_PID_FILE,
  ensureAssetsDist,
  ensurePortFree,
  nativeServerAvailable,
  parseMeta,
  prepareBuild,
  serverInputsFingerprint,
  staleServerReason,
  startPlayServer,
  startViteDevServer,
  withFrontendLock,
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
import {withSignalHandler} from '../lib/signals.ts'
import {orDefault, readText, removeQuietly} from '../lib/util.ts'
import {wt} from '../lib/worktree.ts'
import {info} from '../lib/context.ts'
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

import type {ComposeSet} from '../lib/docker.ts'
import type {Command, Context, Env} from '../lib/context.ts'
import type {Emulator} from '../lib/emulators.ts'

export type RunDevOptions = {
  runProd: boolean
  keycloak: boolean
  forceDocker: boolean
  forceRestart: boolean
  detach: boolean
  waitReady: boolean
  useEmulator: boolean
  noBundler: boolean
  emulator: Emulator
}

export function runDevHelp(devUrl: string): string {
  return `Usage: bin/run-dev [options]

Run the CiviForm dev server locally at ${devUrl}.
On Linux with Java/sbt/Node available, runs the app server natively against
shared Postgres, dev-oidc, and mock-web-services (~450 MiB RAM per worktree).
Pass --docker (or --prod / --keycloak / --azure) to run in Docker Compose.
The native server and Vite listen on 127.0.0.1 (CIVIFORM_NATIVE_BIND_ADDRESS
overrides) and store files in this worktree's own S3 buckets in the shared
Localstack.

Options:

--aws           Use Localstack (AWS S3/SES emulator). Default.
--azure         Use Azurite (Azure Blob emulator). Implies --docker.
--no-emulator   Skip Localstack. Submitting an application, uploading a file and
                sending email need it; it is one container shared by all worktrees.
--minimal       Accepted for compatibility; no longer skips Localstack.
--no-bundler    Disable Vite dev server (USE_BUNDLER_DEV_SERVER=false) to save RAM.
--docker        Force Docker Compose mode instead of host-native Play server.
--prod          Run the prebuilt production image instead of dev mode (implies --docker).
--keycloak      Use Keycloak instead of dev-oidc (implies --docker).
--restart,
--fresh         Stop and rebuild/restart an already-running native dev server.
                (A running native server is also rebuilt and restarted, with its
                Vite, when its Java sources, config, public files, build,
                bundler setting or listen address changed. A reused one gets
                Localstack, unless --no-emulator, and a live Vite first.)
--detach, -d    Start the dev server in the background (automatic without a TTY).
--wait          Wait until ${devUrl} responds (implies --detach).`
}

// Parses the flags in order, the way the script's loop did: it stops at an
// empty argument, and --help prints help when reached.
export function parseRunDevArgs(args: string[], env: Env): RunDevOptions {
  const options: RunDevOptions = {
    runProd: false,
    keycloak: false,
    forceDocker: false,
    forceRestart: false,
    detach: false,
    waitReady: false,
    useEmulator: true,
    noBundler: false,
    emulator: localstackEmulator(env),
  }

  for (const arg of args) {
    if (arg === '') {
      break
    }

    switch (arg) {
      case '--help':
      case '-h':
        throw new ParseExit(0, {stdout: runDevHelp(env.CIVIFORM_DEV_URL ?? '')})
      case '--azure':
        options.emulator = azuriteEmulator(
          env,
          ensureOnlyOneCloudProvider(options.emulator, 'azure'),
        )
        options.forceDocker = true
        break
      case '--aws':
        options.emulator = ensureOnlyOneCloudProvider(options.emulator, 'aws')
        break
      case '--no-emulator':
        options.useEmulator = false
        break
      case '--minimal':
        break
      case '--no-bundler':
        options.noBundler = true
        break
      case '--docker':
        options.forceDocker = true
        break
      case '--prod':
        options.runProd = true
        options.forceDocker = true
        break
      case '--keycloak':
        options.keycloak = true
        options.forceDocker = true
        break
      case '--restart':
      case '--fresh':
        options.forceRestart = true
        break
      case '--detach':
      case '-d':
        options.detach = true
        break
      case '--wait':
        options.waitReady = true
        options.detach = true
        break
      default:
        throw new ParseExit(1, {stderr: `Unexpected flag value ${arg}`})
    }
  }

  return options
}

// The environment of the native dev Play server.
export function devServerEnv(env: Env, useBundler: string): Env {
  const oidc = `http://dev-oidc:${env.CIVIFORM_SHARED_OIDC_PORT}/.well-known/openid-configuration`

  return {
    AWS_ACCESS_KEY_ID: 'test',
    AWS_SECRET_ACCESS_KEY: 'test',
    AWS_SESSION_TOKEN: 'test',
    STORAGE_SERVICE_NAME: 's3',
    CIVIFORM_APPLICANT_IDP: 'generic-oidc',
    CIVIFORM_ADMIN_IDP: 'adfs',
    IDCS_CLIENT_ID: 'idcs-fake-oidc-client',
    IDCS_SECRET: 'idcs-fake-oidc-secret',
    IDCS_DISCOVERY_URI: oidc,
    APPLICANT_OIDC_CLIENT_ID: 'generic-fake-oidc-client',
    APPLICANT_OIDC_CLIENT_SECRET: 'bar',
    APPLICANT_OIDC_DISCOVERY_URI: oidc,
    APPLICANT_OIDC_LOGOUT_CLIENT_PARAM: 'client_id',
    BASE_URL: env.CIVIFORM_DEV_URL,
    LOCALSTACK_URL: `http://localhost.localstack.cloud:${env.CIVIFORM_SHARED_LOCALSTACK_PORT}`,
    DB_JDBC_STRING: devJdbcUrl(env),
    USE_BUNDLER_DEV_SERVER: useBundler,
    BUNDLER_DEV_SERVER_URL: env.BUNDLER_DEV_SERVER_URL,
    SENDER_EMAIL_ADDRESS: sesSender(env, 'dev'),
    // This server's own S3 buckets in the shared Localstack.
    ...bucketEnv(env, 'dev'),
  }
}

export function devJdbcUrl(env: Env): string {
  return `jdbc:postgresql://127.0.0.1:${env.CIVIFORM_SHARED_PG_PORT}/${env.CIVIFORM_DEV_DB_NAME}`
}

// What a native dev server's meta file records. A running server whose
// meta differs (another bundler setting, changed sources: inputs, or
// another listen address: bind_address) is rebuilt and restarted, together
// with its Vite, instead of reused.
export function devMeta(
  root: string,
  env: Env,
  useBundler: string,
  inputs: string,
): Record<string, string> {
  return {
    mode: 'native',
    root,
    bind_address: bindAddress(env),
    port: env.CIVIFORM_DEV_HTTP_PORT ?? '',
    base_url: env.CIVIFORM_DEV_URL ?? '',
    vite_port: env.CIVIFORM_DEV_VITE_PORT ?? '',
    use_bundler: useBundler,
    db_name: env.CIVIFORM_DEV_DB_NAME ?? '',
    inputs,
  }
}

export function metaContent(meta: Record<string, string>): string {
  return Object.entries(meta)
    .map(([key, value]) => `${key}=${value}\n`)
    .join('')
}

function pidOf(ctx: Context, file: string): string {
  return String(readPid(join(ctx.root, file)) ?? '')
}

async function stopNativeDev(ctx: Context): Promise<void> {
  await stopDaemon(ctx, join(ctx.root, DEV_PID_FILE))
  await stopDaemon(ctx, join(ctx.root, VITE_PID_FILE))
}

// The shared services a native dev server needs besides its database: the
// shared dev-oidc and mock-web-services (each checked against this
// checkout's build) and Localstack unless --no-emulator. Each is a no-op
// when already right.
async function ensureNativeDevServices(
  ctx: Context,
  options: RunDevOptions,
): Promise<void> {
  await ensureOidc(ctx)
  await ensureMockServices(ctx)

  if (options.useEmulator) {
    await ensureLocalstack(
      ctx,
      [sesSender(ctx.env, 'dev')],
      worktreeBucketList(ctx.env, 'dev'),
    )
  }
}

// Runs the dev server natively against shared Postgres, native dev-oidc,
// native mock-web-services, and optionally shared Localstack and a native
// Vite dev server.
export async function runNativeDev(
  ctx: Context,
  options: RunDevOptions,
): Promise<number> {
  const url = wt(ctx, 'CIVIFORM_DEV_URL')
  const useBundler = orDefault(ctx.env.USE_BUNDLER_DEV_SERVER, 'true')
  const meta = devMeta(
    ctx.root,
    ctx.env,
    useBundler,
    serverInputsFingerprint(ctx.root, useBundler !== 'true', ctx.env),
  )

  if (
    !options.forceRestart &&
    daemonAlive(ctx, join(ctx.root, DEV_PID_FILE)) &&
    (await httpOk(ctx, url, {method: 'HEAD'}))
  ) {
    const stale = staleServerReason(
      parseMeta(readText(join(ctx.root, DEV_META_FILE))),
      meta,
    )

    if (!stale) {
      // Play being up says nothing about what it depends on: reconcile the
      // services this run asks for (Localstack after a --no-emulator start,
      // the shared daemons' builds, a Vite that died) before saying ready.
      await ensureNativeDevServices(ctx, options)

      if (useBundler === 'true') {
        await withFrontendLock(ctx, () => startViteDevServer(ctx))
      }

      ctx.out.log(
        `Civiform dev server already running and ready at ${url} (native, pid ${pidOf(ctx, DEV_PID_FILE)})`,
      )
      return 0
    }

    info(ctx, `Restarting the native dev server: ${stale}.`)
  }

  await stopNativeDev(ctx)
  await ensurePortFree(ctx, url, 'bin/stop-dev')

  await ensureDbs(ctx, [wt(ctx, 'CIVIFORM_DEV_DB_NAME')])
  await ensureNativeDevServices(ctx, options)

  // npm ci, Vite or the asset build, and packaging under one lock, so a
  // browser-test launch in this checkout can't swap node_modules or
  // assets/dist under this one.
  await withFrontendLock(ctx, async () => {
    if (useBundler === 'true') {
      await startViteDevServer(ctx)
    } else {
      await ensureAssetsDist(ctx)
    }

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
    pidFile: DEV_PID_FILE,
    logFile: DEV_LOG_FILE,
    configFile: 'conf/application.dev.conf',
    httpPort: wt(ctx, 'CIVIFORM_DEV_HTTP_PORT'),
    debugPort: wt(ctx, 'CIVIFORM_DEV_DEBUG_PORT'),
    jdbcUrl: devJdbcUrl(ctx.env),
    env: devServerEnv(ctx.env, useBundler),
  })

  writeFileSync(
    join(ctx.root, DEV_META_FILE),
    metaContent({...meta, pid: String(pid)}),
  )

  if (options.waitReady) {
    await waitForHttp(ctx, DEV_PID_FILE, DEV_LOG_FILE, url, 120)
    ctx.out.log(
      `Civiform dev server ready at ${url} (native, pid ${pidOf(ctx, DEV_PID_FILE)})`,
    )
    return 0
  }

  if (options.detach) {
    ctx.out.log(
      `Civiform dev server starting in background at ${url} (native, pid ${pidOf(ctx, DEV_PID_FILE)})`,
    )
    ctx.out.log(`Logs: ${DEV_LOG_FILE}`)
    ctx.out.log('Stop: bin/stop-dev')
    return 0
  }

  await waitForHttp(ctx, DEV_PID_FILE, DEV_LOG_FILE, url, 120)
  ctx.out.log(
    `Civiform dev server ready at ${url} (native). Press Ctrl+C to stop.`,
  )

  return withSignalHandler(
    async () => {
      await stopNativeDev(ctx)
      return 0
    },
    () => ctx.runner.run('tail', ['-f', DEV_LOG_FILE], {cwd: ctx.root}),
  )
}

// The compose file set for the Docker dev environment.
export function devComposeSet(
  options: Pick<RunDevOptions, 'runProd' | 'keycloak'>,
): ComposeSet {
  if (options.runProd) {
    return 'devWithProd'
  }

  return options.keycloak ? 'devKeycloak' : 'dev'
}

// The command that starts Play's dev server in the background inside the
// container. `sleep infinity` keeps stdin open so `sbt run` doesn't exit on
// EOF.
// Keeps stdin open via `sleep infinity` so Play's `sbt run` doesn't exit on
// EOF. The container IP is passed as $1, not spliced into the script.
export const DETACHED_DEV_SERVER_SCRIPT =
  'exec < <(sleep infinity); exec ./entrypoint.sh -jvm-debug "$1:8457" runDevServer >/tmp/civiform-dev.log 2>&1'

async function runDockerDev(
  ctx: Context,
  options: RunDevOptions,
): Promise<number> {
  const progress = progressFlags(ctx.tty)
  const devUrl = wt(ctx, 'CIVIFORM_DEV_URL')

  await stopNativeDev(ctx)
  removeQuietly(join(ctx.root, DEV_META_FILE))

  await pullImage(ctx, '--dev', '--oidc-provider', '--mock-web-services')

  const {cloudProvider, emulator} = options.emulator

  if (options.useEmulator) {
    // --prod runs its emulator from the prod compose set; everything else,
    // keycloak included, from the plain dev set.
    await composeOrFail(ctx, options.runProd ? 'devWithProd' : 'dev', [
      ...progress,
      '--profile',
      cloudProvider,
      'up',
      '-d',
      emulator,
    ])

    const url =
      emulator === 'azurite'
        ? `http://localhost:${wt(ctx, 'CIVIFORM_DEV_AZURITE_PORT')}`
        : `http://localhost:${wt(ctx, 'CIVIFORM_DEV_LOCALSTACK_PORT')}`

    if (emulator !== 'localstack' || !(await localstackReady(ctx, url))) {
      await waitForEmulator(ctx, emulator, url)
    }
  }

  // docker-compose.dev.yml caps dev-oidc at 384m for the Node provider,
  // which is too little for Keycloak.
  if (options.keycloak && !ctx.env.OIDC_MEM_LIMIT) {
    ctx.env.OIDC_MEM_LIMIT = '1024m'
  }

  const set = devComposeSet(options)
  await composeOrFail(ctx, set, [...progress, 'up', '--wait', '-d'])

  const container = serverContainer(ctx)

  if (options.detach) {
    if (!options.runProd && !(await httpOk(ctx, devUrl, {method: 'HEAD'}))) {
      const ip = await firstLine(ctx, 'docker', [
        'inspect',
        '-f',
        '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}',
        container,
      ])

      await checked(
        ctx.runner.run('docker', [
          'exec',
          '-d',
          container,
          '/bin/bash',
          '-c',
          DETACHED_DEV_SERVER_SCRIPT,
          'civiform-dev',
          ip,
        ]),
      )
    }

    if (options.waitReady) {
      await waitForDockerServer(ctx, container, devUrl, {
        stopped: `Container ${container} stopped before becoming ready.`,
        timedOut: `Timed out waiting for CiviForm dev server at ${devUrl}`,
        onTimeout: async () => {
          const log = await ctx.runner.capture('docker', [
            'exec',
            container,
            'tail',
            '-n',
            '40',
            '/tmp/civiform-dev.log',
          ])
          if (log.stdout) {
            ctx.out.error(log.stdout.replace(/\n$/, ''))
          }
        },
      })

      ctx.out.log(`Civiform dev server ready at ${devUrl}`)
    } else {
      ctx.out.log(`Civiform starting in background at ${devUrl} (${container})`)
      ctx.out.log(
        `Logs: docker exec ${container} tail -f /tmp/civiform-dev.log`,
      )
      ctx.out.log('Stop: bin/stop-dev')
    }

    return 0
  }

  // Request the server until it answers so its lazily loaded edit-refresh
  // resources are ready by the time the developer opens it.
  startWarmupLoop(ctx, devUrl)

  ctx.out.log(`Civiform starting locally at ${devUrl}`)

  if (options.runProd) {
    await checked(
      ctx.runner.run('docker', [
        'exec',
        '-it',
        container,
        'bin/bash',
        '-c',
        'tail -F /civiform-server-0.0.1/logs/application.log 2>/dev/null',
      ]),
    )
  } else {
    await checked(serverSbt(ctx, '8457', ['runDevServer']))
  }

  return compose(ctx, set, ['stop', 'civiform'])
}

export const runDev: Command = async (ctx, args) => {
  await setProjectName(ctx, 'dev')

  // Default to the Localstack emulator.
  ctx.env.STORAGE_SERVICE_NAME = 's3'

  const options = parseOrExit(ctx, () => parseRunDevArgs(args, ctx.env))
  ctx.env.STORAGE_SERVICE_NAME = options.emulator.storageServiceName

  if (options.noBundler) {
    ctx.env.USE_BUNDLER_DEV_SERVER = 'false'
  }

  if (!ctx.tty.stdin) {
    options.detach = true
  }

  if (ctx.env.CIVIFORM_DEV_DOCKER === '1') {
    options.forceDocker = true
  }

  if (!options.forceDocker && (await nativeServerAvailable(ctx))) {
    return runNativeDev(ctx, options)
  }

  return runDockerDev(ctx, options)
}
