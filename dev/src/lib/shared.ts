// Shared, deduplicated local infrastructure across all CiviForm worktrees.
//
// Instead of running a Postgres, dev-oidc, mock-web-services, and Localstack
// container per worktree (and per stack), all worktrees share:
//   - One Postgres container (civiform-shared-pg on 127.0.0.1:54329) with a
//     separate database per worktree and per parallel unit-test fork.
//   - One native Node dev-oidc daemon (127.0.0.1:3391), falling back to a
//     single shared container when Node 24+ is unavailable.
//   - One native Node mock-web-services daemon (127.0.0.1:8000), falling back
//     to a single shared container when Node 24+ is unavailable.
//   - One optional Localstack container (civiform-shared-localstack on
//     127.0.0.1:4567), started only when S3/SES is needed.
//
// The native daemons listen on 127.0.0.1 only (CIVIFORM_NATIVE_BIND_ADDRESS
// overrides), and the containers publish only on 127.0.0.1.

import {
  copyFileSync,
  cpSync,
  mkdirSync,
  renameSync,
  writeFileSync,
} from 'node:fs'
import {hostname} from 'node:os'
import {dirname, join} from 'node:path'

import {fail, info} from './context.ts'
import {
  daemonAlive,
  httpOk,
  spawnDaemon,
  stopDaemon,
  waitUntil,
} from './daemon.ts'
import {
  composeServiceImage,
  containerRunning,
  inspect,
  postgresImage,
} from './docker.ts'
import {withLock} from './lock.ts'
import {pullImages} from './pull-image.ts'
import {canRunNativeNode} from './node-tools.ts'
import {
  cacheHome,
  checkoutGone,
  fileExists,
  hashInputs,
  listFiles,
  orDefault,
  readText,
  removeQuietly,
  writeAtomic,
} from './util.ts'
import {loadEnv, pruneRegistry, shortHash, wt} from './worktree.ts'

import type {CaptureResult, Context, Env, Tty} from './context.ts'

export const PG_CONTAINER = 'civiform-shared-pg'
export const PG_VOLUME = 'civiform-shared-pg-data'
export const OIDC_CONTAINER = 'civiform-shared-oidc'
export const MOCK_CONTAINER = 'civiform-shared-mock'
export const LOCALSTACK_CONTAINER = 'civiform-shared-localstack'

export function stateDir(env: Env): string {
  return orDefault(
    env.CIVIFORM_SHARED_STATE_DIR,
    join(cacheHome(env), 'civiform-shared'),
  )
}

export function toolsDir(env: Env): string {
  return orDefault(
    env.CIVIFORM_TOOLS_DIR,
    join(cacheHome(env), 'civiform-tools'),
  )
}

export function oidcPidFile(env: Env): string {
  return join(stateDir(env), 'dev-oidc.pid')
}

export function oidcLogFile(env: Env): string {
  return join(stateDir(env), 'dev-oidc.log')
}

export function mockPidFile(env: Env): string {
  return join(stateDir(env), 'mock-web-services.pid')
}

export function mockLogFile(env: Env): string {
  return join(stateDir(env), 'mock-web-services.log')
}

// The cache key of the build a native daemon runs, written when it starts.
export function oidcKeyFile(env: Env): string {
  return join(stateDir(env), 'dev-oidc.key')
}

export function mockKeyFile(env: Env): string {
  return join(stateDir(env), 'mock-web-services.key')
}

// The address a native daemon listens on (bindAddress when it started),
// written when it starts.
export function oidcBindFile(env: Env): string {
  return join(stateDir(env), 'dev-oidc.bind')
}

export function mockBindFile(env: Env): string {
  return join(stateDir(env), 'mock-web-services.bind')
}

// Which database belongs to which worktree checkout, one "db<TAB>root" line
// each, recorded when a command creates or uses the database. Pruning
// trusts nothing else: the slot registry can be reset, moved or bypassed
// with CIVIFORM_WORKTREE_SLOT.
export function dbOwnersFile(env: Env): string {
  return join(stateDir(env), 'db-owners.tsv')
}

// The address host-native servers and daemons listen on. Loopback unless
// CIVIFORM_NATIVE_BIND_ADDRESS says otherwise: the dev server's database
// reset route has no login and no CSRF check.
export function bindAddress(env: Env): string {
  return orDefault(env.CIVIFORM_NATIVE_BIND_ADDRESS, '127.0.0.1')
}

// The SES sender this worktree's native dev ('dev') or browser-test ('bt')
// server uses. Every worktree shares one Localstack mailbox, so the sender
// tells their mail apart.
export function sesSender(env: Env, kind: 'dev' | 'bt'): string {
  return `noreply+${env.CIVIFORM_WORKTREE_ID ?? 'unknown'}-${kind}@fake.identity`
}

// Runs fn holding the shared-services lock so concurrent worktrees don't race
// on container or daemon startup.
export function withSharedLock<T>(
  ctx: Context,
  fn: () => Promise<T>,
): Promise<T> {
  return withLock(
    join(stateDir(ctx.env), '.lock'),
    {
      runner: ctx.runner,
      onWait: (owner) =>
        ctx.out.error(
          `Waiting for the shared services lock${owner ? ` (pid ${owner})` : ''}...`,
        ),
    },
    fn,
  )
}

// The command line for psql against the shared Postgres. Uses host psql when
// present for low latency, falling back to docker exec. Scripted runs stop on
// the first error; an interactive session (tty given) keeps going after a
// typo and gets a terminal inside the container when there is one.
export function psqlCommand(
  hostPsql: boolean,
  port: string,
  args: string[],
  tty?: Tty,
): {cmd: string; args: string[]; env?: Env} {
  const stopOnError = tty ? [] : ['-v', 'ON_ERROR_STOP=1']

  if (hostPsql) {
    return {
      cmd: 'psql',
      args: [
        '-h',
        '127.0.0.1',
        '-p',
        port,
        '-U',
        'postgres',
        ...stopOnError,
        ...args,
      ],
      env: {PGPASSWORD: 'example'},
    }
  }

  return {
    cmd: 'docker',
    args: [
      'exec',
      tty?.stdin && tty.stdout ? '-it' : '-i',
      '-e',
      'PGPASSWORD=example',
      PG_CONTAINER,
      'psql',
      '-U',
      'postgres',
      ...stopOnError,
      ...args,
    ],
  }
}

