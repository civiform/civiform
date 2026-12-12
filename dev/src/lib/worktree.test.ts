import assert from 'node:assert/strict'
import {chmodSync, mkdirSync, readFileSync, writeFileSync} from 'node:fs'
import {join} from 'node:path'
import {describe, test} from 'node:test'

import {tempDir, testContext} from './testing.ts'
import {
  assignSlot,
  formatSlots,
  loadEnv,
  parseSlots,
  pruneSlots,
  registeredSlots,
  shortHash,
  slotPort,
  slotsFile,
  worktreeEnv,
  worktreeId,
  WORKTREE_VARS,
} from './worktree.ts'

describe('slot registry', () => {
  test(
    "a checkout that can't be checked keeps its slot; only a missing one loses it",
    {skip: process.getuid?.() === 0 && 'root reads any directory'},
    async () => {
      const ctx = testContext()
      const parent = join(tempDir(), 'locked')
      const unreadable = join(parent, 'checkout')
      mkdirSync(unreadable, {recursive: true})
      mkdirSync(join(ctx.root, '.home'), {recursive: true})
      const file = slotsFile(ctx.env)
      mkdirSync(join(file, '..'), {recursive: true})
      writeFileSync(
        file,
        `1\t${unreadable}\n2\t${join(parent, '..', 'gone')}\n`,
      )
      chmodSync(parent, 0o000)

      try {
        assert.deepEqual(await registeredSlots(ctx), [
          {slot: 1, path: unreadable},
        ])
      } finally {
        chmodSync(parent, 0o755)
      }
    },
  )

  test('parses tab-separated lines and skips junk', () => {
    assert.deepEqual(parseSlots('0\t/a\n\nx\t/b\n2\t/c\n3\n'), [
      {slot: 0, path: '/a'},
      {slot: 2, path: '/c'},
    ])
  })

  test('formats entries back', () => {
    assert.equal(formatSlots([{slot: 1, path: '/x'}]), '1\t/x\n')
  })

  test('finds an existing slot', () => {
    const entries = [{slot: 3, path: '/r'}]
    assert.deepEqual(assignSlot(entries, '/r'), {slot: 3, entries})
  })

  test('gives a new root the lowest free slot', () => {
    const result = assignSlot(
      [
        {slot: 0, path: '/a'},
        {slot: 2, path: '/b'},
      ],
      '/c',
    )

    assert.equal(result.slot, 1)
    assert.deepEqual(result.entries.at(-1), {slot: 1, path: '/c'})
  })

  test('prunes deleted worktrees', () => {
    const entries = [
      {slot: 0, path: '/keep'},
      {slot: 1, path: '/gone'},
    ]

    assert.deepEqual(
      pruneSlots(entries, (path) => path === '/keep'),
      [{slot: 0, path: '/keep'}],
    )
  })
})

describe('worktreeEnv', () => {
  test('slot 0 keeps the classic ports', () => {
    const vars = worktreeEnv(0, '/repo', {})

    assert.equal(vars.CIVIFORM_DEV_HTTP_PORT, '9000')
    assert.equal(vars.CIVIFORM_BROWSER_TEST_HTTP_PORT, '9999')
    assert.equal(vars.CIVIFORM_DEV_VITE_PORT, '5173')
    assert.equal(vars.CIVIFORM_TEST_HTTP_HOST_PORT, '9100')
    assert.equal(vars.CIVIFORM_BROWSER_TEST_OIDC_PORT, '3390')
    assert.equal(vars.CIVIFORM_DEV_URL, 'http://localhost:9000')
  })

  test('slot N gets a 20-port block from 20000', () => {
    const vars = worktreeEnv(3, '/repo', {})

    assert.equal(vars.CIVIFORM_DEV_HTTP_PORT, '20040')
    assert.equal(vars.CIVIFORM_BROWSER_TEST_HTTP_PORT, '20049')
    assert.equal(vars.CIVIFORM_BROWSER_TEST_OIDC_PORT, '20055')
    assert.equal(vars.BUNDLER_DEV_SERVER_URL, 'http://localhost:20042')
  })

  test('names databases after the worktree id', () => {
    const vars = worktreeEnv(1, '/repo', {})
    const id = `wt1_${shortHash('/repo')}`

    assert.equal(vars.CIVIFORM_WORKTREE_ID, id)
    assert.equal(vars.CIVIFORM_DEV_DB_NAME, `cf_${id}_dev`)
    assert.equal(vars.CIVIFORM_BROWSER_TEST_DB_NAME, `cf_${id}_bt`)
    assert.equal(vars.CIVIFORM_UNIT_TEST_DB_PREFIX, `cf_${id}_ut`)
  })

  test('keeps values the caller set, but not empty ones', () => {
    const vars = worktreeEnv(0, '/repo', {
      CIVIFORM_DEV_HTTP_PORT: '1234',
      CIVIFORM_SHARED_PG_PORT: '',
    })

    assert.equal(vars.CIVIFORM_DEV_HTTP_PORT, '1234')
    assert.equal(vars.CIVIFORM_DEV_URL, 'http://localhost:1234')
    assert.equal(vars.CIVIFORM_SHARED_PG_PORT, '54329')
  })

  test('short hash is the first 6 hex chars of sha256', () => {
    // printf '%s' /repo | sha256sum
    assert.equal(shortHash('/repo'), '816fc3')
    assert.equal(worktreeId(2, '/repo'), 'wt2_816fc3')
  })
})

