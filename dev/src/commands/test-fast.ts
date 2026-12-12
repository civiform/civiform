// bin/test-fast: Java unit tests on the host through bin/sbt-native, with
// shared Postgres and parallel test forks.

import {availableParallelism, totalmem} from 'node:os'
import {basename, join} from 'node:path'

import {gitPaths} from '../lib/check-tools.ts'
import {Exit, fail} from '../lib/context.ts'
import {headerHelp} from '../lib/help-text.ts'
import {
  fixLogOwner,
  HOSTS_FILE,
  maybeSeedCompileCache,
  STATE_DIR,
} from '../lib/native.ts'
import {
  ensureDbs,
  ensureMockServices,
  ensureOidc,
  writeHostsFile,
} from '../lib/shared.ts'
import {
  compareBytes,
  fileExists,
  listFiles,
  removeQuietly,
  writeAtomic,
} from '../lib/util.ts'
import {loadEnv} from '../lib/worktree.ts'

import type {Command, Context, Env} from '../lib/context.ts'

// Kept with the state of bin/sbt-native, where sbt clean doesn't delete it.
// server/build.sbt reads both files from the same place.
export const TEST_CONFIG_FILE = `${STATE_DIR}/test-config`

const ARG_PATTERN = /^[A-Za-z0-9_.*/#$-]+$/
const POSITIVE_INT = /^[1-9][0-9]*$/

export type Resolver = (arg: string) => string[]

export type TestFastArgs = {
  services: boolean
  all: boolean
  changed: boolean
  compileOnly: boolean
  verbose: boolean
  stop: boolean
  forks?: number
  patterns: string[]
  methodFilter: string
}

class UsageError extends Error {}

// Parses the arguments in order. Test names are resolved as they're seen,
// so an unknown name stops the run before later arguments (like --stop) take
// effect, as in the script. Throws UsageError with the message to print.
export function parseTestFastArgs(
  args: string[],
  resolve: Resolver,
): TestFastArgs {
  const parsed: TestFastArgs = {
    services: false,
    all: false,
    changed: false,
    compileOnly: false,
    verbose: false,
    stop: false,
    patterns: [],
    methodFilter: '',
  }

  for (let index = 0; index < args.length; index++) {
    const arg = args[index] ?? ''

    if (!arg.startsWith('-') && !ARG_PATTERN.test(arg)) {
      throw new UsageError(`Invalid test argument: ${arg}`)
    }

    if (arg === '--services') {
      parsed.services = true
    } else if (arg === '--all') {
      parsed.all = true
    } else if (arg === '--changed') {
      parsed.changed = true
    } else if (arg === '--compile') {
      parsed.compileOnly = true
    } else if (arg === '--verbose') {
      parsed.verbose = true
    } else if (arg === '--forks') {
      index++
      const value = args[index] ?? ''
      if (!POSITIVE_INT.test(value)) {
        throw new UsageError('--forks requires a positive integer')
      }
      parsed.forks = Number(value)
    } else if (arg.startsWith('--forks=')) {
      const value = arg.slice('--forks='.length)
      if (!POSITIVE_INT.test(value)) {
        throw new UsageError('--forks requires a positive integer')
      }
      parsed.forks = Number(value)
    } else if (arg === '--stop') {
      parsed.stop = true
      return parsed
    } else if (arg.startsWith('-')) {
      throw new UsageError(`Unknown option ${arg}. See bin/test-fast --help`)
    } else if (arg.includes('#')) {
      if (parsed.methodFilter) {
        throw new UsageError(
          'Only one Class#method argument is supported per run',
        )
      }

      const hash = arg.indexOf('#')
      parsed.methodFilter = arg.slice(hash + 1)
      parsed.patterns.push(...resolve(arg.slice(0, hash)))
    } else {
      parsed.patterns.push(...resolve(arg))
    }
  }

  return parsed
}

// The fully qualified test class for a java file (relative to the repo
// root), or undefined if it has none. A file under server/app maps to
// <Name>Test.java in the same package.
export function testClassForFile(
  file: string,
  exists: (path: string) => boolean,
): string | undefined {
  const path = file.startsWith('server/') ? file.slice('server/'.length) : file
  let testPath: string

  if (path.startsWith('test/') && path.endsWith('Test.java')) {
    testPath = path
  } else if (path.startsWith('app/') && path.endsWith('.java')) {
    testPath = `test/${path.slice('app/'.length, -'.java'.length)}Test.java`
  } else {
    return undefined
  }

  if (!exists(`server/${testPath}`)) {
    return undefined
  }

  return testPath.slice('test/'.length, -'.java'.length).replaceAll('/', '.')
}

// The sbt testOnly patterns for one argument: a java file, a simple class
// name (which can match classes in several packages), a fully qualified
// class name, or a glob.
export function testPatterns(
  arg: string,
  exists: (path: string) => boolean,
  findByName: (name: string) => string[],
): string[] {
  if (arg.endsWith('.java')) {
    const testClass = testClassForFile(arg, exists)
    if (!testClass) {
      throw new UsageError(`No test class found for ${arg}`)
    }

    return [testClass]
  }

  if (arg.includes('.') || arg.includes('*')) {
    return [arg]
  }

  const matches = findByName(arg)
  if (matches.length === 0) {
    throw new UsageError(`No test class named ${arg} under server/test`)
  }

  return matches
}

// Classes under server/test whose file is <name>.java.
export function findTestClasses(root: string, name: string): string[] {
  return listFiles(['server/test'], root)
    .filter((path) => basename(path) === `${name}.java`)
    .map((path) =>
      path.slice('server/test/'.length, -'.java'.length).replaceAll('/', '.'),
    )
}

// A safe default fork count from CPU cores and total memory. Each forked
// test JVM uses ~400-550 MiB RSS on top of the ~1.6 GiB sbt server, so an
// 8 GiB no-swap host gets 3 forks.
export function defaultParallelForks(
  env: Env,
  cores: number,
  memMb: number,
): number {
  if (env.CIVIFORM_TEST_FORKS) {
    return Number(env.CIVIFORM_TEST_FORKS)
  }

  // Reserve ~3.5 GiB for OS + sbt server + shared Postgres and ~1.4 GiB per
  // fork so a no-swap machine stays comfortably away from OOM.
  const memForks = Math.max(1, Math.trunc((memMb - 3500) / 1400))
  return Math.min(cores, memForks, 4)
}

export type Machine = {cores: number; memMb: number}

export function hostMachine(): Machine {
  return {
    cores: availableParallelism(),
    memMb: Math.floor(totalmem() / 1024 / 1024),
  }
}

// Explicit --forks or CIVIFORM_TEST_FORKS wins; otherwise parallel forks for
// --all, globs or 3+ classes, and one fork for small runs to avoid extra
// JVMs.
export function chooseForks(
  parsed: TestFastArgs,
  env: Env,
  machine: Machine,
): number {
  if (parsed.forks !== undefined) {
    return parsed.forks
  }

  if (env.CIVIFORM_TEST_FORKS) {
    return Number(env.CIVIFORM_TEST_FORKS)
  }

  if (
    parsed.all ||
    parsed.patterns.length >= 3 ||
    parsed.patterns.some((pattern) => pattern.includes('*'))
  ) {
    return defaultParallelForks(env, machine.cores, machine.memMb)
  }

  return 1
}

// The runtime settings server/build.sbt reads in Test/testGrouping, so fork
// count and database prefix apply without restarting the sbt server.
export function testConfig(forks: number, env: Env): string {
  const lines = [
    `forks=${forks}`,
    'pg_host=127.0.0.1',
    `pg_port=${env.CIVIFORM_SHARED_PG_PORT}`,
    `db_prefix=${env.CIVIFORM_UNIT_TEST_DB_PREFIX}`,
  ]

  if (env.CIVIFORM_TEST_HEAP) {
    lines.push(`test_heap=${env.CIVIFORM_TEST_HEAP}`)
  }

  return `${lines.join('\n')}\n`
}

export function sbtCommand(parsed: TestFastArgs): string {
  if (parsed.all) {
    // test, unlike testOnly, also runs the errorprone-checks tests.
    return 'test'
  }

  const junit: string[] = []
  if (parsed.methodFilter) {
    junit.push(`--tests=${parsed.methodFilter.replaceAll('*', '.*')}`)
  }
  if (parsed.verbose) {
    junit.push('-v')
  }

  const command = `testOnly ${parsed.patterns.join(' ')}`
  return junit.length > 0 ? `${command} -- ${junit.join(' ')}` : command
}

// Test classes for the java files changed on this branch: everything that
// differs from where it left origin/main, committed or not, plus untracked
// files. Falls back to HEAD when there is no origin/main.
async function changedTestClasses(ctx: Context): Promise<string[]> {
  const mergeBase = await ctx.runner.capture(
    'git',
    ['merge-base', 'HEAD', 'origin/main'],
    {stderr: 'ignore'},
  )
  const base =
    mergeBase.code === 0 && mergeBase.stdout.trim()
      ? mergeBase.stdout.trim()
      : 'HEAD'

  // A failing git (a missing object, an unreadable index) must not look
  // like "nothing changed", which would only compile.
  const listed: string[] = []
  for (const args of [
    [
      'diff',
      '--name-only',
      '--diff-filter=d',
      base,
      '--',
      'server/app',
      'server/test',
    ],
    [
      'ls-files',
      '--others',
      '--exclude-standard',
      '--',
      'server/app',
      'server/test',
    ],
  ]) {
    const result = await gitPaths(ctx, args)
    if ('error' in result) {
      fail(ctx, `test-fast: can't list the changed files: ${result.error}`)
    }

    listed.push(...result.paths)
  }

  const exists = (path: string) => fileExists(join(ctx.root, path))

  const classes = new Set<string>()
  for (const file of listed) {
    if (file.endsWith('.java')) {
      const testClass = testClassForFile(file, exists)
      if (testClass) {
        classes.add(testClass)
      }
    }
  }

  return [...classes].sort(compareBytes)
}

async function sbtNative(ctx: Context, args: string[]): Promise<void> {
  const code = await ctx.runner.run('bin/sbt-native', args, {cwd: ctx.root})
  if (code !== 0) {
    throw new Exit(code)
  }
}

async function compileOnly(ctx: Context): Promise<number> {
  await sbtNative(ctx, ['Test/compile'])
  await maybeSeedCompileCache(ctx)
  return 0
}

export async function runTestFast(
  ctx: Context,
  args: string[],
  machine: Machine,
): Promise<number> {
  if (args[0] === '--help' || args[0] === '-h') {
    ctx.out.log(headerHelp(ctx.repoRoot, 'test-fast'))
    return 0
  }

  await loadEnv(ctx)

  const exists = (path: string) => fileExists(join(ctx.root, path))
  let parsed: TestFastArgs

  try {
    parsed = parseTestFastArgs(args, (arg) =>
      testPatterns(arg, exists, (name) => findTestClasses(ctx.root, name)),
    )
  } catch (error) {
    if (error instanceof UsageError) {
      fail(ctx, error.message)
    }

    throw error
  }

  if (parsed.stop) {
    // Remove legacy per-worktree fast containers from an earlier version.
    const project = ctx.env.COMPOSE_PROJECT_NAME ?? ''
    await ctx.runner.run(
      'docker',
      [
        'rm',
        '-f',
        `${project}-fast-db`,
        `${project}-fast-dev-oidc`,
        `${project}-fast-mock-web-services`,
      ],
      {
        stdout: 'ignore',
        stderr: 'ignore',
      },
    )

    // Only the tests' own hosts file: running native Play servers have
    // their own (SERVER_HOSTS_FILE) and keep resolving the shared services.
    removeQuietly(join(ctx.root, HOSTS_FILE))
    removeQuietly(join(ctx.root, TEST_CONFIG_FILE))
    return ctx.runner.run('bin/sbt-native', ['--stop'], {cwd: ctx.root})
  }

  if (parsed.compileOnly) {
    return compileOnly(ctx)
  }

  if (parsed.changed) {
    parsed.patterns.push(...(await changedTestClasses(ctx)))

    if (parsed.patterns.length === 0) {
      ctx.out.log('No test classes match the changed files. Compiling only.')
      return compileOnly(ctx)
    }
  }

  if (parsed.patterns.length === 0 && !parsed.all) {
    fail(
      ctx,
      'Name the tests to run, or pass --changed or --all. See bin/test-fast --help',
    )
  }

  // The Java tests call http://mock-web-services:8000 directly.
  if (
    parsed.services &&
    (ctx.env.CIVIFORM_SHARED_MOCK_PORT ?? '8000') !== '8000'
  ) {
    fail(
      ctx,
      `--services needs the shared mock-web-services on port 8000 (the Java tests use mock-web-services:8000), not ${ctx.env.CIVIFORM_SHARED_MOCK_PORT}. Unset CIVIFORM_SHARED_MOCK_PORT.`,
    )
  }

  const forks = chooseForks(parsed, ctx.env, machine)
  const prefix = ctx.env.CIVIFORM_UNIT_TEST_DB_PREFIX ?? ''

  await fixLogOwner(ctx)
  await ensureDbs(
    ctx,
    Array.from({length: forks}, (_, fork) => `${prefix}_${fork}`),
    {disposable: true},
  )

  if (parsed.services) {
    await ensureOidc(ctx)
    await ensureMockServices(ctx)
  }

  writeHostsFile(join(ctx.root, HOSTS_FILE))
  writeAtomic(join(ctx.root, TEST_CONFIG_FILE), testConfig(forks, ctx.env))

  const command = sbtCommand(parsed)
  ctx.out.log(`sbt (${forks} fork(s), db prefix ${prefix}): ${command}`)

  await sbtNative(ctx, [command])
  await maybeSeedCompileCache(ctx)
  return 0
}

export const testFast: Command = (ctx, args) =>
  runTestFast(ctx, args, hostMachine())
