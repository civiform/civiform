// bin/shared-services: manage the infrastructure all worktrees share.

import {fail} from '../lib/context.ts'
import {containerRunning} from '../lib/docker.ts'
import {readPid} from '../lib/daemon.ts'
import {headerHelp} from '../lib/help-text.ts'
import {
  ensureLocalstack,
  ensureMockServices,
  ensureOidc,
  ensurePostgres,
  listDbs,
  LOCALSTACK_CONTAINER,
  MOCK_CONTAINER,
  mockDaemonAlive,
  mockPidFile,
  OIDC_CONTAINER,
  oidcDaemonAlive,
  oidcPidFile,
  PG_CONTAINER,
  PG_VOLUME,
  pruneStaleDbs,
  stopAll,
} from '../lib/shared.ts'
import {readLine} from '../lib/prompt.ts'
import {loadEnv} from '../lib/worktree.ts'

import type {Command, Context} from '../lib/context.ts'

// "N MiB" from `ps -o rss=` output in KiB, or "-".
export function formatRss(psOutput: string): string {
  const kb = psOutput.replace(/\s/g, '')
  return /^\d+$/.test(kb) ? `${Math.floor(Number(kb) / 1024)} MiB` : '-'
}

async function rssForPid(ctx: Context, pid: number): Promise<string> {
  const result = await ctx.runner.capture(
    'ps',
    ['-o', 'rss=', '-p', String(pid)],
    {stderr: 'ignore'},
  )
  return result.code === 0 ? formatRss(result.stdout) : '-'
}

async function dockerMemStatus(
  ctx: Context,
  container: string,
): Promise<string> {
  if (!(await containerRunning(ctx, container))) {
    return 'stopped'
  }

  const stats = await ctx.runner.capture(
    'docker',
    ['stats', '--no-stream', '--format', '{{.MemUsage}}', container],
    {
      stderr: 'ignore',
    },
  )
  const mem = stats.code === 0 ? stats.stdout.trim() : 'running'

  return `running (Docker: ${container}, ${mem})`
}

async function daemonStatus(
  ctx: Context,
  alive: boolean,
  pidFile: string,
  container: string,
): Promise<string> {
  const pid = readPid(pidFile)
  if (alive && pid !== undefined) {
    return `running (native pid ${pid}, ${await rssForPid(ctx, pid)})`
  }

  return dockerMemStatus(ctx, container)
}

export function databaseLines(dbs: string[]): string[] {
  if (dbs.length === 0) {
    return ['Worktree databases: (none)']
  }

  return ['Worktree databases:', ...dbs.map((db) => `  ${db}`)]
}

async function showStatus(ctx: Context): Promise<void> {
  const env = ctx.env

  ctx.out.log(
    `Shared Postgres (127.0.0.1:${env.CIVIFORM_SHARED_PG_PORT}): ${await dockerMemStatus(ctx, PG_CONTAINER)}`,
  )
  ctx.out.log(
    `Shared dev-oidc (127.0.0.1:${env.CIVIFORM_SHARED_OIDC_PORT}): ${await daemonStatus(ctx, oidcDaemonAlive(ctx), oidcPidFile(env), OIDC_CONTAINER)}`,
  )
  ctx.out.log(
    `Shared mock-web-services (127.0.0.1:${env.CIVIFORM_SHARED_MOCK_PORT}): ${await daemonStatus(ctx, mockDaemonAlive(ctx), mockPidFile(env), MOCK_CONTAINER)}`,
  )
  ctx.out.log(
    `Shared Localstack (127.0.0.1:${env.CIVIFORM_SHARED_LOCALSTACK_PORT}): ${await dockerMemStatus(ctx, LOCALSTACK_CONTAINER)}`,
  )

  if (await containerRunning(ctx, PG_CONTAINER)) {
    ctx.out.log('')

    for (const line of databaseLines(await listDbs(ctx, 'cf_%'))) {
      ctx.out.log(line)
    }
  }
}

// Removes the shared Postgres volume. Fails, with Docker's reason, when the
// volume survives (another container still mounts it), since the old data
// would otherwise come back on the next start.
async function destroyVolume(ctx: Context): Promise<number> {
  // A listing, not docker volume inspect: inspect fails the same way for a
  // missing volume and for a Docker that can't be asked.
  const listed = await ctx.runner.capture('docker', [
    'volume',
    'ls',
    '-q',
    '--filter',
    `name=^${PG_VOLUME}$`,
  ])

  if (listed.code !== 0) {
    ctx.out.error(
      `Could not check for the shared Postgres volume ${PG_VOLUME}: ${listed.stderr.trim() || `docker exit ${listed.code}`}`,
    )
    return 1
  }

  if (listed.stdout.split('\n').includes(PG_VOLUME)) {
    const removed = await ctx.runner.capture('docker', [
      'volume',
      'rm',
      PG_VOLUME,
    ])

    if (removed.code !== 0) {
      ctx.out.error(removed.stderr.trimEnd())
      ctx.out.error(
        `Could not remove the shared Postgres volume ${PG_VOLUME}; its databases are still there.`,
      )
      return 1
    }
  }

  ctx.out.log('Shared services stopped and Postgres volume removed.')
  return 0
}

// bin/shared-services --prune [--yes]: drops databases of deleted worktree
// checkouts after asking on the terminal. Without a terminal to ask on it
// refuses (exit 2) unless --yes says to go ahead.
export async function prune(
  ctx: Context,
  args: string[],
  ask: (prompt: string) => Promise<string | undefined> = (prompt) =>
    readLine(ctx, prompt),
): Promise<number> {
  const yes = args.includes('--yes')
  const unknown = args.filter((arg) => arg !== '--yes')

  if (unknown.length > 0) {
    fail(ctx, `Unknown --prune option: ${unknown.join(' ')}`, 2)
  }

  if (!yes && !ctx.tty.stdin) {
    fail(
      ctx,
      'bin/shared-services --prune asks before dropping databases, and stdin is not a terminal. Run it in a terminal, or pass --yes to drop without asking.',
      2,
    )
  }

  return pruneStaleDbs(ctx, async (dbs) => {
    if (yes) {
      return true
    }

    const reply = await ask(`Drop ${dbs.length} database(s)? [y/N] `)
    return /^[Yy]$/.test(reply?.trim() ?? '')
  })
}

export const sharedServices: Command = async (ctx, args) => {
  await loadEnv(ctx)

  const option = args[0] || '--status'

  switch (option) {
    case '--help':
    case '-h':
      ctx.out.log(headerHelp(ctx.repoRoot, 'shared-services'))
      return 0

    case '--status':
      await showStatus(ctx)
      return 0

    case '--start':
      await ensurePostgres(ctx)
      await ensureOidc(ctx)
      await ensureMockServices(ctx)
      await showStatus(ctx)
      return 0

    case '--start-localstack':
      await ensurePostgres(ctx)
      await ensureOidc(ctx)
      await ensureMockServices(ctx)
      await ensureLocalstack(ctx)
      await showStatus(ctx)
      return 0

    case '--stop':
      if (!(await stopAll(ctx))) {
        return 1
      }

      ctx.out.log('Shared services stopped.')
      return 0

    case '--destroy':
      if (!(await stopAll(ctx))) {
        return 1
      }

      return destroyVolume(ctx)

    case '--prune':
      return prune(ctx, args.slice(1))

    default:
      fail(ctx, `Unknown option: ${option}. See bin/shared-services --help`)
  }
}
