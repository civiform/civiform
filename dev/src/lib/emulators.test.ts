import assert from 'node:assert/strict'
import {describe, test} from 'node:test'

import {Exit} from './context.ts'
import {testContext} from './testing.ts'
import {
  ParseExit,
  azuriteEmulator,
  ensureOnlyOneCloudProvider,
  localstackEmulator,
  parseOrExit,
  waitForDockerServer,
  waitForEmulator,
} from './emulators.ts'

describe('emulator selection', () => {
  test('defaults to Localstack on the browser-test port', () => {
    const state = localstackEmulator({
      CIVIFORM_BROWSER_TEST_LOCALSTACK_PORT: '20011',
    })

    assert.equal(state.emulator, 'localstack')
    assert.equal(state.cloudProvider, 'aws')
    assert.equal(state.emulatorUrl, 'http://localhost:20011')
    assert.equal(state.storageServiceName, 's3')
  })

  test('Azurite uses azure-blob storage and its own port, defaulting to 10000', () => {
    const state = azuriteEmulator({}, localstackEmulator({}))

    assert.equal(state.emulatorUrl, 'http://localhost:10000')
    assert.equal(state.storageServiceName, 'azure-blob')
    assert.equal(localstackEmulator({}).emulatorUrl, 'http://localhost:6645')
  })

  test('a second cloud flag names the current provider and the new one', () => {
    const once = ensureOnlyOneCloudProvider(localstackEmulator({}), 'aws')

    assert.throws(
      () => ensureOnlyOneCloudProvider(once, 'azure'),
      (error: unknown) =>
        error instanceof ParseExit &&
        error.code === 1 &&
        error.stdout ===
          'One cloud provider flag can be set but found both aws and azure',
    )
  })

  test('parseOrExit prints to the right stream and exits with the code', () => {
    const ctx = testContext()

    assert.throws(
      () =>
        parseOrExit(ctx, () => {
          throw new ParseExit(3, {stdout: 'out', stderr: 'err'})
        }),
      (error: unknown) => error instanceof Exit && error.code === 3,
    )

    assert.deepEqual(ctx.stdout, ['out'])
    assert.deepEqual(ctx.stderr, ['err'])
  })
})

describe('helpers', () => {
  test('the emulator wait hides output without a terminal', async () => {
    const ctx = testContext()
    await waitForEmulator(ctx, 'azurite', 'http://localhost:10000')

    const call = ctx.runner.calls[0]
    assert.equal(call?.line, 'bin/azurite/wait http://localhost:10000')
    assert.equal((call?.opts as {stdout?: string}).stdout, 'ignore')
  })

  test('a failing emulator wait ends the command', async () => {
    const ctx = testContext({tty: {stdout: true}})
    ctx.runner.on('bin/localstack/wait', {code: 1})

    await assert.rejects(
      waitForEmulator(ctx, 'localstack', 'u'),
      (error: unknown) => error instanceof Exit,
    )
    assert.equal(
      (ctx.runner.calls[0]?.opts as {stdout?: string}).stdout,
      'inherit',
    )
  })

  test('the Docker server wait fails when the container stops', async () => {
    const ctx = testContext()
    ctx.runner.on('docker inspect', {stdout: 'false\n'})
    let stopped = 0

    await assert.rejects(
      waitForDockerServer(ctx, 'c', 'http://x', {
        stopped: 'gone',
        timedOut: 'slow',
        onStopped: async () => void stopped++,
      }),
      (error: unknown) => error instanceof Exit && error.code === 1,
    )

    assert.deepEqual(ctx.stderr, ['gone'])
    assert.equal(stopped, 1)
  })

  test('the Docker server wait times out after 5 minutes', async () => {
    const ctx = testContext()
    ctx.runner.on('docker inspect', {stdout: 'true\n'})

    await assert.rejects(
      waitForDockerServer(ctx, 'c', 'http://x', {
        stopped: 'gone',
        timedOut: 'slow',
      }),
    )

    assert.deepEqual(ctx.stderr, ['slow'])
    assert.equal(ctx.runner.slept.length, 301)
  })
})