// The docker inspect format listing the host addresses the shared Postgres
// container publishes its port 5432 on, as "ip:port " entries.
export const PG_PORTS_FORMAT =
  '{{range (index .NetworkSettings.Ports "5432/tcp")}}{{.HostIp}}:{{.HostPort}} {{end}}'

// Contexts whose shared Postgres was found on the configured port.
const verifiedPostgres = new WeakSet<Context>()

export type PostgresProblem = {
  // A container on another port: fail rather than reach some other server.
  conflict: boolean
  message: string
}

// Why SQL must not be sent to 127.0.0.1:CIVIFORM_SHARED_PG_PORT now, or
// undefined if it can. psql and Play connect to that port, while dumps and
// restores run inside the civiform-shared-pg container, so they reach the
// same server only when the running container publishes exactly that
// loopback port. Without the container, whatever else listens there (a
// local Postgres, say) would get the SQL.
export async function sharedPostgresProblem(
  ctx: Context,
): Promise<PostgresProblem | undefined> {
  if (verifiedPostgres.has(ctx)) {
    return undefined
  }

  if (!(await containerRunning(ctx, PG_CONTAINER))) {
    return {
      conflict: false,
      message: `Shared Postgres (${PG_CONTAINER}) is not running.`,
    }
  }

  const port = wt(ctx, 'CIVIFORM_SHARED_PG_PORT')
  const want = `127.0.0.1:${port}`
  const published = (await inspect(ctx, PG_PORTS_FORMAT, PG_CONTAINER))
    .split(/\s+/)
    .filter(Boolean)

  if (!published.includes(want)) {
    return {
      conflict: true,
      message:
        `${PG_CONTAINER} publishes Postgres on ${published.join(', ') || 'no host port'}, not ${want} (CIVIFORM_SHARED_PG_PORT). ` +
        `psql and the server would reach whatever else listens on ${want} while dumps and restores use the container. ` +
        `Set CIVIFORM_SHARED_PG_PORT to the port the container publishes, or stop the shared services (bin/shared-services --stop) so the next run recreates it on ${port}.`,
    }
  }

  verifiedPostgres.add(ctx)
  return undefined
}

// Ends the command on a shared Postgres published on another port than the
// configured one, and otherwise returns any reason SQL can't run.
async function checkSharedPostgres(ctx: Context): Promise<string | undefined> {
  const problem = await sharedPostgresProblem(ctx)

  if (problem?.conflict) {
    fail(ctx, problem.message)
  }

  return problem?.message
}

async function psqlParts(ctx: Context, args: string[], tty?: Tty) {
  await loadEnv(ctx)

  const command = psqlCommand(
    Boolean(ctx.runner.which('psql')),
    wt(ctx, 'CIVIFORM_SHARED_PG_PORT'),
    args,
    tty,
  )
  return {
    ...command,
    env: command.env ? {...ctx.env, ...command.env} : undefined,
  }
}

// Runs psql against the shared Postgres and collects its output. Fails
// without running anything while the shared Postgres container isn't the
// server on the configured port (see sharedPostgresProblem).
export async function psql(
  ctx: Context,
  args: string[],
  input?: string,
): Promise<CaptureResult> {
  const command = await psqlParts(ctx, args)
  const problem = await checkSharedPostgres(ctx)

  if (problem) {
    return {code: 1, stdout: '', stderr: problem, output: problem}
  }

  return ctx.runner.capture(command.cmd, command.args, {
    env: command.env,
    input,
  })
}

// Runs psql against the shared Postgres in the foreground (an interactive
// prompt).
export async function psqlInteractive(
  ctx: Context,
  args: string[],
): Promise<number> {
  const command = await psqlParts(ctx, args, ctx.tty)
  const problem = await checkSharedPostgres(ctx)

  if (problem) {
    ctx.out.error(problem)
    return 1
  }

  return ctx.runner.run(command.cmd, command.args, {env: command.env})
}

async function postgresReady(ctx: Context): Promise<boolean> {
  return (await psql(ctx, ['-d', 'postgres', '-c', 'select 1'])).code === 0
}

// Settings that trade crash safety for speed. The shared Postgres holds
// every worktree's dev data, so it never runs with them; a container still
// running with them (from an older setup) is restarted without them.
export const UNSAFE_PG_SETTINGS = [
  'fsync=off',
  'synchronous_commit=off',
  'full_page_writes=off',
]

// How long `docker stop` gives Postgres for a clean shutdown (a checkpoint
// after its fast shutdown) before Docker kills it.
export const PG_STOP_TIMEOUT_SECONDS = 60

// The docker run arguments for the shared Postgres container: a named volume
// with Postgres's durable defaults (fsync, full_page_writes and
// synchronous_commit on), so committed dev data survives a stop or a host
// crash. Disposable test databases turn off synchronous commits for
// themselves (see ensureDbs), which costs at most their last moments of
// commits on a crash and never corrupts the cluster. --stop-timeout gives
// the clean shutdown time when the Docker daemon itself stops it.
export function postgresRunArgs(env: Env, image: string): string[] {
  return [
    'run',
    '-d',
    '--name',
    PG_CONTAINER,
    '--restart',
    'unless-stopped',
    '--stop-timeout',
    String(PG_STOP_TIMEOUT_SECONDS),
    '--memory',
    orDefault(env.CIVIFORM_SHARED_PG_MEM, '1g'),
    '-p',
    `127.0.0.1:${env.CIVIFORM_SHARED_PG_PORT}:5432`,
    '-e',
    'POSTGRES_PASSWORD=example',
    '-v',
    `${PG_VOLUME}:/var/lib/postgresql/data`,
    '-v',
    `${join(stateDir(env), 'init_postgres.sql')}:/docker-entrypoint-initdb.d/init_postgres.sql:ro`,
    image,
    ...[
      'wal_level=minimal',
      'max_wal_senders=0',
      'max_connections=250',
      'shared_buffers=128MB',
      'min_wal_size=32MB',
      'max_wal_size=256MB',
    ].flatMap((setting) => ['-c', setting]),
  ]
}

