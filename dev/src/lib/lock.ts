// A cross-process lock that replaces every flock(1) use: the worktree slot
// registry, shared services, the tool cache and the compile cache push.
//
// The lock is a file holding the owner's pid. It's written to a temp file
// first and hard-linked into place (link fails if the lock exists), so a
// lock is never seen empty. Nothing keeps a file descriptor open, so child
// processes can't inherit the lock and keep it after the owner is gone. A
// lock whose owner pid is dead is stale and gets taken over. The takeover
// is itself guarded by a second lock file so two waiters can't both delete
// a stale lock and then each delete the other's fresh one.

import {
  linkSync,
  lstatSync,
  mkdirSync,
  readFileSync,
  unlinkSync,
  writeFileSync,
} from 'node:fs'
import {dirname} from 'node:path'

import {Exit} from './context.ts'

import type {Runner} from './context.ts'

export type LockOptions = {
  runner: Pick<Runner, 'isAlive' | 'now' | 'sleep'>
  // How long to wait for another owner. Default 15 minutes, long enough for
  // the slowest holder (an npm ci or a compile cache push).
  timeoutMs?: number
  pollMs?: number
  // Called once after waiting 10 seconds, with the owner's pid if known.
  onWait?: (owner: number | undefined) => void
  // The pid written to the lock. Tests pass their own.
  pid?: number
}

// A lock file without a valid pid (left by an older version of this code,
// or a dangling symlink) is stale once it's this old.
const GARBLED_LOCK_STALE_MS = 5_000
const TAKEOVER_STALE_MS = 10_000

const held = new Map<string, number>()
let exitHookInstalled = false

function installExitHook(): void {
  if (exitHookInstalled) {
    return
  }

  exitHookInstalled = true
  process.on('exit', () => {
    for (const [path, pid] of held) {
      release(path, pid)
    }
  })
}

function errorCode(error: unknown): string | undefined {
  return (error as NodeJS.ErrnoException).code
}

// Creates the lock holding pid, unless it exists. The content goes into a
// temp file that is hard-linked to path, so path appears complete or not at
// all.
function tryCreate(path: string, pid: number): boolean {
  mkdirSync(dirname(path), {recursive: true})

  const tmp = `${path}.${pid}.${process.hrtime.bigint()}.tmp`
  writeFileSync(tmp, `${pid}\n`, {mode: 0o644})

  try {
    linkSync(tmp, path)
    return true
  } catch (error) {
    if (errorCode(error) === 'EEXIST') {
      return false
    }

    throw error
  } finally {
    unlinkQuietly(tmp)
  }
}

// The owner of a lock: its pid, undefined if the file has no valid pid (or
// is a dangling symlink), or null if there's no lock at all. Errors other
// than "no such file" (EACCES, EISDIR, ...) are thrown: waiting can't fix
// them.
export function readOwner(path: string): number | undefined | null {
  let text: string

  try {
    text = readFileSync(path, 'utf8')
  } catch (error) {
    if (errorCode(error) !== 'ENOENT') {
      throw error
    }

    try {
      lstatSync(path)
      return undefined
    } catch {
      return null
    }
  }

  const pid = Number.parseInt(text.trim(), 10)
  return Number.isInteger(pid) && pid > 0 ? pid : undefined
}

function ageMs(path: string, now: number): number {
  try {
    return now - lstatSync(path).mtimeMs
  } catch {
    return 0
  }
}

function unlinkQuietly(path: string): void {
  try {
    unlinkSync(path)
  } catch {
    // Already gone.
  }
}

function isStale(
  path: string,
  owner: number | undefined,
  runner: LockOptions['runner'],
): boolean {
  if (owner === undefined) {
    return ageMs(path, runner.now()) > GARBLED_LOCK_STALE_MS
  }

  return !runner.isAlive(owner)
}

// Exported for tests.
// Deletes a stale lock under a guard lock, after checking again that it is
// still the same stale lock. Returns whether it deleted it.
export function takeOver(
  path: string,
  staleOwner: number | undefined,
  pid: number,
  runner: LockOptions['runner'],
): boolean {
  const guard = `${path}.takeover`

  if (!tryCreate(guard, pid)) {
    // Someone else is taking over. A guard left by a waiter that died
    // mid-takeover would block everyone, so expire it.
    if (ageMs(guard, runner.now()) > TAKEOVER_STALE_MS) {
      unlinkQuietly(guard)
    }

    return false
  }

  try {
    const owner = readOwner(path)
    if (owner !== staleOwner || !isStale(path, owner, runner)) {
      return false
    }

    unlinkQuietly(path)
    return true
  } finally {
    unlinkQuietly(guard)
  }
}

function release(path: string, pid: number): void {
  try {
    if (readOwner(path) === pid) {
      unlinkQuietly(path)
    }
  } catch {
    // Unreadable now; nothing of ours to remove.
  }

  held.delete(path)
}

function lockError(path: string, error: unknown): Exit {
  return new Exit(
    1,
    `Can't use the lock ${path}: ${error instanceof Error ? error.message : String(error)}`,
  )
}

export async function acquire(
  path: string,
  options: LockOptions,
): Promise<void> {
  const {runner} = options
  const pid = options.pid ?? process.pid
  const timeoutMs = options.timeoutMs ?? 15 * 60_000
  const pollMs = options.pollMs ?? 100
  const start = runner.now()
  let warned = false

  installExitHook()

  for (;;) {
    let owner: number | undefined | null

    try {
      if (tryCreate(path, pid)) {
        held.set(path, pid)
        return
      }

      owner = readOwner(path)
    } catch (error) {
      throw lockError(path, error)
    }

    // Retry right away only when this pass made progress: the lock vanished
    // or a stale one was removed. Everything else waits pollMs.
    if (owner === null) {
      // Released between our create and read.
    } else if (
      isStale(path, owner, runner) &&
      takeOver(path, owner, pid, runner)
    ) {
      // Took over a stale lock.
    } else {
      const waited = runner.now() - start
      if (waited >= timeoutMs) {
        throw new Exit(
          1,
          `Timed out after ${Math.round(waited / 1000)}s waiting for ${path}` +
            (owner ? ` (held by pid ${owner})` : ''),
        )
      }

      if (!warned && waited >= 10_000) {
        warned = true
        options.onWait?.(owner)
      }

      await runner.sleep(pollMs)
      continue
    }

    // Progress paths still respect the timeout, with a short pause, so no
    // pattern of events can make this loop spin.
    if (runner.now() - start >= timeoutMs) {
      throw new Exit(1, `Timed out waiting for ${path}`)
    }

    await runner.sleep(1)
  }
}

// Runs fn while holding the lock at path.
export async function withLock<T>(
  path: string,
  options: LockOptions,
  fn: () => Promise<T>,
): Promise<T> {
  const pid = options.pid ?? process.pid
  await acquire(path, options)

  try {
    return await fn()
  } finally {
    release(path, pid)
  }
}
