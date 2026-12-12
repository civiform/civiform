// bin/stop-dev and bin/remove-dev: stop, or stop and delete, this worktree's
// dev environment, native or Docker. Like the scripts (set +e), a failing
// step doesn't stop the ones after it.

import {join} from 'node:path'

import {Exit, info} from '../lib/context.ts'
import {stopDaemon} from '../lib/daemon.ts'
import {
  compose,
  containerRunning,
  legacyHasResources,
  mayRemoveProject,
  progressFlags,
  projectHasContainers,
  setProjectName,
  worktreeProjects,
} from '../lib/docker.ts'
import {DEV_META_FILE, DEV_PID_FILE, VITE_PID_FILE} from '../lib/native.ts'
import {
  dbConnections,
  dbOwner,
  dropDb,
  listDbs,
  PG_CONTAINER,
  PG_VOLUME,
} from '../lib/shared.ts'
import {removeQuietly} from '../lib/util.ts'
import {wt} from '../lib/worktree.ts'
import {
  ensureOnlyOneCloudProvider,
  localstackEmulator,
  parseOrExit,
} from '../lib/emulators.ts'

import type {Command, Context, Env} from '../lib/context.ts'

const PROFILES = [
  '--profile',
  'emulator',
  '--profile',
  'pgadmin',
  '--profile',
  'monitoring',
  '--profile',
  'shell',
]

async function stopNativeDevServers(ctx: Context): Promise<void> {
  await stopDaemon(ctx, join(ctx.root, DEV_PID_FILE))
  await stopDaemon(ctx, join(ctx.root, VITE_PID_FILE))
  removeQuietly(join(ctx.root, DEV_META_FILE))
}

// Drops this worktree's native dev database, the counterpart of the Docker
// stack's volumes. Only a database that is verifiably this checkout's: its
// default name (cf_<this worktree's id>_dev, which hashes this checkout's
// path), no other checkout recorded as its owner, and nobody connected. A
// CIVIFORM_DEV_DB_NAME override is never dropped. Returns 1 if the drop
// failed.
export async function dropNativeDevDb(ctx: Context): Promise<number> {
  const db = wt(ctx, 'CIVIFORM_DEV_DB_NAME')
  const mine = `cf_${wt(ctx, 'CIVIFORM_WORKTREE_ID')}_dev`

  if (db !== mine) {
    info(
      ctx,
      `Keeping ${db}: CIVIFORM_DEV_DB_NAME isn't this worktree's own database.`,
    )
    return 0
  }

  if (!(await containerRunning(ctx, PG_CONTAINER))) {
    // Its databases are still in the kept volume; they can't be listed or
    // dropped without Postgres.
    const volume = await ctx.runner.capture('docker', [
      'volume',
      'ls',
      '-q',
      '--filter',
      `name=^${PG_VOLUME}$`,
    ])
    if (volume.code === 0 && !volume.stdout.split('\n').includes(PG_VOLUME)) {
      return 0
    }

    ctx.out.error(
      `Kept ${db} (if it exists): the shared Postgres isn't running, so its databases can't be dropped. Start it with bin/shared-services --start and run bin/remove-dev again.`,
    )
    return 1
  }

  if (!(await listDbs(ctx, db)).includes(db)) {
    return 0
  }

  const owner = dbOwner(ctx.env, db)
  if (owner !== undefined && owner !== ctx.root) {
    info(ctx, `Keeping ${db}: it's recorded as ${owner}'s database.`)
    return 0
  }

  const connections = await dbConnections(ctx, db)
  if (connections !== 0) {
    ctx.out.error(
      `Keeping ${db}: ${connections ?? 'unknown'} open connection(s). Stop whatever uses it and run bin/remove-dev again.`,
    )
    return 1
  }

  if (!(await dropDb(ctx, db))) {
    return 1
  }

  info(ctx, `Dropped the native dev database ${db}.`)
  return 0
}

