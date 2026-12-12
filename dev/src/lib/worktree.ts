// Deterministic per-worktree slot, port block, and database naming.
//
// Each worktree gets a persistent integer slot in a shared registry under
// ~/.cache/civiform-worktrees/slots.tsv (override with
// CIVIFORM_WORKTREE_REGISTRY_DIR). Slot 0 keeps the classic CiviForm ports
// (9000, 9999, 5173, ...) so a single checkout and CI behave identically to
// before. Slots 1, 2, ... each get a 20-port block starting at 20000
// (20000-20019, 20020-20039, ...), well below Linux's ephemeral port range
// (32768-60999), so any number of worktrees can run dev and browser-test
// servers at the same time with no port collisions.

import {join} from 'node:path'

import {withLock} from './lock.ts'
import {
  cacheHome,
  checkoutGone,
  isTrue,
  orDefault,
  readText,
  sha256,
  writeAtomic,
} from './util.ts'

import type {Context, Env} from './context.ts'

export type SlotEntry = {slot: number; path: string}

export function registryDir(env: Env): string {
  return orDefault(
    env.CIVIFORM_WORKTREE_REGISTRY_DIR,
    join(cacheHome(env), 'civiform-worktrees'),
  )
}

export function slotsFile(env: Env): string {
  return join(registryDir(env), 'slots.tsv')
}

// The first 6 hex characters of the sha256 of the path.
export function shortHash(text: string): string {
  return sha256(text).slice(0, 6)
}

export function worktreeId(slot: number, root: string): string {
  return `wt${slot}_${shortHash(root)}`
}

export function parseSlots(text: string): SlotEntry[] {
  const entries: SlotEntry[] = []

  for (const line of text.split('\n')) {
    const [slot, path] = line.split('\t')
    if (slot && path && /^\d+$/.test(slot)) {
      entries.push({slot: Number(slot), path})
    }
  }

  return entries
}

export function formatSlots(entries: SlotEntry[]): string {
  return entries.map((entry) => `${entry.slot}\t${entry.path}\n`).join('')
}

// A registered checkout keeps its slot unless its directory is provably
// gone (see checkoutGone): an unreadable one may come back.
function stillThere(path: string): boolean {
  return checkoutGone(path) !== true
}

// Keeps the entries whose worktree directory still exists.
export function pruneSlots(
  entries: SlotEntry[],
  exists: (path: string) => boolean,
): SlotEntry[] {
  return entries.filter((entry) => exists(entry.path))
}

// Finds root's slot, or gives it the lowest free one.
export function assignSlot(
  entries: SlotEntry[],
  root: string,
): {slot: number; entries: SlotEntry[]} {
  const existing = entries.find((entry) => entry.path === root)
  if (existing) {
    return {slot: existing.slot, entries}
  }

  const used = new Set(entries.map((entry) => entry.slot))
  let slot = 0
  while (used.has(slot)) {
    slot++
  }

  return {slot, entries: [...entries, {slot, path: root}]}
}

function lockOptions(ctx: Context) {
  return {
    runner: ctx.runner,
    onWait: (owner: number | undefined) =>
      ctx.out.error(
        `Waiting for the worktree registry lock${owner ? ` (pid ${owner})` : ''}...`,
      ),
  }
}

function readSlots(env: Env): SlotEntry[] {
  return parseSlots(readText(slotsFile(env)) ?? '')
}

// Removes deleted worktrees from the registry.
export async function pruneRegistry(ctx: Context): Promise<void> {
  const file = slotsFile(ctx.env)

  await withLock(
    join(registryDir(ctx.env), '.lock'),
    lockOptions(ctx),
    async () => {
      const before = readText(file)
      if (before === undefined) {
        return
      }

      writeAtomic(file, formatSlots(pruneSlots(parseSlots(before), stillThere)))
    },
  )
}

export async function registeredSlots(ctx: Context): Promise<SlotEntry[]> {
  await pruneRegistry(ctx)
  return readSlots(ctx.env)
}

// The slot for the current worktree. CIVIFORM_WORKTREE_SLOT wins; CI always
// gets 0 so it keeps the classic ports without touching the host cache.
export async function resolveSlot(ctx: Context): Promise<number> {
  const forced = ctx.env.CIVIFORM_WORKTREE_SLOT
  if (forced !== undefined && forced !== '') {
    return Number.parseInt(forced, 10) || 0
  }

  if (isTrue(ctx.env.CI)) {
    return 0
  }

  const file = slotsFile(ctx.env)

  return withLock(
    join(registryDir(ctx.env), '.lock'),
    lockOptions(ctx),
    async () => {
      const entries = pruneSlots(readSlots(ctx.env), stillThere)
      const result = assignSlot(entries, ctx.root)
      writeAtomic(file, formatSlots(result.entries))
      return result.slot
    },
  )
}

