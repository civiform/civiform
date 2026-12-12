// Native (no Docker) formatters and linters for bin/check.
//
// Each tool is a pinned, checksummed download in the tool cache
// (~/.cache/civiform-tools, CIVIFORM_TOOLS_DIR overrides it), shared by every
// worktree on the machine. A copy on PATH is used only when the pinned
// download isn't available for this platform and its version matches the
// pin. Node packages for prettier and sql-formatter are installed into the
// same cache, keyed by the hash of formatter/package-lock.json. eslint runs
// from each package's own node_modules (server/, browser-test/,
// mock-web-services/) because its config is type-aware and resolves plugins
// from there.
//
// The pins match the civiform/formatter image CI uses. google-java-format is
// pinned in formatter/formatter.Dockerfile and prettier, eslint and
// sql-formatter in formatter/package-lock.json. shfmt and yapf come from
// Alpine packages there, so their pins below were read off the current image
// (`apk info -v`) and must be bumped by hand when the image's base moves.

import {
  chmodSync,
  copyFileSync,
  lstatSync,
  mkdirSync,
  realpathSync,
  renameSync,
  rmSync,
  statSync,
  writeFileSync,
} from 'node:fs'
import {userInfo} from 'node:os'
import {isAbsolute, join, relative, resolve, sep} from 'node:path'

import {withLock} from './lock.ts'
import {javaMajor} from './native.ts'
import {nodeVersion, npmVersion} from './node-tools.ts'
import {toolsDir} from './shared.ts'
import {
  compareBytes,
  fileExists,
  majorVersion,
  readText,
  removeQuietly,
  sha256File,
} from './util.ts'

import type {Context} from './context.ts'

// Keep in sync with formatter/formatter.Dockerfile (JAVA_FORMATTER_URL).
export const GJF_VERSION = '1.37.0'
export const GJF_SHA256 =
  '834b2a0c38cb774953322a84b5ca3f2f40dd3156650b3cd44d3b744345962f7a'
// Alpine shfmt-3.13.1-r3 and py3-yapf-0.43.0-r1 in the formatter image.
export const SHFMT_VERSION = '3.13.1'
export const YAPF_VERSION = '0.43.0'
// Not in CI; only bin/check runs it.
export const SHELLCHECK_VERSION = '0.11.0'
// Keep in sync with server/.scalafmt.conf.
export const SCALAFMT_VERSION = '3.11.5'
export const SCALAFMT_SHA256 =
  '4a29c3651f64fbaf9adcca01c6ac2ba0e8281a3d20e08c12b152582139fae290'

export const YAPF_REQUIREMENTS = [
  `yapf==${YAPF_VERSION} --hash=sha256:224faffbc39c428cb095818cf6ef5511fdab6f7430a10783fdfb292ccf2852ca`,
  'platformdirs==4.14.10 --hash=sha256:07e98f10d92bf06a67da3ed7c0ddaf972b44d2325294e42e63bf7ac56eb98207',
  '',
].join('\n')

const SHFMT_SHA256: Record<string, string> = {
  linux_amd64:
    'fb096c5d1ac6beabbdbaa2874d025badb03ee07929f0c9ff67563ce8c75398b1',
  linux_arm64:
    '32d92acaa5cd8abb29fc49dac123dc412442d5713967819d8af2c29f1b3857c7',
  darwin_amd64:
    '6feedafc72915794163114f512348e2437d080d0047ef8b8fa2ec63b575f12af',
  darwin_arm64:
    '9680526be4a66ea1ffe988ed08af58e1400fe1e4f4aef5bd88b20bb9b3da33f8',
}

const SHELLCHECK_ASSETS: Record<string, {name: string; sha: string}> = {
  linux_amd64: {
    name: 'linux.x86_64',
    sha: '8c3be12b05d5c177a04c29e3c78ce89ac86f1595681cab149b65b97c4e227198',
  },
  linux_arm64: {
    name: 'linux.aarch64',
    sha: '12b331c1d2db6b9eb13cfca64306b1b157a86eb69db83023e261eaa7e7c14588',
  },
  darwin_amd64: {
    name: 'darwin.x86_64',
    sha: '3c89db4edcab7cf1c27bff178882e0f6f27f7afdf54e859fa041fca10febe4c6',
  },
  darwin_arm64: {
    name: 'darwin.aarch64',
    sha: '56affdd8de5527894dca6dc3d7e0a99a873b0f004d7aabc30ae407d3f48b0a79',
  },
}

