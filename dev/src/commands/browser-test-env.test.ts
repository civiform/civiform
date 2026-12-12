import assert from 'node:assert/strict'
import {existsSync, readFileSync, writeFileSync} from 'node:fs'
import {join} from 'node:path'
import {describe, test} from 'node:test'

import {Exit} from '../lib/context.ts'
import {
  BT_META_FILE,
  BT_PID_FILE,
  FRONTEND_LOCK,
  SERVER_HOSTS_FILE,
  serverInputsFingerprint,
} from '../lib/native.ts'
import {stateDir} from '../lib/shared.ts'
import {testContext, writeFiles} from '../lib/testing.ts'
import {loadEnv} from '../lib/worktree.ts'
import {
  browserTestComposeSet,
  browserTestEnvHelp,
  browserTestMeta,
  browserTestServerEnv,
  parseBrowserTestEnvArgs,
  removeBrowserTestEnv,
  runBrowserTestEnv,
} from './browser-test-env.ts'
import {ParseExit} from '../lib/emulators.ts'
import {metaContent} from './run-dev.ts'
import {nativeReadyContext, serveAfterLaunch} from './server-testing.ts'

const ENV = {
  CIVIFORM_BROWSER_TEST_URL: 'http://localhost:9999',
  CIVIFORM_BROWSER_TEST_HTTP_PORT: '9999',
  CIVIFORM_BROWSER_TEST_LOCALSTACK_PORT: '6645',
  CIVIFORM_BROWSER_TEST_DB_NAME: 'cf_wt0_abc_bt',
  CIVIFORM_WORKTREE_ID: 'wt0_abc',
  CIVIFORM_SHARED_OIDC_PORT: '3390',
  CIVIFORM_SHARED_LOCALSTACK_PORT: '4566',
  CIVIFORM_SHARED_MOCK_PORT: '8000',
  CIVIFORM_SHARED_PG_PORT: '54329',
}

const BT =
  'docker compose -f docker-compose.yml -f browser-test/browser-test-compose.yml'

describe('parseBrowserTestEnvArgs', () => {
  test('defaults: native-eligible, Localstack, BASE_URL for the compose network', () => {
    const options = parseBrowserTestEnvArgs([], ENV)

    assert.equal(options.forceDocker, false)
    assert.equal(options.baseUrl, 'http://civiform:9000')
    assert.equal(options.emulator.emulatorUrl, 'http://localhost:6645')
  })

  test('--ci forces a fresh Docker start', () => {
    const options = parseBrowserTestEnvArgs(['--ci'], ENV)
    assert.deepEqual(
      [options.ci, options.forceRestart, options.forceDocker],
      [true, true, true],
    )
  })

  test('--azure runs both emulators in Docker and allows --aws after it', () => {
    const options = parseBrowserTestEnvArgs(['--azure', '--aws'], ENV)

    assert.equal(options.bothEmulators, true)
    assert.equal(options.forceDocker, true)
    assert.equal(options.emulator.emulator, 'azurite')
    assert.equal(
      parseBrowserTestEnvArgs(['--azure', '--no-emulator'], ENV).bothEmulators,
      false,
    )
  })

  test('--local points BASE_URL at this worktree', () => {
    const options = parseBrowserTestEnvArgs(['--local'], ENV)
    assert.equal(options.baseUrl, 'http://localhost:9999')
    assert.equal(options.local, true)
  })

  test('errors and help', () => {
    assert.throws(
      () => parseBrowserTestEnvArgs(['--aws', '--aws'], ENV),
      (error: unknown) =>
        error instanceof ParseExit &&
        error.stdout.includes('found both aws and aws'),
    )
    assert.throws(
      () => parseBrowserTestEnvArgs(['--nope'], ENV),
      (error: unknown) =>
        error instanceof ParseExit &&
        error.stderr === 'Unexpected flag value --nope',
    )
    assert.throws(
      () => parseBrowserTestEnvArgs(['-h'], ENV),
      (error: unknown) =>
        error instanceof ParseExit &&
        error.code === 0 &&
        error.stdout === browserTestEnvHelp('http://localhost:9999'),
    )
  })
})