// Shuts the shared Postgres down cleanly and removes the stopped container
// (its data stays in the volume). docker stop sends the image's stop signal
// (SIGINT, a fast shutdown that writes a checkpoint) and waits up to
// PG_STOP_TIMEOUT_SECONDS. True if it's gone.
export async function stopPostgres(ctx: Context): Promise<boolean> {
  const stop = await ctx.runner.capture('docker', [
    'stop',
    '--time',
    String(PG_STOP_TIMEOUT_SECONDS),
    PG_CONTAINER,
  ])

  if (stop.code !== 0 && !/No such container/i.test(stop.stderr)) {
    ctx.out.error(
      `Could not stop ${PG_CONTAINER}: ${stop.stderr.trim()}. Left it running.`,
    )
    return false
  }

  const remove = await ctx.runner.capture('docker', ['rm', PG_CONTAINER])
  if (remove.code === 0 || /No such container/i.test(remove.stderr)) {
    return true
  }

  ctx.out.error(`Could not remove ${PG_CONTAINER}: ${remove.stderr.trim()}`)
  return false
}

// True if the running shared Postgres was started with UNSAFE_PG_SETTINGS.
async function postgresUnsafe(ctx: Context): Promise<boolean> {
  const args = await inspect(ctx, '{{json .Args}}', PG_CONTAINER)
  return UNSAFE_PG_SETTINGS.some((setting) => args.includes(`"${setting}"`))
}

async function removeContainer(ctx: Context, name: string): Promise<void> {
  await ctx.runner.run('docker', ['rm', '-f', name], {
    stdout: 'ignore',
    stderr: 'ignore',
  })
}

async function dockerRunDetached(ctx: Context, args: string[]): Promise<void> {
  const code = await ctx.runner.run('docker', args, {stdout: 'ignore'})
  if (code !== 0) {
    fail(ctx, `docker ${args.slice(0, 4).join(' ')} ... failed`, code)
  }
}

async function ensurePostgresLocked(ctx: Context): Promise<void> {
  // A running container may still be starting up, for example right after
  // the Docker daemon restarted it, so wait for it to accept connections.
  if (await containerRunning(ctx, PG_CONTAINER)) {
    if (!(await postgresUnsafe(ctx))) {
      await waitForPostgres(ctx)
      return
    }

    info(
      ctx,
      `Restarting ${PG_CONTAINER} with durable settings (it ran with fsync off); its data stays.`,
    )
    if (!(await stopPostgres(ctx))) {
      fail(ctx, `Could not restart ${PG_CONTAINER} with durable settings.`)
    }
  }

  const image = await postgresImage(ctx)
  await removeContainer(ctx, PG_CONTAINER)

  // Copy init_postgres.sql into shared state so the shared Postgres
  // container never bind-mounts a specific worktree, which may later be
  // deleted.
  mkdirSync(stateDir(ctx.env), {recursive: true})
  copyFileSync(
    join(ctx.root, 'init_postgres.sql'),
    join(stateDir(ctx.env), 'init_postgres.sql'),
  )

  await dockerRunDetached(ctx, postgresRunArgs(ctx.env, image))
  await waitForPostgres(ctx)
}

async function waitForPostgres(ctx: Context): Promise<void> {
  if (!(await waitUntil(ctx, () => postgresReady(ctx), 60, 500))) {
    fail(
      ctx,
      `Shared Postgres (${PG_CONTAINER}) didn't become ready. See: docker logs ${PG_CONTAINER}`,
    )
  }
}

// Ensures the shared Postgres container is running and accepting
// connections.
export async function ensurePostgres(ctx: Context): Promise<void> {
  await loadEnv(ctx)

  if (
    (await containerRunning(ctx, PG_CONTAINER)) &&
    !(await postgresUnsafe(ctx)) &&
    (await postgresReady(ctx))
  ) {
    return
  }

  await withSharedLock(ctx, () => ensurePostgresLocked(ctx))
}

export const DB_NAME_PATTERN = /^[a-z0-9_]+$/

// SQL that creates each database unless it exists, for psql's \gexec.
// Disposable (test) databases also turn off synchronous commits for
// themselves; the cluster and every other database keep them on.
export function createDbsSql(dbs: string[], disposable = false): string {
  return dbs
    .map(
      (db) =>
        `SELECT 'CREATE DATABASE ${db}' WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = '${db}')\\gexec\n` +
        (disposable
          ? `ALTER DATABASE ${db} SET synchronous_commit = off;\n`
          : ''),
    )
    .join('')
}

// Ensures databases exist in the shared Postgres container. disposable marks
// test databases that every run resets, which may lose their last commits
// on a crash (see createDbsSql); never a dev database.
export async function ensureDbs(
  ctx: Context,
  dbs: string[],
  options: {disposable?: boolean} = {},
): Promise<void> {
  await ensurePostgres(ctx)

  for (const db of dbs) {
    if (!DB_NAME_PATTERN.test(db)) {
      fail(ctx, `Invalid database name: ${db}`)
    }
  }

  if (dbs.length === 0) {
    return
  }

  const result = await psql(
    ctx,
    ['-d', 'postgres', '-q'],
    createDbsSql(dbs, options.disposable),
  )
  if (result.code !== 0) {
    ctx.out.error(result.stderr.trimEnd())
    fail(
      ctx,
      `Could not create ${dbs.join(', ')} in shared Postgres`,
      result.code,
    )
  }

  await recordDbOwner(ctx, dbs)
}

export function parseDbOwners(text: string): Map<string, string> {
  const owners = new Map<string, string>()

  for (const line of text.split('\n')) {
    const [db, root] = line.split('\t')
    if (db && root) {
      owners.set(db, root)
    }
  }

  return owners
}

function formatDbOwners(owners: Map<string, string>): string {
  return [...owners].map(([db, root]) => `${db}\t${root}\n`).join('')
}

async function updateDbOwners(
  ctx: Context,
  change: (owners: Map<string, string>) => void,
): Promise<void> {
  await withSharedLock(ctx, async () => {
    const file = dbOwnersFile(ctx.env)
    const owners = parseDbOwners(readText(file) ?? '')
    change(owners)
    writeAtomic(file, formatDbOwners(owners))
  })
}

