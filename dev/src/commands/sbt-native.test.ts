import assert from 'node:assert/strict'
import {existsSync, readFileSync, rmSync} from 'node:fs'
import {join} from 'node:path'
import {describe, test} from 'node:test'

import {Exit} from '../lib/context.ts'
import {testContext, writeFiles} from '../lib/testing.ts'
import {BORROWER_ENV} from '../lib/native.ts'
import {
  ACTIVE_FILE,
  BORROWED_FILE,
  borrowSbt,
  CLIENT_OPTIONS,
  LEASE_DIR,
  returnSbt,
  SERVER_LOCK,
  filterLine,
  joinCommands,
  LOG_FILE,
  PID_FILE,
  sbtNative,
  serverArgs,
  serverEnv,
} from './sbt-native.ts'

import type {TestContext} from '../lib/testing.ts'

const MAIN = {zincWarnings: true, logback: true}

describe('output filter', () => {
  test('strips ANSI codes and drops empty lines', () => {
    assert.equal(filterLine('\x1b[0J[info] done\x1b[2K', MAIN), '[info] done')
    assert.equal(filterLine('\x1b[0J', MAIN), undefined)
    assert.equal(filterLine('', MAIN), undefined)
  })

  test('drops zinc AutoValue warnings unless asked not to', () => {
    const line = '[warn] Could not determine source for class AutoValue_Foo'
    assert.equal(filterLine(line, MAIN), undefined)
    assert.equal(filterLine(line, {zincWarnings: false, logback: false}), line)
  })

  test('drops logback status lines only with the logback rule', () => {
    const line =
      '12:00:01,123 |-INFO in ch.qos.logback.classic.LoggerContext - x'
    assert.equal(filterLine(line, MAIN), undefined)
    assert.equal(filterLine(line, {zincWarnings: true, logback: false}), line)
    assert.equal(
      filterLine('[info] |-INFO in ch.qos.logback.', MAIN),
      '[info] |-INFO in ch.qos.logback.',
    )
  })
})

describe('server command lines', () => {
  test('joins commands like the sbt shell', () => {
    assert.equal(
      joinCommands(['compile', 'testOnly a.B']),
      'compile; testOnly a.B',
    )
  })

  test('server heap defaults to 1g and the options end with --detach-stdio', () => {
    const args = serverArgs({})
    assert.equal(args[0], '-J-Xmx1g')
    assert.equal(serverArgs({CIVIFORM_SBT_HEAP: '2g'})[0], '-J-Xmx2g')
    assert.equal(args.at(-1), '--detach-stdio')
    assert.ok(args.includes('-Dciviform.fast=true'))
  })

  test('the server environment forces fake credentials', () => {
    const env = serverEnv({
      AWS_ACCESS_KEY_ID: 'real',
      CIVIFORM_SHARED_PG_PORT: '6000',
      HOME: '/h',
    })
    assert.equal(env.AWS_ACCESS_KEY_ID, 'testAccessKey')
    assert.equal(
      env.DB_JDBC_STRING,
      'jdbc:postgresql://127.0.0.1:6000/postgres',
    )
    assert.equal(
      env.IDCS_DISCOVERY_URI,
      'http://dev-oidc:3390/.well-known/openid-configuration',
    )
    assert.equal(env.CIVIFORM_COMPILE_CACHE, '/h/.cache/civiform-sbt-cache')
    assert.equal(env.MALLOC_ARENA_MAX, '2')
  })

  test('the client never starts its own server', () => {
    assert.equal(CLIENT_OPTIONS.at(-1), '-Dsbt.server.autostart=false')
  })
})

function runningServer(): TestContext {
  const ctx = testContext()
  writeFiles(ctx.root, {
    [PID_FILE]: '500\n',
    [ACTIVE_FILE]: '{}',
    [LOG_FILE]: '',
  })
  ctx.runner.alive.add(500)
  return ctx
}

const CLIENT = `sbt --client ${CLIENT_OPTIONS.join(' ')}`