describe('settings', () => {
  test('server environment differs from dev', () => {
    const env = browserTestServerEnv(ENV)

    assert.equal(env.CIVIFORM_APPLICANT_IDP, 'idcs')
    assert.equal(env.APPLICANT_REGISTER_URI, 'http://dev-oidc:3390/')
    assert.equal(
      env.BROWSER_TEST_DB_JDBC_STRING,
      'jdbc:postgresql://127.0.0.1:54329/cf_wt0_abc_bt',
    )
    assert.equal(env.DB_JDBC_STRING, undefined)
    assert.equal(env.USE_BUNDLER_DEV_SERVER, 'false')
    assert.equal(env.BASE_URL, 'http://localhost:9999')
  })

  test('meta file', () => {
    assert.equal(
      metaContent(browserTestMeta('/r', ENV, 'f00d')),
      'mode=native\nroot=/r\nbind_address=127.0.0.1\nport=9999\nbase_url=http://localhost:9999\nlocalstack_url=http://localhost.localstack.cloud:4566\n' +
        'mock_web_services_url=http://mock-web-services:8000\ndb_name=cf_wt0_abc_bt\n' +
        'ses_sender=noreply+wt0_abc-bt@fake.identity\ninputs=f00d\n',
    )
  })

  test('compose sets', () => {
    assert.equal(browserTestComposeSet(false, true), 'browserTest')
    assert.equal(browserTestComposeSet(true, false), 'browserTestDev')
    assert.equal(browserTestComposeSet(true, true), 'browserTestDevLocal')
  })
})