// The os_arch key used to pick a prebuilt binary, e.g. linux_amd64.
export function platformKey(platform: string, arch: string): string {
  const cpu =
    arch === 'x64' || arch === 'x86_64' || arch === 'amd64'
      ? 'amd64'
      : arch === 'aarch64' || arch === 'arm64'
        ? 'arm64'
        : arch
  return `${platform}_${cpu}`
}

export function shfmtDownload(
  key: string,
): {url: string; sha: string} | undefined {
  const sha = SHFMT_SHA256[key]
  if (!sha) {
    return undefined
  }

  return {
    url: `https://github.com/mvdan/sh/releases/download/v${SHFMT_VERSION}/shfmt_v${SHFMT_VERSION}_${key}`,
    sha,
  }
}

export function shellcheckDownload(
  key: string,
): {url: string; sha: string} | undefined {
  const asset = SHELLCHECK_ASSETS[key]
  if (!asset) {
    return undefined
  }

  return {
    url: `https://github.com/koalaman/shellcheck/releases/download/v${SHELLCHECK_VERSION}/shellcheck-v${SHELLCHECK_VERSION}.${asset.name}.tar.xz`,
    sha: asset.sha,
  }
}

// Only Linux x86_64 has a pinned native scalafmt binary.
export function scalafmtDownload(
  key: string,
): {url: string; sha: string} | undefined {
  if (key !== 'linux_amd64') {
    return undefined
  }

  return {
    url: `https://github.com/scalameta/scalafmt/releases/download/v${SCALAFMT_VERSION}/scalafmt-linux-glibc`,
    sha: SCALAFMT_SHA256,
  }
}

export function gjfUrl(): string {
  return `https://github.com/google/google-java-format/releases/download/v${GJF_VERSION}/google-java-format-${GJF_VERSION}-all-deps.jar`
}

// True if a tool cache directory with these properties is unsafe to
// execute from: not ours, or writable by others. Group write is accepted only for a
// user-private group (named after the user, the umask 002 default on Debian
// and Ubuntu); groupName is only asked for when group write is set.
export function toolsDirProblem(
  stat: {uid: number; mode: number},
  uid: number,
  user: string,
  groupName: () => string,
): boolean {
  if (stat.uid !== uid || (stat.mode & 0o002) !== 0) {
    return true
  }

  return (stat.mode & 0o020) !== 0 && groupName() !== user
}

// Creates the tool cache and refuses to use it if someone else could write
// to it, since everything in it is executed.
export async function initToolsDir(ctx: Context): Promise<boolean> {
  const dir = toolsDir(ctx.env)
  mkdirSync(dir, {recursive: true})

  const stat = statSync(dir)
  const {uid, username} = userInfo()
  let group = ''

  if ((stat.mode & 0o020) !== 0) {
    // stat's flags differ between GNU and BSD; ls -ld output doesn't.
    const ls = await ctx.runner.capture('ls', ['-ld', dir])
    group = ls.stdout.trim().split(/\s+/)[3] ?? ''
  }

  if (toolsDirProblem(stat, uid, username, () => group)) {
    ctx.out.error(`check: ${dir} must be owned by you and writable only by you`)
    return false
  }

  return true
}

// Runs fn holding the tool cache lock, so parallel worktrees and agents don't
// download or install the same tool at once. Every install below also writes
// to a per-process temp path and renames it into place.
export async function withToolsLock<T>(
  ctx: Context,
  fn: () => Promise<T>,
): Promise<T | undefined> {
  if (!(await initToolsDir(ctx))) {
    return undefined
  }

  return withLock(
    join(toolsDir(ctx.env), '.lock'),
    {
      runner: ctx.runner,
      onWait: (owner) =>
        (ctx.out.progress ?? ctx.out.error)(
          `Waiting for the tool cache lock${owner ? ` (pid ${owner})` : ''}...`,
        ),
    },
    fn,
  )
}