// Every per-worktree variable, in the order bin/worktree-env --export prints
// them.
export const WORKTREE_VARS = [
  'CIVIFORM_WORKTREE_ROOT',
  'CIVIFORM_WORKTREE_SLOT',
  'CIVIFORM_WORKTREE_ID',
  'CIVIFORM_DEV_HTTP_PORT',
  'CIVIFORM_DEV_DEBUG_PORT',
  'CIVIFORM_DEV_VITE_PORT',
  'CIVIFORM_DEV_JMX_PORT',
  'CIVIFORM_DEV_OIDC_PORT',
  'CIVIFORM_DEV_LOCALSTACK_PORT',
  'CIVIFORM_DEV_AZURITE_PORT',
  'CIVIFORM_BROWSER_TEST_HTTP_PORT',
  'CIVIFORM_BROWSER_TEST_DEBUG_PORT',
  'CIVIFORM_BROWSER_TEST_LOCALSTACK_PORT',
  'CIVIFORM_BROWSER_TEST_AZURITE_PORT',
  'CIVIFORM_BROWSER_TEST_OIDC_PORT',
  'CIVIFORM_TEST_HTTP_HOST_PORT',
  'CIVIFORM_TEST_DEBUG_HOST_PORT',
  'CIVIFORM_SHARED_PG_PORT',
  'CIVIFORM_SHARED_OIDC_PORT',
  'CIVIFORM_SHARED_MOCK_PORT',
  'CIVIFORM_SHARED_LOCALSTACK_PORT',
  'CIVIFORM_DEV_DB_NAME',
  'CIVIFORM_BROWSER_TEST_DB_NAME',
  'CIVIFORM_UNIT_TEST_DB_PREFIX',
  'CIVIFORM_DEV_URL',
  'CIVIFORM_BROWSER_TEST_URL',
  'BUNDLER_DEV_SERVER_URL',
  'CIVIFORM_WORKTREE_COMPUTED',
] as const

// [name, slot 0 port, offset in the slot's 20-port block]
const PORTS: [string, number, number][] = [
  ['CIVIFORM_DEV_HTTP_PORT', 9000, 0],
  ['CIVIFORM_DEV_DEBUG_PORT', 8457, 1],
  ['CIVIFORM_DEV_VITE_PORT', 5173, 2],
  ['CIVIFORM_DEV_JMX_PORT', 50000, 3],
  ['CIVIFORM_DEV_OIDC_PORT', 3390, 4],
  ['CIVIFORM_DEV_LOCALSTACK_PORT', 4566, 5],
  ['CIVIFORM_DEV_AZURITE_PORT', 10000, 6],
  ['CIVIFORM_BROWSER_TEST_HTTP_PORT', 9999, 9],
  ['CIVIFORM_BROWSER_TEST_DEBUG_PORT', 9457, 10],
  ['CIVIFORM_BROWSER_TEST_LOCALSTACK_PORT', 6645, 11],
  ['CIVIFORM_BROWSER_TEST_AZURITE_PORT', 10000, 12],
  ['CIVIFORM_TEST_HTTP_HOST_PORT', 9100, 13],
  ['CIVIFORM_TEST_DEBUG_HOST_PORT', 8459, 14],
  ['CIVIFORM_BROWSER_TEST_OIDC_PORT', 3390, 15],
]

export const SHARED_PORTS = {
  CIVIFORM_SHARED_PG_PORT: '54329',
  CIVIFORM_SHARED_OIDC_PORT: '3391',
  CIVIFORM_SHARED_MOCK_PORT: '8000',
  CIVIFORM_SHARED_LOCALSTACK_PORT: '4567',
}

// The port a slot gets for a per-worktree port variable, before any
// override from the environment.
export function slotPort(name: string, slot: number): string | undefined {
  const entry = PORTS.find(([port]) => port === name)
  if (!entry) {
    return undefined
  }

  return String(slot === 0 ? entry[1] : 20000 + (slot - 1) * 20 + entry[2])
}