// Records this checkout as the owner of dbs.
export async function recordDbOwner(
  ctx: Context,
  dbs: string[],
): Promise<void> {
  await updateDbOwners(ctx, (owners) => {
    for (const db of dbs) {
      owners.set(db, ctx.root)
    }
  })
}

// The checkout that owns db, if it was recorded.
export function dbOwner(env: Env, db: string): string | undefined {
  return parseDbOwners(readText(dbOwnersFile(env)) ?? '').get(db)
}

// The worktree id a shared database belongs to, if it's a worktree database.
export function dbWorktreeId(db: string): string | undefined {
  return /^cf_(wt[0-9]*_[a-f0-9]*)_.*/.exec(db)?.[1]
}

// The number of sessions connected to db, or undefined if Postgres didn't
// say.
export async function dbConnections(
  ctx: Context,
  db: string,
): Promise<number | undefined> {
  if (!DB_NAME_PATTERN.test(db)) {
    return undefined
  }

  const result = await psql(ctx, [
    '-d',
    'postgres',
    '-Atc',
    `SELECT count(*) FROM pg_stat_activity WHERE datname = '${db}';`,
  ])
  const count = Number.parseInt(result.stdout.trim(), 10)

  return result.code === 0 && Number.isInteger(count) ? count : undefined
}

// Drops a database nobody is connected to. Never disconnects anyone: DROP
// DATABASE fails while a session is open. True if it's gone.
export async function dropDb(ctx: Context, db: string): Promise<boolean> {
  // The name goes into SQL text; only drop plain identifiers.
  if (!DB_NAME_PATTERN.test(db)) {
    ctx.out.error(`Skipping database with an unexpected name: ${db}`)
    return false
  }

  const result = await psql(ctx, [
    '-d',
    'postgres',
    '-q',
    '-c',
    `DROP DATABASE IF EXISTS "${db}";`,
  ])

  if (result.code !== 0) {
    ctx.out.error(`Could not drop ${db}: ${result.stderr.trim()}`)
    return false
  }

  await updateDbOwners(ctx, (owners) => owners.delete(db))
  return true
}

// The worktree databases in the shared Postgres whose names match a LIKE
// pattern. A failed query ends the command: an empty list would read as "no
// such database" to callers deciding what to drop, prune or connect to.
export async function listDbs(ctx: Context, like: string): Promise<string[]> {
  const result = await psql(ctx, [
    '-d',
    'postgres',
    '-Atc',
    `SELECT datname FROM pg_database WHERE datname LIKE '${like}' ORDER BY datname;`,
  ])

  if (result.code !== 0) {
    fail(
      ctx,
      `Could not list the shared Postgres databases: ${result.stderr.trim() || `psql exit ${result.code}`}`,
    )
  }

  return result.stdout.split('\n').filter(Boolean)
}

export type PruneVerdict = 'drop' | 'live' | 'unowned' | {unknown: string}

// What pruning may do with a worktree database: drop it only when its
// recorded owner checkout is provably gone (checkoutGone: ENOENT) and the
// name matches that checkout's path hash. Without a recorded owner the
// database may belong to a live worktree (one registered elsewhere, or
// given a slot with CIVIFORM_WORKTREE_SLOT), so it stays; an owner that
// can't be checked (no permission, say) keeps it too, with the reason.
export function pruneVerdict(
  db: string,
  owner: string | undefined,
  gone: (path: string) => boolean | string,
): PruneVerdict {
  const id = dbWorktreeId(db)

  if (!id || !owner || !id.endsWith(`_${shortHash(owner)}`)) {
    return 'unowned'
  }

  const state = gone(owner)
  if (typeof state === 'string') {
    return {unknown: state}
  }

  return state ? 'drop' : 'live'
}

// Drops the databases of worktree checkouts that were deleted, skipping
// any database still in use. Lists what it would drop and drops nothing
// unless confirm agrees. Returns the exit code: 1 if a drop failed.
export async function pruneStaleDbs(
  ctx: Context,
  confirm: (dbs: string[]) => Promise<boolean>,
): Promise<number> {
  await pruneRegistry(ctx)

  if (!(await containerRunning(ctx, PG_CONTAINER))) {
    ctx.out.log('Shared Postgres is not running; nothing to prune.')
    return 0
  }

  const owners = parseDbOwners(readText(dbOwnersFile(ctx.env)) ?? '')
  const unowned: string[] = []
  const stale: string[] = []

  for (const db of await listDbs(ctx, 'cf_wt%')) {
    const verdict = pruneVerdict(db, owners.get(db), checkoutGone)

    if (verdict === 'unowned') {
      unowned.push(db)
      continue
    }

    if (typeof verdict === 'object') {
      ctx.out.log(
        `Kept ${db}: can't tell whether its checkout ${owners.get(db)} still exists (${verdict.unknown}).`,
      )
      continue
    }

    if (verdict === 'live') {
      continue
    }

    const connections = await dbConnections(ctx, db)
    if (connections !== 0) {
      ctx.out.log(
        `Kept ${db}: ${connections === undefined ? 'could not check for' : connections} open connection(s).`,
      )
      continue
    }

    stale.push(db)
  }

  if (unowned.length > 0) {
    ctx.out.log(
      `Kept ${unowned.length} database(s) with no recorded owner checkout (they may belong to a live worktree): ${unowned.join(', ')}`,
    )
  }

  if (stale.length === 0) {
    ctx.out.log('No stale worktree databases to prune.')
    return 0
  }

  ctx.out.log(`Databases of deleted worktree checkouts: ${stale.join(', ')}`)

  if (!(await confirm(stale))) {
    ctx.out.log('Nothing dropped.')
    return 0
  }

  const failed: string[] = []
  for (const db of stale) {
    if (await dropDb(ctx, db)) {
      ctx.out.log(`Dropped stale database: ${db}`)
    } else {
      failed.push(db)
    }
  }

  if (failed.length > 0) {
    ctx.out.error(`Could not drop: ${failed.join(', ')}`)
    return 1
  }

  return 0
}

