// bin/sbt-native: sbt on the host through a persistent sbt server and the
// thin client.

import {mkdirSync, readdirSync, writeFileSync} from 'node:fs'
import {join} from 'node:path'

import {Exit, fail} from '../lib/context.ts'
import {
  ownedPid,
  pidFileContent,
  readPid,
  spawnDaemon,
  tail,
} from '../lib/daemon.ts'
import {rawHeaderHelp} from '../lib/help-text.ts'
import {withLock} from '../lib/lock.ts'
import {BORROWER_ENV, compileCacheDir} from '../lib/native.ts'
import {withSignalHandler} from '../lib/signals.ts'
import {
  fileExists,
  orDefault,
  readText,
  removeQuietly,
  stripAnsi,
} from '../lib/util.ts'
import {loadEnv} from '../lib/worktree.ts'

import type {Command, Context, Env} from '../lib/context.ts'

const SERVER_DIR = 'server'
// Under project/target, next to sbt's own active.json, because sbt clean
// deletes server/target and would take the pid file with it.
export const STATE_DIR = 'server/project/target/fast'
export const PID_FILE = `${STATE_DIR}/server.pid`
export const LOG_FILE = `${STATE_DIR}/server.log`
export const ACTIVE_FILE = 'server/project/target/active.json'
// Held while a server starts or stops, so concurrent callers in one checkout
// never kill each other's starting server.
export const SERVER_LOCK = `${STATE_DIR}/server.lock`
// One file per launcher process (bin/run-dev, bin/run-browser-test-env)
// using the server for a build, named by its pid.
export const LEASE_DIR = `${STATE_DIR}/sbt-leases`
// Present when a launcher started the server only for its own build; the
// last launcher to finish then stops it. Removed when anything else uses
// the server (bin/sbt-native, bin/test-fast), which keeps it running.
export const BORROWED_FILE = `${STATE_DIR}/sbt-borrowed`
const START_TIMEOUT_SECONDS = 180
const SHUTDOWN_TIMEOUT_MS = 5000

// Options shared by the server and the thin client.
export const SBT_OPTIONS = [
  '-Dsbt.supershell=false',
  '-Dsbt.color=false',
  '-Dsbt.log.noformat=true',
  '-Dciviform.fast=true',
]

// The thin client starts a server of its own if it can't reach one. That
// server would use the heap from .jvmopts and nothing here would know its
// pid, so make the client fail instead.
export const CLIENT_OPTIONS = [...SBT_OPTIONS, '-Dsbt.server.autostart=false']

export function serverArgs(env: Env): string[] {
  return [
    `-J-Xmx${orDefault(env.CIVIFORM_SBT_HEAP, '1g')}`,
    '-J-Xms64m',
    '-J-Xss2m',
    '-J-XX:+UseSerialGC',
    '-J-XX:MinHeapFreeRatio=10',
    '-J-XX:MaxHeapFreeRatio=30',
    '-J-XX:MaxMetaspaceSize=512m',
    '-J-XX:-UsePerfData',
    ...SBT_OPTIONS,
    '--detach-stdio',
  ]
}

// The environment the Docker unit test container gives the tests. Keep in
// sync with test-support/unit-test-docker-compose.yml. Set unconditionally
// so tests never pick up real credentials from the caller's environment.
export function serverEnv(env: Env): Env {
  return {
    ...env,
    AWS_ACCESS_KEY_ID: 'testAccessKey',
    AWS_SECRET_ACCESS_KEY: 'testSecretKey',
    AWS_SESSION_TOKEN: 'testSession',
    IDCS_CLIENT_ID: 'idcs-fake-oidc-client',
    IDCS_SECRET: 'idcs-fake-oidc-secret',
    IDCS_DISCOVERY_URI: `http://dev-oidc:${orDefault(env.CIVIFORM_SHARED_OIDC_PORT, '3390')}/.well-known/openid-configuration`,
    DB_JDBC_STRING: `jdbc:postgresql://127.0.0.1:${orDefault(env.CIVIFORM_SHARED_PG_PORT, '54329')}/postgres`,
    BASE_URL: 'http://localhost:9000',
    CIVIFORM_COMPILE_CACHE: compileCacheDir(env),
    // glibc gives every thread pool its own malloc arena, which adds hundreds
    // of megabytes of resident memory to a JVM that compiles in parallel.
    MALLOC_ARENA_MAX: orDefault(env.MALLOC_ARENA_MAX, '2'),
  }
}

