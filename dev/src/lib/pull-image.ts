// Pulls the dev environment images from Docker Hub and tags them locally,
// for the Node commands. bin/pull-image does the same for the scripts. This
// one also skips images already present when stdin isn't a terminal (or with
// --if-missing / PULL_IF_MISSING), so agent and CI-like runs don't re-pull.

import {fail} from './context.ts'
import {isTrue} from './util.ts'

import type {Command, Context} from './context.ts'

// Flag -> [remote image without :latest, local tag]
export const IMAGES: Record<string, [string, string]> = {
  '--dev': ['civiform/civiform-dev', 'civiform-dev'],
  '--oidc-provider': ['civiform/oidc-provider', 'civiform-oidc-provider'],
  '--formatter': ['civiform/formatter', 'civiform-formatter'],
  '--browser-tests': [
    'civiform/civiform-browser-test',
    'civiform-browser-test',
  ],
  '--mock-web-services': [
    'civiform/mock-web-services',
    'civiform-mock-web-services',
  ],
}

// The order --all pulls them in.
const ALL = [
  '--dev',
  '--oidc-provider',
  '--formatter',
  '--browser-tests',
  '--mock-web-services',
]

export const HELP = `
Update all images

  --all                 All Images

Update one or more specific images

  --browser-tests       CiviForm Browser Test
  --dev                 CiviForm Development
  --formatter           CiviForm Formatter
  --mock-web-services   CiviForm Mock Web Services
  --oidc-provider       CiviForm OIDC Provider

Behavior flags

  --if-missing          Skip pulling images already present locally (default when non-interactive)
  --force               Always pull from registry even when non-interactive

`

export type PullPlan = {help: boolean; ifMissing: boolean; targets: string[]}

// Parses the flags. Throws the unknown flag's message.
export function parsePullArgs(
  args: string[],
  env: Record<string, string | undefined>,
  stdinTty: boolean,
): PullPlan {
  let ifMissing = isTrue(env.PULL_IF_MISSING)
  let force = isTrue(env.FORCE_PULL)

  if (!stdinTty && !force) {
    ifMissing = true
  }

  const targets: string[] = []

  // Like `while [[ "${1:-}" != "" ]]`: an empty argument ends the flags.
  for (const arg of args) {
    if (arg === '') {
      break
    }

    if (arg === '--if-missing') {
      ifMissing = true
    } else if (arg === '--force') {
      force = true
      ifMissing = false
    } else if (arg === '--all' || arg in IMAGES) {
      targets.push(arg)
    } else if (arg === '--help') {
      return {help: true, ifMissing, targets}
    } else {
      throw new Error(`Unexpected flag value ${arg}`)
    }
  }

  return {
    help: false,
    ifMissing,
    targets: targets.length > 0 ? targets : ['--all'],
  }
}

async function quiet(ctx: Context, args: string[]): Promise<boolean> {
  return (
    (await ctx.runner.run('docker', args, {
      stdout: 'ignore',
      stderr: 'ignore',
    })) === 0
  )
}

// Pulls remote:latest and tags it locally, or with ifMissing skips images
// that are already there (tagging the remote name locally if only it is).
// Resolves with the first failing exit code, or 0.
export async function pullOne(
  ctx: Context,
  remote: string,
  localTag: string,
  ifMissing: boolean,
): Promise<number> {
  if (ifMissing) {
    if (await quiet(ctx, ['image', 'inspect', `${localTag}:latest`])) {
      return 0
    }

    if (await quiet(ctx, ['image', 'inspect', `${remote}:latest`])) {
      return ctx.runner.run('docker', ['tag', `${remote}:latest`, localTag])
    }
  }

  const pull = await ctx.runner.run('docker', [
    'pull',
    ...(ctx.tty.stdout ? [] : ['--quiet']),
    `${remote}:latest`,
  ])
  if (pull !== 0) {
    return pull
  }

  return ctx.runner.run('docker', ['tag', `${remote}:latest`, localTag])
}

export const pullImages: Command = async (ctx, args) => {
  if (isTrue(ctx.env.USE_LOCAL_CIVIFORM)) {
    if (ctx.tty.stdout) {
      ctx.out.log('Using local civiform and dependency docker images')
    }

    return 0
  }

  if (ctx.env.CI) {
    return 0
  }

  let plan: PullPlan
  try {
    plan = parsePullArgs(args, ctx.env, ctx.tty.stdin)
  } catch (error) {
    fail(ctx, (error as Error).message)
  }

  if (plan.help) {
    ctx.out.write(HELP)
    return 0
  }

  if (!plan.ifMissing && ctx.tty.stdout) {
    ctx.out.log(
      "Making sure we're up to date with the latest dev...  set environment variable USE_LOCAL_CIVIFORM=1 / CI=true to skip",
    )
  }

  for (const target of plan.targets) {
    if (target === '--all') {
      // In parallel; the exit code is the last failure's.
      const codes = await Promise.all(
        ALL.map((flag) =>
          pullOne(ctx, ...(IMAGES[flag] as [string, string]), plan.ifMissing),
        ),
      )
      const failed = codes.filter((code) => code !== 0).at(-1)

      if (failed !== undefined) {
        return failed
      }
    } else {
      const code = await pullOne(
        ctx,
        ...(IMAGES[target] as [string, string]),
        plan.ifMissing,
      )
      if (code !== 0) {
        return code
      }
    }
  }

  return 0
}
