// Entry point for the Node bin/ scripts: node dev/src/cli.ts <command> [args...].
// Runs on Node 24+ type stripping, with no build step and no dependencies.

import {realpathSync} from 'node:fs'
import {arch, platform} from 'node:os'
import {dirname, resolve} from 'node:path'
import {fileURLToPath} from 'node:url'

import {COMMANDS} from './commands.ts'
import {applyLibDefaults} from './lib/base.ts'
import {Exit} from './lib/context.ts'
import {NodeRunner} from './lib/runner.ts'
import {exitOnBrokenPipe} from './lib/pipes.ts'
import {cleanupFinished, installSignalHandlers} from './lib/signals.ts'

import type {Context} from './lib/context.ts'

export const REPO_ROOT = realpathSync(
  resolve(dirname(fileURLToPath(import.meta.url)), '../..'),
)

function flush(stream: NodeJS.WriteStream): Promise<void> {
  if (stream.destroyed || !stream.writable) {
    return Promise.resolve()
  }

  return new Promise((done) => stream.write('', () => done()))
}

async function main(argv: string[]): Promise<number> {
  exitOnBrokenPipe(process.stdout)
  exitOnBrokenPipe(process.stderr)

  const [name, ...args] = argv
  const entry = name === undefined ? undefined : COMMANDS[name]

  if (!entry) {
    process.stderr.write(
      `dev/src/cli.ts: unknown command ${name ?? '(none)'}. Commands are the bin/ scripts.\n`,
    )
    return 2
  }

  // Like bin/lib.sh: commands run from the repository root unless
  // KEEP_ORIGINAL_PWD=true.
  let root = REPO_ROOT
  if (process.env.KEEP_ORIGINAL_PWD === 'true') {
    root = realpathSync(process.cwd())
  } else {
    process.chdir(root)
  }

  installSignalHandlers(Boolean(process.stdin.isTTY))

  const ctx: Context = {
    root,
    repoRoot: REPO_ROOT,
    env: process.env,
    runner: new NodeRunner(process.env),
    out: {
      log: (text = '') => void process.stdout.write(`${text}\n`),
      error: (text = '') => void process.stderr.write(`${text}\n`),
      write: (text) => void process.stdout.write(text),
    },
    tty: {
      stdin: Boolean(process.stdin.isTTY),
      stdout: Boolean(process.stdout.isTTY),
      stderr: Boolean(process.stderr.isTTY),
    },
    platform: platform(),
    arch: arch(),
  }

  applyLibDefaults(ctx)

  try {
    const command = await entry.load()
    return await command(ctx, args)
  } catch (error) {
    if (error instanceof Exit) {
      if (error.message) {
        process.stderr.write(`${error.message}\n`)
      }

      return error.code
    }

    process.stderr.write(
      `bin/${name}: ${error instanceof Error ? (error.stack ?? error.message) : String(error)}\n`,
    )
    return 1
  }
}

const code = await main(process.argv.slice(2))

// A command stopped by a signal waits for its cleanup handler, which exits
// the process itself.
await cleanupFinished()
await flush(process.stdout)
await flush(process.stderr)
process.exit(code)
