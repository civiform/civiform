import assert from 'node:assert/strict'
import {spawn} from 'node:child_process'
import {
  chmodSync,
  existsSync,
  mkdirSync,
  readdirSync,
  readFileSync,
  symlinkSync,
  utimesSync,
  writeFileSync,
} from 'node:fs'
import {join} from 'node:path'
import {describe, test} from 'node:test'

import {Exit} from './context.ts'
import {acquire, readOwner, takeOver, withLock} from './lock.ts'
import {NodeRunner} from './runner.ts'
import {FakeRunner, testContext} from './testing.ts'

describe('withLock', () => {
  test('creates the lock with our pid and removes it after', async () => {
    const {root} = testContext()
    const path = join(root, 'dir', '.lock')

    const seen = await withLock(
      path,
      {runner: new FakeRunner(), pid: 42},
      async () => readFileSync(path, 'utf8'),
    )

    assert.equal(seen, '42\n')
    assert.equal(existsSync(path), false)
  })

  test('releases the lock when fn throws', async () => {
    const {root} = testContext()
    const path = join(root, '.lock')

    await assert.rejects(
      withLock(path, {runner: new FakeRunner(), pid: 42}, async () => {
        throw new Error('boom')
      }),
    )

    assert.equal(existsSync(path), false)
  })

  test('takes over a lock whose owner is dead', async () => {
    const {root} = testContext()
    const path = join(root, '.lock')
    writeFileSync(path, '999999\n')

    const runner = new FakeRunner()
    await withLock(path, {runner, pid: 42}, async () =>
      assert.equal(readOwner(path), 42),
    )

    // One short pause after the takeover, never a poll-length wait.
    assert.deepEqual(runner.slept, [1])
  })

  test('takes over an empty lock once it is old', async () => {
    const {root} = testContext()
    const path = join(root, '.lock')
    writeFileSync(path, '')
    const old = new Date(Date.now() - 60_000)
    utimesSync(path, old, old)

    const runner = new FakeRunner()
    runner.clock = Date.now()
    await withLock(path, {runner, pid: 42}, async () =>
      assert.equal(readOwner(path), 42),
    )
  })

  test('waits for a live owner and times out', async () => {
    const {root} = testContext()
    const path = join(root, '.lock')
    writeFileSync(path, '7\n')

    const runner = new FakeRunner()
    runner.alive.add(7)
    const waits: (number | undefined)[] = []

    await assert.rejects(
      acquire(path, {
        runner,
        pid: 42,
        timeoutMs: 20_000,
        pollMs: 1000,
        onWait: (owner) => waits.push(owner),
      }),
      (error: unknown) =>
        error instanceof Exit && /held by pid 7/.test(error.message),
    )

    assert.deepEqual(waits, [7])
    assert.equal(runner.slept.length, 20)
    assert.equal(readOwner(path), 7)
  })

  test('gets the lock once a live owner releases it', async () => {
    const {root} = testContext()
    const path = join(root, '.lock')
    writeFileSync(path, '7\n')

    const runner = new FakeRunner()
    runner.alive.add(7)
    const originalSleep = runner.sleep.bind(runner)
    runner.sleep = async (ms) => {
      await originalSleep(ms)
      if (runner.slept.length === 3) {
        runner.alive.delete(7)
      }
    }

    await withLock(path, {runner, pid: 42}, async () =>
      assert.equal(readOwner(path), 42),
    )
    // Three polls while the owner lived, then the 1 ms pause after taking over.
    assert.deepEqual(runner.slept, [100, 100, 100, 1])
  })

  test('serializes real processes', async () => {
    const {root} = testContext()
    const path = join(root, '.lock')
    const log = join(root, 'log')
    writeFileSync(log, '')

    // Each child appends start/end around a pause while holding the lock.
    const script = `
      import {appendFileSync} from 'node:fs'
      import {withLock} from ${JSON.stringify(new URL('./lock.ts', import.meta.url).href)}
      import {NodeRunner} from ${JSON.stringify(new URL('./runner.ts', import.meta.url).href)}
      await withLock(${JSON.stringify(path)}, {runner: new NodeRunner(process.env), pollMs: 10}, async () => {
        appendFileSync(${JSON.stringify(log)}, 'start\\n')
        await new Promise((resolve) => setTimeout(resolve, 100))
        appendFileSync(${JSON.stringify(log)}, 'end\\n')
      })
    `

    const runOne = () =>
      new Promise<number>((resolve) => {
        const child = spawn(
          process.execPath,
          ['--input-type=module', '-e', script],
          {stdio: 'inherit'},
        )
        child.on('close', (code) => resolve(code ?? 1))
      })

    assert.deepEqual(
      await Promise.all([runOne(), runOne(), runOne()]),
      [0, 0, 0],
    )
    assert.equal(readFileSync(log, 'utf8'), 'start\nend\n'.repeat(3))
    assert.equal(existsSync(path), false)
  })

  test('a lock left by a killed process is taken over', async () => {
    const {root} = testContext()
    const path = join(root, '.lock')
    const runner = new NodeRunner(process.env)

    const child = spawn(process.execPath, ['-e', 'setTimeout(() => {}, 60000)'])
    writeFileSync(path, `${child.pid}\n`)
    child.kill('SIGKILL')
    await new Promise((resolve) => child.on('close', resolve))

    await withLock(path, {runner, pollMs: 10, timeoutMs: 5000}, async () =>
      assert.equal(readOwner(path), process.pid),
    )
  })

  test('leaves no temp files and never an empty lock', async () => {
    const {root} = testContext()
    const path = join(root, '.lock')

    await withLock(path, {runner: new FakeRunner(), pid: 42}, async () => {
      assert.deepEqual(
        readdirSync(root).filter((name) => name.includes('.lock')),
        ['.lock'],
      )
      assert.equal(readFileSync(path, 'utf8'), '42\n')
    })

    assert.deepEqual(
      readdirSync(root).filter((name) => name.includes('.lock')),
      [],
    )
  })

  test('a fresh lock without a pid is not taken over', async () => {
    const {root} = testContext()
    const path = join(root, '.lock')
    writeFileSync(path, '')

    const runner = new FakeRunner()
    runner.clock = Date.now()

    await assert.rejects(
      acquire(path, {runner, pid: 42, timeoutMs: 1000, pollMs: 100}),
      Exit,
    )
    assert.equal(readFileSync(path, 'utf8'), '')
    assert.equal(runner.slept.length, 10)
  })

  test('takeover re-checks the age of a lock without a pid', () => {
    // A waiter saw an old empty lock, but by the time it holds the guard the
    // lock is a different, fresh one (here: just created). It must stay.
    const {root} = testContext()
    const path = join(root, '.lock')
    writeFileSync(path, '')

    const runner = new FakeRunner()
    runner.clock = Date.now()

    assert.equal(takeOver(path, undefined, 42, runner), false)
    assert.ok(existsSync(path))
    assert.equal(existsSync(`${path}.takeover`), false)
  })

  test('takeover leaves a lock whose owner came back to life', () => {
    const {root} = testContext()
    const path = join(root, '.lock')
    writeFileSync(path, '7\n')

    const runner = new FakeRunner()
    runner.alive.add(7)

    assert.equal(takeOver(path, 7, 42, runner), false)
    assert.equal(readOwner(path), 7)
  })

  test('a dangling symlink is treated as a stale lock, not a free one', async () => {
    const {root} = testContext()
    const path = join(root, '.lock')
    symlinkSync(join(root, 'nowhere'), path)
    assert.equal(readOwner(path), undefined)

    const runner = new FakeRunner()
    runner.clock = Date.now() + 60_000

    await withLock(path, {runner, pid: 42, timeoutMs: 1000}, async () =>
      assert.equal(readOwner(path), 42),
    )
    assert.ok(runner.slept.length < 5)
  })

  test('a directory at the lock path fails fast instead of spinning', async () => {
    const {root} = testContext()
    const path = join(root, '.lock')
    mkdirSync(path)

    const runner = new FakeRunner()
    await assert.rejects(
      acquire(path, {runner, pid: 42, timeoutMs: 1000}),
      (error: unknown) =>
        error instanceof Exit &&
        /Can't use the lock .*EISDIR/.test(error.message),
    )
    assert.deepEqual(runner.slept, [])
  })

  test('an unreadable lock fails fast instead of spinning', async (t) => {
    if (process.getuid?.() === 0) {
      t.skip('root can read anything')
      return
    }

    const {root} = testContext()
    const path = join(root, '.lock')
    writeFileSync(path, '7\n')
    chmodSync(path, 0o000)

    const runner = new FakeRunner()
    await assert.rejects(
      acquire(path, {runner, pid: 42, timeoutMs: 1000}),
      (error: unknown) => error instanceof Exit && /EACCES/.test(error.message),
    )
    assert.deepEqual(runner.slept, [])
    chmodSync(path, 0o644)
  })
})
