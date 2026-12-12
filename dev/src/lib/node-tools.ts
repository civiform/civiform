// Host Node/npm checks and per-package node_modules installs.

import {
  accessSync,
  constants,
  readFileSync,
  realpathSync,
  rmdirSync,
} from 'node:fs'
import {dirname, join} from 'node:path'

import {withLock} from './lock.ts'
import {fileExists, isTrue, majorVersion, newerThan} from './util.ts'

import type {Context} from './context.ts'

// The npm version on PATH. Reads npm's package.json next to the resolved
// npm-cli.js when it can (instant) and falls back to `npm -v` (about 150 ms).
export async function npmVersion(ctx: Context): Promise<string | undefined> {
  const npm = ctx.runner.which('npm')
  if (!npm) {
    return undefined
  }

  try {
    const pkg = JSON.parse(
      readFileSync(
        join(dirname(realpathSync(npm)), '..', 'package.json'),
        'utf8',
      ),
    ) as {
      name?: string
      version?: string
    }

    if (pkg.name === 'npm' && pkg.version) {
      return pkg.version
    }
  } catch {
    // Not a standard npm layout; ask npm.
  }

  const result = await ctx.runner.capture('npm', ['-v'])
  return result.code === 0 ? result.stdout.trim() : undefined
}

// The node version on PATH, from `node -v` (about 15 ms).
export async function nodeVersion(ctx: Context): Promise<string | undefined> {
  if (!ctx.runner.which('node')) {
    return undefined
  }

  const result = await ctx.runner.capture('node', ['-v'])
  return result.code === 0 ? result.stdout.trim() : undefined
}

// True if Node >= 24 and npm >= 12 are on PATH.
export async function hasModernNode(ctx: Context): Promise<boolean> {
  const node = majorVersion((await nodeVersion(ctx)) ?? '') ?? 0
  if (node < 24) {
    return false
  }

  const npm = majorVersion((await npmVersion(ctx)) ?? '') ?? 0
  return npm >= 12
}

// True if Node >= 24 and npm >= 12 are on PATH and CIVIFORM_SHARED_DOCKER
// doesn't force the Docker versions of the shared services.
export async function canRunNativeNode(ctx: Context): Promise<boolean> {
  if (isTrue(ctx.env.CIVIFORM_SHARED_DOCKER)) {
    return false
  }

  return hasModernNode(ctx)
}

function escapeRegExp(text: string): string {
  return text.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
}

// The pattern for mount sources inside the checkout, or inside one package
// of it.
export function mountPattern(root: string, pkg?: string): RegExp {
  const base = escapeRegExp(root)
  return pkg
    ? new RegExp(`^${base}(/${escapeRegExp(pkg)}(/|$)|$)`)
    : new RegExp(`^${base}(/|$)`)
}

// True if a running container bind-mounts this checkout (or one package of
// it). Dev and browser-test containers mount ./server and keep their own
// node_modules volume at server/node_modules, so the host must not touch
// that directory while one is up.
export async function checkoutInContainer(
  ctx: Context,
  pkg?: string,
): Promise<boolean> {
  if (!ctx.runner.which('docker')) {
    return false
  }

  const ps = await ctx.runner.capture('docker', ['ps', '-q'], {
    stderr: 'ignore',
  })
  const ids = ps.stdout.split(/\s+/).filter(Boolean)
  if (ps.code !== 0 || ids.length === 0) {
    return false
  }

  const mounts = await ctx.runner.capture(
    'docker',
    ['inspect', '-f', '{{range .Mounts}}{{println .Source}}{{end}}', ...ids],
    {stderr: 'ignore'},
  )

  const pattern = mountPattern(ctx.root, pkg)
  return mounts.stdout.split('\n').some((line) => pattern.test(line))
}

function writable(path: string): boolean {
  try {
    accessSync(path, constants.W_OK)
    return true
  } catch {
    return false
  }
}

// Makes sure a package's node_modules is installed and current with its
// package-lock.json, running npm ci if not. Prints why and returns false if
// it can't.
export async function ensurePackageModules(
  ctx: Context,
  pkg: string,
): Promise<boolean> {
  if (modulesCurrent(ctx, pkg)) {
    return true
  }

  // One npm ci per package at a time in this checkout: bin/check, the
  // launchers and run-ts-tests may all find the same stale node_modules.
  return withLock(
    join(ctx.root, `server/project/target/fast/npm-ci-${pkg}.lock`),
    {
      runner: ctx.runner,
      onWait: (owner) =>
        (ctx.out.progress ?? ctx.out.error)(
          `Waiting for another npm ci in ${pkg}/${owner ? ` (pid ${owner})` : ''}...`,
        ),
    },
    () => installPackageModules(ctx, pkg),
  )
}

function modulesCurrent(ctx: Context, pkg: string): boolean {
  const dir = join(ctx.root, pkg)
  const marker = join(dir, 'node_modules', '.package-lock.json')

  return (
    fileExists(marker) && !newerThan(join(dir, 'package-lock.json'), marker)
  )
}

async function installPackageModules(
  ctx: Context,
  pkg: string,
): Promise<boolean> {
  const dir = join(ctx.root, pkg)
  const modules = join(dir, 'node_modules')

  // Another holder of the lock may have just installed them.
  if (modulesCurrent(ctx, pkg)) {
    return true
  }

  if (await checkoutInContainer(ctx, pkg)) {
    ctx.out.error(
      `check: can't eslint ${pkg}/: its node_modules is missing or stale on the host and ` +
        'a running container mounts this checkout. Stop it (bin/stop-dev, bin/remove-browser-test-env) ' +
        'or run bin/fmt, which formats in Docker.',
    )
    return false
  }

  // Docker runs of bin/fmt leave an empty root-owned node_modules mount
  // point. No container is using it (checked above), and removing an empty
  // directory only needs write access to its parent.
  if (fileExists(modules) && !writable(modules)) {
    try {
      rmdirSync(modules)
    } catch {
      // Not empty; reported below.
    }
  }

  if (fileExists(modules) && !writable(modules)) {
    ctx.out.error(
      `check: ${pkg}/node_modules is stale and not writable (created by Docker?). ` +
        `Remove it, e.g.: docker run --rm -v "$PWD/${pkg}:/p" alpine rm -rf /p/node_modules`,
    )
    return false
  }

  const code = await ctx.runner.run(
    'npm',
    ['ci', '--silent', '--no-audit', '--no-fund'],
    {
      cwd: dir,
      stdin: 'ignore',
      stdout: 'ignore',
    },
  )

  if (code !== 0) {
    ctx.out.error(`check: npm ci failed in ${pkg}`)
    return false
  }

  return true
}
