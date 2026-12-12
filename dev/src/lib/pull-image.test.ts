import assert from 'node:assert/strict'
import {describe, test} from 'node:test'

import {HELP, parsePullArgs, pullImages} from './pull-image.ts'
import {Exit} from './context.ts'
import {testContext} from './testing.ts'

describe('parsePullArgs', () => {
  test('defaults to --all, and non-interactive means --if-missing', () => {
    assert.deepEqual(parsePullArgs([], {}, false), {
      help: false,
      ifMissing: true,
      targets: ['--all'],
    })
    assert.deepEqual(parsePullArgs([], {}, true), {
      help: false,
      ifMissing: false,
      targets: ['--all'],
    })
  })

  test('FORCE_PULL and --force turn if-missing off', () => {
    assert.equal(parsePullArgs([], {FORCE_PULL: '1'}, false).ifMissing, false)
    assert.equal(
      parsePullArgs(['--if-missing', '--force'], {}, true).ifMissing,
      false,
    )
    assert.equal(
      parsePullArgs([], {PULL_IF_MISSING: 'true'}, true).ifMissing,
      true,
    )
  })

  test('collects targets and stops at an empty argument', () => {
    assert.deepEqual(
      parsePullArgs(['--dev', '--formatter', '', '--bogus'], {}, true).targets,
      ['--dev', '--formatter'],
    )
  })

  test('rejects unknown flags', () => {
    assert.throws(
      () => parsePullArgs(['--bogus'], {}, true),
      /Unexpected flag value --bogus/,
    )
  })
})

describe('pullImages', () => {
  test('USE_LOCAL_CIVIFORM and CI skip everything', async () => {
    const local = testContext({
      env: {USE_LOCAL_CIVIFORM: '1'},
      tty: {stdout: true},
    })
    assert.equal(await pullImages(local, ['--bogus']), 0)
    assert.deepEqual(local.stdout, [
      'Using local civiform and dependency docker images',
    ])

    const ci = testContext({env: {CI: 'true'}})
    assert.equal(await pullImages(ci, []), 0)
    assert.equal(ci.runner.calls.length, 0)
  })

  test('prints help', async () => {
    const ctx = testContext()

    assert.equal(await pullImages(ctx, ['--help']), 0)
    assert.deepEqual(ctx.stdout, [HELP])
    assert.ok(
      HELP.startsWith('\nUpdate all images\n') &&
        HELP.endsWith('non-interactive\n\n'),
    )
  })

  test('unknown flags fail', async () => {
    const ctx = testContext()

    await assert.rejects(
      pullImages(ctx, ['--bogus']),
      (error: unknown) => error instanceof Exit && error.code === 1,
    )
    assert.deepEqual(ctx.stderr, ['Unexpected flag value --bogus'])
  })

  test('if-missing skips local images and tags remote ones', async () => {
    const ctx = testContext()
    ctx.runner.on('docker image inspect civiform-dev:latest', {code: 1})

    assert.equal(await pullImages(ctx, ['--dev']), 0)
    assert.deepEqual(ctx.runner.lineList(), [
      'docker image inspect civiform-dev:latest',
      'docker image inspect civiform/civiform-dev:latest',
      'docker tag civiform/civiform-dev:latest civiform-dev',
    ])
  })

  test('pulls quietly without a TTY on stdout and says so with one', async () => {
    const ctx = testContext({tty: {stdin: true}})

    await pullImages(ctx, ['--formatter'])

    assert.deepEqual(ctx.runner.lineList(), [
      'docker pull --quiet civiform/formatter:latest',
      'docker tag civiform/formatter:latest civiform-formatter',
    ])

    const tty = testContext({tty: {stdin: true, stdout: true}})
    await pullImages(tty, ['--browser-tests'])
    assert.equal(
      tty.runner.lineList()[0],
      'docker pull civiform/civiform-browser-test:latest',
    )
    assert.deepEqual(tty.stdout, [
      "Making sure we're up to date with the latest dev...  set environment variable USE_LOCAL_CIVIFORM=1 / CI=true to skip",
    ])
  })

  test('--all pulls every image and returns the failure', async () => {
    const ctx = testContext({tty: {stdin: true}})
    ctx.runner.on('docker pull --quiet civiform/oidc-provider:latest', {
      code: 4,
    })

    assert.equal(await pullImages(ctx, []), 4)

    const pulls = ctx.runner
      .lineList()
      .filter((line) => line.startsWith('docker pull'))
    assert.equal(pulls.length, 5)
    assert.ok(
      !ctx.runner
        .lineList()
        .includes(
          'docker tag civiform/oidc-provider:latest civiform-oidc-provider',
        ),
    )
  })

  test('a failing single pull stops the remaining targets', async () => {
    const ctx = testContext({tty: {stdin: true}})
    ctx.runner.on('docker pull', {code: 1})

    assert.equal(await pullImages(ctx, ['--dev', '--formatter']), 1)
    assert.equal(ctx.runner.calls.length, 1)
  })
})
