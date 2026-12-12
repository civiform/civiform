import assert from 'node:assert/strict'
import {existsSync, readFileSync, writeFileSync} from 'node:fs'
import {join} from 'node:path'
import {describe, test} from 'node:test'

import {Exit} from '../lib/context.ts'
import {
  DEV_META_FILE,
  DEV_PID_FILE,
  serverInputsFingerprint,
  VITE_PID_FILE,
} from '../lib/native.ts'
import {loadEnv} from '../lib/worktree.ts'
import {ACTIVE_FILE, PID_FILE as SBT_PID_FILE} from './sbt-native.ts'
import {
  cleanupFinished,
  handleSignal,
  resetSignalsForTests,
} from '../lib/signals.ts'
import {testContext, writeFiles} from '../lib/testing.ts'
import {ParseExit} from '../lib/emulators.ts'
import {
  DETACHED_DEV_SERVER_SCRIPT,
  devComposeSet,
  devMeta,
  metaContent,
  devServerEnv,
  parseRunDevArgs,
  runDev,
  runDevHelp,
} from './run-dev.ts'
import {nativeReadyContext, serveAfterLaunch} from './server-testing.ts'

import type {TestContext} from '../lib/testing.ts'

const ENV = {
  CIVIFORM_DEV_URL: 'http://localhost:9000',
  CIVIFORM_SHARED_OIDC_PORT: '3390',
  CIVIFORM_SHARED_LOCALSTACK_PORT: '4566',
  CIVIFORM_SHARED_PG_PORT: '54329',
  CIVIFORM_DEV_DB_NAME: 'cf_wt0_abc_dev',
  CIVIFORM_DEV_HTTP_PORT: '9000',
  CIVIFORM_DEV_VITE_PORT: '5173',
  BUNDLER_DEV_SERVER_URL: 'http://localhost:5173',
}

function parseExit(fn: () => unknown): ParseExit {
  try {
    fn()
  } catch (error) {
    if (error instanceof ParseExit) {
      return error
    }

    throw error
  }

  assert.fail('expected a ParseExit')
}

describe('parseRunDevArgs', () => {
  test('defaults to native with Localstack', () => {
    const options = parseRunDevArgs([], ENV)

    assert.equal(options.forceDocker, false)
    assert.equal(options.useEmulator, true)
    assert.equal(options.emulator.emulator, 'localstack')
  })

  test('--prod, --keycloak and --azure imply Docker', () => {
    for (const flag of ['--prod', '--keycloak', '--azure', '--docker']) {
      assert.equal(parseRunDevArgs([flag], ENV).forceDocker, true, flag)
    }

    assert.equal(
      parseRunDevArgs(['--azure'], ENV).emulator.storageServiceName,
      'azure-blob',
    )
  })

  test('--wait implies --detach; -d and --fresh work', () => {
    const options = parseRunDevArgs(['--wait', '--fresh'], ENV)

    assert.equal(options.detach, true)
    assert.equal(options.forceRestart, true)
    assert.equal(parseRunDevArgs(['-d'], ENV).detach, true)
  })

  test('two cloud flags fail on stdout, in the order given', () => {
    assert.equal(
      parseExit(() => parseRunDevArgs(['--azure', '--aws'], ENV)).stdout,
      'One cloud provider flag can be set but found both azure and aws',
    )
    assert.equal(
      parseExit(() => parseRunDevArgs(['--aws', '--aws'], ENV)).stdout,
      'One cloud provider flag can be set but found both aws and aws',
    )
  })

  test('an unknown flag fails on stderr', () => {
    const exit = parseExit(() => parseRunDevArgs(['--minimal', '--bogus'], ENV))
    assert.equal(exit.code, 1)
    assert.equal(exit.stderr, 'Unexpected flag value --bogus')
  })

  test('stops at an empty argument', () => {
    assert.equal(parseRunDevArgs(['', '--bogus'], ENV).forceDocker, false)
  })

  test('--help prints the help with this worktree URL', () => {
    const exit = parseExit(() =>
      parseRunDevArgs(['--no-bundler', '--help'], ENV),
    )
    assert.equal(exit.code, 0)
    assert.equal(exit.stdout, runDevHelp('http://localhost:9000'))
    assert.match(
      exit.stdout,
      /--wait          Wait until http:\/\/localhost:9000 responds/,
    )
  })
})