// Copies files into a fresh temp dir next to dir, runs install there, and
// renames it into place with an .installed marker. Returns dir.
async function installCached(
  ctx: Context,
  dir: string,
  copy: (tmp: string) => void,
  install: (tmp: string) => Promise<boolean>,
  error: string,
): Promise<string> {
  if (fileExists(join(dir, '.installed'))) {
    return dir
  }

  const tmp = `${dir}.tmp.${process.pid}`
  removeQuietly(tmp)
  mkdirSync(tmp, {recursive: true})
  copy(tmp)

  if (!(await install(tmp))) {
    removeQuietly(tmp)
    fail(ctx, error)
  }

  writeFileSync(join(tmp, '.installed'), '')
  removeQuietly(dir)

  try {
    renameSync(tmp, dir)
  } catch {
    removeQuietly(tmp)
  }

  return dir
}

async function npmQuiet(
  ctx: Context,
  cwd: string,
  args: string[],
): Promise<boolean> {
  return (
    (await ctx.runner.run('npm', args, {
      cwd,
      stdin: 'ignore',
      stdout: 'ignore',
    })) === 0
  )
}

const OIDC_FILES = [
  'test-support/package.json',
  'test-support/package-lock.json',
  'test-support/test_oidc_provider.js',
]

// Installs the OIDC provider's npm packages and script into the shared tool
// cache and returns that directory. Called under the shared lock.
export function oidcKey(root: string): string {
  return hashInputs(root, OIDC_FILES)
}

async function prepareOidcDir(ctx: Context): Promise<string> {
  const key = oidcKey(ctx.root)

  return installCached(
    ctx,
    join(toolsDir(ctx.env), `oidc-node-${key}`),
    (tmp) => {
      for (const file of OIDC_FILES) {
        copyFileSync(
          join(ctx.root, file),
          join(tmp, file.split('/').at(-1) ?? file),
        )
      }
    },
    (tmp) => npmQuiet(ctx, tmp, ['ci', '--silent', '--no-audit', '--no-fund']),
    'shared: npm ci for dev-oidc failed',
  )
}

export function oidcUrl(env: Env): string {
  return `http://127.0.0.1:${env.CIVIFORM_SHARED_OIDC_PORT}/.well-known/openid-configuration`
}

type SharedDaemon = {
  name: string
  // The fallback container when node can't run natively.
  container: string
  pidFile: (env: Env) => string
  keyFile: (env: Env) => string
  bindFile: (env: Env) => string
  sources: string
}

const OIDC_DAEMON: SharedDaemon = {
  name: 'dev-oidc',
  container: OIDC_CONTAINER,
  pidFile: oidcPidFile,
  keyFile: oidcKeyFile,
  bindFile: oidcBindFile,
  sources: 'test-support/',
}

const MOCK_DAEMON: SharedDaemon = {
  name: 'mock-web-services',
  container: MOCK_CONTAINER,
  pidFile: mockPidFile,
  keyFile: mockKeyFile,
  bindFile: mockBindFile,
  sources: 'mock-web-services/ and its test fixtures',
}

// Records what a native daemon was started with: its build and the address
// it listens on.
function recordDaemon(ctx: Context, daemon: SharedDaemon, key: string): void {
  writeAtomic(daemon.keyFile(ctx.env), `${key}\n`)
  writeAtomic(daemon.bindFile(ctx.env), `${bindAddress(ctx.env)}\n`)
}

function forgetDaemon(ctx: Context, daemon: SharedDaemon): void {
  removeQuietly(daemon.keyFile(ctx.env))
  removeQuietly(daemon.bindFile(ctx.env))
}

// Why a running native daemon isn't the one this checkout needs, or
// undefined if it is: it must run this checkout's build (key) and listen
// on this run's address (bindAddress). A daemon with no recorded address
// may listen anywhere.
export function sharedDaemonMismatch(
  daemon: {name: string; sources: string},
  running: {key?: string; bind?: string},
  wanted: {key: string; bind: string},
): string | undefined {
  if (running.key !== wanted.key) {
    return `The shared ${daemon.name} daemon runs a build of ${daemon.sources} that differs from this checkout's (${running.key ?? 'unknown'} vs ${wanted.key}), likely started from another worktree.`
  }

  if (running.bind !== wanted.bind) {
    return `The shared ${daemon.name} daemon listens on ${running.bind ?? 'an unrecorded address'}, not ${wanted.bind} (CIVIFORM_NATIVE_BIND_ADDRESS differs from the run that started it).`
  }

  return undefined
}

// True if a healthy shared daemon runs the build this checkout needs on the
// address this run asks for. A native daemon built from other files
// (another checkout's provider code or fixtures) or bound to another
// address (say all interfaces, from an earlier CIVIFORM_NATIVE_BIND_ADDRESS
// run) is a conflict: it's replaced only with CIVIFORM_SHARED_RESTART=1,
// since other worktrees may be using it, and otherwise the command fails
// rather than test against the wrong build or silently keep a listener
// other machines can reach. A container (no native daemon) runs the
// published image on 127.0.0.1 and isn't checked. Anything else answering
// on the port (no tracked daemon, no container) is untracked: its build and
// address are unknown, so it's a conflict too.
async function sharedBuildMatches(
  ctx: Context,
  daemon: SharedDaemon,
  wantedKey: () => string,
  url: string,
): Promise<boolean> {
  if (!daemonAlive(ctx, daemon.pidFile(ctx.env))) {
    if (await containerRunning(ctx, daemon.container)) {
      return true
    }

    fail(
      ctx,
      `Something answers on ${url}, but it isn't the shared ${daemon.name} (no live pid in ${daemon.pidFile(ctx.env)}, no ${daemon.container} container), so its build and address are unknown. Stop whatever listens there and rerun.`,
    )
  }

  const mismatch = sharedDaemonMismatch(
    daemon,
    {
      key: readText(daemon.keyFile(ctx.env))?.trim(),
      bind: readText(daemon.bindFile(ctx.env))?.trim(),
    },
    {key: wantedKey(), bind: bindAddress(ctx.env)},
  )

  if (!mismatch) {
    return true
  }

  if (ctx.env.CIVIFORM_SHARED_RESTART === '1') {
    info(
      ctx,
      `Restarting the shared ${daemon.name} with this checkout's build and address.`,
    )
    await stopDaemon(ctx, daemon.pidFile(ctx.env))
    forgetDaemon(ctx, daemon)
    return false
  }

  fail(
    ctx,
    `${mismatch} ` +
      `Rerun with CIVIFORM_SHARED_RESTART=1 to replace it (interrupting worktrees that use it), or stop it with bin/shared-services --stop.`,
  )
}

