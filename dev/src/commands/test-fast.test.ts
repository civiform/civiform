import assert from 'node:assert/strict'
import {existsSync, readFileSync} from 'node:fs'
import {join} from 'node:path'
import {describe, test} from 'node:test'

import {Exit} from '../lib/context.ts'
import {HOSTS_FILE, SERVER_HOSTS_FILE} from '../lib/native.ts'
import {sharedPostgresUp, testContext, writeFiles} from '../lib/testing.ts'
import {
  chooseForks,
  defaultParallelForks,
  findTestClasses,
  parseTestFastArgs,
  runTestFast,
  sbtCommand,
  TEST_CONFIG_FILE,
  testClassForFile,
  testConfig,
  testPatterns,
} from './test-fast.ts'

import type {TestFastArgs} from './test-fast.ts'

const identity = (arg: string) => [arg]
const MACHINE = {cores: 4, memMb: 8855}

function parse(args: string[]): TestFastArgs {
  return parseTestFastArgs(args, identity)
}

describe('argument parsing', () => {
  test('flags and patterns', () => {
    const parsed = parse(['--services', 'FooTest', '--verbose', '--forks', '2'])

    assert.equal(parsed.services, true)
    assert.equal(parsed.verbose, true)
    assert.equal(parsed.forks, 2)
    assert.deepEqual(parsed.patterns, ['FooTest'])
  })

  test('--forks= and bad fork counts', () => {
    assert.equal(parse(['--forks=3']).forks, 3)
    assert.throws(
      () => parse(['--forks', '0']),
      /--forks requires a positive integer/,
    )
    assert.throws(
      () => parse(['--forks']),
      /--forks requires a positive integer/,
    )
    assert.throws(
      () => parse(['--forks=x']),
      /--forks requires a positive integer/,
    )
  })

  test('Class#method sets one method filter', () => {
    const parsed = parse(['FooTest#get*'])
    assert.deepEqual(parsed.patterns, ['FooTest'])
    assert.equal(parsed.methodFilter, 'get*')
    assert.throws(
      () => parse(['A#x', 'B#y']),
      /Only one Class#method argument is supported per run/,
    )
  })

  test('rejects odd characters and unknown options', () => {
    assert.throws(() => parse(['a;b']), /^Error: Invalid test argument: a;b$/)
    assert.throws(
      () => parse(['--nope']),
      /Unknown option --nope\. See bin\/test-fast --help/,
    )
  })

  test('--stop stops parsing', () => {
    const parsed = parse(['--stop', '--nope'])
    assert.equal(parsed.stop, true)
  })

  test('names resolve in order, so a bad name wins over a later --stop', () => {
    const resolve = (arg: string) => {
      throw new Error(`no ${arg}`)
    }

    assert.throws(
      () => parseTestFastArgs(['Nope', '--stop'], resolve),
      /no Nope/,
    )
  })
})

describe('test pattern resolution', () => {
  const exists = (path: string) =>
    ['server/test/a/b/FooTest.java'].includes(path)

  test('maps java files to test classes', () => {
    assert.equal(
      testClassForFile('server/app/a/b/Foo.java', exists),
      'a.b.FooTest',
    )
    assert.equal(
      testClassForFile('server/test/a/b/FooTest.java', exists),
      'a.b.FooTest',
    )
    assert.equal(testClassForFile('server/app/a/b/Bar.java', exists), undefined)
    assert.equal(testClassForFile('server/conf/x.java', exists), undefined)
  })

  test('patterns for each kind of argument', () => {
    const find = (name: string) =>
      name === 'FooTest' ? ['a.b.FooTest', 'c.FooTest'] : []

    assert.deepEqual(testPatterns('server/app/a/b/Foo.java', exists, find), [
      'a.b.FooTest',
    ])
    assert.deepEqual(testPatterns('services.program.*', exists, find), [
      'services.program.*',
    ])
    assert.deepEqual(testPatterns('a.b.FooTest', exists, find), ['a.b.FooTest'])
    assert.deepEqual(testPatterns('FooTest', exists, find), [
      'a.b.FooTest',
      'c.FooTest',
    ])
    assert.throws(
      () => testPatterns('server/app/a/b/Bar.java', exists, find),
      /No test class found for server\/app\/a\/b\/Bar\.java/,
    )
    assert.throws(
      () => testPatterns('Nope', exists, find),
      /No test class named Nope under server\/test/,
    )
  })

  test('finds classes by simple name under server/test', () => {
    const ctx = testContext()
    writeFiles(ctx.root, {
      'server/test/z/FooTest.java': '',
      'server/test/a/FooTest.java': '',
      'server/test/a/BarTest.java': '',
    })

    assert.deepEqual(findTestClasses(ctx.root, 'FooTest'), [
      'a.FooTest',
      'z.FooTest',
    ])
  })
})