describe('sbt-native command', () => {
  test('needs sbt and java', async () => {
    const ctx = testContext()
    ctx.runner.missing.add('sbt')

    await assert.rejects(sbtNative(ctx, ['compile']), Exit)
    assert.deepEqual(ctx.stderr, [
      'bin/sbt-native needs sbt and java on the PATH. Use bin/sbt-test to run sbt in Docker.',
    ])
  })

  test('no command is an error', async () => {
    const ctx = testContext()
    await assert.rejects(sbtNative(ctx, []), Exit)
    assert.deepEqual(ctx.stderr, [
      'Pass at least one sbt command, e.g. bin/sbt-native Test/compile',
    ])
  })

  test('--status', async () => {
    const stopped = testContext()
    await sbtNative(stopped, ['--status'])
    assert.deepEqual(stopped.stdout, ['sbt server not running'])

    const running = runningServer()
    await sbtNative(running, ['--status'])
    assert.deepEqual(running.stdout, [
      `sbt server running, pid 500, log ${LOG_FILE}`,
    ])

    const starting = testContext()
    writeFiles(starting.root, {[PID_FILE]: '501\n'})
    starting.runner.alive.add(501)
    await sbtNative(starting, ['--status'])
    assert.deepEqual(starting.stdout, [
      `sbt server starting or stuck, pid 501, log ${LOG_FILE}`,
    ])
  })

  test('runs commands through the thin client and filters output', async () => {
    const ctx = runningServer()
    ctx.runner.on(`${CLIENT} compile; Test/compile`, {
      stdout: '[info] ok\n\n[warn] Could not determine source for class X\n',
      code: 3,
    })

    assert.equal(await sbtNative(ctx, ['compile', 'Test/compile']), 3)
    assert.deepEqual(ctx.stdout, ['[info] ok'])

    const call = ctx.runner.calls.at(-1)
    assert.equal(call?.method, 'lines')
    assert.equal((call?.opts as {cwd: string}).cwd, join(ctx.root, 'server'))
  })

  test('starts a server when none runs and waits for it', async () => {
    const ctx = testContext()
    const sleep = ctx.runner.sleep.bind(ctx.runner)
    ctx.runner.sleep = async (ms) => {
      await sleep(ms)
      writeFiles(ctx.root, {
        [ACTIVE_FILE]: '{}',
        [LOG_FILE]: '[info] started sbt server\n',
      })
    }

    assert.equal(await sbtNative(ctx, ['compile']), 0)

    const spawn = ctx.runner.calls.find(
      (call) => call.method === 'spawnDetached',
    )
    assert.equal(spawn?.cmd, 'sbt')
    assert.equal((spawn?.opts as {cwd: string}).cwd, join(ctx.root, 'server'))
    assert.equal(
      (spawn?.opts as {env: Record<string, string>}).env.IDCS_SECRET,
      'idcs-fake-oidc-secret',
    )
    assert.match(
      readFileSync(join(ctx.root, PID_FILE), 'utf8'),
      /^4000\n\d+\n$/,
    )
    assert.equal(ctx.runner.lineList('lines').at(-1), `${CLIENT} compile`)
  })

  test('fails fast when the server dies while starting', async () => {
    const ctx = testContext()
    const sleep = ctx.runner.sleep.bind(ctx.runner)
    ctx.runner.sleep = async (ms) => {
      await sleep(ms)
      ctx.runner.alive.clear()
    }

    await assert.rejects(
      sbtNative(ctx, ['compile']),
      (error: unknown) => error instanceof Exit && error.code === 1,
    )
    assert.equal(
      ctx.stderr[0],
      `The sbt server exited while starting. Last lines of ${LOG_FILE}:`,
    )
    assert.equal(existsSync(join(ctx.root, PID_FILE)), false)
  })

  test('--stop asks the server to shut down, then kills its group', async () => {
    const ctx = runningServer()

    await sbtNative(ctx, ['--stop'])

    const shutdown = ctx.runner.calls.find(
      (call) => call.line === `${CLIENT} shutdown`,
    )
    assert.equal((shutdown?.opts as {timeoutMs: number}).timeoutMs, 5000)
    assert.deepEqual(ctx.runner.signals[0], {
      pid: 500,
      signal: 'SIGTERM',
      group: true,
    })
    assert.equal(existsSync(join(ctx.root, PID_FILE)), false)
    assert.equal(existsSync(join(ctx.root, ACTIVE_FILE)), false)
    assert.deepEqual(ctx.stdout, ['sbt server stopped'])
  })

  test('--restart with no command prints the new server', async () => {
    const ctx = runningServer()
    const sleep = ctx.runner.sleep.bind(ctx.runner)
    ctx.runner.sleep = async (ms) => {
      await sleep(ms)
      writeFiles(ctx.root, {
        [ACTIVE_FILE]: '{}',
        [LOG_FILE]: 'started sbt server',
      })
    }

    assert.equal(await sbtNative(ctx, ['--restart']), 0)
    assert.deepEqual(ctx.stdout, [
      `sbt server running, pid 4000, log ${LOG_FILE}`,
    ])
  })

  test('--push-cache compiles, then pushes under the cache lock', async () => {
    const ctx = runningServer()

    assert.equal(await sbtNative(ctx, ['--push-cache']), 0)
    assert.deepEqual(ctx.runner.lineList('lines'), [
      `${CLIENT} Test/compile`,
      `${CLIENT} pushRemoteCache`,
    ])
  })

  test('--push-cache stops when the compile fails', async () => {
    const ctx = runningServer()
    ctx.runner.on(`${CLIENT} Test/compile`, {code: 1})

    assert.equal(await sbtNative(ctx, ['--push-cache']), 1)
    assert.deepEqual(ctx.runner.lineList('lines'), [`${CLIENT} Test/compile`])
  })
})