describe('runBrowserTestEnv native', () => {
  async function runningServer(inputs?: string) {
    const ctx = nativeReadyContext()
    await loadEnv(ctx)
    const meta = browserTestMeta(
      ctx.root,
      ctx.env,
      inputs ?? serverInputsFingerprint(ctx.root, true),
    )
    writeFiles(ctx.root, {
      [BT_PID_FILE]: '55\n',
      [BT_META_FILE]: metaContent(meta),
    })
    ctx.runner.alive.add(55)
    ctx.runner.onHttp('http://localhost:9999', () =>
      ctx.runner.alive.size > 0 ? 200 : undefined,
    )
    return ctx
  }

  test('reuses a healthy server, still making sure Localstack is up', async () => {
    const ctx = await runningServer()

    assert.equal(await runBrowserTestEnv(ctx, []), 0)
    assert.deepEqual(ctx.stdout, [
      'Browser test environment already running and ready at http://localhost:9999 (native, pid 55)',
    ])
    assert.ok(
      ctx.runner.httpCalls.some((call) =>
        call.url.endsWith('/_localstack/health'),
      ),
    )
  })

  test("a reused server still gets the shared mock built from this checkout's fixtures", async () => {
    const ctx = await runningServer()
    // The shared mock daemon was built before a fixture was edited.
    writeFiles(ctx.root, {
      'mock-web-services/package.json': '{}',
      'mock-web-services/package-lock.json': '{}',
      'mock-web-services/tsconfig.json': '{}',
      'server/test/resources/esri/a.json': 'edited',
    })
    writeFiles(stateDir(ctx.env), {
      'mock-web-services.pid': '66\n',
      'mock-web-services.key': 'stale\n',
      'mock-web-services.bind': '127.0.0.1\n',
    })
    ctx.runner.alive.add(66)

    await assert.rejects(runBrowserTestEnv(ctx, []), Exit)

    assert.match(
      ctx.stderr.join('\n'),
      /shared mock-web-services daemon runs a build .* differs/,
    )
    assert.ok(
      !ctx.stdout.some((line) => line.includes('already running and ready')),
    )
  })

  test('a running server built from other sources is rebuilt and restarted', async () => {
    const ctx = await runningServer('0000000000000000')

    assert.equal(await runBrowserTestEnv(ctx, ['--wait']), 0)

    assert.deepEqual(ctx.runner.signals[0], {
      pid: 55,
      signal: 'SIGTERM',
      group: true,
    })
    assert.ok(
      ctx.runner
        .lineList()
        .includes('bin/sbt-native Test/compile Assets/packageBin'),
    )
    assert.ok(
      ctx.runner.lineList('spawnDetached').some((l) => l.startsWith('java ')),
    )
    assert.match(
      readFileSync(join(ctx.root, BT_META_FILE), 'utf8'),
      new RegExp(`inputs=${serverInputsFingerprint(ctx.root, true)}`),
    )
  })

  test('a server left listening on all interfaces is restarted on loopback by a default run', async () => {
    const ctx = await runningServer()
    const metaFile = join(ctx.root, BT_META_FILE)
    writeFileSync(
      metaFile,
      readFileSync(metaFile, 'utf8').replace(
        'bind_address=127.0.0.1',
        'bind_address=0.0.0.0',
      ),
    )

    assert.equal(await runBrowserTestEnv(ctx, ['--wait']), 0)

    assert.equal(ctx.runner.signals[0]?.pid, 55)
    assert.ok(
      ctx.runner.calls.some(
        (call) =>
          call.method === 'spawnDetached' &&
          call.args.includes('-Dhttp.address=127.0.0.1'),
      ),
    )
    assert.match(readFileSync(metaFile, 'utf8'), /bind_address=127\.0\.0\.1/)
  })

  test('editing a Java source after the server started makes it stale', async () => {
    const ctx = nativeReadyContext()
    writeFiles(ctx.root, {'server/app/controllers/A.java': 'class A {}'})
    const before = serverInputsFingerprint(ctx.root, true)

    writeFiles(ctx.root, {
      'server/app/controllers/A.java': 'class A { int x; }',
    })
    assert.notEqual(serverInputsFingerprint(ctx.root, true), before)
  })

  test('refuses to launch while something else answers on its port', async () => {
    const ctx = nativeReadyContext()
    // This worktree's Docker browser-test stack, say.
    ctx.runner.onHttp('http://localhost:9999', 200)

    await assert.rejects(runBrowserTestEnv(ctx, ['--wait']), Exit)

    assert.match(
      ctx.stderr.join('\n'),
      /Something else is already serving http:\/\/localhost:9999/,
    )
    assert.ok(
      !ctx.runner.lineList('spawnDetached').some((l) => l.startsWith('java ')),
    )
  })

  test("packaging happens under the checkout's frontend lock, released after", async () => {
    const ctx = nativeReadyContext()
    serveAfterLaunch(ctx, 'http://localhost:9999')
    const lock = join(ctx.root, FRONTEND_LOCK)
    const held: Record<string, boolean> = {}
    ctx.runner.beforeReply = async (call) => {
      if (call.line.startsWith('bin/sbt-native Test/compile')) {
        held.packaging = existsSync(lock)
      }
    }

    assert.equal(await runBrowserTestEnv(ctx, ['--wait']), 0)
    assert.deepEqual(held, {packaging: true})
    assert.equal(existsSync(lock), false)
  })

  test('starts a server with --wait and writes its meta file', async () => {
    const ctx = nativeReadyContext()
    serveAfterLaunch(ctx, 'http://localhost:9999')

    assert.equal(await runBrowserTestEnv(ctx, ['--wait']), 0)

    const java = ctx.runner.calls.find(
      (call) => call.cmd === 'java' && call.method === 'spawnDetached',
    )
    assert.ok(
      java?.args.includes(
        '-Dconfig.file=conf/application.dev-browser-tests.conf',
      ),
    )
    const javaEnv = (java?.opts as {env: Record<string, string>}).env
    assert.equal(javaEnv.BASE_URL, 'http://localhost:9999')
    assert.match(
      javaEnv.SENDER_EMAIL_ADDRESS ?? '',
      /^noreply\+wt0_[0-9a-f]{6}-bt@fake\.identity$/,
    )
    assert.ok(java?.args.includes('-Dhttp.address=127.0.0.1'))
    assert.ok(
      java?.args.includes(
        `-Djdk.net.hosts.file=${join(ctx.root, SERVER_HOSTS_FILE)}`,
      ),
    )
    // Its own buckets, which its JDK can resolve.
    assert.match(
      javaEnv.AWS_S3_BUCKET_NAME ?? '',
      /^civiform-local-s3-wt0-[0-9a-f]{6}-bt$/,
    )
    assert.match(
      readFileSync(join(ctx.root, SERVER_HOSTS_FILE), 'utf8'),
      new RegExp(
        `^127\\.0\\.0\\.1 ${javaEnv.AWS_S3_BUCKET_NAME}-public\\.s3\\.localhost\\.localstack\\.cloud$`,
        'm',
      ),
    )
    assert.ok(
      ctx.runner.calls.every((call) => call.cmd !== './node_modules/.bin/vite'),
    )
    assert.match(
      readFileSync(join(ctx.root, BT_META_FILE), 'utf8'),
      /mock_web_services_url=http:\/\/mock-web-services:8000/,
    )
    assert.match(
      ctx.stdout.at(-1) ?? '',
      /^Browser test environment ready at http:\/\/localhost:9999 \(native, pid \d+\)$/,
    )
  })
})

