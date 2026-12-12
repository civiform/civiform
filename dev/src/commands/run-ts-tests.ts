// bin/run-ts-tests: Vitest for server/, natively on the host when Node 24+
// and npm 12+ are available, in the dev image otherwise (always in CI, or
// with TS_TEST_DOCKER=1, or while a container bind-mounts server/).

import {isAbsolute, join, relative, resolve} from 'node:path'

import {Exit, fail} from '../lib/context.ts'
import {project, setProjectName} from '../lib/docker.ts'
import {
  checkoutInContainer,
  ensurePackageModules,
  hasModernNode,
} from '../lib/node-tools.ts'
import {orDefault} from '../lib/util.ts'
import {pullImage} from '../lib/shared.ts'

import type {Context, Env, Tty} from '../lib/context.ts'

// Vitest prints color codes and verbose live progress even without a
// terminal, which clutters logs. Without a terminal, color goes off and the
// reporter defaults to dot unless the caller picked one.
export function outputArgs(
  tty: Tty,
  args: string[],
): {noColor: boolean; extra: string[]} {
  if (tty.stdout) {
    return {noColor: false, extra: []}
  }

  const hasReporter = args.some(
    (arg) => arg === '--reporter' || arg.startsWith('--reporter='),
  )
  return {noColor: true, extra: hasReporter ? [] : ['--reporter=dot']}
}

// The builtin Vitest reporters that print to the terminal (json and junit
// print there too unless --outputFile, which is refused, says otherwise).
export const BUILTIN_REPORTERS = [
  'default',
  'basic',
  'verbose',
  'dot',
  'tap',
  'tap-flat',
  'json',
  'junit',
  'hanging-process',
  'github-actions',
]

// bin/run-ts-tests runs with automatic approval for agents
// (.claude/settings.json), so it takes only arguments that select tests:
// test file paths (or path filters) under server/, -t/--testNamePattern,
// and a builtin --reporter. Anything else Vitest accepts could load code or
// write files outside server/ (--config, --root, --setupFiles, --coverage
// and its output directory, --outputFile, worker --execArgv, ...). Returns
// why args are refused, or undefined if they are fine.
export function refusedArgument(
  serverDir: string,
  args: string[],
): string | undefined {
  for (let index = 0; index < args.length; index++) {
    const arg = args[index] ?? ''
    const eq = arg.indexOf('=')
    const name = arg.startsWith('--') && eq > 0 ? arg.slice(0, eq) : arg
    const inline =
      arg.startsWith('--') && eq > 0 ? arg.slice(eq + 1) : undefined

    if (name === '-t' || name === '--testNamePattern') {
      if (inline === undefined && ++index >= args.length) {
        return `${name} needs a test name pattern`
      }

      continue
    }

    if (name === '--reporter') {
      const value = inline ?? args[++index]
      if (value === undefined || !BUILTIN_REPORTERS.includes(value)) {
        return `--reporter ${value ?? ''} is not one of the builtin reporters (${BUILTIN_REPORTERS.join(', ')})`
      }

      continue
    }

    if (arg.startsWith('-')) {
      return `${arg} is not a test file path, -t/--testNamePattern or --reporter`
    }

    const inside = relative(serverDir, resolve(serverDir, arg))
    if (inside.startsWith('..') || isAbsolute(inside)) {
      return `${arg} is outside server/`
    }
  }

  return undefined
}

// Inside the container: skip npm ci when node_modules already matches the
// lock file, by checksum or by comparing the installed package list.
export const DOCKER_SCRIPT = `
    set -euo pipefail
    readonly checksum_file="node_modules/.package-files.sha256"
    package_checksum="$(cat package.json package-lock.json | sha256sum | cut -d " " -f 1)"

    if [[ "$(cat "\${checksum_file}" 2>/dev/null || true)" != "\${package_checksum}" ]]; then
      # If the image already has matching packages in node_modules/.package-lock.json,
      # record the checksum and skip a redundant npm ci.
      if [[ -f "node_modules/.package-lock.json" ]] && node -e "
        const fs = require(\\"fs\\");
        const a = JSON.parse(fs.readFileSync(\\"package-lock.json\\", \\"utf8\\")).packages || {};
        const b = JSON.parse(fs.readFileSync(\\"node_modules/.package-lock.json\\", \\"utf8\\")).packages || {};
        const ok =
          Object.keys(a).every(k => !k || a[k].optional || (b[k] && b[k].version === a[k].version && b[k].integrity === a[k].integrity)) &&
          Object.keys(b).every(k => !k || (a[k] && b[k].version === a[k].version && b[k].integrity === a[k].integrity));
        process.exit(ok ? 0 : 1);
      "; then
        echo "\${package_checksum}" > "\${checksum_file}"
      else
        npm ci --no-audit --no-fund --quiet
        echo "\${package_checksum}" > "\${checksum_file}"
      fi
    fi

    exec ./node_modules/.bin/vitest run "$@"
  `