describe('forks', () => {
  test('default sizing from cores and memory', () => {
    assert.equal(defaultParallelForks({}, 4, 8855), 3)
    assert.equal(defaultParallelForks({}, 2, 32000), 2)
    assert.equal(defaultParallelForks({}, 16, 64000), 4)
    assert.equal(defaultParallelForks({}, 4, 2000), 1)
    assert.equal(defaultParallelForks({CIVIFORM_TEST_FORKS: '7'}, 4, 2000), 7)
  })

  test('explicit beats env beats heuristics', () => {
    assert.equal(
      chooseForks(
        {...parse(['A', 'B', 'C']), forks: 2},
        {CIVIFORM_TEST_FORKS: '5'},
        MACHINE,
      ),
      2,
    )
    assert.equal(
      chooseForks(parse(['A']), {CIVIFORM_TEST_FORKS: '5'}, MACHINE),
      5,
    )
    assert.equal(chooseForks(parse(['A', 'B']), {}, MACHINE), 1)
    assert.equal(chooseForks(parse(['A', 'B', 'C']), {}, MACHINE), 3)
    assert.equal(chooseForks(parse(['a.*']), {}, MACHINE), 3)
    assert.equal(chooseForks(parse(['--all']), {}, MACHINE), 3)
  })
})

describe('sbt command and config', () => {
  test('testOnly with JUnit options', () => {
    assert.equal(sbtCommand(parse(['A', 'B'])), 'testOnly A B')
    assert.equal(
      sbtCommand(parse(['A#get*', '--verbose'])),
      'testOnly A -- --tests=get.* -v',
    )
    assert.equal(sbtCommand(parse(['--all', 'A'])), 'test')
  })

  test('test-config contents', () => {
    const env = {
      CIVIFORM_SHARED_PG_PORT: '54329',
      CIVIFORM_UNIT_TEST_DB_PREFIX: 'cf_x_ut',
    }

    assert.equal(
      testConfig(2, env),
      'forks=2\npg_host=127.0.0.1\npg_port=54329\ndb_prefix=cf_x_ut\n',
    )
    assert.match(
      testConfig(1, {...env, CIVIFORM_TEST_HEAP: '2g'}),
      /\ntest_heap=2g\n$/,
    )
  })
})

function sharedPgUp(ctx: ReturnType<typeof testContext>) {
  sharedPostgresUp(ctx.runner)
}