// Downloads url to dest if it isn't there yet. Verifies its sha256 on
// download and again on every use.
export async function fetchTool(
  ctx: Context,
  url: string,
  dest: string,
  sha: string,
): Promise<boolean> {
  if (!fileExists(dest)) {
    const part = `${dest}.part.${process.pid}`
    removeQuietly(part)

    if (!(await ctx.runner.download(url, part))) {
      removeQuietly(part)
      ctx.out.error(`check: download failed: ${url}`)
      return false
    }

    // Verify before the rename, so dest only ever holds a verified file.
    if (sha256File(part) !== sha) {
      removeQuietly(part)
      ctx.out.error(`check: checksum mismatch, deleted: ${part} (from ${url})`)
      return false
    }

    renameSync(part, dest)
  }

  if (sha256File(dest) !== sha) {
    removeQuietly(dest)
    ctx.out.error(`check: checksum mismatch, deleted: ${dest} (from ${url})`)
    return false
  }

  return true
}

// The path of a tool on PATH if its --version output contains version.
export async function pathTool(
  ctx: Context,
  cmd: string,
  version: string,
): Promise<string | undefined> {
  const path = ctx.runner.which(cmd)
  if (!path) {
    return undefined
  }

  const result = await ctx.runner.capture(path, ['--version'])
  return result.output.includes(version) ? path : undefined
}

export function currentPlatform(ctx: Context): string {
  return platformKey(ctx.platform, ctx.arch)
}

// The google-java-format jar, downloaded if needed.
export async function gjfJar(ctx: Context): Promise<string | undefined> {
  const jar = join(toolsDir(ctx.env), `google-java-format-${GJF_VERSION}.jar`)
  const ok = await withToolsLock(ctx, () =>
    fetchTool(ctx, gjfUrl(), jar, GJF_SHA256),
  )
  return ok ? jar : undefined
}

// The shfmt binary, downloaded if needed.
export async function shfmt(ctx: Context): Promise<string | undefined> {
  const key = currentPlatform(ctx)
  const download = shfmtDownload(key)

  if (!download) {
    const found = await pathTool(ctx, 'shfmt', `v${SHFMT_VERSION}`)
    if (!found) {
      ctx.out.error(
        `check: no pinned shfmt for ${key}; install shfmt ${SHFMT_VERSION}`,
      )
    }

    return found
  }

  const bin = join(toolsDir(ctx.env), `shfmt-${SHFMT_VERSION}`)
  if (
    !(await withToolsLock(ctx, () =>
      fetchTool(ctx, download.url, bin, download.sha),
    ))
  ) {
    return undefined
  }

  chmodSync(bin, 0o755)
  return bin
}

// Downloads and unpacks shellcheck into dir. Unpacks into a temp dir and
// renames it into place, so a partial unpack is never used. Called under the
// tools lock.
async function installShellcheck(
  ctx: Context,
  download: {url: string; sha: string},
  dir: string,
): Promise<boolean> {
  if (fileExists(join(dir, 'shellcheck'))) {
    return true
  }

  const tarball = `${dir}.tar.xz`
  if (!(await fetchTool(ctx, download.url, tarball, download.sha))) {
    return false
  }

  const tmp = `${dir}.tmp.${process.pid}`
  removeQuietly(tmp)
  mkdirSync(tmp, {recursive: true})

  const code = await ctx.runner.run('tar', [
    '-xJf',
    tarball,
    '-C',
    tmp,
    '--strip-components=1',
  ])
  if (code !== 0 || !fileExists(join(tmp, 'shellcheck'))) {
    removeQuietly(tmp)
    ctx.out.error(`check: could not unpack ${tarball}`)
    return false
  }

  try {
    renameSync(tmp, dir)
  } catch {
    removeQuietly(tmp)
  }

  return true
}