async function ensureOidcLocked(ctx: Context): Promise<void> {
  const url = oidcUrl(ctx.env)
  if (
    (await httpOk(ctx, url)) &&
    (await sharedBuildMatches(ctx, OIDC_DAEMON, () => oidcKey(ctx.root), url))
  ) {
    return
  }

  const port = ctx.env.CIVIFORM_SHARED_OIDC_PORT ?? ''

  if (await canRunNativeNode(ctx)) {
    const dir = await prepareOidcDir(ctx)
    await stopDaemon(ctx, oidcPidFile(ctx.env))

    spawnDaemon(
      ctx,
      oidcPidFile(ctx.env),
      oidcLogFile(ctx.env),
      'node',
      [join(dir, 'test_oidc_provider.js')],
      {
        cwd: ctx.root,
        env: {
          ...ctx.env,
          OIDC_PORT: port,
          OIDC_HOST: bindAddress(ctx.env),
          NODE_OPTIONS: '--max-old-space-size=192',
        },
      },
    )
    recordDaemon(ctx, OIDC_DAEMON, oidcKey(ctx.root))
  } else {
    forgetDaemon(ctx, OIDC_DAEMON)
    await pullImage(ctx, '--oidc-provider')
    await removeContainer(ctx, OIDC_CONTAINER)
    // The provider listens on the published port inside the container too,
    // so the URLs it hands out work from the host.
    await dockerRunDetached(ctx, [
      'run',
      '-d',
      '--name',
      OIDC_CONTAINER,
      '--restart',
      'unless-stopped',
      '--memory',
      '384m',
      '-p',
      `127.0.0.1:${port}:${port}`,
      '-e',
      `OIDC_PORT=${port}`,
      '-e',
      'NODE_OPTIONS=--max-old-space-size=256',
      '-v',
      `${join(ctx.root, 'test-support/test_oidc_provider.js')}:/usr/app/oidc.js:ro`,
      'civiform-oidc-provider',
    ])
  }

  if (!(await waitUntil(ctx, () => httpOk(ctx, url), 60, 500))) {
    fail(
      ctx,
      `Shared dev-oidc didn't become ready on port ${ctx.env.CIVIFORM_SHARED_OIDC_PORT}. See: ${oidcLogFile(ctx.env)}`,
    )
  }
}

// Ensures the shared dev-oidc service is running.
export async function ensureOidc(ctx: Context): Promise<void> {
  await loadEnv(ctx)

  const url = oidcUrl(ctx.env)
  if (
    (await httpOk(ctx, url)) &&
    (await sharedBuildMatches(ctx, OIDC_DAEMON, () => oidcKey(ctx.root), url))
  ) {
    return
  }

  await withSharedLock(ctx, () => ensureOidcLocked(ctx))
}

const MOCK_FILES = [
  'mock-web-services/package.json',
  'mock-web-services/package-lock.json',
  'mock-web-services/tsconfig.json',
]
const MOCK_DIRS = [
  'mock-web-services/src',
  'server/test/resources/esri',
  'server/test/resources/geojson',
]

// The cache key for a mock-web-services build: its package files, sources
// and the test fixtures it serves.
export function mockKey(root: string): string {
  return hashInputs(root, [...MOCK_FILES, ...listFiles(MOCK_DIRS, root)])
}

// Installs and builds mock-web-services (with a snapshot of its test JSON
// fixtures) into the shared tool cache and returns that directory. Called
// under the shared lock.
async function prepareMockDir(ctx: Context): Promise<string> {
  return installCached(
    ctx,
    join(toolsDir(ctx.env), `mock-web-services-${mockKey(ctx.root)}`),
    (tmp) => {
      mkdirSync(join(tmp, 'mock-web-services'), {recursive: true})
      mkdirSync(join(tmp, 'server/test/resources'), {recursive: true})

      for (const file of MOCK_FILES) {
        copyFileSync(join(ctx.root, file), join(tmp, file))
      }

      for (const dir of MOCK_DIRS) {
        cpSync(join(ctx.root, dir), join(tmp, dir), {recursive: true})
      }
    },
    async (tmp) =>
      (await npmQuiet(ctx, join(tmp, 'mock-web-services'), [
        'ci',
        '--silent',
        '--no-audit',
        '--no-fund',
      ])) &&
      (await npmQuiet(ctx, join(tmp, 'mock-web-services'), [
        'run',
        'build',
        '--silent',
      ])),
    'shared: failed to build native mock-web-services',
  )
}

export function mockUrl(env: Env): string {
  return `http://127.0.0.1:${env.CIVIFORM_SHARED_MOCK_PORT}/api-bridge/health-check`
}

async function ensureMockServicesLocked(ctx: Context): Promise<void> {
  const url = mockUrl(ctx.env)
  if (
    (await httpOk(ctx, url)) &&
    (await sharedBuildMatches(ctx, MOCK_DAEMON, () => mockKey(ctx.root), url))
  ) {
    return
  }

  if (await canRunNativeNode(ctx)) {
    const dir = await prepareMockDir(ctx)
    await stopDaemon(ctx, mockPidFile(ctx.env))

    spawnDaemon(
      ctx,
      mockPidFile(ctx.env),
      mockLogFile(ctx.env),
      'node',
      [join(dir, 'mock-web-services/dist/server.js')],
      {
        cwd: ctx.root,
        env: {
          ...ctx.env,
          MOCK_WEB_SERVICES_HOST: bindAddress(ctx.env),
          MOCK_WEB_SERVICES_PORT: ctx.env.CIVIFORM_SHARED_MOCK_PORT,
          NODE_OPTIONS: '--max-old-space-size=192',
        },
      },
    )
    recordDaemon(ctx, MOCK_DAEMON, mockKey(ctx.root))
  } else {
    forgetDaemon(ctx, MOCK_DAEMON)
    await pullImage(ctx, '--mock-web-services')
    await removeContainer(ctx, MOCK_CONTAINER)
    await dockerRunDetached(ctx, [
      'run',
      '-d',
      '--name',
      MOCK_CONTAINER,
      '--restart',
      'unless-stopped',
      '--memory',
      '256m',
      '-p',
      `127.0.0.1:${ctx.env.CIVIFORM_SHARED_MOCK_PORT}:8000`,
      'civiform-mock-web-services',
    ])
  }

  if (!(await waitUntil(ctx, () => httpOk(ctx, url), 60, 500))) {
    fail(
      ctx,
      `Shared mock-web-services didn't become ready on port ${ctx.env.CIVIFORM_SHARED_MOCK_PORT}. See: ${mockLogFile(ctx.env)}`,
    )
  }
}

