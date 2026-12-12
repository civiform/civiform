import assert from 'node:assert/strict'
import {
  chmodSync,
  existsSync,
  mkdirSync,
  readFileSync,
  renameSync,
  rmSync,
} from 'node:fs'
import {join} from 'node:path'
import {describe, test} from 'node:test'

import {prune, sharedServices} from '../commands/shared-services.ts'
import {Exit} from './context.ts'
import {
  BUCKETS,
  bucketEnv,
  CREATE_BUCKET_XML,
  createDbsSql,
  ensureDbs,
  ensureLocalstack,
  ensureMockServices,
  ensureOidc,
  ensurePostgres,
  hostsFileContent,
  localstackRunArgs,
  mockKey,
  oidcKey,
  PG_PORTS_FORMAT,
  oidcBindFile,
  oidcKeyFile,
  postgresRunArgs,
  psql,
  psqlCommand,
  pruneStaleDbs,
  pruneVerdict,
  stateDir,
  toolsDir,
  UNSAFE_PG_SETTINGS,
  worktreeBucketList,
  worktreeBuckets,
} from './shared.ts'
import {sharedPostgresUp, testContext, writeFiles} from './testing.ts'
import {worktreeId} from './worktree.ts'

import type {TestContext} from './testing.ts'

const PG_IMAGE = 'postgres:16.16'
const LS_IMAGE = 'localstack/localstack:4.14.0'
const PSQL = 'psql -h 127.0.0.1 -p 54329 -U postgres -v ON_ERROR_STOP=1'
const OIDC_URL = 'http://127.0.0.1:3391/.well-known/openid-configuration'
const LS = 'http://127.0.0.1:4567'

function coldContext(env: Record<string, string> = {}): TestContext {
  const ctx = testContext({env: {CIVIFORM_WORKTREE_SLOT: '0', ...env}})
  writeFiles(ctx.root, {
    'init_postgres.sql': 'CREATE ROLE x;\n',
    'test-support/package.json': '{}',
    'test-support/package-lock.json': '{}',
    'test-support/test_oidc_provider.js': '// oidc',
  })

  ctx.runner.on(
    'docker compose --profile * -f test-support/unit-test-docker-compose.yml config',
    {stdout: JSON.stringify({services: {db: {image: PG_IMAGE}}})},
  )
  ctx.runner.on('docker compose --profile * -f docker-compose.yml config', {
    stdout: JSON.stringify({services: {localstack: {image: LS_IMAGE}}}),
  })
  ctx.runner.on('docker inspect -f {{.State.Running}}', {code: 1})

  // The shared Postgres runs, on the configured port, once started.
  const pgStarted = () =>
    ctx.runner
      .lineList('run')
      .some((line) =>
        line.startsWith('docker run -d --name civiform-shared-pg'),
      )
  ctx.runner.on(
    'docker inspect -f {{.State.Running}} civiform-shared-pg',
    () => (pgStarted() ? {stdout: 'true\n'} : {code: 1}),
  )
  ctx.runner.on(
    `docker inspect -f ${PG_PORTS_FORMAT} civiform-shared-pg`,
    () => (pgStarted() ? {stdout: '127.0.0.1:54329 \n'} : {code: 1}),
  )
  return ctx
}

// A directory that exists, standing in for a live worktree checkout.
function tempLive(): string {
  return testContext().root
}

const spawnedYet = (ctx: TestContext) =>
  ctx.runner.lineList('spawnDetached').length > 0

describe('the shared Postgres port', () => {
  test('a container published on another port is rejected before any SQL', async () => {
    // Another checkout changed the shared port: host psql and Play would
    // reach whatever listens on 54329 while dumps use the container.
    const ctx = coldContext()
    sharedPostgresUp(ctx.runner, '127.0.0.1:55555')

    await assert.rejects(
      ensureDbs(ctx, ['cf_wt0_abc_dev']),
      (error: unknown) => error instanceof Exit && error.code === 1,
    )

    assert.match(
      ctx.stderr.join('\n'),
      /civiform-shared-pg publishes Postgres on 127\.0\.0\.1:55555, not 127\.0\.0\.1:54329 \(CIVIFORM_SHARED_PG_PORT\)/,
    )
    assert.ok(!ctx.runner.lineList().some((line) => line.startsWith('psql ')))
    assert.ok(
      !ctx.runner.lineList().some((line) => line.startsWith('docker run ')),
    )
  })

  test('a container published on all interfaces only is rejected too', async () => {
    const ctx = coldContext()
    sharedPostgresUp(ctx.runner, '0.0.0.0:54329')

    await assert.rejects(ensurePostgres(ctx), Exit)
    assert.ok(!ctx.runner.lineList().some((line) => line.startsWith('psql ')))
  })

  test('without the container, no SQL goes to whatever listens on the port', async () => {
    const ctx = coldContext()

    const result = await psql(ctx, ['-d', 'postgres', '-c', 'select 1'])

    assert.equal(result.code, 1)
    assert.match(result.stderr, /civiform-shared-pg\) is not running/)
    assert.ok(!ctx.runner.lineList().some((line) => line.startsWith('psql ')))
  })

  test('the matching port is checked once per command', async () => {
    const ctx = coldContext()
    sharedPostgresUp(ctx.runner)

    await psql(ctx, ['-c', 'select 1'])
    await psql(ctx, ['-c', 'select 2'])

    assert.equal(
      ctx.runner
        .lineList('capture')
        .filter((line) => line.includes('NetworkSettings.Ports')).length,
      1,
    )
    assert.equal(
      ctx.runner.lineList().filter((line) => line.startsWith('psql ')).length,
      2,
    )
  })
})