// The shellcheck binary, downloaded if needed.
export async function shellcheck(ctx: Context): Promise<string | undefined> {
  const key = currentPlatform(ctx)
  const download = shellcheckDownload(key)

  if (!download) {
    const found = await pathTool(ctx, 'shellcheck', SHELLCHECK_VERSION)
    if (!found) {
      ctx.out.error(
        `check: no pinned shellcheck for ${key}; install shellcheck ${SHELLCHECK_VERSION}`,
      )
    }

    return found
  }

  const dir = join(toolsDir(ctx.env), `shellcheck-${SHELLCHECK_VERSION}`)
  const ok = await withToolsLock(ctx, () =>
    installShellcheck(ctx, download, dir),
  )
  return ok ? join(dir, 'shellcheck') : undefined
}

// The scalafmt binary, downloaded if needed. Off Linux x86_64 a scalafmt on
// PATH at the pinned version is used.
export async function scalafmt(ctx: Context): Promise<string | undefined> {
  const download = scalafmtDownload(currentPlatform(ctx))
  if (!download) {
    return pathTool(ctx, 'scalafmt', SCALAFMT_VERSION)
  }

  const bin = join(toolsDir(ctx.env), `scalafmt-${SCALAFMT_VERSION}`)
  if (
    !(await withToolsLock(ctx, () =>
      fetchTool(ctx, download.url, bin, download.sha),
    ))
  ) {
    return undefined
  }

  chmodSync(bin, 0o755)
  return bin
}

// Installs yapf into a venv in the tool cache, with pip checking the hash of
// every wheel. A venv hardcodes its own path, so it's built in place and
// marked complete with .installed at the end. Called under the tools lock.
async function installYapf(ctx: Context, venv: string): Promise<boolean> {
  if (fileExists(join(venv, '.installed'))) {
    return true
  }

  // yapf needs tomli only on Python < 3.11, which this hash list doesn't
  // cover.
  const version = await ctx.runner.capture('python3', [
    '-c',
    'import sys; sys.exit(sys.version_info < (3, 11))',
  ])
  if (version.code !== 0) {
    ctx.out.error('check: yapf needs python3 3.11+')
    return false
  }

  removeQuietly(venv)

  const requirements = `${venv}.requirements.${process.pid}.txt`
  writeFileSync(requirements, YAPF_REQUIREMENTS)

  try {
    const created =
      (await ctx.runner.run('python3', ['-m', 'venv', venv])) === 0
    const installed =
      created &&
      (await ctx.runner.run(
        join(venv, 'bin/pip'),
        [
          'install',
          '-q',
          '--disable-pip-version-check',
          '--require-hashes',
          '--only-binary=:all:',
          '-r',
          requirements,
        ],
        {stdout: 'ignore'},
      )) === 0

    if (!installed) {
      removeQuietly(venv)
      ctx.out.error(`check: could not install yapf ${YAPF_VERSION}`)
      return false
    }
  } finally {
    rmSync(requirements, {force: true})
  }

  writeFileSync(join(venv, '.installed'), '')
  return true
}

// The yapf binary, installed if needed, or a yapf on PATH at the pinned
// version.
export async function yapf(ctx: Context): Promise<string | undefined> {
  const venv = join(toolsDir(ctx.env), `yapf-${YAPF_VERSION}`)
  const errors: string[] = []
  const quiet: Context = {
    ...ctx,
    out: {...ctx.out, error: (text = '') => errors.push(text)},
  }

  if (await withToolsLock(quiet, () => installYapf(quiet, venv))) {
    return join(venv, 'bin/yapf')
  }

  const found = await pathTool(ctx, 'yapf', YAPF_VERSION)
  if (found) {
    return found
  }

  for (const error of errors) {
    ctx.out.error(error)
  }

  return undefined
}