// Ensures the shared mock-web-services daemon is running.
export async function ensureMockServices(ctx: Context): Promise<void> {
  await loadEnv(ctx)

  const url = mockUrl(ctx.env)
  if (
    (await httpOk(ctx, url)) &&
    (await sharedBuildMatches(ctx, MOCK_DAEMON, () => mockKey(ctx.root), url))
  ) {
    return
  }

  await withSharedLock(ctx, () => ensureMockServicesLocked(ctx))
}

// True if a Localstack /_localstack/health body says S3 and SES are up.
export function localstackHealthy(body: string | undefined): boolean {
  if (!body) {
    return false
  }

  const up = (state: unknown) => state === 'available' || state === 'running'

  try {
    const services =
      (JSON.parse(body) as {services?: Record<string, unknown>}).services ?? {}
    return up(services.s3) && up(services.ses)
  } catch {
    return false
  }
}

async function localstackHealth(
  ctx: Context,
  baseUrl: string,
): Promise<string | undefined> {
  const response = await ctx.runner.http(`${baseUrl}/_localstack/health`, {
    timeoutMs: 2000,
  })
  return response && response.status < 400 ? response.body : undefined
}

// True if Localstack at baseUrl is healthy and has the CiviForm S3 bucket.
export async function localstackReady(
  ctx: Context,
  baseUrl: string,
): Promise<boolean> {
  if (!localstackHealthy(await localstackHealth(ctx, baseUrl))) {
    return false
  }

  return httpOk(ctx, `${baseUrl}/civiform-local-s3`, {method: 'HEAD'})
}

// Localstack doesn't check signatures, so the Authorization header only tells
// it which service and region a request is for.
export function awsAuthHeader(service: string): string {
  return `AWS4-HMAC-SHA256 Credential=test/20240101/us-west-2/${service}/aws4_request, SignedHeaders=host, Signature=0`
}

export const BUCKETS = ['civiform-local-s3', 'civiform-local-s3-public']

export const CREATE_BUCKET_XML =
  '<CreateBucketConfiguration xmlns="http://s3.amazonaws.com/doc/2006-03-01/"><LocationConstraint>us-west-2</LocationConstraint></CreateBucketConfiguration>'

export function localstackRunArgs(env: Env, image: string): string[] {
  return [
    'run',
    '-d',
    '--name',
    LOCALSTACK_CONTAINER,
    '--restart',
    'unless-stopped',
    '--memory',
    orDefault(env.LOCALSTACK_MEM_LIMIT, '768m'),
    '-p',
    `127.0.0.1:${env.CIVIFORM_SHARED_LOCALSTACK_PORT}:4566`,
    '-e',
    'SERVICES=s3,ses',
    '-e',
    'EAGER_SERVICE_LOADING=0',
    '-e',
    'SKIP_INFRA_DOWNLOADS=1',
    '-e',
    'DISABLE_EVENTS=1',
    '-e',
    `LS_LOG=${orDefault(env.LS_LOG, 'error')}`,
    image,
  ]
}

// The S3 buckets of this worktree's native dev ('dev') or browser-test
// ('bt') server in the shared Localstack. Every native server gets its own
// pair, so one server's unused-image cleanup (UnusedPublicImagesCleanupJob,
// which deletes every object its database doesn't reference) never sees
// another's files. The worktree id (wt<slot>_<path hash>) becomes a valid
// bucket name with the underscore turned into a dash.
export function worktreeBuckets(
  env: Env,
  kind: 'dev' | 'bt',
): {applicant: string; public: string} {
  const id = (env.CIVIFORM_WORKTREE_ID ?? 'unknown')
    .toLowerCase()
    .replace(/[^a-z0-9-]/g, '-')
  const applicant = `civiform-local-s3-${id}-${kind}`

  return {applicant, public: `${applicant}-public`}
}

export function worktreeBucketList(env: Env, kind: 'dev' | 'bt'): string[] {
  const buckets = worktreeBuckets(env, kind)
  return [buckets.applicant, buckets.public]
}

// The environment that points a native server's Play config at its own
// buckets, through the settings cloud.conf already reads.
export function bucketEnv(env: Env, kind: 'dev' | 'bt'): Env {
  const buckets = worktreeBuckets(env, kind)
  return {
    AWS_S3_BUCKET_NAME: buckets.applicant,
    AWS_S3_PUBLIC_BUCKET_NAME: buckets.public,
  }
}

// The virtual-host name the S3 client and browsers use for a bucket in
// Localstack.
export function bucketHost(bucket: string): string {
  return `${bucket}.s3.localhost.localstack.cloud`
}

// Creates each bucket unless it exists, the way bin/localstack/mk-s3
// creates the default ones (in us-west-2, with no CORS rules or bucket
// policy, which Localstack doesn't enforce).
async function ensureBuckets(
  ctx: Context,
  baseUrl: string,
  buckets: string[],
): Promise<void> {
  for (const bucket of buckets) {
    const head = await ctx.runner.http(`${baseUrl}/${bucket}`, {
      method: 'HEAD',
      headers: {Authorization: awsAuthHeader('s3')},
      timeoutMs: 5000,
    })

    if (head && head.status < 400) {
      continue
    }

    const put = await ctx.runner.http(`${baseUrl}/${bucket}`, {
      method: 'PUT',
      headers: {
        Authorization: awsAuthHeader('s3'),
        'Content-Type': 'application/xml',
      },
      body: CREATE_BUCKET_XML,
      timeoutMs: 10_000,
    })

    if (!put || put.status >= 400) {
      fail(
        ctx,
        `Could not create S3 bucket ${bucket} in shared Localstack (${put ? `HTTP ${put.status}` : 'no response'})`,
      )
    }
  }
}