describe('durable shared Postgres', () => {
  test('the cluster runs with the durable defaults and a stop timeout', () => {
    const args = postgresRunArgs({CIVIFORM_SHARED_PG_PORT: '54329'}, PG_IMAGE)

    for (const setting of UNSAFE_PG_SETTINGS) {
      assert.ok(!args.includes(setting), setting)
    }
    for (const setting of ['fsync', 'full_page_writes', 'synchronous_commit']) {
      assert.ok(!args.some((arg) => arg.startsWith(`${setting}=`)), setting)
    }
    assert.deepEqual(args.slice(6, 8), ['--stop-timeout', '60'])
  })

  test('only disposable test databases turn off synchronous commits, for themselves', () => {
    assert.ok(!createDbsSql(['cf_wt0_abc_dev']).includes('synchronous_commit'))
    assert.match(
      createDbsSql(['cf_wt0_abc_ut_0'], true),
      /^ALTER DATABASE cf_wt0_abc_ut_0 SET synchronous_commit = off;$/m,
    )
  })

  test('a running container started with fsync off is shut down cleanly and recreated', async () => {
    const ctx = coldContext()
    let recreated = false
    ctx.runner.on(/^docker run -d --name civiform-shared-pg/, () => {
      recreated = true
      return {}
    })
    ctx.runner.on('docker inspect -f {{.State.Running}} civiform-shared-pg', {
      stdout: 'true\n',
    })
    ctx.runner.on(`docker inspect -f ${PG_PORTS_FORMAT} civiform-shared-pg`, {
      stdout: '127.0.0.1:54329 \n',
    })
    ctx.runner.on('docker inspect -f {{json .Args}} civiform-shared-pg', () =>
      recreated
        ? {stdout: '["-c","wal_level=minimal"]\n'}
        : {stdout: '["-c","fsync=off","-c","synchronous_commit=off"]\n'},
    )

    await ensurePostgres(ctx)

    const lines = ctx.runner.lineList()
    const stop = lines.indexOf('docker stop --time 60 civiform-shared-pg')
    assert.ok(stop >= 0)
    assert.ok(lines.indexOf('docker rm civiform-shared-pg') > stop)
    assert.ok(recreated)
    assert.ok(
      !lines.some(
        (line) => line.startsWith('docker run') && line.includes('fsync=off'),
      ),
    )
  })
})

describe('ensurePostgres', () => {
  test('starts the container on a cold machine and waits for psql', async () => {
    const ctx = coldContext()
    ctx.runner.on(`${PSQL} -d postgres -c select 1`, {code: 2}, 3)

    await ensurePostgres(ctx)

    const runs = ctx.runner.lineList('run')
    assert.deepEqual(runs, [
      'docker rm -f civiform-shared-pg',
      ['docker', ...postgresRunArgs(ctx.env, PG_IMAGE)].join(' '),
    ])
    assert.match(runs[1] ?? '', /-p 127\.0\.0\.1:54329:5432 /)
    assert.equal(
      readFileSync(join(stateDir(ctx.env), 'init_postgres.sql'), 'utf8'),
      'CREATE ROLE x;\n',
    )

    // The container wasn't running, so the only probes are after the start:
    // three failures, then ready. The lock is released afterwards.
    assert.deepEqual(ctx.runner.slept, [500, 500, 500])
    assert.equal(existsSync(join(stateDir(ctx.env), '.lock')), false)
  })

  test('fails with the logs hint when Postgres never answers', async () => {
    const ctx = coldContext()
    ctx.runner.on(`${PSQL} -d postgres -c select 1`, {code: 2})

    await assert.rejects(ensurePostgres(ctx), Exit)
    assert.deepEqual(ctx.stderr, [
      "Shared Postgres (civiform-shared-pg) didn't become ready. See: docker logs civiform-shared-pg",
    ])
    assert.equal(ctx.runner.slept.length, 60)
  })

  test('waits for a running container that is still starting up', async () => {
    const ctx = coldContext()
    sharedPostgresUp(ctx.runner)
    ctx.runner.on(`${PSQL} -d postgres -c select 1`, {code: 2}, 2)

    await ensurePostgres(ctx)

    // One probe before the lock fails, then the locked path keeps polling
    // instead of returning because the container is running.
    assert.deepEqual(ctx.runner.lineList('run'), [])
    assert.deepEqual(ctx.runner.slept, [500])
  })

  test('falls back to docker exec psql without a host psql', async () => {
    const ctx = coldContext()
    ctx.runner.missing.add('psql')
    sharedPostgresUp(ctx.runner)

    await ensurePostgres(ctx)
    assert.equal(
      ctx.runner.lineList('capture').at(-1),
      'docker exec -i -e PGPASSWORD=example civiform-shared-pg psql -U postgres -v ON_ERROR_STOP=1 -d postgres -c select 1',
    )
  })
})