export function dockerRunArgs(
  env: Env,
  root: string,
  tty: Tty,
  noColor: boolean,
  image: string,
  projectName: string,
  vitestArgs: string[],
): string[] {
  return [
    'run',
    '--rm',
    ...(tty.stdin && tty.stdout ? ['-it'] : []),
    ...(noColor ? ['-e', 'NO_COLOR=1'] : []),
    '-e',
    `CI=${env.CI ?? ''}`,
    '-e',
    `VITEST_ISOLATE=${env.VITEST_ISOLATE ?? ''}`,
    '-e',
    `VITEST_MAX_WORKERS=${env.VITEST_MAX_WORKERS ?? ''}`,
    `--memory=${orDefault(env.TS_TEST_MEMORY_LIMIT, '1536m')}`,
    '-e',
    `NODE_OPTIONS=${orDefault(env.NODE_OPTIONS, '--max-old-space-size=1024')}`,
    '-v',
    `${root}/server:/usr/src/server`,
    // A persistent node_modules volume keeps the image's preinstalled
    // dependencies across runs without an npm ci every time.
    '-v',
    `${projectName}_node_modules-data:/usr/src/server/node_modules`,
    '--entrypoint',
    '/bin/bash',
    image,
    '-c',
    DOCKER_SCRIPT,
    '_',
    ...vitestArgs,
  ]
}

// Native unless CI or TS_TEST_DOCKER=1, Node/npm are too old, or a Docker
// container bind-mounts server/ (it owns server/node_modules then).
async function canRunNative(ctx: Context): Promise<boolean> {
  if (ctx.env.CI || ctx.env.TS_TEST_DOCKER === '1') {
    return false
  }

  if (!(await hasModernNode(ctx))) {
    return false
  }

  return !(await checkoutInContainer(ctx, 'server'))
}

export async function runTsTests(
  ctx: Context,
  args: string[],
): Promise<number> {
  const refused = refusedArgument(join(ctx.root, 'server'), args)
  if (refused) {
    fail(
      ctx,
      `bin/run-ts-tests: ${refused}. It takes only test file paths under server/, -t/--testNamePattern and a builtin --reporter; run ./node_modules/.bin/vitest in server/ directly for anything else.`,
      2,
    )
  }

  const {noColor, extra} = outputArgs(ctx.tty, args)

  if (await canRunNative(ctx)) {
    if (!(await ensurePackageModules(ctx, 'server'))) {
      throw new Exit(1)
    }

    if (noColor) {
      ctx.env.NO_COLOR = '1'
    }

    ctx.env.NODE_OPTIONS = orDefault(
      ctx.env.NODE_OPTIONS,
      '--max-old-space-size=1024',
    )
    return ctx.runner.run(
      './node_modules/.bin/vitest',
      ['run', ...extra, ...args],
      {cwd: join(ctx.root, 'server')},
    )
  }

  await setProjectName(ctx, 'dev')
  await pullImage(ctx, '--dev')

  let image = 'civiform-dev:latest'
  const inspect = await ctx.runner.capture('docker', [
    'image',
    'inspect',
    image,
  ])
  if (inspect.code !== 0) {
    image = 'civiform/civiform-dev:latest'
  }

  return ctx.runner.run(
    'docker',
    dockerRunArgs(ctx.env, ctx.root, ctx.tty, noColor, image, project(ctx), [
      ...extra,
      ...args,
    ]),
  )
}