// stop-dev accepts --azure and --aws (and ignores anything else), checking
// that only one cloud provider is named.
export function checkStopDevArgs(args: string[], env: Env): void {
  let state = localstackEmulator(env)

  for (const arg of args) {
    if (arg === '') {
      break
    }

    if (arg === '--azure' || arg === '--aws') {
      state = ensureOnlyOneCloudProvider(state, arg.slice(2))
      if (arg === '--azure') {
        state = {...state, cloudProvider: 'azure'}
      }
    }
  }
}

export const stopDev: Command = async (ctx, args) => {
  await setProjectName(ctx, 'dev')
  await stopNativeDevServers(ctx)

  parseOrExit(ctx, () => checkStopDevArgs(args, ctx.env))

  if (await projectHasContainers(ctx)) {
    return compose(ctx, 'dev', [...progressFlags(ctx.tty), ...PROFILES, 'stop'])
  }

  return 0
}

// The volumes a Compose project keeps, or Docker's error.
async function projectVolumes(
  ctx: Context,
  name: string,
): Promise<{names: string[]} | {error: string}> {
  const result = await ctx.runner.capture('docker', [
    'volume',
    'ls',
    '-q',
    '--filter',
    `label=com.docker.compose.project=${name}`,
  ])
  if (result.code !== 0) {
    return {error: result.stderr.trim() || `exit ${result.code}`}
  }

  return {names: result.stdout.split('\n').filter(Boolean)}
}

export function removeDevArgs(args: string[]): string[] {
  return args[0] === '--keep-volumes' ? [] : ['-v']
}

export const removeDev: Command = async (ctx, args) => {
  await setProjectName(ctx, 'dev')
  await stopNativeDevServers(ctx)

  const volumeFlags = removeDevArgs(args)
  let code = 0

  // The native server's data lives in the shared Postgres, not a volume.
  if (volumeFlags.length > 0) {
    code = await dropNativeDevDb(ctx)
  }

  // This checkout's dev project, then any it had under a legacy name, each
  // only once its containers show they are this checkout's.
  const devProjects = (await worktreeProjects(ctx)).filter(
    (project) => project.kind === 'dev',
  )

  for (const project of devProjects) {
    if (project.legacy && !(await legacyHasResources(ctx, project.name))) {
      continue
    }

    let removable: boolean
    try {
      removable = await mayRemoveProject(ctx, project)
    } catch (error) {
      // Docker couldn't say whose the project is: keep it.
      if (!(error instanceof Exit)) {
        throw error
      }

      ctx.out.error(
        `Keeping Docker project ${project.name}: could not list its containers.`,
      )
      code = 1
      continue
    }

    if (!removable) {
      code = project.legacy ? code : 1
      continue
    }

    // A project with no containers can still hold volumes (its database
    // among them), which down -v removes too.
    if (!project.legacy && !(await projectHasContainers(ctx))) {
      const volumes =
        volumeFlags.length > 0
          ? await projectVolumes(ctx, project.name)
          : {names: []}

      if ('error' in volumes) {
        ctx.out.error(
          `Keeping Docker project ${project.name}: could not list its volumes: ${volumes.error}`,
        )
        code = 1
        continue
      }

      if (volumes.names.length === 0) {
        continue
      }
    }

    const down = await compose(ctx, 'dev', [
      ...progressFlags(ctx.tty),
      '-p',
      project.name,
      ...PROFILES,
      'down',
      '--remove-orphans',
      ...volumeFlags,
    ])
    if (down !== 0) {
      ctx.out.error(
        `docker compose down failed for ${project.name} (exit ${down}); some of its containers or volumes may be left.`,
      )
      code = 1
    }
    await ctx.runner.run(
      'docker',
      ['network', 'rm', `${project.name}_default`],
      {
        stderr: 'ignore',
      },
    )
  }

  if (volumeFlags.length > 0 && ctx.tty.stdout) {
    ctx.out.log(
      "Run 'docker volume prune' to delete all local state (db, sbt, npm)",
    )
  }

  return code
}
