import assert from 'node:assert/strict'
import {
  chmodSync,
  existsSync,
  mkdirSync,
  readdirSync,
  symlinkSync,
  writeFileSync,
} from 'node:fs'
import {userInfo} from 'node:os'
import {join} from 'node:path'
import {describe, test} from 'node:test'

import {
  GJF_SHA256,
  SCALAFMT_SHA256,
  changedLines,
  existingRegularFiles,
  fetchTool,
  formatterJdk,
  formatterModules,
  initToolsDir,
  mergeBase,
  nativeUnavailableReason,
  parseChangedLines,
  pathTool,
  platformKey,
  scalafmtDownload,
  shellcheck,
  shellcheckDownload,
  shfmt,
  shfmtDownload,
  toolsDirProblem,
  unavailableReason,
} from './check-tools.ts'
import {testContext, writeFiles} from './testing.ts'
import {sha256} from './util.ts'

describe('tool selection', () => {
  test('platform keys', () => {
    assert.equal(platformKey('linux', 'x64'), 'linux_amd64')
    assert.equal(platformKey('darwin', 'arm64'), 'darwin_arm64')
    assert.equal(platformKey('linux', 'riscv64'), 'linux_riscv64')
  })

  test('pinned downloads per platform', () => {
    assert.match(
      shfmtDownload('linux_amd64')?.url ?? '',
      /shfmt_v3\.13\.1_linux_amd64$/,
    )
    assert.equal(shfmtDownload('freebsd_amd64'), undefined)
    assert.match(
      shellcheckDownload('darwin_arm64')?.url ?? '',
      /shellcheck-v0\.11\.0\.darwin\.aarch64\.tar\.xz$/,
    )
    assert.deepEqual(scalafmtDownload('linux_amd64')?.sha, SCALAFMT_SHA256)
    assert.equal(scalafmtDownload('darwin_arm64'), undefined)
    assert.equal(GJF_SHA256.length, 64)
  })

  test('tool dir permissions', () => {
    const user = 'me'
    const noGroup = () => assert.fail('group looked up without group write')

    assert.equal(
      toolsDirProblem({uid: 1, mode: 0o40755}, 1, user, noGroup),
      false,
    )
    assert.equal(
      toolsDirProblem({uid: 2, mode: 0o40755}, 1, user, noGroup),
      true,
    )
    assert.equal(
      toolsDirProblem({uid: 1, mode: 0o40757}, 1, user, noGroup),
      true,
    )
    assert.equal(
      toolsDirProblem({uid: 1, mode: 0o40775}, 1, user, () => 'me'),
      false,
    )
    assert.equal(
      toolsDirProblem({uid: 1, mode: 0o40775}, 1, user, () => 'staff'),
      true,
    )
  })

  test('formatter JDK from the Dockerfile', () => {
    assert.equal(
      formatterJdk('# x\nFROM eclipse-temurin:25.0.5_2-jdk-alpine@sha\n'),
      25,
    )
    assert.equal(formatterJdk('FROM alpine'), undefined)
  })

  test('why native checks are unavailable', () => {
    const all = {java: true, node: true, npm: true}

    assert.equal(
      unavailableReason({...all, node: false}, {}),
      'node not on PATH',
    )
    assert.equal(
      unavailableReason(all, {wantJava: 25, java: 21, node: 24, npm: 12}),
      "java 21 is older than the formatter image's JDK 25",
    )
    assert.equal(
      unavailableReason(all, {wantJava: 25, java: 25, node: 22, npm: 12}),
      'node 22 is older than 24',
    )
    assert.equal(
      unavailableReason(all, {wantJava: 25, java: 25, node: 24, npm: 11}),
      'npm 11 is older than 12',
    )
    assert.equal(
      unavailableReason(all, {wantJava: 25, java: 26, node: 24, npm: 12}),
      undefined,
    )
  })
})

