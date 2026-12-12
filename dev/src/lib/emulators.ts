// Cloud emulator selection for the dev and browser-test environments (the
// Node counterpart of bin/lib/emulators.sh), plus helpers both share.

import {Exit} from './context.ts'
import {httpOk} from './daemon.ts'
import {inspect} from './docker.ts'
import {orDefault} from './util.ts'

import type {Context, Env} from './context.ts'

export type Emulator = {
  cloudProvider: 'aws' | 'azure'
  emulator: 'localstack' | 'azurite'
  // The emulator URL on the browser-test ports.
  emulatorUrl: string
  storageServiceName: 's3' | 'azure-blob'
  alreadySetCloudProvider: boolean
}

// The default: Localstack.
export function localstackEmulator(env: Env): Emulator {
  return {
    cloudProvider: 'aws',
    emulator: 'localstack',
    emulatorUrl: `http://localhost:${orDefault(env.CIVIFORM_BROWSER_TEST_LOCALSTACK_PORT, '6645')}`,
    storageServiceName: 's3',
    alreadySetCloudProvider: false,
  }
}

export function azuriteEmulator(env: Env, current: Emulator): Emulator {
  return {
    ...current,
    cloudProvider: 'azure',
    emulator: 'azurite',
    emulatorUrl: `http://localhost:${orDefault(env.CIVIFORM_BROWSER_TEST_AZURITE_PORT, '10000')}`,
    storageServiceName: 'azure-blob',
  }
}

// Thrown by argument parsers: the exit code and what to print where.
export class ParseExit {
  readonly code: number
  readonly stdout: string
  readonly stderr: string

  constructor(code: number, out: {stdout?: string; stderr?: string} = {}) {
    this.code = code
    this.stdout = out.stdout ?? ''
    this.stderr = out.stderr ?? ''
  }
}

// emulators::ensure_only_one_cloud_provider_flag. Its message goes to
// stdout, as the script's echo did.
export function ensureOnlyOneCloudProvider(
  state: Emulator,
  provider: string,
): Emulator {
  if (state.alreadySetCloudProvider) {
    throw new ParseExit(1, {
      stdout: `One cloud provider flag can be set but found both ${state.cloudProvider} and ${provider}`,
    })
  }

  return {...state, alreadySetCloudProvider: true}
}

// Runs a parser, printing a ParseExit's text and ending the command with its
// code.
export function parseOrExit<T>(ctx: Context, parse: () => T): T {
  try {
    return parse()
  } catch (error) {
    if (error instanceof ParseExit) {
      if (error.stdout) {
        ctx.out.log(error.stdout)
      }

      if (error.stderr) {
        ctx.out.error(error.stderr)
      }

      throw new Exit(error.code)
    }

    throw error
  }
}

// Runs bin/<emulator>/wait <url>, hiding its progress without a terminal.
export async function waitForEmulator(
  ctx: Context,
  emulator: string,
  url: string,
): Promise<void> {
  const code = await ctx.runner.run(`bin/${emulator}/wait`, [url], {
    cwd: ctx.root,
    stdout: ctx.tty.stdout ? 'inherit' : 'ignore',
  })

  if (code !== 0) {
    throw new Exit(code)
  }
}

// A detached loop that requests url every 2 seconds for up to 5 minutes and
// stops at the first success, so the server's lazy edit-refresh resources
// load before the developer's first request. The scripts ran this as a
// background curl loop.
export const WARMUP_SCRIPT = `
const url = process.argv[1]
for (let i = 0; i < 150; i++) {
  await new Promise((resolve) => setTimeout(resolve, 2000))
  try {
    const response = await fetch(url, {method: 'HEAD', redirect: 'manual', signal: AbortSignal.timeout(2000)})
    if (response.status < 400) break
  } catch {}
}
`

export function startWarmupLoop(ctx: Context, url: string): void {
  ctx.runner.spawnDetached(
    process.execPath,
    ['--input-type=module', '-e', WARMUP_SCRIPT, url],
    {
      cwd: ctx.root,
      logFile: '/dev/null',
    },
  )
}

// Waits up to 5 minutes for a Docker CiviForm server at url, failing early if
// its container stops. The on* hooks print diagnostics.
export async function waitForDockerServer(
  ctx: Context,
  container: string,
  url: string,
  messages: {
    stopped: string
    timedOut: string
    onStopped?: () => Promise<void>
    onTimeout?: () => Promise<void>
  },
): Promise<void> {
  const deadline = ctx.runner.now() + 300_000

  while (!(await httpOk(ctx, url, {method: 'HEAD'}))) {
    if ((await inspect(ctx, '{{.State.Running}}', container)) !== 'true') {
      ctx.out.error(messages.stopped)
      await messages.onStopped?.()
      throw new Exit(1)
    }

    if (ctx.runner.now() > deadline) {
      ctx.out.error(messages.timedOut)
      await messages.onTimeout?.()
      throw new Exit(1)
    }

    await ctx.runner.sleep(1000)
  }
}