// Installs formatter/package*.json into a cache directory through a temp
// dir and a rename. Called under the tools lock.
async function npmInstallFormatter(
  ctx: Context,
  dir: string,
): Promise<boolean> {
  if (fileExists(join(dir, '.installed'))) {
    return true
  }

  const tmp = `${dir}.tmp.${process.pid}`
  removeQuietly(tmp)
  mkdirSync(tmp, {recursive: true})
  copyFileSync(
    join(ctx.root, 'formatter/package.json'),
    join(tmp, 'package.json'),
  )
  copyFileSync(
    join(ctx.root, 'formatter/package-lock.json'),
    join(tmp, 'package-lock.json'),
  )

  const code = await ctx.runner.run(
    'npm',
    ['ci', '--silent', '--no-audit', '--no-fund'],
    {
      cwd: tmp,
      stdin: 'ignore',
      stdout: 'ignore',
    },
  )

  if (code !== 0) {
    removeQuietly(tmp)
    ctx.out.error('check: npm ci of formatter/ packages failed')
    return false
  }

  writeFileSync(join(tmp, '.installed'), '')
  removeQuietly(dir)

  try {
    renameSync(tmp, dir)
  } catch {
    removeQuietly(tmp)
  }

  return true
}

// The node_modules directory holding the formatter/ packages (prettier,
// sql-formatter), installed into the tool cache if needed.
export async function formatterModules(
  ctx: Context,
): Promise<string | undefined> {
  const key = sha256File(join(ctx.root, 'formatter/package-lock.json')).slice(
    0,
    16,
  )
  const dir = join(toolsDir(ctx.env), `formatter-node-${key}`)

  if (!fileExists(join(dir, '.installed'))) {
    if (!(await withToolsLock(ctx, () => npmInstallFormatter(ctx, dir)))) {
      return undefined
    }
  }

  return join(dir, 'node_modules')
}

// The JDK major the formatter image uses, from formatter/formatter.Dockerfile.
export function formatterJdk(dockerfile: string): number | undefined {
  const match = /^FROM eclipse-temurin:(\d+)/m.exec(dockerfile)
  return match ? Number(match[1]) : undefined
}

// Why the native path can't run here, or undefined if it can. Needs the
// formatter image's JDK major or newer (google-java-format parses with the
// running javac), Node 24+ and npm 12+ (the packages set engine-strict).
// Downloads use fetch, so unlike the shell version curl isn't needed.
export function unavailableReason(
  found: {java: boolean; node: boolean; npm: boolean},
  versions: {wantJava?: number; java?: number; node?: number; npm?: number},
): string | undefined {
  for (const tool of ['java', 'node', 'npm'] as const) {
    if (!found[tool]) {
      return `${tool} not on PATH`
    }
  }

  const wantJava = versions.wantJava ?? 25

  if ((versions.java ?? 0) < wantJava) {
    return `java ${versions.java ?? '?'} is older than the formatter image's JDK ${wantJava}`
  }

  if ((versions.node ?? 0) < 24) {
    return `node ${versions.node ?? '?'} is older than 24`
  }

  if ((versions.npm ?? 0) < 12) {
    return `npm ${versions.npm ?? '?'} is older than 12`
  }

  return undefined
}

export async function nativeUnavailableReason(
  ctx: Context,
): Promise<string | undefined> {
  const found = {
    java: Boolean(ctx.runner.which('java')),
    node: Boolean(ctx.runner.which('node')),
    npm: Boolean(ctx.runner.which('npm')),
  }

  if (!found.java || !found.node || !found.npm) {
    return unavailableReason(found, {})
  }

  return unavailableReason(found, {
    wantJava: formatterJdk(
      readText(join(ctx.root, 'formatter/formatter.Dockerfile')) ?? '',
    ),
    java: await javaMajor(ctx),
    node: majorVersion((await nodeVersion(ctx)) ?? ''),
    npm: majorVersion((await npmVersion(ctx)) ?? ''),
  })
}

export async function nativeAvailable(ctx: Context): Promise<boolean> {
  return (await nativeUnavailableReason(ctx)) === undefined
}

// The commit to diff against: the merge base of HEAD and the base ref, so
// commits that landed on main after you branched don't show up as yours.
export async function mergeBase(ctx: Context, ref: string): Promise<string> {
  const result = await ctx.runner.capture('git', ['merge-base', 'HEAD', ref], {
    stderr: 'ignore',
  })
  return result.code === 0 && result.stdout.trim() ? result.stdout.trim() : ref
}