describe('tool cache', () => {
  test('rejects a world-writable cache', async () => {
    const ctx = testContext({env: {}})
    const dir = join(ctx.root, 'tools')
    ctx.env.CIVIFORM_TOOLS_DIR = dir
    mkdirSync(dir)
    chmodSync(dir, 0o777)

    assert.equal(await initToolsDir(ctx), false)
    assert.match(
      ctx.stderr[0] ?? '',
      /must be owned by you and writable only by you/,
    )
  })

  test('group write is fine for a user-private group', async () => {
    const ctx = testContext()
    const dir = join(ctx.root, 'tools')
    ctx.env.CIVIFORM_TOOLS_DIR = dir
    mkdirSync(dir)
    chmodSync(dir, 0o775)
    ctx.runner.on(`ls -ld ${dir}`, {
      stdout: `drwxrwxr-x 2 me ${userInfo().username} 4096 Dec 1 00:00 ${dir}\n`,
    })

    assert.equal(await initToolsDir(ctx), true)
  })

  test('fetchTool downloads once and verifies every use', async () => {
    const ctx = testContext()
    const dest = join(ctx.root, 'tool')
    ctx.runner.onDownload('https://x/tool', 'payload')

    assert.equal(
      await fetchTool(ctx, 'https://x/tool', dest, sha256('payload')),
      true,
    )
    assert.equal(
      await fetchTool(ctx, 'https://x/other', dest, sha256('payload')),
      true,
    )

    writeFileSync(dest, 'tampered')
    assert.equal(
      await fetchTool(ctx, 'https://x/tool', dest, sha256('payload')),
      false,
    )
    assert.equal(existsSync(dest), false)
    assert.match(ctx.stderr.at(-1) ?? '', /checksum mismatch, deleted/)
  })

  test('fetchTool never puts an unverified download in place', async () => {
    const ctx = testContext()
    const dest = join(ctx.root, 'tool')
    ctx.runner.onDownload('https://x/tool', 'evil')

    assert.equal(
      await fetchTool(ctx, 'https://x/tool', dest, sha256('payload')),
      false,
    )
    assert.equal(existsSync(dest), false)
    assert.deepEqual(
      readdirSync(ctx.root).filter((name) => name.startsWith('tool')),
      [],
    )
    assert.match(
      ctx.stderr.at(-1) ?? '',
      /checksum mismatch, deleted: .*tool\.part\./,
    )
  })

  test('fetchTool reports a failed download', async () => {
    const ctx = testContext()

    assert.equal(
      await fetchTool(ctx, 'https://x/missing', join(ctx.root, 't'), 'abc'),
      false,
    )
    assert.deepEqual(ctx.stderr, ['check: download failed: https://x/missing'])
  })

  test('pathTool needs the pinned version', async () => {
    const ctx = testContext()
    ctx.runner.on('/usr/bin/shfmt --version', {stdout: 'v3.13.1\n'})
    ctx.runner.on('/usr/bin/yapf --version', {stdout: 'yapf 0.40.0\n'})

    assert.equal(await pathTool(ctx, 'shfmt', 'v3.13.1'), '/usr/bin/shfmt')
    assert.equal(await pathTool(ctx, 'yapf', '0.43.0'), undefined)
  })

  test('shfmt off the pinned platforms comes from PATH or fails', async () => {
    const ctx = testContext({platform: 'freebsd'})
    ctx.runner.on('/usr/bin/shfmt --version', {stdout: 'v3.0.0'})

    assert.equal(await shfmt(ctx), undefined)
    assert.deepEqual(ctx.stderr, [
      'check: no pinned shfmt for freebsd_amd64; install shfmt 3.13.1',
    ])
  })

  test('shellcheck is used from the cache once unpacked, and a failed download is reported', async () => {
    const ctx = testContext({platform: 'linux', arch: 'x64'})
    const tools = join(ctx.root, 'tools')
    ctx.env.CIVIFORM_TOOLS_DIR = tools
    mkdirSync(tools)
    chmodSync(tools, 0o755)

    assert.equal(await shellcheck(ctx), undefined)
    assert.match(
      ctx.stderr.join('\n'),
      /download failed: .*shellcheck-v0\.11\.0\.linux\.x86_64\.tar\.xz/,
    )

    writeFiles(tools, {'shellcheck-0.11.0/shellcheck': ''})
    assert.equal(
      await shellcheck(ctx),
      join(tools, 'shellcheck-0.11.0/shellcheck'),
    )
    assert.deepEqual(ctx.runner.lineList(), [])
  })

  test('formatter modules install with npm ci under the lock', async () => {
    const ctx = testContext()
    const tools = join(ctx.root, 'tools')
    ctx.env.CIVIFORM_TOOLS_DIR = tools
    mkdirSync(tools)
    chmodSync(tools, 0o755)
    writeFiles(ctx.root, {
      'formatter/package.json': '{}',
      'formatter/package-lock.json': '{"lock":1}',
    })

    const modules = await formatterModules(ctx)
    const key = sha256('{"lock":1}').slice(0, 16)

    assert.equal(modules, join(tools, `formatter-node-${key}`, 'node_modules'))
    assert.deepEqual(ctx.runner.lineList(), [
      'npm ci --silent --no-audit --no-fund',
    ])
    assert.equal(
      existsSync(join(tools, `formatter-node-${key}`, '.installed')),
      true,
    )

    await formatterModules(ctx)
    assert.equal(ctx.runner.calls.length, 1)
  })

  test('a failed npm ci leaves nothing behind', async () => {
    const ctx = testContext()
    const tools = join(ctx.root, 'tools')
    ctx.env.CIVIFORM_TOOLS_DIR = tools
    mkdirSync(tools)
    chmodSync(tools, 0o755)
    writeFiles(ctx.root, {
      'formatter/package.json': '{}',
      'formatter/package-lock.json': '{}',
    })
    ctx.runner.on('npm ci', {code: 1})

    assert.equal(await formatterModules(ctx), undefined)
    assert.deepEqual(ctx.stderr, [
      'check: npm ci of formatter/ packages failed',
    ])
  })
})