describe('runBrowserTestEnv Docker', () => {
  test('--aws --ci starts everything in the background with logs in .dockerlogs', async () => {
    const ctx = testContext({env: {CIVIFORM_WORKTREE_SLOT: '0', CI: 'true'}})

    assert.equal(await runBrowserTestEnv(ctx, ['--aws', '--ci']), 0)

    assert.equal(ctx.env.COMPOSE_INTERACTIVE_NO_CLI, '1')
    assert.equal(ctx.env.BASE_URL, 'http://civiform:9000')
    assert.deepEqual(
      ctx.runner
        .lineList()
        .filter(
          (line) =>
            !line.startsWith('docker inspect') &&
            !line.includes('--input-type'),
        ),
      [
        `${BT} --progress quiet --profile emulator down --remove-orphans`,
        `${BT} --progress quiet --profile aws up -d localstack`,
        'bin/localstack/wait http://localhost:6645',
        `${BT} --progress quiet --profile aws up`,
      ],
    )

    const background = ctx.runner.calls.find((call) =>
      call.line.endsWith('--profile aws up'),
    )
    assert.equal(background?.method, 'spawnDetached')
    assert.equal(
      (background?.opts as {logFile: string}).logFile,
      join(ctx.root, '.dockerlogs'),
    )
    // The warmup loop runs in CI too, as it did in the script.
    assert.ok(
      ctx.runner
        .lineList('spawnDetached')
        .some((line) => line.includes('--input-type=module')),
    )
    assert.deepEqual(ctx.stdout, [])
  })

  test('--azure --ci also starts Localstack in the background', async () => {
    const ctx = testContext({env: {CIVIFORM_WORKTREE_SLOT: '0', CI: 'true'}})
    await runBrowserTestEnv(ctx, ['--azure', '--ci'])

    const lines = ctx.runner.lineList()
    assert.ok(
      lines.includes(`${BT} --progress quiet --profile azure up -d azurite`),
    )
    assert.ok(lines.includes('bin/azurite/wait http://localhost:10000'))
    assert.ok(
      lines.includes(`${BT} --progress quiet --profile aws up -d localstack`),
    )
    assert.ok(lines.includes('bin/localstack/wait http://localhost:6645'))
    assert.equal(ctx.env.STORAGE_SERVICE_NAME, 'azure-blob')
  })

  test('reuses a healthy dev stack', async () => {
    const ctx = testContext({
      env: {CIVIFORM_WORKTREE_SLOT: '0', CIVIFORM_BROWSER_TEST_DOCKER: '1'},
    })
    ctx.runner.on(/^docker inspect -f \{\{\.State\.Running\}\}/, {
      stdout: 'true\n',
    })
    ctx.runner.onHttp('http://localhost:9999', 200)
    ctx.runner.on(/ config --hash \*$/, {
      stdout: 'civiform aaa\ndev-oidc bbb\nlocalstack ccc\n',
    })
    ctx.runner.on(/^docker ps -a --filter label=com.docker.compose.project=/, {
      stdout: 'localstack ccc\nciviform aaa\ndev-oidc bbb\ndb ddd\n',
    })

    assert.equal(await runBrowserTestEnv(ctx, []), 0)
    assert.deepEqual(ctx.stdout, [
      'Browser test environment already running and ready at http://localhost:9999',
    ])
    assert.ok(!ctx.runner.lineList().some((line) => line.includes(' up')))
  })

  test('a healthy stack started without --local is reconciled by --local, not reused', async () => {
    const ctx = testContext({env: {CIVIFORM_WORKTREE_SLOT: '0'}})
    ctx.runner.on(/^docker inspect -f \{\{\.State\.Running\}\}/, {
      stdout: 'true\n',
    })
    ctx.runner.onHttp('http://localhost:9999', 200)
    // With the overlay, civiform (BASE_URL) and dev-oidc (published port)
    // resolve to other definitions than the running containers'.
    ctx.runner.on(
      (call) =>
        call.args.includes('browser-test/browser-test-compose.dev_local.yml') &&
        call.args.includes('--hash'),
      {stdout: 'civiform zzz\ndev-oidc yyy\nlocalstack ccc\n'},
    )
    ctx.runner.on(/^docker ps -a --filter label=com.docker.compose.project=/, {
      stdout: 'civiform aaa\ndev-oidc bbb\nlocalstack ccc\n',
    })

    assert.equal(
      await runBrowserTestEnv(ctx, ['--docker', '--local', '--detach']),
      0,
    )

    assert.equal(ctx.env.BASE_URL, 'http://localhost:9999')
    assert.ok(
      ctx.runner
        .lineList()
        .some(
          (line) =>
            line.includes('browser-test-compose.dev_local.yml') &&
            line.endsWith('up --wait -d'),
        ),
    )
    assert.ok(
      !ctx.stdout.some((line) => line.includes('already running and ready')),
    )
  })

  test('--docker --wait --no-emulator waits and prints logs if the server container dies', async () => {
    const ctx = testContext({env: {CIVIFORM_WORKTREE_SLOT: '0'}})

    await assert.rejects(
      runBrowserTestEnv(ctx, ['--docker', '--wait', '--no-emulator']),
    )

    const server = `${ctx.env.COMPOSE_PROJECT_NAME}-civiform-1`
    assert.deepEqual(ctx.stderr, [
      `Container ${server} stopped before becoming ready. Recent logs:`,
    ])
    assert.ok(ctx.runner.lineList().includes(`docker logs --tail 40 ${server}`))
    assert.ok(
      ctx.runner
        .lineList()
        .includes(
          `${BT} -f browser-test/browser-test-compose.dev.yml --progress quiet up --wait -d`,
        ),
    )
  })

  test('detached without --wait starts the warmup loop and says how to follow along', async () => {
    const ctx = testContext({env: {CIVIFORM_WORKTREE_SLOT: '0'}})
    await runBrowserTestEnv(ctx, ['--docker', '--no-emulator', '-d'])

    assert.equal(
      ctx.runner.calls
        .find((call) => call.method === 'spawnDetached')
        ?.args.at(-1),
      'http://localhost:9999',
    )
    assert.equal(ctx.stdout.at(-1), 'Stop: bin/remove-browser-test-env')
  })
})

describe('removeBrowserTestEnv', () => {
  test('stops the native server, the runners and the compose stack', async () => {
    const ctx = testContext({
      env: {CIVIFORM_WORKTREE_SLOT: '0'},
      tty: {stdout: true},
    })
    writeFiles(ctx.root, {[BT_PID_FILE]: '9\n', [BT_META_FILE]: 'x'})
    ctx.runner.alive.add(9)
    ctx.runner
      .on('docker inspect', {stdout: 'yes\n'})
      .on('docker ps -aq', {stdout: 'id\n'})

    assert.equal(await removeBrowserTestEnv(ctx, []), 0)

    const project = ctx.env.COMPOSE_PROJECT_NAME
    assert.equal(existsSync(join(ctx.root, BT_META_FILE)), false)
    assert.deepEqual(ctx.runner.lineList('run'), [
      `docker rm --volumes --force ${project}-runner`,
      'docker rm --volumes --force civiform-browser-test-runner',
      `${BT} --profile emulator down --remove-orphans`,
    ])
  })
})
