// bin/run-browser-tests: runs the Playwright browser tests in a persistent
// runner container. CI runs them with bin/run-browser-tests-ci instead.

import {join} from 'node:path'

import {fail} from '../lib/context.ts'
import {ownedPid} from '../lib/daemon.ts'
import {
  checked,
  firstLine,
  inspect,
  project,
  setProjectName,
} from '../lib/docker.ts'
import {
  BT_META_FILE,
  BT_PID_FILE,
  nativeRecordProblem,
  parseMeta,
} from '../lib/native.ts'
import {
  bucketHost,
  pullImage,
  sesSender,
  worktreeBucketList,
} from '../lib/shared.ts'
import {orDefault, readText} from '../lib/util.ts'

import type {Command, Context, Env, Tty} from '../lib/context.ts'

const RUNNER_IMAGE = 'civiform-browser-test:latest'
const TESTS_DIR = '/usr/src/civiform-browser-tests'
const RUN_TESTS = `${TESTS_DIR}/bin/wait_for_server_start_and_run_tests.sh`

export type BrowserTestsOptions = {
  ensureEnv: boolean
  // An explicit server to test instead of this worktree's own (--base-url).
  baseUrl?: string
  // Environment the wrapper flags set.
  env: Env
  playwrightArgs: string[]
}

// Playwright's own --trace modes (kTraceModes in the pinned
// browser-test/node_modules/playwright/lib/program.js; a test keeps them in
// step). `--trace <mode>` and `--trace=<mode>` go to Playwright unchanged.
export const PLAYWRIGHT_TRACE_MODES = [
  'on',
  'off',
  'on-first-retry',
  'on-all-retries',
  'retain-on-failure',
  'retain-on-first-failure',
  'retain-on-failure-and-retries',
]

export class BrowserTestsUsageError extends Error {}

export function parseBrowserTestsArgs(args: string[]): BrowserTestsOptions {
  const options: BrowserTestsOptions = {
    ensureEnv: false,
    env: {},
    playwrightArgs: [],
  }

  for (let index = 0; index < args.length; index++) {
    const arg = args[index] ?? ''
    const next = args[index + 1]

    if (arg.startsWith('--base-url=')) {
      options.baseUrl = arg.slice('--base-url='.length)
      continue
    }

    switch (arg) {
      case '--base-url':
        if (next === undefined || next === '') {
          throw new BrowserTestsUsageError('--base-url needs a URL')
        }

        options.baseUrl = next
        index++
        break
      case '--no-screenshots':
        options.env.DISABLE_SCREENSHOTS = 'true'
        break
      case '--with-screenshots':
        options.env.DISABLE_SCREENSHOTS = 'false'
        break
      case '--trace':
        // Playwright's --trace <mode> passes through untouched. A bare
        // --trace is the wrapper's older spelling of --trace-on-failure.
        if (next !== undefined && PLAYWRIGHT_TRACE_MODES.includes(next)) {
          options.playwrightArgs.push(arg, next)
          index++
        } else {
          options.env.PLAYWRIGHT_TRACE = 'retain-on-failure'
        }
        break
      case '--trace-on-failure':
        options.env.PLAYWRIGHT_TRACE = 'retain-on-failure'
        break
      case '--full-report':
        options.env.PLAYWRIGHT_FULL_REPORTERS = 'true'
        break
      case '--ensure-env':
        options.ensureEnv = true
        break
      default:
        options.playwrightArgs.push(arg)
    }
  }

  return options
}

export type Target = {
  mode: 'native' | 'docker'
  baseUrl: string
  localstackUrl: string
  mockUrl: string
  // The SES sender of the server under test, whose mail the tests read out
  // of the shared Localstack mailbox. Empty for a server with a mailbox of
  // its own.
  sesSender: string
}

// Where the tests point: this worktree's host-native browser-test server
// when it runs, its Docker Compose network otherwise. The page fixture
// resets the database of whatever server it reaches, so an ambient
// BASE_URL never redirects the tests: only an explicit --base-url does
// (baseUrl here). LOCALSTACK_URL and MOCK_WEB_SERVICES_URL override.
export function browserTestTarget(
  env: Env,
  native: boolean,
  baseUrl?: string,
): Target {
  if (native) {
    return {
      mode: 'native',
      baseUrl: orDefault(baseUrl, env.CIVIFORM_BROWSER_TEST_URL ?? ''),
      localstackUrl: orDefault(
        env.LOCALSTACK_URL,
        `http://localhost.localstack.cloud:${env.CIVIFORM_SHARED_LOCALSTACK_PORT}`,
      ),
      mockUrl: orDefault(
        env.MOCK_WEB_SERVICES_URL,
        `http://mock-web-services:${env.CIVIFORM_SHARED_MOCK_PORT}`,
      ),
      sesSender: sesSender(env, 'bt'),
    }
  }

  return {
    mode: 'docker',
    baseUrl: orDefault(baseUrl, 'http://civiform:9000'),
    localstackUrl: orDefault(
      env.LOCALSTACK_URL,
      'http://localhost.localstack.cloud:4566',
    ),
    mockUrl: orDefault(
      env.MOCK_WEB_SERVICES_URL,
      'http://mock-web-services:8000',
    ),
    sesSender: '',
  }
}

