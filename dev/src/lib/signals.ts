// Signal handling for the CLI. The bin/ shims exec node, so node is what a
// terminal's Ctrl+C or an agent's timeout signals. While a foreground child
// runs, node passes signals on to it and ends with the child; when nothing
// is running it exits right away with 128 + the signal number, which runs
// the 'exit' hooks that release locks.
//
// A command can register a handler for the duration of a block, the way a
// script used `trap ... INT TERM`. When one runs, the foreground children
// are terminated first (so nothing like a `tail -f` outlives the CLI), and
// the handler's own runner calls aren't cut short by the signal.

import {AsyncLocalStorage} from 'node:async_hooks'
import {constants} from 'node:os'

type Handler = (signal: NodeJS.Signals) => Promise<number> | number

// What signals.ts needs from a child process.
export type TrackedChild = {
  kill(signal: NodeJS.Signals): unknown
  once(event: 'exit' | 'error', listener: () => void): unknown
}

const children = new Set<TrackedChild>()
const handlers: Handler[] = []
const inCleanup = new AsyncLocalStorage<boolean>()
let received: NodeJS.Signals | undefined
let cleanup: Promise<void> | undefined
let stdinIsTty = false

export function signalExitCode(signal: NodeJS.Signals): number {
  return 128 + (constants.signals[signal] ?? 0)
}

// The signal the CLI received, if any, outside a signal handler. Commands
// stop at the next child exit once this is set, the way a script dies after
// its foreground child does. Inside a handler it's undefined so the
// handler's cleanup commands run to the end.
export function receivedSignal(): NodeJS.Signals | undefined {
  return inCleanup.getStore() ? undefined : received
}

// Resolves when a running signal handler has finished (it exits the process
// itself), or right away when none is running. The CLI waits on this so a
// command that stopped because of the signal doesn't exit mid-cleanup.
export function cleanupFinished(): Promise<void> {
  return cleanup ?? Promise.resolve()
}

export function trackChild(child: TrackedChild): void {
  children.add(child)
  child.once('exit', () => children.delete(child))
  child.once('error', () => children.delete(child))
}

// Runs body with handler taking over SIGINT/SIGTERM/SIGHUP. The handler's
// return value is the exit code.
export async function withSignalHandler<T>(
  handler: Handler,
  body: () => Promise<T>,
): Promise<T> {
  handlers.push(handler)

  try {
    return await body()
  } finally {
    const index = handlers.lastIndexOf(handler)
    if (index >= 0) {
      handlers.splice(index, 1)
    }
  }
}

// Handles one signal. exit is process.exit outside tests.
export function handleSignal(
  signal: NodeJS.Signals,
  exit: (code: number) => void = (code) => process.exit(code),
): void {
  received = signal

  const handler = handlers.at(-1)
  if (handler) {
    handlers.length = 0

    for (const child of children) {
      child.kill('SIGTERM')
    }

    cleanup = inCleanup.run(true, async () => {
      let code = signalExitCode(signal)

      try {
        code = await handler(signal)
      } catch {
        // Exit with the signal's code.
      }

      exit(code)
    })
    return
  }

  if (children.size === 0) {
    exit(signalExitCode(signal))
    return
  }

  // A terminal's Ctrl+C already reached the whole foreground process group,
  // children included, so sending SIGINT again would deliver it twice.
  if (signal === 'SIGINT' && stdinIsTty) {
    return
  }

  for (const child of children) {
    child.kill(signal)
  }
}

export function installSignalHandlers(isTty: boolean): void {
  stdinIsTty = isTty

  for (const signal of ['SIGINT', 'SIGTERM', 'SIGHUP'] as const) {
    process.on(signal, (name: NodeJS.Signals) => handleSignal(name))
  }
}

// Clears all state between tests.
export function resetSignalsForTests(isTty = false): void {
  children.clear()
  handlers.length = 0
  received = undefined
  cleanup = undefined
  stdinIsTty = isTty
}