describe('native availability', () => {
  test('checks the JDK against the formatter image', async () => {
    const ctx = testContext()
    writeFiles(ctx.root, {
      'formatter/formatter.Dockerfile': 'FROM eclipse-temurin:25.0.5-jdk\n',
    })
    ctx.runner.on('java -version', {
      stderr: 'openjdk version "21.0.2" 2024-01-16\n',
    })
    ctx.runner.on('node -v', {stdout: 'v24.1.0\n'})
    ctx.runner.on('npm -v', {stdout: '12.0.0\n'})

    assert.equal(
      await nativeUnavailableReason(ctx),
      "java 21 is older than the formatter image's JDK 25",
    )
  })

  test('missing tools come first', async () => {
    const ctx = testContext()
    ctx.runner.missing.add('java')

    assert.equal(await nativeUnavailableReason(ctx), 'java not on PATH')
  })
})

describe('changed files', () => {
  test('parses -U0 hunks into new-side line numbers', () => {
    const diff = [
      '@@ -1,0 +2,3 @@',
      '+a',
      '@@ -10 +14 @@',
      '@@ -20,2 +30,0 @@',
    ].join('\n')
    assert.deepEqual([...parseChangedLines(diff)], [2, 3, 4, 14])
  })

  test('keeps regular files, deduplicated and sorted, without symlinks', () => {
    const ctx = testContext()
    writeFiles(ctx.root, {'b.txt': '', 'a.txt': ''})
    symlinkSync('a.txt', join(ctx.root, 'link.txt'))

    assert.deepEqual(
      existingRegularFiles(ctx.root, [
        'b.txt',
        'a.txt',
        'b.txt',
        'gone.txt',
        'link.txt',
        '',
      ]),
      ['a.txt', 'b.txt'],
    )
  })

  test('untracked files count as all lines changed', async () => {
    const ctx = testContext()
    ctx.runner.on('git ls-files --error-unmatch', {code: 1})

    assert.equal(await changedLines(ctx, 'base', 'new.sh'), 'all')
  })

  test('tracked files use git diff -U0', async () => {
    const ctx = testContext()
    ctx.runner.on('git diff -U0 base -- x.sh', {stdout: '@@ -1 +5,2 @@\n'})

    assert.deepEqual(
      [...((await changedLines(ctx, 'base', 'x.sh')) as Set<number>)],
      [5, 6],
    )
  })

  test('a failing diff of a tracked file checks every line, not none', async () => {
    const ctx = testContext()
    ctx.runner.on('git diff -U0 base -- x.sh', {code: 128})

    assert.equal(await changedLines(ctx, 'base', 'x.sh'), 'all')
  })

  test('merge base falls back to the ref', async () => {
    const ctx = testContext()
    ctx.runner.on('git merge-base HEAD origin/main', {code: 1})

    assert.equal(await mergeBase(ctx, 'origin/main'), 'origin/main')

    ctx.runner.on('git merge-base HEAD main', {stdout: 'abc123\n'})
    assert.equal(await mergeBase(ctx, 'main'), 'abc123')
  })
})