describe('one server per checkout, shared by launchers', () => {
  test('a server another caller is still starting is waited for, not killed', async () => {
    const ctx = testContext()
    // Another bin/sbt-native (pid 9000) holds the lock while its server,
    // pid 501, starts.
    writeFiles(ctx.root, {[SERVER_LOCK]: '9000\n', [PID_FILE]: '501\n'})
    ctx.runner.alive.add(9000).add(501)

    const sleep = ctx.runner.sleep.bind(ctx.runner)
    ctx.runner.sleep = async (ms) => {
      await sleep(ms)
      writeFiles(ctx.root, {
        [ACTIVE_FILE]: '{}',
        [LOG_FILE]: 'started sbt server',
      })
      rmSync(join(ctx.root, SERVER_LOCK), {force: true})
    }

    assert.equal(await sbtNative(ctx, ['compile']), 0)

    assert.deepEqual(ctx.runner.signals, [])
    assert.equal(ctx.runner.lineList('spawnDetached').length, 0)
    assert.equal(ctx.runner.lineList('lines').at(-1), `${CLIENT} compile`)
  })

  test('a borrowed server stops only after the last launcher returns it', async () => {
    const ctx = testContext()

    await borrowSbt(ctx)
    assert.ok(existsSync(join(ctx.root, BORROWED_FILE)))

    // The build started the server; a second launcher (pid 7777) holds a
    // lease too.
    writeFiles(ctx.root, {
      [PID_FILE]: '500\n',
      [ACTIVE_FILE]: '{}',
      [`${LEASE_DIR}/7777`]: '7777\n',
    })
    ctx.runner.alive.add(500).add(7777)

    await returnSbt(ctx)
    assert.deepEqual(ctx.runner.signals, [])
    assert.ok(ctx.runner.alive.has(500))
    assert.equal(
      existsSync(join(ctx.root, LEASE_DIR, String(process.pid))),
      false,
    )

    // The second launcher exits without returning its lease.
    ctx.runner.alive.delete(7777)
    await returnSbt(ctx)

    assert.ok(ctx.runner.lineList().includes(`${CLIENT} shutdown`))
    assert.deepEqual(ctx.runner.signals[0], {
      pid: 500,
      signal: 'SIGTERM',
      group: true,
    })
    assert.equal(existsSync(join(ctx.root, BORROWED_FILE)), false)
    assert.equal(existsSync(join(ctx.root, LEASE_DIR, '7777')), false)
  })

  test('--stop while a launcher is building leaves the server to the last launcher out', async () => {
    const ctx = runningServer()
    writeFiles(ctx.root, {[`${LEASE_DIR}/7777`]: '7777\n'})
    ctx.runner.alive.add(7777)

    assert.equal(await sbtNative(ctx, ['--stop']), 0)

    assert.deepEqual(ctx.runner.signals, [])
    assert.ok(!ctx.runner.lineList().includes(`${CLIENT} shutdown`))
    assert.ok(existsSync(join(ctx.root, BORROWED_FILE)))
    assert.deepEqual(ctx.stdout, [
      'sbt server in use by launcher pid 7777; it stops when the last of them finishes building.',
    ])
  })

  test('--restart while a launcher is building refuses', async () => {
    const ctx = runningServer()
    writeFiles(ctx.root, {[`${LEASE_DIR}/7777`]: '7777\n'})
    ctx.runner.alive.add(7777)

    await assert.rejects(sbtNative(ctx, ['--restart']), Exit)
    assert.deepEqual(ctx.runner.signals, [])
    assert.match(ctx.stderr.join('\n'), /launcher pid 7777 is building/)
  })

  test('adopting the server waits for a launcher that is deciding whether to stop it', async () => {
    const ctx = runningServer()
    // A launcher (pid 9000) holds the lock in returnSbt, about to see the
    // borrowed marker and stop the server.
    writeFiles(ctx.root, {[BORROWED_FILE]: '', [SERVER_LOCK]: '9000\n'})
    ctx.runner.alive.add(9000)
    const seen: boolean[] = []
    const sleep = ctx.runner.sleep.bind(ctx.runner)
    ctx.runner.sleep = async (ms) => {
      seen.push(existsSync(join(ctx.root, BORROWED_FILE)))
      await sleep(ms)
      rmSync(join(ctx.root, SERVER_LOCK), {force: true})
    }

    assert.equal(await sbtNative(ctx, ['compile']), 0)

    // The marker was untouched while the launcher held the lock.
    assert.equal(seen[0], true)
    assert.equal(existsSync(join(ctx.root, BORROWED_FILE)), false)
  })

  test('a server that was already running is never stopped by a launcher', async () => {
    const ctx = runningServer()

    await borrowSbt(ctx)
    await returnSbt(ctx)

    assert.deepEqual(ctx.runner.signals, [])
    assert.equal(existsSync(join(ctx.root, BORROWED_FILE)), false)
  })

  test('using the server directly adopts it; a launcher build does not', async () => {
    const borrowed = runningServer()
    writeFiles(borrowed.root, {[BORROWED_FILE]: ''})
    borrowed.env[BORROWER_ENV] = '1'
    await sbtNative(borrowed, ['Test/compile'])
    assert.ok(existsSync(join(borrowed.root, BORROWED_FILE)))

    const direct = runningServer()
    writeFiles(direct.root, {[BORROWED_FILE]: ''})
    await sbtNative(direct, ['Test/compile'])
    assert.equal(existsSync(join(direct.root, BORROWED_FILE)), false)
  })
})
