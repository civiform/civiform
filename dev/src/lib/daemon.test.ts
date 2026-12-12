import assert from 'node:assert/strict'
import {existsSync, readFileSync} from 'node:fs'
import {join} from 'node:path'
import {describe, test} from 'node:test'

import {
  daemonAlive,
  ownedPid,
  readPid,
  spawnDaemon,
  stopDaemon,
  tail,
  waitUntil,
} from './daemon.ts'
import {testContext, writeFiles} from './testing.ts'

describe('daemons', () => {
  test('spawnDaemon records the pid of a detached process', () => {
    const ctx = testContext()
    const pidFile = join(ctx.root, 'state/x.pid')

    const pid = spawnDaemon(
      ctx,
      pidFile,
      join(ctx.root, 'logs/x.log'),
      'node',
      ['x.js'],
    )

    // The pid, then when that process started.
    assert.equal(
      readFileSync(pidFile, 'utf8'),
      `${pid}\n${ctx.runner.startTimes.get(pid)}\n`,
    )
    assert.ok(daemonAlive(ctx, pidFile))
  })

  test('stopDaemon sends SIGTERM to the group and removes the pid file', async () => {
    const ctx = testContext()
    const pidFile = join(ctx.root, 'x.pid')
    writeFiles(ctx.root, {'x.pid': '77\n'})
    ctx.runner.alive.add(77)

    await stopDaemon(ctx, pidFile)

    assert.deepEqual(ctx.runner.signals, [
      {pid: 77, signal: 'SIGTERM', group: true},
    ])
    assert.equal(existsSync(pidFile), false)
  })

  test('stopDaemon escalates to SIGKILL after 2 seconds', async () => {
    const ctx = testContext()
    const pidFile = join(ctx.root, 'x.pid')
    writeFiles(ctx.root, {'x.pid': '77\n'})
    ctx.runner.alive.add(77)
    ctx.runner.dieOnSignal = false

    await stopDaemon(ctx, pidFile)

    assert.deepEqual(
      ctx.runner.signals.map((s) => `${s.signal}${s.group ? ' group' : ''}`),
      ['SIGTERM group', 'SIGKILL group'],
    )
    assert.deepEqual(ctx.runner.slept, Array(10).fill(200))
    assert.equal(existsSync(pidFile), false)
  })

  test('stopDaemon falls back to the pid when there is no group', async () => {
    const ctx = testContext()
    writeFiles(ctx.root, {'x.pid': '77\n'})

    await stopDaemon(ctx, join(ctx.root, 'x.pid'))

    assert.deepEqual(
      ctx.runner.signals.map((s) => s.group),
      [true, false],
    )
  })

  test('a garbled pid file means no daemon and is never signalled', async () => {
    const ctx = testContext()
    writeFiles(ctx.root, {'x.pid': '0\n', 'y.pid': '-5\n', 'z.pid': 'abc'})

    for (const name of ['x.pid', 'y.pid', 'z.pid']) {
      assert.equal(readPid(join(ctx.root, name)), undefined)
      await stopDaemon(ctx, join(ctx.root, name))
    }

    assert.deepEqual(ctx.runner.signals, [])
  })

  test('a pid file naming pid 1 is never signalled, not even as a broadcast', async () => {
    const ctx = testContext()
    writeFiles(ctx.root, {'x.pid': '1\n'})
    ctx.runner.alive.add(1)

    assert.equal(readPid(join(ctx.root, 'x.pid')), undefined)
    assert.equal(daemonAlive(ctx, join(ctx.root, 'x.pid')), false)
    await stopDaemon(ctx, join(ctx.root, 'x.pid'))

    assert.deepEqual(ctx.runner.signals, [])
    assert.equal(existsSync(join(ctx.root, 'x.pid')), false)
  })

  test('a pid reused by a process started after the pid file is not ours', async () => {
    const ctx = testContext()
    const pidFile = join(ctx.root, 'x.pid')
    writeFiles(ctx.root, {'x.pid': '77\n'})
    ctx.runner.alive.add(77)
    // After a reboot, pid 77 is an unrelated process started just now.
    ctx.runner.startTimes.set(77, Date.now() + 60_000)

    assert.equal(ownedPid(ctx, pidFile), undefined)
    assert.equal(daemonAlive(ctx, pidFile), false)
    await stopDaemon(ctx, pidFile)

    assert.deepEqual(ctx.runner.signals, [])
    assert.equal(existsSync(pidFile), false)
    assert.ok(ctx.runner.alive.has(77))
  })

  test('the process that started as its pid file was written is ours', () => {
    const ctx = testContext()
    const pidFile = join(ctx.root, 'x.pid')
    writeFiles(ctx.root, {'x.pid': '77\n'})
    ctx.runner.alive.add(77)
    ctx.runner.startTimes.set(77, Date.now() - 500)

    assert.equal(ownedPid(ctx, pidFile), 77)
    assert.equal(daemonAlive(ctx, pidFile), true)
  })

  test('a process older than the one the pid file records is never signalled', async () => {
    const ctx = testContext()
    const pidFile = join(ctx.root, 'x.pid')
    // A restored pid file: it names pid 77, which some long-running
    // process holds, and records a start long after that process began.
    writeFiles(ctx.root, {'x.pid': `77\n${Date.now() - 1000}\n`})
    ctx.runner.alive.add(77)
    ctx.runner.startTimes.set(77, Date.now() - 86_400_000)

    assert.equal(ownedPid(ctx, pidFile), undefined)
    await stopDaemon(ctx, pidFile)

    assert.deepEqual(ctx.runner.signals, [])
    assert.ok(ctx.runner.alive.has(77))
    assert.match(
      ctx.stderr.join('\n'),
      /Not signalling pid 77 from .*x\.pid: pid 77 started before the process .* records/,
    )
  })

  test('a legacy pid file touched long after its process started is not trusted', () => {
    const ctx = testContext()
    const pidFile = join(ctx.root, 'x.pid')
    writeFiles(ctx.root, {'x.pid': '77\n'})
    ctx.runner.alive.add(77)
    ctx.runner.startTimes.set(77, Date.now() - 60_000)

    assert.equal(ownedPid(ctx, pidFile), undefined)
  })

  test('a live process whose start time cannot be read is never signalled', async () => {
    const ctx = testContext()
    const pidFile = join(ctx.root, 'x.pid')
    writeFiles(ctx.root, {'x.pid': '77\n'})
    ctx.runner.alive.add(77)
    ctx.runner.processStartTime = () => undefined

    assert.equal(ownedPid(ctx, pidFile), undefined)
    await stopDaemon(ctx, pidFile)

    assert.deepEqual(ctx.runner.signals, [])
    assert.match(ctx.stderr.join('\n'), /start time of pid 77 can't be read/)
  })

  test("the recorded start wins over the pid file's mtime", () => {
    const ctx = testContext()
    const pidFile = join(ctx.root, 'x.pid')
    const started = Date.now() - 3_600_000
    writeFiles(ctx.root, {'x.pid': `77\n${started}\n`})
    ctx.runner.alive.add(77)
    ctx.runner.startTimes.set(77, started + 300)

    assert.equal(ownedPid(ctx, pidFile), 77)
  })

  test('waitUntil polls, and onPoll can end the wait', async () => {
    const ctx = testContext()
    let calls = 0

    assert.equal(await waitUntil(ctx, async () => ++calls === 3, 10, 500), true)
    assert.deepEqual(ctx.runner.slept, [500, 500])

    assert.equal(
      await waitUntil(
        ctx,
        async () => false,
        10,
        500,
        () => false,
      ),
      false,
    )
    assert.equal(await waitUntil(ctx, async () => false, 2, 100), false)
  })

  test('tail returns the last lines', () => {
    const ctx = testContext()
    writeFiles(ctx.root, {log: 'a\nb\nc\n'})

    assert.equal(tail(join(ctx.root, 'log'), 2), 'b\nc')
    assert.equal(tail(join(ctx.root, 'missing'), 2), '')
  })
})
