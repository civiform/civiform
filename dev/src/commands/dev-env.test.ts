import assert from 'node:assert/strict'
import {existsSync} from 'node:fs'
import {basename, join} from 'node:path'
import {describe, test} from 'node:test'

import {Exit} from '../lib/context.ts'
import {projectBaseName} from '../lib/docker.ts'
import {DEV_META_FILE, DEV_PID_FILE, VITE_PID_FILE} from '../lib/native.ts'
import {stateDir} from '../lib/shared.ts'
import {sharedPostgresUp, testContext, writeFiles} from '../lib/testing.ts'
import {loadEnv} from '../lib/worktree.ts'
import {removeDev, removeDevArgs, stopDev} from './dev-env.ts'

const COMPOSE = 'docker compose -f docker-compose.yml -f docker-compose.dev.yml'
const PROFILES =
  '--profile emulator --profile pgadmin --profile monitoring --profile shell'

function devContext(tty = false) {
  const ctx = testContext({
    env: {CIVIFORM_WORKTREE_SLOT: '0'},
    tty: {stdout: tty},
  })
  writeFiles(ctx.root, {
    [DEV_PID_FILE]: '11\n',
    [VITE_PID_FILE]: '12\n',
    [DEV_META_FILE]: 'mode=native\n',
  })
  ctx.runner.alive.add(11).add(12)
  return ctx
}

describe('stopDev', () => {
  test('stops native servers and the compose project when it has containers', async () => {
    const ctx = devContext()
    ctx.runner.on('docker ps -aq', {stdout: 'abc\n'})

    assert.equal(await stopDev(ctx, []), 0)

    assert.deepEqual(
      ctx.runner.signals.map((signal) => signal.pid),
      [11, 12],
    )
    assert.equal(existsSync(join(ctx.root, DEV_META_FILE)), false)
    assert.equal(
      ctx.runner.lineList('run').at(-1),
      `${COMPOSE} --progress quiet ${PROFILES} stop`,
    )
  })

  test('skips compose when the project has no containers', async () => {
    const ctx = devContext(true)
    assert.equal(await stopDev(ctx, ['--azure']), 0)
    assert.deepEqual(ctx.runner.lineList('run'), [])
  })

  test('two cloud flags still fail', async () => {
    const ctx = devContext()

    await assert.rejects(
      stopDev(ctx, ['--azure', '--aws']),
      (error: unknown) => error instanceof Exit && error.code === 1,
    )
    assert.deepEqual(ctx.stdout, [
      'One cloud provider flag can be set but found both azure and aws',
    ])
  })

  test("a failing compose stop is the script's exit code", async () => {
    const ctx = devContext()
    ctx.runner.on('docker ps -aq', {stdout: 'abc\n'}).on(COMPOSE, {code: 3})

    assert.equal(await stopDev(ctx, []), 3)
  })
})

describe('removeDev', () => {
  test('--keep-volumes keeps volumes', () => {
    assert.deepEqual(removeDevArgs([]), ['-v'])
    assert.deepEqual(removeDevArgs(['--keep-volumes']), [])
  })

  test('downs the project with volumes, removes the network and hints on a TTY', async () => {
    const ctx = devContext(true)
    ctx.runner.on('docker ps -aq', {stdout: 'abc\n'})

    assert.equal(await removeDev(ctx, []), 0)

    const project = ctx.env.COMPOSE_PROJECT_NAME
    assert.deepEqual(ctx.runner.lineList('run'), [
      `${COMPOSE} -p ${project} ${PROFILES} down --remove-orphans -v`,
      `docker network rm ${ctx.env.DOCKER_NETWORK_NAME}`,
    ])
    assert.deepEqual(ctx.stdout, [
      "Run 'docker volume prune' to delete all local state (db, sbt, npm)",
    ])
  })

  test('a failed compose down fails the command; no hint without a TTY or with --keep-volumes', async () => {
    const ctx = devContext()
    ctx.runner
      .on('docker ps -aq', {stdout: 'abc\n'})
      .on(COMPOSE, {code: 1})
      .on('docker network rm', {code: 1})

    assert.equal(await removeDev(ctx, ['--keep-volumes']), 1)
    assert.deepEqual(ctx.stdout, [])
    assert.match(ctx.stderr.join('\n'), /docker compose down failed/)
  })

  test('a missing network is fine', async () => {
    const ctx = devContext()
    ctx.runner
      .on('docker ps -aq', {stdout: 'abc\n'})
      .on('docker network rm', {code: 1})

    assert.equal(await removeDev(ctx, ['--keep-volumes']), 0)
  })

  test('a project with only volumes left still has them removed', async () => {
    const ctx = devContext()
    const project = projectBaseName(ctx.root)
    ctx.runner.on(
      `docker volume ls -q --filter label=com.docker.compose.project=${project}`,
      {stdout: `${project}_db-data\n`},
    )

    assert.equal(await removeDev(ctx, []), 0)
    assert.ok(
      ctx.runner
        .lineList('run')
        .some(
          (line) =>
            line.includes(` -p ${project} `) &&
            line.endsWith('down --remove-orphans -v'),
        ),
    )
  })

  test('with --keep-volumes a project with only volumes is left alone', async () => {
    const ctx = devContext()
    const project = projectBaseName(ctx.root)
    ctx.runner.on(
      `docker volume ls -q --filter label=com.docker.compose.project=${project}`,
      {stdout: `${project}_db-data\n`},
    )

    assert.equal(await removeDev(ctx, ['--keep-volumes']), 0)
    assert.ok(
      !ctx.runner.lineList('run').some((line) => line.includes(' down ')),
    )
  })

  test('never downs a project whose containers another checkout created', async () => {
    const ctx = devContext()
    const project = ctx.env.COMPOSE_PROJECT_NAME ?? ''
    await loadEnv(ctx)
    ctx.runner.on('docker ps -aq', {stdout: 'abc\n'})
    ctx.runner.on(/^docker ps --all --format .*\t/, {
      stdout: 'abc\tx-db-1\t/somewhere/else\n',
    })

    assert.equal(await removeDev(ctx, ['--keep-volumes']), 1)

    assert.ok(
      ctx.runner.lineList('run').every((line) => !line.includes(' down ')),
      project,
    )
    assert.ok(ctx.stderr.some((line) => line.includes('/somewhere/else')))
  })

  test("downs a legacy-named project only when its containers are this checkout's", async () => {
    const ctx = devContext()
    await loadEnv(ctx)
    const legacy = basename(ctx.root)
      .toLowerCase()
      .replace(/[^a-z0-9_-]/g, '')
    ctx.runner.on(
      `docker ps --all --quiet --filter=label=com.docker.compose.project=${legacy}`,
      {
        stdout: 'c\n',
      },
    )
    ctx.runner.on(
      (call) =>
        call.line.includes('{{.Label') &&
        call.line.endsWith(`project=${legacy}`),
      {stdout: `c\t${legacy}-db-1\t${ctx.root}\n`},
    )

    assert.equal(await removeDev(ctx, []), 0)

    assert.ok(
      ctx.runner
        .lineList('run')
        .includes(
          `${COMPOSE} --progress quiet -p ${legacy} ${PROFILES} down --remove-orphans -v`,
        ),
    )
  })
})