// The thin client joins its arguments into one command line, so separate
// the commands the way the sbt shell does.
export function joinCommands(commands: string[]): string {
  return commands.join('; ')
}

export type FilterOptions = {zincWarnings: boolean; logback: boolean}

// Drops output that is never useful to read: the escape codes the client
// emits when it exits, zinc's warning for every generated AutoValue class on
// a full compile, logback's dump of its own configuration steps (printed
// whenever a Play app starts in a test), and empty lines. Returns the line
// to print, or undefined to drop it.
export function filterLine(
  line: string,
  options: FilterOptions,
): string | undefined {
  const text = stripAnsi(line)

  if (text === '') {
    return undefined
  }

  if (
    options.zincWarnings &&
    text.startsWith('[warn] Could not determine source for class ')
  ) {
    return undefined
  }

  if (options.logback && /^[0-9:,]* \|-INFO in ch\.qos\.logback\./.test(text)) {
    return undefined
  }

  return text
}

// The server's pid, unless the pid file names a pid now used by some other
// process (see ownedPid).
function pid(ctx: Context): number | undefined {
  return ownedPid(ctx, join(ctx.root, PID_FILE))
}

function pidText(ctx: Context): string {
  return String(readPid(join(ctx.root, PID_FILE)) ?? '')
}

// True if any process of the sbt server is alive, started or not. The
// server runs in its own process group, whose id is the pid in the pid file.
export function isAlive(ctx: Context): boolean {
  const group = pid(ctx)
  return group !== undefined && ctx.runner.isAlive(group, true)
}

// True if the server is alive and accepts clients.
export function isRunning(ctx: Context): boolean {
  return isAlive(ctx) && fileExists(join(ctx.root, ACTIVE_FILE))
}

// Kills every process of the sbt server and removes its state files. Waits
// for the processes to go away, so a new server can start right after.
export async function killServer(ctx: Context): Promise<void> {
  const group = pid(ctx)

  if (group !== undefined) {
    ctx.runner.signal(group, 'SIGTERM', true)

    for (let waited = 0; ctx.runner.isAlive(group, true); waited++) {
      if (waited === 10) {
        ctx.runner.signal(group, 'SIGKILL', true)
      }

      // A group that survives SIGKILL this long is gone for good; don't spin
      // forever on it.
      if (waited > 40) {
        break
      }

      await ctx.runner.sleep(500)
    }
  }

  removeQuietly(join(ctx.root, PID_FILE))
  removeQuietly(join(ctx.root, ACTIVE_FILE))
}

// Starts the sbt server in the background and waits until it accepts
// clients. Started here rather than by the thin client because the client
// doesn't forward JVM options and would use the heap from .jvmopts.
export async function startServer(ctx: Context): Promise<void> {
  mkdirSync(join(ctx.root, STATE_DIR), {recursive: true})

  // A server that was killed leaves this file behind, and the client would
  // try to connect to it.
  removeQuietly(join(ctx.root, ACTIVE_FILE))

  spawnDaemon(
    ctx,
    join(ctx.root, PID_FILE),
    join(ctx.root, LOG_FILE),
    'sbt',
    serverArgs(ctx.env),
    {
      cwd: join(ctx.root, SERVER_DIR),
      env: serverEnv(ctx.env),
    },
  )

  // Don't leave a half-started server behind if the caller gives up.
  await withSignalHandler(
    async () => {
      await killServer(ctx)
      return 130
    },
    async () => {
      for (let waited = 0; ; waited++) {
        if (
          fileExists(join(ctx.root, ACTIVE_FILE)) &&
          (readText(join(ctx.root, LOG_FILE)) ?? '').includes(
            'started sbt server',
          )
        ) {
          return
        }

        if (!isAlive(ctx)) {
          ctx.out.error(
            `The sbt server exited while starting. Last lines of ${LOG_FILE}:`,
          )
          ctx.out.error(tail(join(ctx.root, LOG_FILE), 30))
          removeQuietly(join(ctx.root, PID_FILE))
          throw new Exit(1)
        }

        if (waited >= START_TIMEOUT_SECONDS) {
          ctx.out.error(
            `The sbt server didn't start in ${START_TIMEOUT_SECONDS}s. See ${LOG_FILE}`,
          )
          await killServer(ctx)
          throw new Exit(1)
        }

        await ctx.runner.sleep(1000)
      }
    },
  )
}