async function ensureLocalstackLocked(ctx: Context): Promise<void> {
  const baseUrl = `http://127.0.0.1:${ctx.env.CIVIFORM_SHARED_LOCALSTACK_PORT}`
  if (await localstackReady(ctx, baseUrl)) {
    return
  }

  // A container from an older setup may publish another port.
  const published = await inspect(
    ctx,
    '{{range (index .HostConfig.PortBindings "4566/tcp")}}{{.HostPort}}{{end}}',
    LOCALSTACK_CONTAINER,
  )
  const running = await containerRunning(ctx, LOCALSTACK_CONTAINER)

  if (!running || published !== ctx.env.CIVIFORM_SHARED_LOCALSTACK_PORT) {
    const image = await composeServiceImage(
      ctx,
      'docker-compose.yml',
      'localstack',
    )
    await removeContainer(ctx, LOCALSTACK_CONTAINER)
    await dockerRunDetached(ctx, localstackRunArgs(ctx.env, image))
  }

  const healthy = async () =>
    localstackHealthy(await localstackHealth(ctx, baseUrl))
  if (!(await waitUntil(ctx, healthy, 120, 1000))) {
    fail(
      ctx,
      `Shared Localstack didn't become ready. See: docker logs ${LOCALSTACK_CONTAINER}`,
    )
  }

  await ensureBuckets(ctx, baseUrl, BUCKETS)
  await verifySesIdentity(ctx, baseUrl, 'noreply@fake.identity')
}

// Verifies an SES sender in Localstack, which then accepts mail from it.
async function verifySesIdentity(
  ctx: Context,
  baseUrl: string,
  email: string,
): Promise<void> {
  const verify = await ctx.runner.http(`${baseUrl}/`, {
    method: 'POST',
    headers: {
      Authorization: awsAuthHeader('ses'),
      'Content-Type': 'application/x-www-form-urlencoded',
    },
    body: new URLSearchParams({
      Action: 'VerifyEmailIdentity',
      Version: '2010-12-01',
      EmailAddress: email,
    }).toString(),
    timeoutMs: 10_000,
  })

  if (!verify || verify.status >= 400) {
    fail(
      ctx,
      `Could not verify the SES identity ${email} in shared Localstack (${verify ? `HTTP ${verify.status}` : 'no response'})`,
    )
  }
}

// Ensures the shared Localstack container is running with the S3 buckets and
// SES identity CiviForm needs, plus a worktree server's own SES senders (see
// sesSender) and S3 buckets (see worktreeBuckets), created on demand.
export async function ensureLocalstack(
  ctx: Context,
  senders: string[] = [],
  buckets: string[] = [],
): Promise<void> {
  await loadEnv(ctx)

  const baseUrl = `http://127.0.0.1:${ctx.env.CIVIFORM_SHARED_LOCALSTACK_PORT}`
  if (!(await localstackReady(ctx, baseUrl))) {
    await withSharedLock(ctx, () => ensureLocalstackLocked(ctx))
  }

  await ensureBuckets(ctx, baseUrl, buckets)

  for (const sender of senders) {
    await verifySesIdentity(ctx, baseUrl, sender)
  }
}

// A JDK hosts file mapping CiviForm's logical service hostnames to 127.0.0.1
// so host-native Java processes resolve them without editing /etc/hosts.
// The JDK then resolves nothing else, so it lists every bucket the server
// uses: the default ones and the worktree's own (buckets).
export function hostsFileContent(host: string, buckets: string[] = []): string {
  return [
    `127.0.0.1 localhost ${host}`,
    '127.0.0.1 db',
    '127.0.0.1 dev-oidc',
    '127.0.0.1 mock-web-services',
    '127.0.0.1 localhost.localstack.cloud',
    '127.0.0.1 civiform-local-s3.s3.localhost.localstack.cloud',
    '127.0.0.1 civiform-local-s3-public.s3.localhost.localstack.cloud',
    ...buckets.map((bucket) => `127.0.0.1 ${bucketHost(bucket)}`),
    '',
  ].join('\n')
}

export function writeHostsFile(target: string, buckets: string[] = []): void {
  mkdirSync(dirname(target), {recursive: true})
  writeAtomic(target, hostsFileContent(hostname(), buckets))
}

// Stops all shared services, both native daemons and shared containers.
// Postgres gets a clean shutdown (stopPostgres) before its container goes;
// the stateless containers are removed outright. False if Postgres could
// not be stopped.
export async function stopAll(ctx: Context): Promise<boolean> {
  await stopDaemon(ctx, oidcPidFile(ctx.env))
  await stopDaemon(ctx, mockPidFile(ctx.env))

  const stopped = await stopPostgres(ctx)

  // rm -f succeeds for a container that doesn't exist, so a failure here is
  // Docker refusing or unreachable, not "already gone".
  const removed = await ctx.runner.capture('docker', [
    'rm',
    '-f',
    OIDC_CONTAINER,
    MOCK_CONTAINER,
    LOCALSTACK_CONTAINER,
  ])
  if (removed.code !== 0) {
    ctx.out.error(
      `Could not remove the shared containers: ${removed.stderr.trim() || `docker exit ${removed.code}`}`,
    )
    return false
  }

  return stopped
}

export function oidcDaemonAlive(ctx: Context): boolean {
  return daemonAlive(ctx, oidcPidFile(ctx.env))
}

export function mockDaemonAlive(ctx: Context): boolean {
  return daemonAlive(ctx, mockPidFile(ctx.env))
}

// Pulls the images the flags name (see pull-image.ts) and fails the command
// if that fails.
export async function pullImage(
  ctx: Context,
  ...flags: string[]
): Promise<void> {
  const code = await pullImages(ctx, flags)
  if (code !== 0) {
    fail(ctx, `pulling ${flags.join(' ')} failed`, code)
  }
}