describe('removeDev and the native dev database', () => {
  const PSQL = 'psql -h 127.0.0.1 -p 54329 -U postgres -v ON_ERROR_STOP=1'

  async function nativeDb(connections = '0') {
    const ctx = devContext()
    await loadEnv(ctx)
    const db = ctx.env.CIVIFORM_DEV_DB_NAME ?? ''
    sharedPostgresUp(ctx.runner)
    ctx.runner.on(/-Atc SELECT datname FROM pg_database/, {stdout: `${db}\n`})
    ctx.runner.on(/-Atc SELECT count\(\*\) FROM pg_stat_activity/, {
      stdout: `${connections}\n`,
    })
    return {ctx, db}
  }

  const drops = (ctx: ReturnType<typeof devContext>) =>
    ctx.runner.lineList().filter((line) => line.includes('DROP DATABASE'))

  test("drops this worktree's own native dev database", async () => {
    const {ctx, db} = await nativeDb()

    assert.equal(await removeDev(ctx, []), 0)
    assert.deepEqual(drops(ctx), [
      `${PSQL} -d postgres -q -c DROP DATABASE IF EXISTS "${db}";`,
    ])
  })

  test('a stopped shared Postgres with its volume kept: says the database was kept, exit 1', async () => {
    const ctx = devContext()
    await loadEnv(ctx)
    ctx.runner.on('docker inspect -f {{.State.Running}} civiform-shared-pg', {
      code: 1,
    })
    ctx.runner.on(
      'docker volume ls -q --filter name=^civiform-shared-pg-data$',
      {stdout: 'civiform-shared-pg-data\n'},
    )

    assert.equal(await removeDev(ctx, []), 1)
    assert.match(
      ctx.stderr.join('\n'),
      /Kept cf_wt0_[0-9a-f]{6}_dev \(if it exists\): the shared Postgres isn't running/,
    )
  })

  test('no shared Postgres at all: nothing to drop', async () => {
    const ctx = devContext()
    ctx.runner.on('docker inspect -f {{.State.Running}} civiform-shared-pg', {
      code: 1,
    })

    assert.equal(await removeDev(ctx, []), 0)
  })

  test('--keep-volumes keeps it', async () => {
    const {ctx} = await nativeDb()

    assert.equal(await removeDev(ctx, ['--keep-volumes']), 0)
    assert.deepEqual(drops(ctx), [])
  })

  test('a CIVIFORM_DEV_DB_NAME override is never dropped', async () => {
    const {ctx} = await nativeDb()
    ctx.env.CIVIFORM_DEV_DB_NAME = 'cf_wt9_aaaaaa_dev'
    ctx.runner.on(/-Atc SELECT datname FROM pg_database/, {
      stdout: 'cf_wt9_aaaaaa_dev\n',
    })

    assert.equal(await removeDev(ctx, []), 0)
    assert.deepEqual(drops(ctx), [])
  })

  test('a database another checkout owns, or one in use, is kept', async () => {
    const owned = await nativeDb()
    writeFiles(stateDir(owned.ctx.env), {
      'db-owners.tsv': `${owned.db}\t/somewhere/else\n`,
    })
    assert.equal(await removeDev(owned.ctx, []), 0)
    assert.deepEqual(drops(owned.ctx), [])

    const busy = await nativeDb('1')
    assert.equal(await removeDev(busy.ctx, []), 1)
    assert.deepEqual(drops(busy.ctx), [])
    assert.match(busy.ctx.stderr.join('\n'), /1 open connection/)
  })
})