export type RunnerState = {
  imageId: string
  running: string
  networkMode: string
  onComposeNetwork: string
  // docker inspect's {{.HostConfig.ExtraHosts}}.
  extraHosts?: string
}

// The host names a runner for a native server maps to 127.0.0.1: the
// shared services and this worktree's browser-test S3 buckets.
export function nativeRunnerHosts(env: Env): string[] {
  return [
    'dev-oidc',
    'mock-web-services',
    'localhost.localstack.cloud',
    'civiform-local-s3.s3.localhost.localstack.cloud',
    'civiform-local-s3-public.s3.localhost.localstack.cloud',
    ...worktreeBucketList(env, 'bt').map(bucketHost),
  ]
}

// What to do with the persistent runner container: recreate it when its
// image changed, it's on the wrong network for the target (host networking
// for a native server, the compose network for Docker) or, for a native
// server, it lacks one of the host names (wantedHosts); create it when
// missing, start it when stopped.
export function runnerAction(
  state: RunnerState,
  latestImageId: string,
  mode: Target['mode'],
  wantedHosts: string[] = [],
): 'recreate' | 'create' | 'start' | 'none' {
  const networkOk =
    (mode === 'native' &&
      state.networkMode === 'host' &&
      wantedHosts.every((host) =>
        (state.extraHosts ?? '').includes(`${host}:127.0.0.1`),
      )) ||
    (mode === 'docker' && state.onComposeNetwork === 'yes')

  if (state.imageId && (state.imageId !== latestImageId || !networkOk)) {
    return 'recreate'
  }

  if (!state.imageId) {
    return 'create'
  }

  return state.running === 'true' ? 'none' : 'start'
}

// docker run arguments for the runner. Playwright stays inside
// civiform-browser-test:latest so the browser, fonts.conf and system libs
// match the CI golden screenshots. Host networking lets any number of
// worktrees' runners reach their own native server on localhost:<port> and
// the shared services on 127.0.0.1 without published-port collisions.
export function runnerRunArgs(
  root: string,
  name: string,
  env: Env,
  mode: Target['mode'],
): string[] {
  const network =
    mode === 'native'
      ? [
          '--network',
          'host',
          ...nativeRunnerHosts(env).flatMap((host) => [
            '--add-host',
            `${host}:127.0.0.1`,
          ]),
        ]
      : ['--network', env.DOCKER_NETWORK_NAME ?? '']

  return [
    'run',
    '--detach',
    `--memory=${orDefault(env.BROWSER_TEST_MEM_LIMIT, '1536m')}`,
    '--shm-size=512m',
    '--volume',
    `${join(root, 'browser-test')}:${TESTS_DIR}`,
    '--name',
    name,
    ...network,
    '--entrypoint',
    'sleep',
    RUNNER_IMAGE,
    'infinity',
  ]
}

// docker exec arguments that run the tests in the runner. Playwright prints
// color codes even without a terminal, so without one color is off and the
// reporter defaults to the terse dot reporter.
export function runnerExecArgs(
  name: string,
  env: Env,
  target: Target,
  tty: Tty,
  playwrightArgs: string[],
): string[] {
  const vars: [string, string][] = [
    ['BASE_URL', target.baseUrl],
    ['LOCALSTACK_URL', target.localstackUrl],
    ['MOCK_WEB_SERVICES_URL', target.mockUrl],
    ['SES_SENDER', target.sesSender],
    ['RECORD_VIDEO', env.RECORD_VIDEO ?? ''],
    [
      'TEST_CIVIC_ENTITY_SHORT_NAME',
      orDefault(env.TEST_CIVIC_ENTITY_SHORT_NAME, 'TestCity'),
    ],
    ['DISABLE_SCREENSHOTS', env.DISABLE_SCREENSHOTS ?? ''],
    ['DISABLE_BROWSER_ERROR_WATCHER', env.DISABLE_BROWSER_ERROR_WATCHER ?? ''],
    ['PLAYWRIGHT_TRACE', env.PLAYWRIGHT_TRACE ?? ''],
    ['PLAYWRIGHT_FULL_REPORTERS', env.PLAYWRIGHT_FULL_REPORTERS ?? ''],
    [
      'NODE_OPTIONS',
      orDefault(env.BROWSER_TEST_NODE_OPTIONS, '--max-old-space-size=768'),
    ],
  ]

  if (!tty.stdout) {
    vars.push(
      ['NO_COLOR', '1'],
      ['PLAYWRIGHT_REPORTER', orDefault(env.PLAYWRIGHT_REPORTER, 'dot')],
    )
  } else if (env.PLAYWRIGHT_REPORTER) {
    vars.push(['PLAYWRIGHT_REPORTER', env.PLAYWRIGHT_REPORTER])
  }

  return [
    'exec',
    ...(tty.stdin && tty.stdout ? ['-it'] : []),
    ...vars.flatMap(([key, value]) => ['--env', `${key}=${value}`]),
    name,
    RUN_TESTS,
    ...playwrightArgs,
  ]
}