describe('loadEnv', () => {
  test('registers the worktree and exports its variables', async () => {
    const ctx = testContext()
    await loadEnv(ctx)

    assert.equal(ctx.env.CIVIFORM_WORKTREE_SLOT, '0')
    assert.equal(ctx.env.WORKTREE_ENV_LOADED, 'true')
    assert.equal(readFileSync(slotsFile(ctx.env), 'utf8'), `0\t${ctx.root}\n`)
  })

  test('a second worktree gets slot 1 and dead entries are pruned', async () => {
    const first = testContext()
    const other = join(first.root, 'other')
    mkdirSync(other)

    const second = testContext({root: other, env: {HOME: first.env.HOME}})
    await loadEnv(first)
    await loadEnv(second)

    assert.equal(second.env.CIVIFORM_WORKTREE_SLOT, '1')
    assert.equal(second.env.CIVIFORM_DEV_HTTP_PORT, '20000')
  })

  test('CI always uses slot 0 without touching the registry', async () => {
    const ctx = testContext({env: {CI: 'true'}})
    await loadEnv(ctx)

    assert.equal(ctx.env.CIVIFORM_WORKTREE_SLOT, '0')
    assert.throws(() => readFileSync(slotsFile(ctx.env)))
  })

  test('CIVIFORM_WORKTREE_SLOT wins', async () => {
    const ctx = testContext({env: {CIVIFORM_WORKTREE_SLOT: '4'}})
    await loadEnv(ctx)

    assert.equal(ctx.env.CIVIFORM_DEV_HTTP_PORT, '20060')
  })

  test('is a no-op once loaded unless forced', async () => {
    const ctx = testContext({env: {WORKTREE_ENV_LOADED: 'true'}})
    await loadEnv(ctx)
    assert.equal(ctx.env.CIVIFORM_WORKTREE_SLOT, undefined)

    ctx.env.WORKTREE_ENV_FORCE = '1'
    await loadEnv(ctx)
    assert.equal(ctx.env.CIVIFORM_WORKTREE_SLOT, '0')
  })

  test('variables exported for another worktree are discarded, not reused', async () => {
    const a = testContext()
    await loadEnv(a)
    const exported = Object.fromEntries(
      WORKTREE_VARS.map((name) => [name, a.env[name] ?? '']),
    )

    const otherRoot = join(a.root, 'b')
    mkdirSync(otherRoot)
    // A shell that ran eval "$(bin/worktree-env --export)" in a, then cd b.
    const b = testContext({
      root: otherRoot,
      env: {HOME: a.env.HOME, ...exported, WORKTREE_ENV_LOADED: 'true'},
    })
    await loadEnv(b)

    assert.equal(b.env.CIVIFORM_WORKTREE_ROOT, otherRoot)
    assert.equal(b.env.CIVIFORM_WORKTREE_SLOT, '1')
    assert.notEqual(b.env.CIVIFORM_DEV_DB_NAME, a.env.CIVIFORM_DEV_DB_NAME)
    assert.notEqual(
      b.env.CIVIFORM_UNIT_TEST_DB_PREFIX,
      a.env.CIVIFORM_UNIT_TEST_DB_PREFIX,
    )
    assert.equal(b.env.CIVIFORM_DEV_HTTP_PORT, '20000')
    assert.match(b.stderr[0] ?? '', /Ignoring worktree variables exported for/)
  })

  test('variables exported for this worktree are kept', async () => {
    const ctx = testContext()
    ctx.env.CIVIFORM_WORKTREE_ROOT = ctx.root
    ctx.env.CIVIFORM_DEV_DB_NAME = 'mine'
    await loadEnv(ctx)

    assert.equal(ctx.env.CIVIFORM_DEV_DB_NAME, 'mine')
    assert.deepEqual(ctx.stderr, [])
  })
})

describe('shared ports', () => {
  test('stay clear of the ports slot 0 Docker dev publishes', () => {
    const vars = worktreeEnv(0, '/repo', {})

    for (const shared of [
      'CIVIFORM_SHARED_OIDC_PORT',
      'CIVIFORM_SHARED_LOCALSTACK_PORT',
      'CIVIFORM_SHARED_MOCK_PORT',
      'CIVIFORM_SHARED_PG_PORT',
    ]) {
      for (const dev of [
        'CIVIFORM_DEV_OIDC_PORT',
        'CIVIFORM_DEV_LOCALSTACK_PORT',
        'CIVIFORM_DEV_HTTP_PORT',
        'CIVIFORM_DEV_AZURITE_PORT',
        'CIVIFORM_BROWSER_TEST_LOCALSTACK_PORT',
      ]) {
        assert.notEqual(vars[shared], vars[dev], `${shared} vs ${dev}`)
      }
    }
  })

  test('slotPort gives the unoverridden port for a slot', () => {
    assert.equal(slotPort('CIVIFORM_TEST_HTTP_HOST_PORT', 0), '9100')
    assert.equal(slotPort('CIVIFORM_TEST_HTTP_HOST_PORT', 2), '20033')
    assert.equal(slotPort('NOT_A_PORT', 0), undefined)
  })
})
