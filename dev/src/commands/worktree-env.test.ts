import assert from 'node:assert/strict'
import {execFileSync} from 'node:child_process'
import {copyFileSync, existsSync, mkdirSync} from 'node:fs'
import {join} from 'node:path'
import {describe, test} from 'node:test'

import {Exit} from '../lib/context.ts'
import {testContext} from '../lib/testing.ts'
import {
  exportLines,
  shellQuote,
  slotTable,
  summary,
  worktreeEnvCommand,
} from './worktree-env.ts'

const REPO = join(import.meta.dirname, '../../..')

function ctxWithShim() {
  const ctx = testContext()
  mkdirSync(join(ctx.root, 'bin'))
  copyFileSync(
    join(REPO, 'bin/worktree-env'),
    join(ctx.root, 'bin/worktree-env'),
  )
  return ctx
}

describe('worktree-env output', () => {
  test('export lines quote every variable in order', () => {
    const lines = exportLines({
      CIVIFORM_WORKTREE_ROOT: '/r',
      CIVIFORM_WORKTREE_SLOT: '2',
    }).split('\n')

    assert.equal(lines[0], "export CIVIFORM_WORKTREE_ROOT='/r'")
    assert.equal(lines[1], "export CIVIFORM_WORKTREE_SLOT='2'")
    assert.equal(lines.length, 28)
    assert.equal(lines.at(-1), "export CIVIFORM_WORKTREE_COMPUTED=''")
  })

  test('eval of the export lines runs nothing and round-trips every value', () => {
    const dir = testContext().root
    const marker = join(dir, 'pwned')
    const root = `/tmp/wt $(touch ${marker}) \`touch ${marker}\` "q" 'a'\\b $HOME !x ;|&<>*?~{a,b}\nline2`

    const script = `${exportLines({CIVIFORM_WORKTREE_ROOT: root, CIVIFORM_DEV_DB_NAME: "it's"})}
printf '%s\\0' "$CIVIFORM_WORKTREE_ROOT" "$CIVIFORM_DEV_DB_NAME"`
    const output = execFileSync('bash', ['-c', `eval "$(cat)"`], {
      input: script,
      encoding: 'utf8',
    })

    assert.deepEqual(output.split('\0').slice(0, 2), [root, "it's"])
    assert.equal(existsSync(marker), false)
  })

  test('shellQuote escapes single quotes', () => {
    assert.equal(shellQuote("a'b"), "'a'\\''b'")
    assert.equal(shellQuote(''), "''")
  })

  test('slot table pads the slot column', () => {
    assert.equal(
      slotTable('0\t/a\n12\t/b\n'),
      'SLOT   PATH\n0      /a\n12     /b',
    )
  })

  test('summary names the dev URL and shared Postgres', () => {
    const text = summary({
      CIVIFORM_DEV_URL: 'http://localhost:9000',
      CIVIFORM_SHARED_PG_PORT: '54329',
    })
    assert.match(text, /App URL: {8}http:\/\/localhost:9000/)
    assert.match(text, /Postgres: {7}127\.0\.0\.1:54329/)
  })
})

describe('worktree-env command', () => {
  test('prints the summary by default', async () => {
    const ctx = ctxWithShim()

    assert.equal(await worktreeEnvCommand(ctx, []), 0)
    assert.equal(ctx.stdout[0]?.split('\n')[0], `Worktree: ${ctx.root}`)
  })

  test('--export', async () => {
    const ctx = ctxWithShim()
    await worktreeEnvCommand(ctx, ['--export'])
    assert.match(ctx.stdout[0] ?? '', /^export CIVIFORM_WORKTREE_ROOT=/)
  })

  test('--all lists the registry', async () => {
    const ctx = ctxWithShim()
    await worktreeEnvCommand(ctx, ['--all'])
    assert.equal(ctx.stdout[0], `SLOT   PATH\n0      ${ctx.root}`)
  })

  test('--prune says where', async () => {
    const ctx = ctxWithShim()
    await worktreeEnvCommand(ctx, ['--prune'])
    assert.match(
      ctx.stdout[0] ?? '',
      /^Pruned stale worktrees from .*slots\.tsv$/,
    )
  })

  test('--help prints the shim header', async () => {
    const ctx = ctxWithShim()
    await worktreeEnvCommand(ctx, ['--help'])
    assert.match(
      ctx.stdout[0] ?? '',
      /^Print this worktree's deterministic ports/,
    )
  })

  test('rejects unknown options', async () => {
    const ctx = ctxWithShim()

    await assert.rejects(
      worktreeEnvCommand(ctx, ['--nope']),
      (error: unknown) => error instanceof Exit && error.code === 1,
    )
    assert.deepEqual(ctx.stderr, [
      'Unknown option: --nope. See bin/worktree-env --help',
    ])
  })
})