export const runBrowserTests: Command = async (ctx, args) => {
  await setProjectName(ctx, 'browserTests')

  let options: BrowserTestsOptions
  try {
    options = parseBrowserTestsArgs(args)
  } catch (error) {
    if (error instanceof BrowserTestsUsageError) {
      ctx.out.error(`bin/run-browser-tests: ${error.message}`)
      return 2
    }

    throw error
  }

  Object.assign(ctx.env, options.env)

  if (options.ensureEnv) {
    await checked(
      ctx.runner.run('bin/run-browser-test-env', ['--wait'], {cwd: ctx.root}),
    )
  }

  await pullImage(ctx, '--browser-tests')

  const target = runnerTarget(ctx, options.baseUrl)

  const name = `${project(ctx)}-runner`
  const network = ctx.env.DOCKER_NETWORK_NAME ?? ''
  const latestImageId = await firstLine(ctx, 'docker', [
    'image',
    'inspect',
    '-f',
    '{{.Id}}',
    RUNNER_IMAGE,
  ])

  const state: RunnerState = {
    imageId: await inspect(ctx, '{{.Image}}', name),
    running: await inspect(ctx, '{{.State.Running}}', name),
    networkMode: await inspect(ctx, '{{.HostConfig.NetworkMode}}', name),
    onComposeNetwork: await inspect(
      ctx,
      `{{if index .NetworkSettings.Networks "${network}"}}yes{{end}}`,
      name,
    ),
    extraHosts: await inspect(ctx, '{{.HostConfig.ExtraHosts}}', name),
  }

  let action = runnerAction(
    state,
    latestImageId,
    target.mode,
    target.mode === 'native' ? nativeRunnerHosts(ctx.env) : [],
  )

  if (action === 'recreate') {
    await ctx.runner.run('docker', ['rm', '--volumes', '--force', name], {
      stdout: 'ignore',
      stderr: 'ignore',
    })
    action = 'create'
  }

  if (action === 'create') {
    await checked(
      ctx.runner.run(
        'docker',
        runnerRunArgs(ctx.root, name, ctx.env, target.mode),
        {stdout: 'ignore'},
      ),
    )
  } else if (action === 'start') {
    await checked(ctx.runner.run('docker', ['start', name], {stdout: 'ignore'}))
  }

  return ctx.runner.run(
    'docker',
    runnerExecArgs(name, ctx.env, target, ctx.tty, options.playwrightArgs),
  )
}

// This worktree's host-native browser-test server, as its meta file
// records it: 'none' when no server of this checkout runs, 'invalid' when
// one runs but its record doesn't match it (see nativeRecordProblem).
export type NativeServer =
  | {state: 'none'}
  | {state: 'invalid'; pid: number; problem: string}
  | {state: 'ok'; pid: number; meta: Record<string, string>}

export function nativeBrowserTestServer(ctx: Context): NativeServer {
  const pid = ownedPid(ctx, join(ctx.root, BT_PID_FILE))
  if (pid === undefined || !ctx.runner.isAlive(pid)) {
    return {state: 'none'}
  }

  const meta = parseMeta(readText(join(ctx.root, BT_META_FILE)))
  const problem = nativeRecordProblem(
    ctx.root,
    pid,
    meta,
    ctx.runner.processArgs(pid),
  )

  return problem ? {state: 'invalid', pid, problem} : {state: 'ok', pid, meta}
}

export {nativeRecordProblem}

// The target the recorded native server gives: its endpoints exactly as it
// recorded them, never rebuilt from this shell's environment.
export function recordedNativeTarget(
  meta: Record<string, string>,
  baseUrl?: string,
): Target {
  return {
    mode: 'native',
    baseUrl: baseUrl ?? meta.base_url ?? '',
    localstackUrl: meta.localstack_url ?? '',
    mockUrl: meta.mock_web_services_url ?? '',
    sesSender: meta.ses_sender ?? '',
  }
}

// The target for bin/run-browser-tests: the recorded native server when
// this checkout runs one, the Docker stack otherwise. A native server whose
// record disagrees with the running process is refused (exit 1) unless
// --base-url names the server explicitly: the tests reset the database of
// whatever they reach.
export function runnerTarget(ctx: Context, baseUrl?: string): Target {
  const server = nativeBrowserTestServer(ctx)

  if (server.state === 'ok') {
    return recordedNativeTarget(server.meta, baseUrl)
  }

  if (server.state === 'invalid') {
    if (baseUrl !== undefined) {
      return browserTestTarget(ctx.env, true, baseUrl)
    }

    fail(
      ctx,
      `bin/run-browser-tests: refusing to run: this worktree's native browser-test server (pid ${server.pid}) doesn't match its record: ${server.problem}. ` +
        'Restart it with bin/run-browser-test-env --restart --wait, or pass --base-url URL to name the server to test.',
    )
  }

  return browserTestTarget(ctx.env, false, baseUrl)
}