// Stops the server if any of it is alive. Asks it to shut down first, but
// only briefly: a busy server, e.g. one running tests whose client was
// killed, queues the request behind that work.
export async function stopServer(ctx: Context): Promise<void> {
  if (isRunning(ctx)) {
    await ctx.runner.run('sbt', ['--client', ...CLIENT_OPTIONS, 'shutdown'], {
      cwd: join(ctx.root, SERVER_DIR),
      stdin: 'ignore',
      stdout: 'ignore',
      stderr: 'ignore',
      timeoutMs: SHUTDOWN_TIMEOUT_MS,
    })

    for (let waited = 0; isAlive(ctx) && waited < 10; waited++) {
      await ctx.runner.sleep(500)
    }
  }

  await killServer(ctx)
}

// Runs one command line through the thin client with its output filtered,
// and returns sbt's exit code.
export function client(
  ctx: Context,
  command: string,
  options: FilterOptions,
): Promise<number> {
  return ctx.runner.lines(
    'sbt',
    ['--client', ...CLIENT_OPTIONS, command],
    (line) => {
      const kept = filterLine(line, options)
      if (kept !== undefined) {
        ctx.out.log(kept)
      }
    },
    {cwd: join(ctx.root, SERVER_DIR)},
  )
}

// Pushes this worktree's compiled classes and zinc analysis into the shared
// compile cache, under a lock, so fresh worktrees skip cold compilation.
async function pushCache(ctx: Context): Promise<number> {
  const cache = compileCacheDir(ctx.env)
  mkdirSync(cache, {recursive: true})

  return withLock(
    join(cache, '.lock'),
    {
      runner: ctx.runner,
      onWait: (owner) =>
        ctx.out.error(
          `Waiting for the compile cache lock${owner ? ` (pid ${owner})` : ''}...`,
        ),
    },
    () => client(ctx, 'pushRemoteCache', {zincWarnings: false, logback: false}),
  )
}

// Runs fn holding this checkout's server lock.
export function withServerLock<T>(
  ctx: Context,
  fn: () => Promise<T>,
): Promise<T> {
  return withLock(
    join(ctx.root, SERVER_LOCK),
    {
      runner: ctx.runner,
      onWait: (owner) =>
        ctx.out.error(
          `Waiting for another sbt server start or stop in this checkout${owner ? ` (pid ${owner})` : ''}...`,
        ),
    },
    fn,
  )
}

async function ensureStarted(ctx: Context): Promise<void> {
  if (isRunning(ctx)) {
    return
  }

  // Under the lock, a server that is alive but not accepting clients isn't
  // one another caller is still starting (that caller would hold the lock),
  // so it's stuck: clear it out, so there is only ever one per checkout.
  await withServerLock(ctx, async () => {
    if (!isRunning(ctx)) {
      await killServer(ctx)
      await startServer(ctx)
    }
  })
}

function leaseFile(ctx: Context, owner: number): string {
  return join(ctx.root, LEASE_DIR, String(owner))
}

// The launchers whose lease files name a live process.
function liveLeases(ctx: Context): number[] {
  const dir = join(ctx.root, LEASE_DIR)
  let names: string[] = []

  try {
    names = readdirSync(dir)
  } catch {
    return []
  }

  const live: number[] = []
  for (const name of names) {
    const owner = ownedPid(ctx, join(dir, name))
    if (owner !== undefined && ctx.runner.isAlive(owner)) {
      live.push(owner)
    } else {
      removeQuietly(join(dir, name))
    }
  }

  return live
}

// A launcher about to build with the server: records a lease, and marks the
// server as borrowed if nothing has it running yet.
export async function borrowSbt(ctx: Context): Promise<void> {
  await withServerLock(ctx, async () => {
    if (!isRunning(ctx)) {
      mkdirSync(join(ctx.root, STATE_DIR), {recursive: true})
      writeFileSync(join(ctx.root, BORROWED_FILE), '')
    }

    mkdirSync(join(ctx.root, LEASE_DIR), {recursive: true})
    writeFileSync(leaseFile(ctx, process.pid), pidFileContent(ctx, process.pid))
  })
}