describe('ensureDbs', () => {
  test('creates missing databases with one \\gexec script', async () => {
    const ctx = coldContext()
    sharedPostgresUp(ctx.runner)

    await ensureDbs(ctx, ['cf_a_0', 'cf_a_1'])

    const create = ctx.runner.calls.find((call) =>
      call.line.startsWith(`${PSQL} -d postgres -q`),
    )
    const input = (create?.opts as {input?: string}).input ?? ''
    assert.equal(input.match(/\\gexec/g)?.length, 2)
    assert.match(input, /CREATE DATABASE cf_a_1' WHERE NOT EXISTS/)
  })

  test('records this checkout as the owner of the databases', async () => {
    const ctx = coldContext()
    sharedPostgresUp(ctx.runner)

    await ensureDbs(ctx, ['cf_a_0'])

    assert.equal(
      readFileSync(join(stateDir(ctx.env), 'db-owners.tsv'), 'utf8'),
      `cf_a_0\t${ctx.root}\n`,
    )
  })

  test('rejects names that could escape the SQL', async () => {
    const ctx = coldContext()
    sharedPostgresUp(ctx.runner)

    await assert.rejects(ensureDbs(ctx, ["x'; DROP"]), Exit)
    assert.deepEqual(ctx.stderr, ["Invalid database name: x'; DROP"])
    assert.ok(!ctx.runner.lineList().some((line) => line.includes('-q')))
  })
})

describe('ensureOidc', () => {
  test('builds and starts the native daemon with Node 24+', async () => {
    const ctx = coldContext()
    ctx.runner.on('node -v', {stdout: 'v24.2.0\n'})
    ctx.runner.on('npm -v', {stdout: '12.1.0\n'})
    ctx.runner.onHttp(OIDC_URL, () => (spawnedYet(ctx) ? 200 : undefined))

    await ensureOidc(ctx)

    const key = oidcKey(ctx.root)
    const dir = join(toolsDir(ctx.env), `oidc-node-${key}`)
    assert.ok(existsSync(join(dir, '.installed')))
    assert.ok(existsSync(join(dir, 'test_oidc_provider.js')))

    const spawn = ctx.runner.calls.find(
      (call) => call.method === 'spawnDetached',
    )
    assert.equal(spawn?.line, `node ${dir}/test_oidc_provider.js`)
    const env = (spawn?.opts as {env: Record<string, string>}).env
    assert.equal(env.OIDC_PORT, '3391')
    assert.equal(env.OIDC_HOST, '127.0.0.1')
    assert.equal(env.NODE_OPTIONS, '--max-old-space-size=192')
    assert.equal(readFileSync(oidcKeyFile(ctx.env), 'utf8'), `${key}\n`)
    assert.ok(
      !ctx.runner.lineList().some((line) => line.startsWith('docker run')),
    )
  })

  test('falls back to the Docker image when Node is too old', async () => {
    const ctx = coldContext()
    ctx.runner.on('node -v', {stdout: 'v22.11.0\n'})
    let started = false
    ctx.runner.on(/^docker run -d --name civiform-shared-oidc/, () => {
      started = true
      return {}
    })
    ctx.runner.onHttp(OIDC_URL, () => (started ? 200 : undefined))

    await ensureOidc(ctx)

    const runs = ctx.runner.lineList('run')
    assert.deepEqual(runs.slice(0, 2), [
      'docker image inspect civiform-oidc-provider:latest',
      'docker rm -f civiform-shared-oidc',
    ])
    assert.match(
      runs[2] ?? '',
      /^docker run -d --name civiform-shared-oidc .* -p 127\.0\.0\.1:3391:3391 -e OIDC_PORT=3391 .*civiform-oidc-provider$/,
    )
    assert.equal(ctx.runner.lineList('spawnDetached').length, 0)
  })

  test('CIVIFORM_SHARED_DOCKER=1 forces the Docker image', async () => {
    const ctx = coldContext({CIVIFORM_SHARED_DOCKER: '1'})
    ctx.runner.onHttp(OIDC_URL, () =>
      ctx.runner.lineList('run').some((line) => line.startsWith('docker run'))
        ? 200
        : undefined,
    )

    await ensureOidc(ctx)
    assert.ok(!ctx.runner.lineList().includes('node -v'))
  })
})

describe('shared daemon builds', () => {
  function runningOidc(key: string, bind = '127.0.0.1'): TestContext {
    const ctx = coldContext()
    ctx.runner.onHttp(OIDC_URL, 200)
    writeFiles(stateDir(ctx.env), {
      'dev-oidc.pid': '77\n',
      'dev-oidc.key': `${key}\n`,
      'dev-oidc.bind': `${bind}\n`,
    })
    ctx.runner.alive.add(77)
    return ctx
  }

  test('a healthy daemon built from the same files is reused', async () => {
    const ctx = runningOidc('')
    writeFiles(stateDir(ctx.env), {'dev-oidc.key': `${oidcKey(ctx.root)}\n`})

    await ensureOidc(ctx)

    assert.deepEqual(ctx.runner.signals, [])
    assert.equal(ctx.runner.lineList('spawnDetached').length, 0)
  })

  test('a healthy daemon built from other files is a reported conflict', async () => {
    const ctx = runningOidc('0123456789abcdef')

    await assert.rejects(ensureOidc(ctx), Exit)

    assert.match(
      ctx.stderr.join('\n'),
      /shared dev-oidc daemon runs a build .* differs .*CIVIFORM_SHARED_RESTART=1/,
    )
    assert.deepEqual(ctx.runner.signals, [])
  })

  test('CIVIFORM_SHARED_RESTART=1 replaces a daemon with another build', async () => {
    const ctx = runningOidc('0123456789abcdef')
    ctx.env.CIVIFORM_SHARED_RESTART = '1'
    ctx.runner.onHttp(OIDC_URL, () =>
      ctx.runner.alive.size > 0 ? 200 : undefined,
    )
    ctx.runner.on('node -v', {stdout: 'v24.2.0\n'})
    ctx.runner.on('npm -v', {stdout: '12.1.0\n'})

    await ensureOidc(ctx)

    assert.deepEqual(ctx.runner.signals[0], {
      pid: 77,
      signal: 'SIGTERM',
      group: true,
    })
    assert.equal(ctx.runner.lineList('spawnDetached').length, 1)
    assert.equal(
      readFileSync(oidcKeyFile(ctx.env), 'utf8'),
      `${oidcKey(ctx.root)}\n`,
    )
  })

  test('an untracked listener on the port (no live pid, no container) is a conflict, not reused', async () => {
    const ctx = coldContext()
    ctx.runner.onHttp(OIDC_URL, 200)

    await assert.rejects(ensureOidc(ctx), Exit)

    assert.match(
      ctx.stderr.join('\n'),
      /isn't the shared dev-oidc \(no live pid in .*dev-oidc\.pid, no civiform-shared-oidc container\)/,
    )
    assert.equal(ctx.runner.lineList('spawnDetached').length, 0)
  })

  test('the fallback container answering is reused unchecked', async () => {
    const ctx = coldContext()
    ctx.runner.onHttp(OIDC_URL, 200)
    ctx.runner.on('docker inspect -f {{.State.Running}} civiform-shared-oidc', {
      stdout: 'true\n',
    })

    await ensureOidc(ctx)

    assert.equal(ctx.runner.lineList('spawnDetached').length, 0)
    assert.deepEqual(ctx.stderr, [])
  })

  test('a daemon left listening on all interfaces is a reported conflict on a default run', async () => {
    const ctx = runningOidc('', '0.0.0.0')
    writeFiles(stateDir(ctx.env), {'dev-oidc.key': `${oidcKey(ctx.root)}\n`})

    await assert.rejects(ensureOidc(ctx), Exit)

    assert.match(
      ctx.stderr.join('\n'),
      /dev-oidc daemon listens on 0\.0\.0\.0, not 127\.0\.0\.1 .*CIVIFORM_SHARED_RESTART=1/,
    )
    assert.deepEqual(ctx.runner.signals, [])
  })

  test('a daemon with no recorded address is not trusted to be on loopback', async () => {
    const ctx = runningOidc('')
    writeFiles(stateDir(ctx.env), {'dev-oidc.key': `${oidcKey(ctx.root)}\n`})
    rmSync(oidcBindFile(ctx.env))

    await assert.rejects(ensureOidc(ctx), Exit)
    assert.match(ctx.stderr.join('\n'), /an unrecorded address/)
  })

  test('the address the daemon was started with is recorded and matched', async () => {
    const ctx = runningOidc('', '0.0.0.0')
    ctx.env.CIVIFORM_NATIVE_BIND_ADDRESS = '0.0.0.0'
    writeFiles(stateDir(ctx.env), {'dev-oidc.key': `${oidcKey(ctx.root)}\n`})

    await ensureOidc(ctx)
    assert.equal(ctx.runner.signals.length, 0)

    // CIVIFORM_SHARED_RESTART=1 brings it back to loopback, and records that.
    delete ctx.env.CIVIFORM_NATIVE_BIND_ADDRESS
    ctx.env.CIVIFORM_SHARED_RESTART = '1'
    ctx.runner.onHttp(OIDC_URL, () =>
      ctx.runner.alive.size > 0 ? 200 : undefined,
    )
    ctx.runner.on('node -v', {stdout: 'v24.2.0\n'})
    ctx.runner.on('npm -v', {stdout: '12.1.0\n'})

    await ensureOidc(ctx)

    assert.equal(ctx.runner.signals[0]?.pid, 77)
    assert.equal(readFileSync(oidcBindFile(ctx.env), 'utf8'), '127.0.0.1\n')
    assert.ok(
      ctx.runner.calls.some(
        (call) =>
          call.method === 'spawnDetached' &&
          call.opts.env?.OIDC_HOST === '127.0.0.1',
      ),
    )
  })

  test('the mock key changes when a fixture is renamed', () => {
    const root = testContext().root
    writeFiles(root, {
      'mock-web-services/package.json': '{}',
      'mock-web-services/package-lock.json': '{}',
      'mock-web-services/tsconfig.json': '{}',
      'server/test/resources/esri/a.json': '{"x":1}',
    })
    const before = mockKey(root)

    renameSync(
      join(root, 'server/test/resources/esri/a.json'),
      join(root, 'server/test/resources/esri/b.json'),
    )
    assert.notEqual(mockKey(root), before)
  })

  test('the native mock server listens on the configured port, on loopback', async () => {
    const ctx = coldContext({CIVIFORM_SHARED_MOCK_PORT: '8100'})
    ctx.runner.on('node -v', {stdout: 'v24.2.0\n'})
    ctx.runner.on('npm -v', {stdout: '12.1.0\n'})
    writeFiles(ctx.root, {
      'mock-web-services/package.json': '{}',
      'mock-web-services/package-lock.json': '{}',
      'mock-web-services/tsconfig.json': '{}',
      'mock-web-services/src/server.ts': '',
      'server/test/resources/esri/a.json': '{}',
      'server/test/resources/geojson/b.json': '{}',
    })
    ctx.runner.onHttp('http://127.0.0.1:8100/api-bridge/health-check', () =>
      spawnedYet(ctx) ? 200 : undefined,
    )

    await ensureMockServices(ctx)

    const spawn = ctx.runner.calls.find(
      (call) => call.method === 'spawnDetached',
    )
    const env = (spawn?.opts as {env: Record<string, string>}).env
    assert.equal(env.MOCK_WEB_SERVICES_PORT, '8100')
    assert.equal(env.MOCK_WEB_SERVICES_HOST, '127.0.0.1')
  })
})

describe('ensureLocalstack', () => {
  test('replaces a running container that publishes another port', async () => {
    const ctx = coldContext()
    ctx.runner.onHttp(`${LS}/`, 200)
    ctx.runner.on(
      'docker inspect -f {{.State.Running}} civiform-shared-localstack',
      {stdout: 'true\n'},
    )
    ctx.runner.on(
      /^docker inspect -f \{\{range \(index \.HostConfig\.PortBindings/,
      {
        stdout: '4566\n',
      },
    )
    let up = false
    ctx.runner.on(/^docker run -d --name civiform-shared-localstack/, () => {
      up = true
      return {}
    })
    ctx.runner.onHttp(`${LS}/_localstack/health`, () =>
      up
        ? {
            status: 200,
            headers: {},
            body: JSON.stringify({services: {s3: 'running', ses: 'running'}}),
          }
        : undefined,
    )
    ctx.runner.onHttp(`${LS}/civiform-local-s3`, 200)

    await ensureLocalstack(ctx, ['noreply+wt0_x-bt@fake.identity'])

    assert.ok(up)
    assert.ok(
      ctx.runner
        .lineList('run')
        .includes('docker rm -f civiform-shared-localstack'),
    )
    const verified = ctx.runner.httpCalls
      .filter((call) => call.opts.method === 'POST')
      .map((call) => new URLSearchParams(call.opts.body).get('EmailAddress'))
    assert.deepEqual(verified, [
      'noreply@fake.identity',
      'noreply+wt0_x-bt@fake.identity',
    ])
  })

  test('starts Localstack, creates both buckets and verifies the SES identity', async () => {
    const ctx = coldContext()
    // Rules are prefix matches and later ones win, so the catch-all for the
    // SES endpoint goes first.
    ctx.runner.onHttp(`${LS}/`, 200)
    let up = false
    ctx.runner.on(/^docker run -d --name civiform-shared-localstack/, () => {
      up = true
      return {}
    })
    ctx.runner.onHttp(`${LS}/_localstack/health`, () =>
      up
        ? {
            status: 200,
            headers: {},
            body: JSON.stringify({services: {s3: 'running', ses: 'available'}}),
          }
        : undefined,
    )
    ctx.runner.onHttp(`${LS}/civiform-local-s3`, (_url, opts) =>
      opts.method === 'PUT' ? 200 : 404,
    )

    await ensureLocalstack(ctx)

    assert.ok(
      ctx.runner
        .lineList('run')
        .includes(
          ['docker', ...localstackRunArgs(ctx.env, LS_IMAGE)].join(' '),
        ),
    )

    const puts = ctx.runner.httpCalls.filter(
      (call) => call.opts.method === 'PUT',
    )
    assert.deepEqual(
      puts.map((call) => call.url),
      [`${LS}/civiform-local-s3`, `${LS}/civiform-local-s3-public`],
    )
    assert.equal(puts[0]?.opts.body, CREATE_BUCKET_XML)
    assert.match(
      puts[0]?.opts.headers?.Authorization ?? '',
      /\/s3\/aws4_request/,
    )

    const ses = ctx.runner.httpCalls.find((call) => call.opts.method === 'POST')
    assert.equal(
      ses?.opts.body,
      'Action=VerifyEmailIdentity&Version=2010-12-01&EmailAddress=noreply%40fake.identity',
    )
  })

  test('a failed bucket create fails the command', async () => {
    const ctx = coldContext()
    ctx.runner.on(
      'docker inspect -f {{.State.Running}} civiform-shared-localstack',
      {
        stdout: 'true\n',
      },
    )
    ctx.runner.onHttp(`${LS}/_localstack/health`, {
      status: 200,
      headers: {},
      body: JSON.stringify({services: {s3: 'available', ses: 'running'}}),
    })
    ctx.runner.onHttp(`${LS}/civiform-local-s3`, 500)

    await assert.rejects(ensureLocalstack(ctx), Exit)
    assert.match(
      ctx.stderr.at(-1) ?? '',
      /Could not create S3 bucket civiform-local-s3 .*HTTP 500/,
    )
  })
})

describe('per-worktree S3 buckets', () => {
  test('each worktree and environment has its own pair of valid bucket names', () => {
    const a = {CIVIFORM_WORKTREE_ID: worktreeId(0, '/a/civiform')}
    const b = {CIVIFORM_WORKTREE_ID: worktreeId(1, '/b/civiform')}

    assert.deepEqual(
      worktreeBuckets({CIVIFORM_WORKTREE_ID: 'wt3_abc123'}, 'dev'),
      {
        applicant: 'civiform-local-s3-wt3-abc123-dev',
        public: 'civiform-local-s3-wt3-abc123-dev-public',
      },
    )

    const names = [
      ...worktreeBucketList(a, 'dev'),
      ...worktreeBucketList(a, 'bt'),
      ...worktreeBucketList(b, 'dev'),
      ...worktreeBucketList(b, 'bt'),
    ]
    assert.equal(new Set(names).size, 8)
    assert.ok(!names.some((name) => BUCKETS.includes(name)))

    for (const name of names) {
      assert.match(name, /^[a-z0-9][a-z0-9-]{1,61}[a-z0-9]$/, name)
    }
  })

  test("the server's Play config points at its own buckets through the cloud.conf settings", () => {
    assert.deepEqual(bucketEnv({CIVIFORM_WORKTREE_ID: 'wt3_abc123'}, 'bt'), {
      AWS_S3_BUCKET_NAME: 'civiform-local-s3-wt3-abc123-bt',
      AWS_S3_PUBLIC_BUCKET_NAME: 'civiform-local-s3-wt3-abc123-bt-public',
    })
  })

  test('the JDK hosts file resolves the worktree buckets', () => {
    const hosts = hostsFileContent('h', ['civiform-local-s3-wt3-abc123-bt'])

    assert.match(
      hosts,
      /^127\.0\.0\.1 civiform-local-s3-wt3-abc123-bt\.s3\.localhost\.localstack\.cloud$/m,
    )
    assert.match(
      hosts,
      /^127\.0\.0\.1 civiform-local-s3\.s3\.localhost\.localstack\.cloud$/m,
    )
  })

  test('creates the worktree buckets on demand in a running Localstack, like the default ones', async () => {
    const ctx = coldContext()
    ctx.runner.onHttp(`${LS}/_localstack/health`, {
      status: 200,
      headers: {},
      body: JSON.stringify({services: {s3: 'running', ses: 'running'}}),
    })
    ctx.runner.onHttp(`${LS}/civiform-local-s3`, (url, opts) =>
      url.endsWith('/civiform-local-s3') || opts.method === 'PUT' ? 200 : 404,
    )
    ctx.runner.onHttp(`${LS}/civiform-local-s3-wt3-abc123-bt-public`, 200)

    await ensureLocalstack(
      ctx,
      [],
      [
        'civiform-local-s3-wt3-abc123-bt',
        'civiform-local-s3-wt3-abc123-bt-public',
      ],
    )

    const puts = ctx.runner.httpCalls.filter(
      (call) => call.opts.method === 'PUT',
    )
    assert.deepEqual(
      puts.map((call) => call.url),
      [`${LS}/civiform-local-s3-wt3-abc123-bt`],
    )
    assert.equal(puts[0]?.opts.body, CREATE_BUCKET_XML)
  })
})

const yes = async () => true

describe('pruneStaleDbs', () => {
  function pruneContext(dbs: string[]): TestContext {
    const ctx = coldContext()
    sharedPostgresUp(ctx.runner)
    ctx.runner.on(/-Atc SELECT datname FROM pg_database/, {
      stdout: dbs.map((db) => `${db}\n`).join(''),
    })
    ctx.runner.on(/-Atc SELECT count\(\*\) FROM pg_stat_activity/, {
      stdout: '0\n',
    })
    return ctx
  }

  const drops = (ctx: TestContext) =>
    ctx.runner
      .lineList()
      .filter((line) => line.includes('DROP DATABASE'))
      .map((line) => /"(.*)"/.exec(line)?.[1])

  test('drops only databases whose recorded owner checkout is gone', async () => {
    const live = tempLive()
    const gone = join(live, 'gone')
    // A live worktree that got its slot from CIVIFORM_WORKTREE_SLOT, so the
    // registry never heard of it.
    const forced = join(live, 'forced')
    mkdirSync(forced)
    const unowned = 'cf_wt7_abcdef_dev'

    const liveDb = `cf_${worktreeId(0, live)}_dev`
    const forcedDb = `cf_${worktreeId(9, forced)}_dev`
    const goneDbs = [
      `cf_${worktreeId(1, gone)}_bt`,
      `cf_${worktreeId(1, gone)}_ut_0`,
    ]
    const ctx = pruneContext([liveDb, forcedDb, unowned, ...goneDbs])
    writeFiles(stateDir(ctx.env), {
      'db-owners.tsv': [
        `${liveDb}\t${live}`,
        `${forcedDb}\t${forced}`,
        ...goneDbs.map((db) => `${db}\t${gone}`),
        '',
      ].join('\n'),
    })

    assert.equal(await pruneStaleDbs(ctx, yes), 0)

    assert.deepEqual(drops(ctx), goneDbs)
    assert.ok(
      !ctx.runner
        .lineList()
        .some((line) => line.includes('pg_terminate_backend')),
    )
    assert.ok(
      ctx.stdout.some((line) =>
        /Kept 1 database\(s\) with no recorded owner.*cf_wt7_abcdef_dev/.test(
          line,
        ),
      ),
    )
    assert.equal(
      readFileSync(join(stateDir(ctx.env), 'db-owners.tsv'), 'utf8'),
      `${liveDb}\t${live}\n${forcedDb}\t${forced}\n`,
    )
  })

  test('without an owners record, for example after losing the cache, nothing is dropped', async () => {
    const ctx = pruneContext(['cf_wt1_aaaaaa_dev', 'cf_wt2_bbbbbb_bt'])

    assert.equal(await pruneStaleDbs(ctx, yes), 0)
    assert.deepEqual(drops(ctx), [])
  })

  test('an owner whose path hash does not match the name is not trusted', () => {
    assert.equal(
      pruneVerdict(`cf_${worktreeId(1, '/a')}_dev`, '/b', () => true),
      'unowned',
    )
    assert.equal(
      pruneVerdict(`cf_${worktreeId(1, '/a')}_dev`, '/a', () => true),
      'drop',
    )
  })

  test('an owner checkout that cannot be checked is kept, with the reason', () => {
    assert.deepEqual(
      pruneVerdict(`cf_${worktreeId(1, '/a')}_dev`, '/a', () => 'EACCES'),
      {unknown: 'EACCES'},
    )
  })

  test(
    'only a missing checkout counts as deleted: an unreadable one keeps its database',
    {skip: process.getuid?.() === 0 && 'root reads any directory'},
    async () => {
      const parent = join(tempLive(), 'locked')
      const owner = join(parent, 'checkout')
      mkdirSync(owner, {recursive: true})
      chmodSync(parent, 0o000)
      const db = `cf_${worktreeId(1, owner)}_dev`
      const ctx = pruneContext([db])
      writeFiles(stateDir(ctx.env), {'db-owners.tsv': `${db}\t${owner}\n`})

      try {
        assert.equal(await pruneStaleDbs(ctx, yes), 0)
      } finally {
        chmodSync(parent, 0o755)
      }

      assert.deepEqual(drops(ctx), [])
      assert.ok(
        ctx.stdout.includes(
          `Kept ${db}: can't tell whether its checkout ${owner} still exists (EACCES).`,
        ),
      )
    },
  )

  test('a database with open connections is kept, not disconnected', async () => {
    const gone = join(tempLive(), 'gone')
    const db = `cf_${worktreeId(1, gone)}_dev`
    const ctx = pruneContext([db])
    ctx.runner.on(/-Atc SELECT count\(\*\) FROM pg_stat_activity/, {
      stdout: '2\n',
    })
    writeFiles(stateDir(ctx.env), {'db-owners.tsv': `${db}\t${gone}\n`})

    assert.equal(await pruneStaleDbs(ctx, yes), 0)
    assert.deepEqual(drops(ctx), [])
    assert.ok(ctx.stdout.includes(`Kept ${db}: 2 open connection(s).`))
  })

  test('a failed drop is reported and fails the command', async () => {
    const gone = join(tempLive(), 'gone')
    const db = `cf_${worktreeId(1, gone)}_dev`
    const ctx = pruneContext([db])
    ctx.runner.on(/DROP DATABASE/, {code: 1, stderr: 'ERROR: boom\n'})
    writeFiles(stateDir(ctx.env), {'db-owners.tsv': `${db}\t${gone}\n`})

    assert.equal(await sharedServices(ctx, ['--prune', '--yes']), 1)
    assert.ok(ctx.stderr.includes(`Could not drop ${db}: ERROR: boom`))
    assert.equal(
      readFileSync(join(stateDir(ctx.env), 'db-owners.tsv'), 'utf8'),
      `${db}\t${gone}\n`,
    )
  })

  test('a failed database listing fails, not "nothing to prune"', async () => {
    const ctx = pruneContext([])
    ctx.runner.on(/-Atc SELECT datname FROM pg_database/, {
      code: 2,
      stderr: 'psql: error: connection refused\n',
    })

    await assert.rejects(pruneStaleDbs(ctx, yes), Exit)
    assert.match(
      ctx.stderr.join('\n'),
      /Could not list the shared Postgres databases: psql: error: connection refused/,
    )
    assert.ok(!ctx.stdout.includes('No stale worktree databases to prune.'))
  })

  test('says so when there is nothing to prune', async () => {
    const ctx = pruneContext([])

    assert.equal(await sharedServices(ctx, ['--prune', '--yes']), 0)
    assert.deepEqual(ctx.stdout, ['No stale worktree databases to prune.'])
  })

  test('asks on the terminal and drops nothing unless the answer is y', async () => {
    const gone = join(tempLive(), 'gone')
    const db = `cf_${worktreeId(1, gone)}_dev`
    const prompts: string[] = []

    for (const [reply, dropped] of [
      ['n', []],
      ['', []],
      [undefined, []],
      ['y', [db]],
    ] as const) {
      const ctx = pruneContext([db])
      ctx.tty.stdin = true
      writeFiles(stateDir(ctx.env), {'db-owners.tsv': `${db}\t${gone}\n`})

      assert.equal(
        await prune(ctx, [], async (prompt) => {
          prompts.push(prompt)
          return reply
        }),
        0,
      )
      assert.deepEqual(drops(ctx), dropped, String(reply))
      assert.ok(
        ctx.stdout.includes(`Databases of deleted worktree checkouts: ${db}`),
      )
    }

    assert.deepEqual(new Set(prompts), new Set(['Drop 1 database(s)? [y/N] ']))
  })

  test('without a terminal it refuses, exit 2, before touching anything, unless --yes', async () => {
    const gone = join(tempLive(), 'gone')
    const db = `cf_${worktreeId(1, gone)}_dev`
    const ctx = pruneContext([db])
    writeFiles(stateDir(ctx.env), {'db-owners.tsv': `${db}\t${gone}\n`})

    await assert.rejects(
      sharedServices(ctx, ['--prune']),
      (error: unknown) => error instanceof Exit && error.code === 2,
    )
    assert.deepEqual(ctx.runner.calls, [])
    assert.match(ctx.stderr.join('\n'), /pass --yes/)

    let asked = false
    assert.equal(
      await prune(ctx, ['--yes'], async () => {
        asked = true
        return 'n'
      }),
      0,
    )
    assert.equal(asked, false)
    assert.deepEqual(drops(ctx), [db])
  })
})

describe('bin/shared-services', () => {
  test('--start-localstack brings everything up from cold, then shows status', async () => {
    const ctx = coldContext()
    ctx.runner.on('node -v', {stdout: 'v24.2.0\n'})
    ctx.runner.on('npm -v', {stdout: '12.1.0\n'})
    writeFiles(ctx.root, {
      'mock-web-services/package.json': '{}',
      'mock-web-services/package-lock.json': '{}',
      'mock-web-services/tsconfig.json': '{}',
      'mock-web-services/src/server.ts': '',
      'server/test/resources/esri/a.json': '{}',
      'server/test/resources/geojson/b.json': '{}',
    })

    ctx.runner.onHttp(`${LS}/`, 200)
    let pg = false
    let ls = false
    ctx.runner.on(/^docker run -d --name civiform-shared-pg/, () => {
      pg = true
      return {}
    })
    ctx.runner.on(/^docker run -d --name civiform-shared-localstack/, () => {
      ls = true
      return {}
    })
    ctx.runner.on(`${PSQL} -d postgres -c select 1`, () =>
      pg ? {} : {code: 2},
    )
    ctx.runner.onHttp(OIDC_URL, () =>
      ctx.runner.lineList('spawnDetached').some((line) => line.includes('oidc'))
        ? 200
        : undefined,
    )
    ctx.runner.onHttp('http://127.0.0.1:8000/api-bridge/health-check', () =>
      ctx.runner.lineList('spawnDetached').some((line) => line.includes('mock'))
        ? 200
        : undefined,
    )
    ctx.runner.onHttp(`${LS}/_localstack/health`, () =>
      ls
        ? {
            status: 200,
            headers: {},
            body: JSON.stringify({services: {s3: 'running', ses: 'running'}}),
          }
        : undefined,
    )

    assert.equal(await sharedServices(ctx, ['--start-localstack']), 0)

    const label = (line: string): string | undefined => {
      if (line.startsWith('docker run -d --name civiform-shared-pg'))
        return 'postgres'
      if (line.startsWith('node ') && line.endsWith('/test_oidc_provider.js'))
        return 'oidc'
      if (
        line.startsWith('node ') &&
        line.endsWith('/mock-web-services/dist/server.js')
      )
        return 'mock'
      if (line.startsWith('docker run -d --name civiform-shared-localstack'))
        return 'localstack'
      return undefined
    }
    assert.deepEqual(ctx.runner.lineList().map(label).filter(Boolean), [
      'postgres',
      'oidc',
      'mock',
      'localstack',
    ])
    assert.match(
      ctx.stdout[0] ?? '',
      /^Shared Postgres \(127\.0\.0\.1:54329\): running/,
    )
  })
})

describe('psqlCommand', () => {
  const tty = {stdin: true, stdout: true, stderr: true}

  test('scripted runs stop on the first error', () => {
    assert.deepEqual(psqlCommand(false, '54329', ['-c', 'x']).args, [
      'exec',
      '-i',
      '-e',
      'PGPASSWORD=example',
      'civiform-shared-pg',
      'psql',
      '-U',
      'postgres',
      '-v',
      'ON_ERROR_STOP=1',
      '-c',
      'x',
    ])
  })

  test('an interactive session gets a terminal and survives typos', () => {
    assert.deepEqual(psqlCommand(false, '54329', ['-d', 'db'], tty).args, [
      'exec',
      '-it',
      '-e',
      'PGPASSWORD=example',
      'civiform-shared-pg',
      'psql',
      '-U',
      'postgres',
      '-d',
      'db',
    ])
    assert.equal(
      psqlCommand(true, '54329', [], tty).args.includes('ON_ERROR_STOP=1'),
      false,
    )
  })

  test('no terminal inside the container when stdout is piped', () => {
    const piped = {...tty, stdout: false}
    assert.equal(psqlCommand(false, '54329', [], piped).args[1], '-i')
  })
})