describe('native dev server settings', () => {
  test('server environment', () => {
    const env = devServerEnv(ENV, 'false')

    assert.equal(env.CIVIFORM_APPLICANT_IDP, 'generic-oidc')
    assert.equal(
      env.IDCS_DISCOVERY_URI,
      'http://dev-oidc:3390/.well-known/openid-configuration',
    )
    assert.equal(
      env.DB_JDBC_STRING,
      'jdbc:postgresql://127.0.0.1:54329/cf_wt0_abc_dev',
    )
    assert.equal(env.LOCALSTACK_URL, 'http://localhost.localstack.cloud:4566')
    assert.equal(env.USE_BUNDLER_DEV_SERVER, 'false')
    assert.equal(env.APPLICANT_REGISTER_URI, undefined)
  })

  test('meta file', () => {
    assert.equal(
      metaContent(devMeta('/r', ENV, 'true', 'f00d')),
      'mode=native\nroot=/r\nbind_address=127.0.0.1\nport=9000\nbase_url=http://localhost:9000\nvite_port=5173\nuse_bundler=true\ndb_name=cf_wt0_abc_dev\ninputs=f00d\n',
    )
  })

  test('compose sets and the detached Play command', () => {
    assert.equal(devComposeSet({runProd: true, keycloak: true}), 'devWithProd')
    assert.equal(devComposeSet({runProd: false, keycloak: true}), 'devKeycloak')
    assert.equal(devComposeSet({runProd: false, keycloak: false}), 'dev')
    assert.equal(
      DETACHED_DEV_SERVER_SCRIPT,
      'exec < <(sleep infinity); exec ./entrypoint.sh -jvm-debug "$1:8457" runDevServer >/tmp/civiform-dev.log 2>&1',
    )
  })
})

