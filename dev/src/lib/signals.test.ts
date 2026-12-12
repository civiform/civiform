import assert from 'node:assert/strict'
import {EventEmitter} from 'node:events'
import {beforeEach, describe, test} from 'node:test'

import {
  cleanupFinished,
  handleSignal,
  receivedSignal,
  resetSignalsForTests,
  trackChild,
  withSignalHandler,
} from './signals.ts'

class FakeChild extends EventEmitter {
  readonly kills: string[] = []

  kill(signal: NodeJS.Signals): boolean {
    this.kills.push(signal)
    return true
  }
}

function exits(): {codes: number[]; exit: (code: number) => void} {
  const codes: number[] = []
  return {codes, exit: (code) => void codes.push(code)}
}

describe('handleSignal', () => {
  beforeEach(() => resetSignalsForTests())

  test('with nothing running, exits 128 + the signal number', () => {
    const {codes, exit} = exits()
    handleSignal('SIGTERM', exit)
    assert.deepEqual(codes, [143])
  })

  test('passes the signal on to running children and waits for them', () => {
    const child = new FakeChild()
    trackChild(child)

    const {codes, exit} = exits()
    handleSignal('SIGTERM', exit)

    assert.deepEqual(child.kills, ['SIGTERM'])
    assert.deepEqual(codes, [])
    assert.equal(receivedSignal(), 'SIGTERM')
  })

  test("doesn't repeat a terminal's Ctrl+C to children", () => {
    resetSignalsForTests(true)
    const child = new FakeChild()
    trackChild(child)

    handleSignal('SIGINT', exits().exit)
    assert.deepEqual(child.kills, [])
  })

  test('exited children are no longer tracked', () => {
    const child = new FakeChild()
    trackChild(child)
    child.emit('exit')

    const {codes, exit} = exits()
    handleSignal('SIGHUP', exit)

    assert.deepEqual(child.kills, [])
    assert.deepEqual(codes, [129])
  })

  test('a handler runs after children are terminated and sets the exit code', async () => {
    const child = new FakeChild()
    trackChild(child)
    const order: string[] = []
    const {codes, exit} = exits()

    const body = withSignalHandler(
      async () => {
        order.push(`handler saw kills=${child.kills.join(',')}`)
        // Cleanup commands aren't cut short by the signal.
        order.push(`receivedSignal=${receivedSignal()}`)
        await Promise.resolve()
        order.push(`still=${receivedSignal()}`)
        return 0
      },
      async () => {
        handleSignal('SIGINT', exit)
        // Outside the handler, the command sees the signal and stops.
        order.push(`body=${receivedSignal()}`)
      },
    )

    await body
    await cleanupFinished()

    assert.deepEqual(child.kills, ['SIGTERM'])
    assert.deepEqual(order, [
      'handler saw kills=SIGTERM',
      'receivedSignal=undefined',
      'body=SIGINT',
      'still=undefined',
    ])
    assert.deepEqual(codes, [0])
  })

  test('a failing handler exits with the signal code', async () => {
    const {codes, exit} = exits()

    await withSignalHandler(
      () => {
        throw new Error('boom')
      },
      async () => handleSignal('SIGTERM', exit),
    )
    await cleanupFinished()

    assert.deepEqual(codes, [143])
  })

  test('the handler is gone after its block', async () => {
    await withSignalHandler(
      () => 7,
      async () => {},
    )

    const {codes, exit} = exits()
    handleSignal('SIGTERM', exit)
    assert.deepEqual(codes, [143])
  })
})