// The per-worktree variables for a slot. Values already set in env (and
// non-empty) win, except the root, slot, id and derived URLs, which the
// scripts always recomputed.
export function worktreeEnv(
  slot: number,
  root: string,
  env: Env,
): Record<string, string> {
  const vars: Record<string, string> = {}
  const keep = (name: string, value: string): string =>
    (vars[name] = orDefault(env[name], value))

  vars.CIVIFORM_WORKTREE_ROOT = root
  vars.CIVIFORM_WORKTREE_SLOT = String(slot)
  vars.CIVIFORM_WORKTREE_ID = worktreeId(slot, root)

  // Which ports loadEnv filled in from the slot rather than the caller
  // choosing them. A caller may choose a slot's default port on purpose (say
  // CIVIFORM_TEST_HTTP_HOST_PORT=9100 in slot 0), so the value alone can't
  // tell; setUnitTestHostPorts probes only the computed ones. Names computed
  // by an earlier loadEnv stay computed while they still hold the default.
  const before = new Set((env.CIVIFORM_WORKTREE_COMPUTED ?? '').split(' '))
  const computed: string[] = []

  for (const [name] of PORTS) {
    const fallback = slotPort(name, slot) ?? ''
    if (!env[name] || (before.has(name) && env[name] === fallback)) {
      computed.push(name)
    }

    keep(name, fallback)
  }

  vars.CIVIFORM_WORKTREE_COMPUTED = computed.join(' ')

  // Shared deduplicated infrastructure ports (one instance for all
  // worktrees). dev-oidc and Localstack stay off 3390 and 4566, which slot
  // 0's Docker dev stack publishes, so bin/run-dev --docker still starts
  // while the shared services run.
  for (const [name, port] of Object.entries(SHARED_PORTS)) {
    keep(name, port)
  }

  // Per-worktree database names inside the shared Postgres instance.
  const id = vars.CIVIFORM_WORKTREE_ID
  keep('CIVIFORM_DEV_DB_NAME', `cf_${id}_dev`)
  keep('CIVIFORM_BROWSER_TEST_DB_NAME', `cf_${id}_bt`)
  keep('CIVIFORM_UNIT_TEST_DB_PREFIX', `cf_${id}_ut`)

  vars.CIVIFORM_DEV_URL = `http://localhost:${vars.CIVIFORM_DEV_HTTP_PORT}`
  vars.CIVIFORM_BROWSER_TEST_URL = `http://localhost:${vars.CIVIFORM_BROWSER_TEST_HTTP_PORT}`
  vars.BUNDLER_DEV_SERVER_URL = `http://localhost:${vars.CIVIFORM_DEV_VITE_PORT}`

  return vars
}

// Drops per-worktree variables that belong to another worktree, such as
// those left in a shell by eval "$(bin/worktree-env --export)" run in
// worktree A and then used from worktree B. Kept, they would point B's
// migrations and test resets at A's databases and ports.
export function discardForeignWorktreeEnv(ctx: Context): void {
  const owner = ctx.env.CIVIFORM_WORKTREE_ROOT
  if (owner === undefined || owner === '' || owner === ctx.root) {
    return
  }

  ctx.out.error(
    `Ignoring worktree variables exported for ${owner}; this is ${ctx.root}.`,
  )

  for (const name of WORKTREE_VARS) {
    delete ctx.env[name]
  }

  delete ctx.env.WORKTREE_ENV_LOADED
}

// Sets and exports the per-worktree variables into ctx.env. Idempotent
// across nested bin/ calls (children see WORKTREE_ENV_LOADED=true) unless
// WORKTREE_ENV_FORCE=1.
export async function loadEnv(ctx: Context): Promise<void> {
  discardForeignWorktreeEnv(ctx)

  if (
    ctx.env.WORKTREE_ENV_LOADED === 'true' &&
    ctx.env.WORKTREE_ENV_FORCE !== '1'
  ) {
    return
  }

  const slot = await resolveSlot(ctx)
  Object.assign(ctx.env, worktreeEnv(slot, ctx.root, ctx.env))
  ctx.env.WORKTREE_ENV_LOADED = 'true'
}

// The value of a variable loadEnv set. Throws if loadEnv hasn't run.
export function wt(ctx: Context, name: (typeof WORKTREE_VARS)[number]): string {
  const value = ctx.env[name]
  if (value === undefined) {
    throw new Error(`${name} is not set; call loadEnv first`)
  }

  return value
}