// Regular files (not symlinks: formatters reject or follow them, and the
// target is checked on its own), deduplicated and sorted.
export function existingRegularFiles(root: string, paths: string[]): string[] {
  const unique = [...new Set(paths.filter(Boolean))].sort(compareBytes)

  return unique.filter((path) => {
    try {
      return lstatSync(join(root, path)).isFile()
    } catch {
      return false
    }
  })
}

// Runs a git command that lists paths. A failing git (a missing object, an
// unreadable index) must not look like an empty list, so its stderr comes
// back as the error instead.
export async function gitPaths(
  ctx: Context,
  args: string[],
): Promise<{paths: string[]} | {error: string}> {
  const result = await ctx.runner.capture('git', args, {cwd: ctx.root})
  if (result.code !== 0) {
    const reason = result.stderr.trim() || `exit ${result.code}`
    return {error: `git ${args.join(' ')} failed: ${reason}`}
  }

  return {paths: result.stdout.split('\n').filter(Boolean)}
}

// Changed (tracked, not deleted) and untracked files relative to a commit,
// or git's error when either query failed.
export async function changedFiles(
  ctx: Context,
  base: string,
): Promise<{files: string[]} | {error: string}> {
  const diff = await gitPaths(ctx, [
    'diff',
    '--diff-filter=d',
    '--name-only',
    base,
    '--',
  ])
  if ('error' in diff) {
    return diff
  }

  const untracked = await gitPaths(ctx, [
    'ls-files',
    '--others',
    '--exclude-standard',
  ])
  if ('error' in untracked) {
    return untracked
  }

  return {
    files: existingRegularFiles(ctx.root, [...diff.paths, ...untracked.paths]),
  }
}

// True when a path relative to the checkout leaves it (or is the checkout).
function escapes(path: string): boolean {
  return (
    path === '' ||
    path === '..' ||
    path.startsWith(`..${sep}`) ||
    isAbsolute(path)
  )
}

// An explicit bin/check path, normalized to be relative to the checkout, or
// why it's refused. The formatters rewrite files in place without asking, so
// a path must name a regular file inside the checkout: no "..", absolute or
// symlinked path (in any component) may lead elsewhere, and a symlink itself
// is refused rather than followed.
export function explicitFile(
  root: string,
  path: string,
): {file: string} | {error: string} {
  const refuse = (why: string) => ({error: `${path}: ${why}`})
  const realRoot = realpathSync(root)
  const full = resolve(root, path)
  const lexical = relative(root, full)

  if (escapes(lexical)) {
    return refuse('outside the checkout')
  }

  let stat
  try {
    stat = lstatSync(full)
  } catch {
    return refuse('no such file')
  }

  if (stat.isSymbolicLink()) {
    return refuse('a symlink; name the file it points to')
  }

  if (!stat.isFile()) {
    return refuse('not a regular file')
  }

  // A symlinked directory on the way can still lead out of the checkout.
  const real = relative(realRoot, realpathSync(full))
  if (escapes(real)) {
    return refuse('resolves outside the checkout')
  }

  return {file: lexical.split(sep).join('/')}
}

// The new-side line numbers in `git diff -U0` output.
export function parseChangedLines(diff: string): Set<number> {
  const lines = new Set<number>()

  for (const hunk of diff.matchAll(/^@@ [^ ]+ \+(\d+)(?:,(\d+))? @@/gm)) {
    const start = Number(hunk[1])
    const count = hunk[2] === undefined ? 1 : Number(hunk[2])

    for (let line = start; line < start + count; line++) {
      lines.add(line)
    }
  }

  return lines
}

// The lines of a file that changed relative to a commit, or 'all' for an
// untracked file.
export async function changedLines(
  ctx: Context,
  base: string,
  file: string,
): Promise<Set<number> | 'all'> {
  const tracked = await ctx.runner.capture('git', [
    'ls-files',
    '--error-unmatch',
    '--',
    file,
  ])
  if (tracked.code !== 0) {
    return 'all'
  }

  const diff = await ctx.runner.capture('git', [
    'diff',
    '-U0',
    base,
    '--',
    file,
  ])

  // Without the diff, check every line rather than none.
  return diff.code === 0 ? parseChangedLines(diff.stdout) : 'all'
}