describe('test-fast command', () => {
  test('runs one class against shared Postgres', async () => {
    const ctx = testContext()
    writeFiles(ctx.root, {'server/test/a/FooTest.java': ''})
    sharedPgUp(ctx)

    assert.equal(await runTestFast(ctx, ['FooTest'], MACHINE), 0)

    const prefix = ctx.env.CIVIFORM_UNIT_TEST_DB_PREFIX
    assert.deepEqual(ctx.stdout, [
      `sbt (1 fork(s), db prefix ${prefix}): testOnly a.FooTest`,
    ])
    assert.deepEqual(ctx.runner.lineList('run'), [
      'bin/sbt-native testOnly a.FooTest',
      'bin/sbt-native --push-cache',
    ])

    const create = ctx.runner.calls.find((call) =>
      call.line.endsWith('-d postgres -q'),
    )
    assert.match(
      (create?.opts as {input: string}).input,
      new RegExp(`CREATE DATABASE ${prefix}_0'`),
    )
    assert.equal(
      readFileSync(join(ctx.root, TEST_CONFIG_FILE), 'utf8'),
      testConfig(1, ctx.env),
    )
    assert.match(
      readFileSync(join(ctx.root, HOSTS_FILE), 'utf8'),
      /127\.0\.0\.1 dev-oidc/,
    )
  })

  test('a failing run keeps sbt exit code and skips the cache seed', async () => {
    const ctx = testContext()
    sharedPgUp(ctx)
    ctx.runner.on('bin/sbt-native', {code: 2})

    await assert.rejects(
      runTestFast(ctx, ['a.FooTest'], MACHINE),
      (error: unknown) => error instanceof Exit && error.code === 2,
    )
    assert.deepEqual(ctx.runner.lineList('run'), [
      'bin/sbt-native testOnly a.FooTest',
    ])
  })

  test('--all uses parallel forks and plain test, with services', async () => {
    const ctx = testContext({env: {CIVIFORM_SKIP_CACHE_SEED: '1'}})
    sharedPgUp(ctx)
    ctx.runner.onHttp('http://127.0.0.1:3391/', 200)
    ctx.runner.onHttp('http://127.0.0.1:8000/', 200)
    ctx.runner.on(
      /^docker inspect -f \{\{\.State\.Running\}\} civiform-shared-(oidc|mock)$/,
      {
        stdout: 'true\n',
      },
    )

    await runTestFast(ctx, ['--all', '--services'], MACHINE)

    assert.match(
      ctx.stdout[0] ?? '',
      /^sbt \(3 fork\(s\), db prefix .*\): test$/,
    )
    assert.deepEqual(ctx.runner.lineList('run'), ['bin/sbt-native test'])
    assert.ok(
      ctx.runner.httpCalls.some((call) =>
        call.url.endsWith('/api-bridge/health-check'),
      ),
    )
  })

  test('--changed with nothing changed compiles only', async () => {
    const ctx = testContext({env: {CIVIFORM_SKIP_CACHE_SEED: '1'}})
    ctx.runner.on('git merge-base HEAD origin/main', {stdout: 'abc\n'})
    ctx.runner.on('git diff', {stdout: 'server/app/x/Nothing.java\n'})

    assert.equal(await runTestFast(ctx, ['--changed'], MACHINE), 0)
    assert.deepEqual(ctx.stdout, [
      'No test classes match the changed files. Compiling only.',
    ])
    assert.deepEqual(ctx.runner.lineList('run'), [
      'bin/sbt-native Test/compile',
    ])
    assert.ok(
      ctx.runner
        .lineList('capture')
        .includes(
          'git diff --name-only --diff-filter=d abc -- server/app server/test',
        ),
    )
  })

  test('--changed maps changed and untracked files to tests', async () => {
    const ctx = testContext({env: {CIVIFORM_SKIP_CACHE_SEED: '1'}})
    writeFiles(ctx.root, {
      'server/test/x/FooTest.java': '',
      'server/test/y/BarTest.java': '',
    })
    sharedPgUp(ctx)
    ctx.runner.on('git merge-base', {code: 1})
    ctx.runner.on('git diff', {stdout: 'server/app/x/Foo.java\n'})
    ctx.runner.on('git ls-files', {stdout: 'server/test/y/BarTest.java\n'})

    await runTestFast(ctx, ['--changed'], MACHINE)

    assert.deepEqual(ctx.runner.lineList('run'), [
      'bin/sbt-native testOnly x.FooTest y.BarTest',
    ])
    assert.ok(
      ctx.runner
        .lineList('capture')
        .some((line) =>
          line.startsWith('git diff --name-only --diff-filter=d HEAD'),
        ),
    )
  })

  for (const [query, rule] of [
    ['the diff', 'git diff --name-only'],
    ['the untracked files', 'git ls-files --others'],
  ] as const) {
    test(`--changed fails with git's error when ${query} fails, instead of only compiling`, async () => {
      const ctx = testContext({env: {CIVIFORM_SKIP_CACHE_SEED: '1'}})
      ctx.runner.on('git merge-base HEAD origin/main', {stdout: 'abc\n'})
      ctx.runner.on(rule, {code: 128, stderr: 'fatal: bad object abc\n'})

      await assert.rejects(runTestFast(ctx, ['--changed'], MACHINE), Exit)
      assert.match(
        ctx.stderr.join('\n'),
        /^test-fast: can't list the changed files: git .* failed: fatal: bad object abc$/,
      )
      assert.deepEqual(ctx.runner.lineList('run'), [])
      assert.deepEqual(ctx.stdout, [])
    })
  }

  test('nothing to run is an error', async () => {
    const ctx = testContext()
    await assert.rejects(runTestFast(ctx, [], MACHINE), Exit)
    assert.deepEqual(ctx.stderr, [
      'Name the tests to run, or pass --changed or --all. See bin/test-fast --help',
    ])
  })

  test('--stop removes state and stops sbt', async () => {
    const ctx = testContext({env: {COMPOSE_PROJECT_NAME: 'proj'}})
    writeFiles(ctx.root, {
      [HOSTS_FILE]: 'x',
      [TEST_CONFIG_FILE]: 'y',
      [SERVER_HOSTS_FILE]: 'z',
    })

    assert.equal(await runTestFast(ctx, ['--stop'], MACHINE), 0)
    assert.deepEqual(ctx.runner.lineList('run'), [
      'docker rm -f proj-fast-db proj-fast-dev-oidc proj-fast-mock-web-services',
      'bin/sbt-native --stop',
    ])
    assert.equal(existsSync(join(ctx.root, HOSTS_FILE)), false)
    assert.equal(existsSync(join(ctx.root, TEST_CONFIG_FILE)), false)
    // A running native Play server still needs its hosts file.
    assert.equal(existsSync(join(ctx.root, SERVER_HOSTS_FILE)), true)
  })

  test('--services refuses a shared mock port the Java tests cannot reach', async () => {
    const ctx = testContext({env: {CIVIFORM_SHARED_MOCK_PORT: '8100'}})

    await assert.rejects(
      runTestFast(ctx, ['--all', '--services'], MACHINE),
      Exit,
    )
    assert.match(ctx.stderr[0] ?? '', /mock-web-services:8000/)
    assert.deepEqual(ctx.runner.lineList('run'), [])
  })

  test('--compile compiles and seeds the cache', async () => {
    const ctx = testContext()
    await runTestFast(ctx, ['--compile'], MACHINE)
    assert.deepEqual(ctx.runner.lineList('run'), [
      'bin/sbt-native Test/compile',
      'bin/sbt-native --push-cache',
    ])
  })

  test('unknown test names fail before anything runs', async () => {
    const ctx = testContext()
    await assert.rejects(runTestFast(ctx, ['NoSuchTest'], MACHINE), Exit)
    assert.deepEqual(ctx.stderr, [
      'No test class named NoSuchTest under server/test',
    ])
    assert.equal(ctx.runner.calls.length, 0)
  })
})
