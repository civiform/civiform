import assert from 'node:assert/strict'
import {join} from 'node:path'
import {describe, test} from 'node:test'

import {
  DOCKER_SCRIPT,
  dockerRunArgs,
  outputArgs,
  refusedArgument,
  runTsTests,
} from './run-ts-tests.ts'
import {Exit} from '../lib/context.ts'
import {testContext, writeFiles} from '../lib/testing.ts'

const noTty = {stdin: false, stdout: false, stderr: false}

describe('allowed arguments', () => {
  const SERVER = '/repo/server'

  test('test file paths under server/, name filters and builtin reporters are fine', () => {
    for (const args of [
      [],
      ['app/assets/javascripts/util.test.ts', '-t', 'name with spaces'],
      ['--testNamePattern', 'x', '--testNamePattern=y'],
      ['util'],
      ['/repo/server/app/assets/javascripts/util.test.ts'],
      ['--reporter', 'dot'],
      ['--reporter=verbose'],
    ]) {
      assert.equal(refusedArgument(SERVER, args), undefined, args.join(' '))
    }
  })

  test('options that load code or write outside server/ are refused', () => {
    for (const args of [
      ['--coverage'],
      ['--coverage.enabled', 'true'],
      ['--coverage.reportsDirectory=/home/x/important'],
      ['--outputFile', '/tmp/out.json'],
      ['--outputFile.json=../x.json'],
      ['--config', 'vite.config.mts'],
      ['-c', '/tmp/evil.config.mjs'],
      ['--root=/'],
      ['--dir', '..'],
      ['--setupFiles=./setup.js'],
      ['--globalSetup', 'x.js'],
      ['--execArgv', '--require=/tmp/x.js'],
      ['--reporter=../reporter.mjs'],
      ['--reporter', 'html'],
      ['--update'],
      ['-u'],
      ['../browser-test/src/a.test.ts'],
      ['/etc/passwd'],
      ['-t'],
    ]) {
      assert.notEqual(refusedArgument(SERVER, args), undefined, args.join(' '))
    }
  })

  test('the command refuses with exit 2 before running anything', async () => {
    const ctx = testContext()

    await assert.rejects(
      runTsTests(ctx, ['--coverage.reportsDirectory', '/tmp/x']),
      (error: unknown) => error instanceof Exit && error.code === 2,
    )
    assert.match(
      ctx.stderr[0] ?? '',
      /--coverage\.reportsDirectory is not a test file path/,
    )
    assert.deepEqual(ctx.runner.calls, [])
  })
})

describe('bin/run-ts-tests', () => {
  test('terse output without a terminal unless a reporter is given', () => {
    assert.deepEqual(outputArgs(noTty, ['a.test.ts']), {
      noColor: true,
      extra: ['--reporter=dot'],
    })
    assert.deepEqual(outputArgs(noTty, ['--reporter=verbose']), {
      noColor: true,
      extra: [],
    })
    assert.deepEqual(outputArgs(noTty, ['--reporter', 'json']), {
      noColor: true,
      extra: [],
    })
    assert.deepEqual(outputArgs({...noTty, stdout: true}, []), {
      noColor: false,
      extra: [],
    })
  })

  test('the docker run line', () => {
    const args = dockerRunArgs(
      {CI: 'true'},
      '/r',
      {stdin: true, stdout: true, stderr: true},
      false,
      'img',
      'proj',
      ['-t', 'x'],
    )

    assert.deepEqual(args.slice(0, 10), [
      'run',
      '--rm',
      '-it',
      '-e',
      'CI=true',
      '-e',
      'VITEST_ISOLATE=',
      '-e',
      'VITEST_MAX_WORKERS=',
      '--memory=1536m',
    ])
    assert.ok(
      args.includes('proj_node_modules-data:/usr/src/server/node_modules'),
    )
    assert.deepEqual(args.slice(-6), [
      'img',
      '-c',
      DOCKER_SCRIPT,
      '_',
      '-t',
      'x',
    ])
  })

  test('runs vitest natively with a current node_modules', async () => {
    const ctx = testContext()
    writeFiles(ctx.root, {
      'server/package-lock.json': '{}',
      'server/node_modules/.package-lock.json': '{}',
    })
    ctx.runner.on('node -v', {stdout: 'v24.2.0'})
    ctx.runner.on('npm -v', {stdout: '12.0.0'})
    ctx.runner.on('docker ps -q', {stdout: ''})
    ctx.runner.on('./node_modules/.bin/vitest', {code: 4})

    assert.equal(await runTsTests(ctx, ['a.test.ts']), 4)

    const run = ctx.runner.calls.at(-1)
    assert.equal(
      run?.line,
      './node_modules/.bin/vitest run --reporter=dot a.test.ts',
    )
    assert.equal(run?.opts.cwd, join(ctx.root, 'server'))
    assert.equal(ctx.env.NO_COLOR, '1')
    assert.equal(ctx.env.NODE_OPTIONS, '--max-old-space-size=1024')
  })

  test('uses Docker in CI, falling back to the Docker Hub image name', async () => {
    const ctx = testContext({env: {CI: 'true'}})
    ctx.runner.on('docker image inspect civiform-dev:latest', {code: 1})

    assert.equal(await runTsTests(ctx, []), 0)

    const lines = ctx.runner.lineList()
    assert.ok(!lines.some((line) => line.startsWith('docker pull')))
    assert.ok(lines.at(-1)?.includes(' civiform/civiform-dev:latest -c '))
    assert.ok(lines.at(-1)?.includes('-e NO_COLOR=1'))
  })

  test('uses Docker while a container mounts server/', async () => {
    const ctx = testContext()
    ctx.runner.on('node -v', {stdout: 'v24.2.0'})
    ctx.runner.on('npm -v', {stdout: '12.0.0'})
    ctx.runner.on('docker ps -q', {stdout: 'abc\n'})
    ctx.runner.on('docker inspect', {stdout: `${ctx.root}/server\n`})

    await runTsTests(ctx, [])
    assert.ok(ctx.runner.lineList().at(-1)?.startsWith('docker run --rm'))
  })
})