describe('runDev native', () => {
  async function runningServer(useBundler: string) {
    const ctx = nativeReadyContext()
    await loadEnv(ctx)
    const meta = devMeta(
      ctx.root,
      ctx.env,
      useBundler,
      serverInputsFingerprint(ctx.root, useBundler !== 'true'),
    )
    writeFiles(ctx.root, {
      [DEV_PID_FILE]: '4242\n',
      [DEV_META_FILE]: metaContent(meta),
    })
    ctx.runner.alive.add(4242)
    ctx.runner.onHttp('http://localhost:9000', () =>
      ctx.runner.alive.has(4242) ||
      ctx.runner.lineList('spawnDetached').some((l) => l.startsWith('java '))
        ? 303
        : undefined,
    )
    return ctx
  }

  function liveVite(ctx: TestContext): void {
    writeFiles(ctx.root, {[VITE_PID_FILE]: '4243\n'})
    ctx.runner.alive.add(4243)
    ctx.runner.onHttp('http://localhost:5173/@vite/client', () =>
      ctx.runner.alive.has(4243) ? 200 : undefined,
    )
  }

  test('reuses a healthy running server', async () => {
    const ctx = await runningServer('true')
    liveVite(ctx)

    assert.equal(await runDev(ctx, []), 0)
    assert.deepEqual(ctx.stdout, [
      'Civiform dev server already running and ready at http://localhost:9000 (native, pid 4242)',
    ])
    assert.equal(ctx.runner.lineList('spawnDetached').length, 0)
  })

  test('a reused server whose Vite died gets a new Vite before it is called ready', async () => {
    const ctx = await runningServer('true')
    ctx.runner.onHttp('http://localhost:5173/@vite/client', () =>
      ctx.runner.lineList('spawnDetached').some((l) => l.includes('vite'))
        ? 200
        : undefined,
    )

    assert.equal(await runDev(ctx, ['--wait']), 0)

    assert.deepEqual(ctx.runner.lineList('spawnDetached'), [
      './node_modules/.bin/vite',
    ])
    assert.ok(!ctx.runner.signals.some((s) => s.pid === 4242))
    assert.match(ctx.stdout.at(-1) ?? '', /already running and ready/)
  })

  test('a default run after a --no-emulator start brings up Localstack for the reused server', async () => {
    const ctx = await runningServer('true')
    liveVite(ctx)
    let localstackUp = false
    ctx.runner.onHttp('http://127.0.0.1:4567/_localstack/health', () =>
      localstackUp
        ? {
            status: 200,
            headers: {},
            body: JSON.stringify({services: {s3: 'running', ses: 'running'}}),
          }
        : undefined,
    )
    ctx.runner.on(/^docker run .*civiform-shared-localstack/, () => {
      localstackUp = true
      return {}
    })

    assert.equal(await runDev(ctx, ['--wait']), 0)

    assert.ok(localstackUp)
    assert.ok(!ctx.runner.signals.some((s) => s.pid === 4242))
    assert.match(ctx.stdout.at(-1) ?? '', /already running and ready/)
  })

  test('--no-emulator reuse leaves Localstack alone', async () => {
    const ctx = await runningServer('true')
    liveVite(ctx)

    assert.equal(await runDev(ctx, ['--no-emulator']), 0)

    assert.ok(!ctx.runner.httpCalls.some((call) => call.url.includes(':4567')))
  })

  test('a running server started with another bundler setting is restarted', async () => {
    const ctx = await runningServer('true')

    assert.equal(await runDev(ctx, ['--no-bundler', '--wait']), 0)

    assert.ok(
      ctx.runner.signals.some((s) => s.pid === 4242 && s.signal === 'SIGTERM'),
    )
    assert.match(
      readFileSync(join(ctx.root, DEV_META_FILE), 'utf8'),
      /use_bundler=false/,
    )
  })

  test('a server and Vite left listening on all interfaces are restarted on loopback by a default run', async () => {
    const ctx = await runningServer('true')
    const metaFile = join(ctx.root, DEV_META_FILE)
    writeFileSync(
      metaFile,
      readFileSync(metaFile, 'utf8').replace(
        'bind_address=127.0.0.1',
        'bind_address=0.0.0.0',
      ),
    )
    writeFiles(ctx.root, {[VITE_PID_FILE]: '4243\n'})
    ctx.runner.alive.add(4243)

    assert.equal(await runDev(ctx, ['--wait']), 0)

    for (const pid of [4242, 4243]) {
      assert.ok(
        ctx.runner.signals.some((s) => s.pid === pid && s.signal === 'SIGTERM'),
        `pid ${pid} stopped`,
      )
    }
    const spawned = ctx.runner.calls.filter(
      (call) => call.method === 'spawnDetached',
    )
    assert.ok(
      spawned.some((call) => call.args.includes('-Dhttp.address=127.0.0.1')),
    )
    assert.match(readFileSync(metaFile, 'utf8'), /bind_address=127\.0\.0\.1/)
  })

  test('the native dev server, its Vite and its mail stay on loopback and its own sender', async () => {
    const ctx = nativeReadyContext()
    serveAfterLaunch(ctx, 'http://localhost:9000')

    await runDev(ctx, ['--wait'])

    const [vite, play] = ctx.runner.calls.filter(
      (call) => call.method === 'spawnDetached',
    )
    assert.ok(play?.args.includes('-Dhttp.address=127.0.0.1'))
    const viteEnv = (vite?.opts as {env: Record<string, string>}).env
    assert.equal(viteEnv.CIVIFORM_DEV_VITE_HOST, '127.0.0.1')
    const playEnv = (play?.opts as {env: Record<string, string>}).env
    assert.match(
      playEnv.SENDER_EMAIL_ADDRESS ?? '',
      /^noreply\+wt0_[0-9a-f]{6}-dev@fake\.identity$/,
    )
    assert.match(
      playEnv.AWS_S3_BUCKET_NAME ?? '',
      /^civiform-local-s3-wt0-[0-9a-f]{6}-dev$/,
    )
    assert.equal(
      playEnv.AWS_S3_PUBLIC_BUCKET_NAME,
      `${playEnv.AWS_S3_BUCKET_NAME}-public`,
    )
    assert.ok(
      ctx.runner.httpCalls.some((call) =>
        call.url.endsWith(`/${playEnv.AWS_S3_BUCKET_NAME}`),
      ),
      'the dev buckets are created in the shared Localstack',
    )
  })

  test('CIVIFORM_NATIVE_BIND_ADDRESS opts in to listening elsewhere', async () => {
    const ctx = nativeReadyContext({
      env: {CIVIFORM_NATIVE_BIND_ADDRESS: '0.0.0.0'},
    })
    serveAfterLaunch(ctx, 'http://localhost:9000')

    await runDev(ctx, ['--wait', '--no-bundler'])

    const play = ctx.runner.calls.find(
      (call) => call.cmd === 'java' && call.method === 'spawnDetached',
    )
    assert.ok(play?.args.includes('-Dhttp.address=0.0.0.0'))
  })

  test('starts Vite and Play, writes meta, waits with --wait, and stops an sbt it started', async () => {
    const ctx = nativeReadyContext()
    serveAfterLaunch(ctx, 'http://localhost:9000')
    // The build boots an sbt server (pid 900).
    ctx.runner.on('bin/sbt-native Test/compile Assets/packageBin', () => {
      writeFiles(ctx.root, {[SBT_PID_FILE]: '900\n', [ACTIVE_FILE]: '{}'})
      ctx.runner.alive.add(900)
      return {}
    })

    assert.equal(await runDev(ctx, ['--wait']), 0)

    const spawned = ctx.runner.calls.filter(
      (call) => call.method === 'spawnDetached',
    )
    assert.equal(spawned[0]?.cmd, './node_modules/.bin/vite')
    assert.equal(spawned[1]?.cmd, 'java')
    assert.ok(
      spawned[1]?.args.includes('-Dconfig.file=conf/application.dev.conf'),
    )
    assert.ok(spawned[1]?.args.includes('-Dhttp.port=9000'))

    const env = (spawned[1]?.opts as {env: Record<string, string>}).env
    assert.equal(env.CIVIFORM_APPLICANT_IDP, 'generic-oidc')
    assert.equal(env.USE_BUNDLER_DEV_SERVER, 'true')

    const lines = ctx.runner.lineList()
    assert.ok(lines.includes('bin/sbt-native Test/compile Assets/packageBin'))
    assert.ok(lines.some((line) => line.endsWith(' shutdown')))
    assert.ok(
      ctx.runner.signals.some(
        (s) => s.pid === 900 && s.signal === 'SIGTERM' && s.group,
      ),
    )

    assert.match(
      readFileSync(join(ctx.root, DEV_META_FILE), 'utf8'),
      /^mode=native\nroot=.*\nbind_address=127\.0\.0\.1\nport=9000\n[^]*\npid=4001\n$/,
    )
    assert.equal(
      ctx.stdout.at(-1),
      `Civiform dev server ready at http://localhost:9000 (native, pid ${4001})`,
    )
  })

  test('keeps an sbt server that was already running, and skips Localstack with --no-emulator', async () => {
    const ctx = nativeReadyContext()
    serveAfterLaunch(ctx, 'http://localhost:9000')
    writeFiles(ctx.root, {[SBT_PID_FILE]: '900\n', [ACTIVE_FILE]: '{}'})
    ctx.runner.alive.add(900)

    await runDev(ctx, ['--wait', '--no-emulator'])

    assert.ok(!ctx.runner.signals.some((s) => s.pid === 900))
    assert.ok(
      !ctx.runner.httpCalls.some((call) =>
        call.url.includes('/_localstack/health'),
      ),
    )
  })

  test('a signal in the foreground stops Play and Vite and exits 0', async () => {
    resetSignalsForTests(true)
    const ctx = nativeReadyContext({tty: {stdin: true, stdout: true}})
    serveAfterLaunch(ctx, 'http://localhost:9000')

    const exits: number[] = []
    ctx.runner.beforeReply = async (call) => {
      if (call.line.startsWith('tail -f')) {
        handleSignal('SIGTERM', (code) => void exits.push(code))
        await cleanupFinished()
      }
    }

    await runDev(ctx, [])

    const [vite, play] = ctx.runner
      .lineList('spawnDetached')
      .map((_, index) => 4000 + index)
    assert.deepEqual(exits, [0])
    assert.ok(
      ctx.runner.signals.some(
        (s) => s.pid === play && s.signal === 'SIGTERM' && s.group,
      ),
    )
    assert.ok(
      ctx.runner.signals.some(
        (s) => s.pid === vite && s.signal === 'SIGTERM' && s.group,
      ),
    )
    assert.equal(existsSync(join(ctx.root, DEV_PID_FILE)), false)
    assert.equal(existsSync(join(ctx.root, VITE_PID_FILE)), false)
    resetSignalsForTests()
  })

  test('detaches without a TTY and prints where the logs are', async () => {
    const ctx = nativeReadyContext()
    await runDev(ctx, ['--no-bundler'])

    assert.deepEqual(ctx.stdout.slice(-2), [
      'Logs: server/project/target/fast/dev-server.log',
      'Stop: bin/stop-dev',
    ])
    assert.ok(
      ctx.runner.calls.every((call) => call.cmd !== './node_modules/.bin/vite'),
    )
  })

  test('CIVIFORM_DEV_DOCKER=1 forces Docker', async () => {
    const ctx = nativeReadyContext({env: {CIVIFORM_DEV_DOCKER: '1'}})
    ctx.runner.onHttp('http://localhost:4566/_localstack/health', {
      status: 200,
      headers: {},
      body: '{"services":{"s3":"running","ses":"running"}}',
    })
    ctx.runner.onHttp('http://localhost:4566/civiform-local-s3', 200)
    ctx.runner.onHttp('http://localhost:9000', 200)

    await runDev(ctx, ['-d'])
    assert.ok(
      ctx.runner
        .lineList()
        .includes('docker image inspect civiform-dev:latest'),
    )
  })
})