// A launcher done building: drops its lease, and stops a borrowed server
// once no other launcher holds a lease (unless CIVIFORM_KEEP_SBT=1). An idle
// sbt server holds about 1.7 GiB.
export async function returnSbt(ctx: Context): Promise<void> {
  await withServerLock(ctx, async () => {
    removeQuietly(leaseFile(ctx, process.pid))

    if (
      liveLeases(ctx).length > 0 ||
      !fileExists(join(ctx.root, BORROWED_FILE)) ||
      ctx.env.CIVIFORM_KEEP_SBT === '1'
    ) {
      return
    }

    await stopServer(ctx)
    removeQuietly(join(ctx.root, BORROWED_FILE))
  })
}

function runningMessage(ctx: Context): string {
  return `sbt server running, pid ${pidText(ctx)}, log ${LOG_FILE}`
}

export const sbtNative: Command = async (ctx, argv) => {
  let args = argv

  if (args[0] === '--help' || args[0] === '-h') {
    ctx.out.log(rawHeaderHelp(ctx.repoRoot, 'sbt-native'))
    return 0
  }

  if (!ctx.runner.which('sbt') || !ctx.runner.which('java')) {
    fail(
      ctx,
      'bin/sbt-native needs sbt and java on the PATH. Use bin/sbt-test to run sbt in Docker.',
    )
  }

  await loadEnv(ctx)

  // Anyone but a launcher's own build using the server keeps it running.
  // Under the server lock, so a launcher's returnSbt either stops the
  // server before this adopts it (and this starts a new one) or sees it
  // adopted and leaves it running; never stops it under this caller.
  if (
    ctx.env[BORROWER_ENV] !== '1' &&
    !['--status', '--stop', '--restart'].includes(args[0] ?? '')
  ) {
    await withServerLock(ctx, async () => {
      removeQuietly(join(ctx.root, BORROWED_FILE))
    })
  }

  switch (args[0] ?? '') {
    case '--status':
      if (isRunning(ctx)) {
        ctx.out.log(runningMessage(ctx))
      } else if (isAlive(ctx)) {
        ctx.out.log(
          `sbt server starting or stuck, pid ${pidText(ctx)}, log ${LOG_FILE}`,
        )
      } else {
        ctx.out.log('sbt server not running')
      }
      return 0

    case '--stop': {
      // A launcher mid-build holds a lease: stopping now would break its
      // build. Hand the stop to the last launcher out instead.
      const busy = await withServerLock(ctx, async () => {
        const leases = liveLeases(ctx)
        if (leases.length > 0) {
          writeFileSync(join(ctx.root, BORROWED_FILE), '')
          return leases
        }

        await stopServer(ctx)
        removeQuietly(join(ctx.root, BORROWED_FILE))
        return []
      })

      ctx.out.log(
        busy.length > 0
          ? `sbt server in use by launcher pid ${busy.join(', ')}; it stops when the last of them finishes building.`
          : 'sbt server stopped',
      )
      return 0
    }

    case '--restart': {
      const busy = await withServerLock(ctx, async () => {
        const leases = liveLeases(ctx)
        if (leases.length === 0) {
          await stopServer(ctx)
        }

        return leases
      })

      if (busy.length > 0) {
        fail(
          ctx,
          `Not restarting the sbt server: launcher pid ${busy.join(', ')} is building with it. Try again when it finishes.`,
        )
      }

      removeQuietly(join(ctx.root, BORROWED_FILE))
      args = args.slice(1)
      break
    }

    case '--push-cache': {
      await ensureStarted(ctx)

      const compiled = await client(ctx, 'Test/compile', {
        zincWarnings: true,
        logback: false,
      })
      if (compiled !== 0) {
        return compiled
      }

      return pushCache(ctx)
    }

    case '':
      fail(
        ctx,
        'Pass at least one sbt command, e.g. bin/sbt-native Test/compile',
      )
  }

  await ensureStarted(ctx)

  if (args.length === 0) {
    ctx.out.log(runningMessage(ctx))
    return 0
  }

  return client(ctx, joinCommands(args), {zincWarnings: true, logback: true})
}
