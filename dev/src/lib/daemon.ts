// Background daemons recorded in pid files: the shared dev-oidc and
// mock-web-services, native Play servers, Vite and the sbt server.
//
// A daemon starts in its own session (spawn detached, the setsid
// equivalent), so its pid is also its process group id and stopping it
// signals the whole group. Node closes every inherited descriptor except
// stdio when it spawns, so a daemon never holds a caller's pipe or lock open.

import {mkdirSync, statSync} from 'node:fs'
import {dirname} from 'node:path'

import {readText, removeQuietly, writeAtomic} from './util.ts'

import type {Context, Env} from './context.ts'

// The pid in a pid file. Pids 0 and 1 are never valid: signaling the group
// of 0 hits the caller's own group, and -1 is every process the user owns.
export function readPid(pidFile: string): number | undefined {
  const pid = Number.parseInt((readText(pidFile) ?? '').trim(), 10)
  return Number.isInteger(pid) && pid > 1 ? pid : undefined
}

// How far a process's start time may be from the one its pid file records
// and still be that process. Linux reports start times to the jiffy but the
// boot time they count from only to the second; the slack covers that and
// clock steps.
const START_SLACK_MS = 2000

// The start time a pid file records on its second line (spawnDaemon and
// sbt leases write it), if any.
function recordedStart(pidFile: string): number | undefined {
  const line = (readText(pidFile) ?? '').split('\n')[1]?.trim() ?? ''
  return /^\d+$/.test(line) ? Number(line) : undefined
}

export type PidOwnership =
  {pid: number; owned: true} | {pid: number; owned: false; reason: string}

// Whether the pid in a pid file still names the process that file was
// written for. A live process counts only when its start time is known and
// matches the start the file records (or, for a file without one, the time
// the file was written: spawnDaemon writes it right after the start). A
// process that started later took over a reused pid; one that started
// earlier was never this file's (a restored or copied pid file); one whose
// start time can't be read can't be told apart. None of them is ever
// signalled. When no process has the pid, its process group (if any is
// left) can only be the daemon's: the kernel doesn't hand out a pid while a
// group with that id exists.
export function pidOwnership(
  ctx: Context,
  pidFile: string,
): PidOwnership | undefined {
  const pid = readPid(pidFile)
  if (pid === undefined) {
    return undefined
  }

  let expected = recordedStart(pidFile)
  if (expected === undefined) {
    try {
      expected = statSync(pidFile).mtimeMs
    } catch {
      return undefined
    }
  }

  const started = ctx.runner.processStartTime(pid)
  if (started === undefined) {
    return ctx.runner.isAlive(pid)
      ? {
          pid,
          owned: false,
          reason: `the start time of pid ${pid} can't be read`,
        }
      : {pid, owned: true}
  }

  if (started > expected + START_SLACK_MS) {
    return {
      pid,
      owned: false,
      reason: `pid ${pid} started after ${pidFile} was written, so the pid was reused`,
    }
  }

  if (started < expected - START_SLACK_MS) {
    return {
      pid,
      owned: false,
      reason: `pid ${pid} started before the process ${pidFile} records`,
    }
  }

  return {pid, owned: true}
}

// The pid in a pid file if it still names the process that was started
// then (see pidOwnership), else undefined.
export function ownedPid(ctx: Context, pidFile: string): number | undefined {
  const ownership = pidOwnership(ctx, pidFile)
  return ownership?.owned ? ownership.pid : undefined
}

// The pid file content for a process: its pid, then its start time when the
// runner can read it, for pidOwnership.
export function pidFileContent(ctx: Context, pid: number): string {
  const started = ctx.runner.processStartTime(pid)
  return started === undefined ? `${pid}\n` : `${pid}\n${Math.round(started)}\n`
}

// Starts cmd detached with output in logFile and records its pid.
export function spawnDaemon(
  ctx: Context,
  pidFile: string,
  logFile: string,
  cmd: string,
  args: string[],
  opts: {cwd?: string; env?: Env} = {},
): number {
  mkdirSync(dirname(pidFile), {recursive: true})
  mkdirSync(dirname(logFile), {recursive: true})

  const pid = ctx.runner.spawnDetached(cmd, args, {
    cwd: opts.cwd,
    env: opts.env,
    logFile,
  })
  writeAtomic(pidFile, pidFileContent(ctx, pid))
  return pid
}

export function daemonAlive(ctx: Context, pidFile: string): boolean {
  const pid = ownedPid(ctx, pidFile)
  return pid !== undefined && ctx.runner.isAlive(pid)
}

// Sends sig to the daemon's process group, or to the pid alone when it has
// no group of its own (started by something other than spawnDaemon).
function signalDaemon(ctx: Context, pid: number, signal: NodeJS.Signals): void {
  if (!ctx.runner.signal(pid, signal, true)) {
    ctx.runner.signal(pid, signal)
  }
}

// Stops the daemon in a pid file: SIGTERM to its group, up to 2 seconds for
// it to exit, then SIGKILL. Removes the pid file. A pid file whose pid now
// belongs to another process (see ownedPid) is removed without signaling.
export async function stopDaemon(ctx: Context, pidFile: string): Promise<void> {
  const ownership = pidOwnership(ctx, pidFile)

  if (ownership && !ownership.owned) {
    ctx.out.error(
      `Not signalling pid ${ownership.pid} from ${pidFile}: ${ownership.reason}. Forgetting the pid file; stop that process yourself if it is a leftover.`,
    )
  }

  const pid = ownership?.owned ? ownership.pid : undefined

  if (pid !== undefined) {
    signalDaemon(ctx, pid, 'SIGTERM')

    for (let waited = 0; ctx.runner.isAlive(pid) && waited < 10; waited++) {
      await ctx.runner.sleep(200)
    }

    if (ctx.runner.isAlive(pid)) {
      signalDaemon(ctx, pid, 'SIGKILL')
    }
  }

  removeQuietly(pidFile)
}

// Polls until check passes, every intervalMs, for at most attempts tries.
// Returns whether it passed. onPoll runs before each sleep and can end the
// wait early by returning false.
export async function waitUntil(
  ctx: Context,
  check: () => Promise<boolean>,
  attempts: number,
  intervalMs: number,
  onPoll?: () => Promise<boolean> | boolean,
): Promise<boolean> {
  for (let attempt = 0; ; attempt++) {
    if (await check()) {
      return true
    }

    if (attempt >= attempts) {
      return false
    }

    if (onPoll && !(await onPoll())) {
      return false
    }

    await ctx.runner.sleep(intervalMs)
  }
}

// curl --silent --fail: true for any response below 400.
export async function httpOk(
  ctx: Context,
  url: string,
  opts: {method?: string; timeoutMs?: number} = {},
): Promise<boolean> {
  const response = await ctx.runner.http(url, {
    method: opts.method,
    timeoutMs: opts.timeoutMs ?? 2000,
  })
  return response !== undefined && response.status < 400
}

// curl --silent without --fail: true for any HTTP response at all.
export async function httpResponds(
  ctx: Context,
  url: string,
  timeoutMs = 2000,
): Promise<boolean> {
  return (await ctx.runner.http(url, {timeoutMs})) !== undefined
}

// The last lines of a log file, for error messages.
export function tail(path: string, lines: number): string {
  const text = readText(path)
  if (text === undefined) {
    return ''
  }

  const all = text.split('\n')
  if (all.at(-1) === '') {
    all.pop()
  }

  return all.slice(-lines).join('\n')
}