describe('runDev Docker', () => {
  test('--docker --wait starts the emulator, the stack and Play in the container', async () => {
    const ctx = testContext({
      env: {CIVIFORM_WORKTREE_SLOT: '0', COMPOSE_PROJECT_NAME: 'x'},
    })
    let devRequests = 0
    ctx.runner.onHttp('http://localhost:9000', () =>
      ++devRequests > 1 ? 200 : undefined,
    )
    ctx.runner.on(/^docker inspect -f \{\{range \.NetworkSettings/, {
      stdout: '172.18.0.3\n',
    })
    ctx.runner.on(/^docker inspect -f \{\{\.State\.Running\}\}/, {
      stdout: 'true\n',
    })

    assert.equal(await runDev(ctx, ['--docker', '--wait']), 0)

    const project = ctx.env.COMPOSE_PROJECT_NAME
    const compose =
      'docker compose -f docker-compose.yml -f docker-compose.dev.yml'
    assert.deepEqual(
      ctx.runner
        .lineList()
        .filter((line) => !line.startsWith('docker inspect')),
      [
        'docker image inspect civiform-dev:latest',
        'docker image inspect civiform-oidc-provider:latest',
        'docker image inspect civiform-mock-web-services:latest',
        `${compose} --progress quiet --profile aws up -d localstack`,
        'bin/localstack/wait http://localhost:4566',
        `${compose} --progress quiet up --wait -d`,
        `docker exec -d ${project}-civiform-1 /bin/bash -c ${DETACHED_DEV_SERVER_SCRIPT} civiform-dev 172.18.0.3`,
      ],
    )
    assert.deepEqual(ctx.stdout, [
      'Civiform dev server ready at http://localhost:9000',
    ])
  })

  test('--prod in the foreground tails the app log and then stops civiform', async () => {
    const ctx = testContext({
      env: {CIVIFORM_WORKTREE_SLOT: '0'},
      tty: {stdin: true, stdout: true},
    })

    assert.equal(await runDev(ctx, ['--prod', '--no-emulator']), 0)

    const project = ctx.env.COMPOSE_PROJECT_NAME
    const compose =
      'docker compose -f docker-compose.yml -f docker-compose.dev.yml -f docker-compose.prod-dev.yml'
    const lines = ctx.runner.lineList()
    assert.ok(lines.includes(`${compose} up --wait -d`))
    assert.ok(
      lines.includes(
        `docker exec -it ${project}-civiform-1 bin/bash -c tail -F /civiform-server-0.0.1/logs/application.log 2>/dev/null`,
      ),
    )
    assert.equal(lines.at(-1), `${compose} stop civiform`)
    assert.equal(
      ctx.runner.calls.filter((call) => call.method === 'spawnDetached').length,
      1,
    )
  })

  test('a failing foreground sbt skips the stop, like set -e', async () => {
    const ctx = testContext({
      env: {CIVIFORM_WORKTREE_SLOT: '0'},
      tty: {stdin: true, stdout: true},
    })
    ctx.runner.on(/^docker exec -it .* runDevServer$/, {code: 130})

    await assert.rejects(
      runDev(ctx, ['--keycloak', '--no-emulator']),
      (error: unknown) => error instanceof Exit && error.code === 130,
    )
    assert.ok(
      !ctx.runner.lineList().some((line) => line.endsWith('stop civiform')),
    )
  })

  test('--keycloak raises the dev-oidc memory cap for Keycloak', async () => {
    const ctx = testContext({env: {CIVIFORM_WORKTREE_SLOT: '0'}})
    ctx.runner.onHttp('http://localhost:9000', 200)

    await runDev(ctx, ['--keycloak', '--no-emulator'])

    assert.equal(ctx.env.OIDC_MEM_LIMIT, '1024m')
  })

  test('the Docker path removes a native server and its meta file first', async () => {
    const ctx = testContext({env: {CIVIFORM_WORKTREE_SLOT: '0'}})
    writeFiles(ctx.root, {
      [DEV_PID_FILE]: '77\n',
      [DEV_META_FILE]: 'mode=native\n',
    })
    ctx.runner.alive.add(77)
    ctx.runner.onHttp('http://localhost:9000', 200)

    await runDev(ctx, ['--docker', '--no-emulator'])

    assert.deepEqual(ctx.runner.signals[0], {
      pid: 77,
      signal: 'SIGTERM',
      group: true,
    })
    assert.throws(() => readFileSync(join(ctx.root, DEV_META_FILE)))
    writeFileSync(join(ctx.root, 'unused'), '')
  })
})
