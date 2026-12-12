import assert from 'node:assert/strict'
import {execFileSync} from 'node:child_process'
import {createHash} from 'node:crypto'
import {existsSync, readFileSync} from 'node:fs'
import {join} from 'node:path'
import {describe, test} from 'node:test'

import {Exit} from '../lib/context.ts'
import {BT_META_FILE, BT_PID_FILE, SERVER_HOSTS_FILE} from '../lib/native.ts'
import {testContext, writeFiles} from '../lib/testing.ts'
import {loadEnv} from '../lib/worktree.ts'
import {browserTestMeta} from './browser-test-env.ts'
import {metaContent} from './run-dev.ts'
import {
  browserTestTarget,
  nativeRecordProblem,
  parseBrowserTestsArgs,
  PLAYWRIGHT_TRACE_MODES,
  runBrowserTests,
  nativeRunnerHosts,
  runnerAction,
  runnerExecArgs,
  runnerRunArgs,
} from './browser-tests.ts'

const NO_TTY = {stdin: false, stdout: false, stderr: false}

// A native browser-test server of this checkout, pid 5, running as its meta
// file records unless change says otherwise.
async function nativeServer(
  ctx: ReturnType<typeof testContext>,
  change: {meta?: Record<string, string>; args?: string[]} = {},
): Promise<void> {
  await loadEnv(ctx)

  const meta: Record<string, string> = {
    ...browserTestMeta(ctx.root, ctx.env, 'f00d'),
    pid: '5',
    ...change.meta,
  }
  writeFiles(ctx.root, {
    [BT_PID_FILE]: '5\n',
    [BT_META_FILE]: metaContent(meta),
  })
  ctx.runner.alive.add(5)
  ctx.runner.commandLines.set(
    5,
    change.args ?? [
      'java',
      `-Dhttp.port=${meta.port}`,
      `-Ddb.default.url=jdbc:postgresql://127.0.0.1:54329/${meta.db_name}`,
      `-Djdk.net.hosts.file=${join(ctx.root, SERVER_HOSTS_FILE)}`,
      'support.NativePlayServer',
    ],
  )
}

const PLAYWRIGHT_PROGRAM = join(
  import.meta.dirname,
  '../../../browser-test/node_modules/playwright/lib/program.js',
)

describe('parseBrowserTestsArgs', () => {
  test('wrapper flags set env, everything else goes to Playwright', () => {
    const options = parseBrowserTestsArgs([
      '--no-screenshots',
      'src/a.test.ts',
      '--trace',
      '-g',
      'x y',
      '--full-report',
      '--ensure-env',
    ])

    assert.deepEqual(options.env, {
      DISABLE_SCREENSHOTS: 'true',
      PLAYWRIGHT_TRACE: 'retain-on-failure',
      PLAYWRIGHT_FULL_REPORTERS: 'true',
    })
    assert.equal(options.ensureEnv, true)
    assert.deepEqual(options.playwrightArgs, ['src/a.test.ts', '-g', 'x y'])
    assert.equal(
      parseBrowserTestsArgs(['--with-screenshots']).env.DISABLE_SCREENSHOTS,
      'false',
    )
  })
})

describe('--trace and --base-url', () => {
  test(
    'every trace mode of the pinned Playwright is known',
    {
      skip:
        !existsSync(PLAYWRIGHT_PROGRAM) &&
        'browser-test/node_modules not installed',
    },
    () => {
      const program = readFileSync(PLAYWRIGHT_PROGRAM, 'utf8')
      const modes = /const kTraceModes = (\[[^\]]*\])/.exec(program)?.[1]

      assert.deepEqual(JSON.parse(modes ?? '[]'), PLAYWRIGHT_TRACE_MODES)
    },
  )

  test('Playwright trace modes pass through untouched', () => {
    for (const mode of PLAYWRIGHT_TRACE_MODES) {
      const options = parseBrowserTestsArgs(['--trace', mode, 'src/a.test.ts'])

      assert.deepEqual(options.playwrightArgs, [
        '--trace',
        mode,
        'src/a.test.ts',
      ])
      assert.equal(options.env.PLAYWRIGHT_TRACE, undefined)
    }

    assert.deepEqual(parseBrowserTestsArgs(['--trace=on']).playwrightArgs, [
      '--trace=on',
    ])
  })

  test('--trace-on-failure, and a bare --trace, record traces of failures', () => {
    assert.equal(
      parseBrowserTestsArgs(['--trace-on-failure']).env.PLAYWRIGHT_TRACE,
      'retain-on-failure',
    )
    const bare = parseBrowserTestsArgs(['--trace', 'src/a.test.ts'])
    assert.equal(bare.env.PLAYWRIGHT_TRACE, 'retain-on-failure')
    assert.deepEqual(bare.playwrightArgs, ['src/a.test.ts'])
  })

  test('--base-url takes the next argument or =URL', () => {
    assert.equal(
      parseBrowserTestsArgs(['--base-url', 'http://x:1', 'a']).baseUrl,
      'http://x:1',
    )
    assert.deepEqual(
      parseBrowserTestsArgs(['--base-url=http://x:1', 'a']).playwrightArgs,
      ['a'],
    )
  })

  test('--base-url without a URL is a usage error', async () => {
    const ctx = testContext({env: {CIVIFORM_WORKTREE_SLOT: '0'}})

    assert.equal(await runBrowserTests(ctx, ['--base-url']), 2)
    assert.deepEqual(ctx.stderr, [
      'bin/run-browser-tests: --base-url needs a URL',
    ])
    assert.deepEqual(ctx.runner.lineList('run'), [])
  })
})

describe('target detection', () => {
  const env = {
    CIVIFORM_WORKTREE_ID: 'wt1_abcdef',
    CIVIFORM_BROWSER_TEST_URL: 'http://localhost:20009',
    CIVIFORM_SHARED_LOCALSTACK_PORT: '4566',
    CIVIFORM_SHARED_MOCK_PORT: '8000',
  }

  test('native uses this worktree URL and the shared services', () => {
    assert.deepEqual(browserTestTarget(env, true), {
      mode: 'native',
      baseUrl: 'http://localhost:20009',
      localstackUrl: 'http://localhost.localstack.cloud:4566',
      mockUrl: 'http://mock-web-services:8000',
      sesSender: 'noreply+wt1_abcdef-bt@fake.identity',
    })
  })

  test('docker uses the compose service names', () => {
    assert.equal(browserTestTarget(env, false).baseUrl, 'http://civiform:9000')
    assert.equal(browserTestTarget(env, false).sesSender, '')
  })

  test('an ambient BASE_URL never redirects the tests; --base-url does', () => {
    // A shell that exported BASE_URL for the dev server, whose database the
    // page fixture would otherwise clear.
    const ambient = {...env, BASE_URL: 'http://localhost:9000'}

    assert.equal(
      browserTestTarget(ambient, true).baseUrl,
      'http://localhost:20009',
    )
    assert.equal(
      browserTestTarget(ambient, false).baseUrl,
      'http://civiform:9000',
    )
    assert.equal(
      browserTestTarget(ambient, true, 'http://staging:9000').baseUrl,
      'http://staging:9000',
    )
  })
})

describe('runner container', () => {
  const state = {
    imageId: 'sha:1',
    running: 'true',
    networkMode: 'host',
    onComposeNetwork: '',
  }

  test('decisions', () => {
    assert.equal(runnerAction(state, 'sha:1', 'native'), 'none')
    assert.equal(
      runnerAction({...state, running: 'false'}, 'sha:1', 'native'),
      'start',
    )
    assert.equal(runnerAction(state, 'sha:2', 'native'), 'recreate')
    assert.equal(runnerAction(state, 'sha:1', 'docker'), 'recreate')
    assert.equal(
      runnerAction(
        {...state, networkMode: 'p_default', onComposeNetwork: 'yes'},
        'sha:1',
        'docker',
      ),
      'none',
    )
    assert.equal(
      runnerAction({...state, imageId: ''}, 'sha:1', 'docker'),
      'create',
    )
  })

  test('a native runner missing the worktree bucket host names is recreated', () => {
    const env = {CIVIFORM_WORKTREE_ID: 'wt2_abc123'}
    const hosts = nativeRunnerHosts(env)
    const all = `[${hosts.map((host) => `${host}:127.0.0.1`).join(' ')}]`

    assert.ok(
      hosts.includes(
        'civiform-local-s3-wt2-abc123-bt.s3.localhost.localstack.cloud',
      ),
    )
    assert.equal(
      runnerAction({...state, extraHosts: all}, 'sha:1', 'native', hosts),
      'none',
    )
    assert.equal(
      runnerAction(
        {...state, extraHosts: '[dev-oidc:127.0.0.1]'},
        'sha:1',
        'native',
        hosts,
      ),
      'recreate',
    )
  })

  test('native runners use host networking with the service host names', () => {
    const args = runnerRunArgs(
      '/repo',
      'p-runner',
      {BROWSER_TEST_MEM_LIMIT: '2g', CIVIFORM_WORKTREE_ID: 'wt2_abc123'},
      'native',
    )

    assert.ok(
      args.includes(
        'civiform-local-s3-wt2-abc123-bt-public.s3.localhost.localstack.cloud:127.0.0.1',
      ),
    )

    assert.deepEqual(args.slice(0, 8), [
      'run',
      '--detach',
      '--memory=2g',
      '--shm-size=512m',
      '--volume',
      '/repo/browser-test:/usr/src/civiform-browser-tests',
      '--name',
      'p-runner',
    ])
    assert.deepEqual(args.slice(8, 12), [
      '--network',
      'host',
      '--add-host',
      'dev-oidc:127.0.0.1',
    ])
    assert.equal(args.filter((arg) => arg === '--add-host').length, 7)
    assert.deepEqual(args.slice(-4), [
      '--entrypoint',
      'sleep',
      'civiform-browser-test:latest',
      'infinity',
    ])
  })

  test('docker runners join the compose network', () => {
    const args = runnerRunArgs(
      '/repo',
      'p-runner',
      {DOCKER_NETWORK_NAME: 'p_default'},
      'docker',
    )
    assert.deepEqual(args.slice(8, 10), ['--network', 'p_default'])
    assert.equal(args[2], '--memory=1536m')
  })

  test('exec without a TTY turns off color and defaults to the dot reporter', () => {
    const target = browserTestTarget({}, false)
    const args = runnerExecArgs('p-runner', {}, target, NO_TTY, [
      'src/a.test.ts',
    ])

    assert.equal(args[1], '--env')
    assert.ok(args.includes('TEST_CIVIC_ENTITY_SHORT_NAME=TestCity'))
    assert.ok(args.includes('NODE_OPTIONS=--max-old-space-size=768'))
    assert.ok(args.includes('NO_COLOR=1'))
    assert.ok(args.includes('PLAYWRIGHT_REPORTER=dot'))
    assert.deepEqual(args.slice(-3), [
      'p-runner',
      '/usr/src/civiform-browser-tests/bin/wait_for_server_start_and_run_tests.sh',
      'src/a.test.ts',
    ])
  })

  test('exec on a terminal is interactive and passes PLAYWRIGHT_REPORTER only if set', () => {
    const target = browserTestTarget({}, false)
    const tty = {stdin: true, stdout: true, stderr: true}

    assert.equal(runnerExecArgs('r', {}, target, tty, [])[1], '-it')
    assert.ok(
      !runnerExecArgs('r', {}, target, tty, []).some((arg) =>
        arg.startsWith('PLAYWRIGHT_REPORTER'),
      ),
    )
    assert.ok(
      runnerExecArgs(
        'r',
        {PLAYWRIGHT_REPORTER: 'list'},
        target,
        tty,
        [],
      ).includes('PLAYWRIGHT_REPORTER=list'),
    )
    assert.ok(
      !runnerExecArgs('r', {}, target, {...tty, stdout: false}, []).includes(
        '-it',
      ),
    )
  })
})

describe('runBrowserTests', () => {
  test('creates a host-network runner for a native server and runs the tests', async () => {
    const ctx = testContext({env: {CIVIFORM_WORKTREE_SLOT: '0'}})
    await nativeServer(ctx)
    ctx.runner
      .on('docker image inspect', {stdout: 'sha:1\n'})
      .on('docker inspect', {code: 1})
    ctx.runner.on(/wait_for_server_start_and_run_tests\.sh/, {code: 4})

    assert.equal(
      await runBrowserTests(ctx, ['--no-screenshots', 'src/footer.test.ts']),
      4,
    )

    const runs = ctx.runner.lineList('run')
    assert.equal(runs[0], 'docker image inspect civiform-browser-test:latest')
    assert.match(runs[1] ?? '', /^docker run --detach .* --network host /)
    assert.match(
      runs[2] ?? '',
      /--env BASE_URL=http:\/\/localhost:9999 .*--env DISABLE_SCREENSHOTS=true /,
    )
    assert.match(runs[2] ?? '', /src\/footer\.test\.ts$/)
    assert.match(
      runs[2] ?? '',
      /--env SES_SENDER=noreply\+wt0_[0-9a-f]{6}-bt@fake\.identity /,
    )
  })

  test('an exported BASE_URL does not point the runner at another server', async () => {
    const ctx = testContext({
      env: {CIVIFORM_WORKTREE_SLOT: '0', BASE_URL: 'http://localhost:9000'},
    })
    await nativeServer(ctx)
    ctx.runner
      .on('docker image inspect', {stdout: 'sha:1\n'})
      .on('docker inspect', {code: 1})

    await runBrowserTests(ctx, ['--ensure-env'])

    const exec = ctx.runner
      .lineList('run')
      .find((line) => line.startsWith('docker exec'))
    assert.match(exec ?? '', /--env BASE_URL=http:\/\/localhost:9999 /)
  })

  test('recreates a runner on the wrong network and runs --ensure-env first', async () => {
    const ctx = testContext({env: {CIVIFORM_WORKTREE_SLOT: '0'}})
    ctx.runner.on('docker image inspect', {stdout: 'sha:1\n'})
    ctx.runner.on(/^docker inspect -f \{\{\.Image\}\}/, {stdout: 'sha:1\n'})
    ctx.runner.on(/^docker inspect -f \{\{\.HostConfig\.NetworkMode\}\}/, {
      stdout: 'host\n',
    })

    await runBrowserTests(ctx, ['--ensure-env'])

    const name = `${ctx.env.COMPOSE_PROJECT_NAME}-runner`
    const runs = ctx.runner.lineList('run')
    assert.equal(runs[0], 'bin/run-browser-test-env --wait')
    assert.equal(runs[2], `docker rm --volumes --force ${name}`)
    assert.match(
      runs[3] ?? '',
      new RegExp(`--network ${ctx.env.DOCKER_NETWORK_NAME} `),
    )
  })

  test('starts a stopped runner', async () => {
    const ctx = testContext({env: {CIVIFORM_WORKTREE_SLOT: '0'}})
    ctx.runner.on('docker image inspect', {stdout: 'sha:1\n'})
    ctx.runner.on(/^docker inspect -f \{\{\.Image\}\}/, {stdout: 'sha:1\n'})
    ctx.runner.on(/^docker inspect -f \{\{if index/, {stdout: 'yes\n'})
    ctx.runner.on(/^docker inspect -f \{\{\.State\.Running\}\}/, {
      stdout: 'false\n',
    })

    await runBrowserTests(ctx, [])
    assert.equal(
      ctx.runner.lineList('run')[1],
      `docker start ${ctx.env.COMPOSE_PROJECT_NAME}-runner`,
    )
  })
})

describe('the recorded native target', () => {
  function runnerContext() {
    const ctx = testContext({env: {CIVIFORM_WORKTREE_SLOT: '0'}})
    ctx.runner
      .on('docker image inspect', {stdout: 'sha:1\n'})
      .on('docker inspect', {code: 1})
    return ctx
  }

  function execLine(ctx: ReturnType<typeof testContext>): string | undefined {
    return ctx.runner
      .lineList('run')
      .find((line) => line.startsWith('docker exec'))
  }

  const CUSTOM = {
    port: '23456',
    base_url: 'http://localhost:23456',
    db_name: 'cf_custom_bt',
  }

  test('tests the endpoint and database the server recorded, not ones rebuilt from this shell', async () => {
    // Started on a custom port; this fresh shell would compute 9999, where
    // another server may answer.
    const ctx = runnerContext()
    await nativeServer(ctx, {meta: CUSTOM})

    assert.equal(await runBrowserTests(ctx, []), 0)

    assert.match(
      execLine(ctx) ?? '',
      /--env BASE_URL=http:\/\/localhost:23456 /,
    )
  })

  for (const [what, change, reason] of [
    [
      'a record naming another port than the process listens on',
      {meta: CUSTOM, args: ['java', '-Dhttp.port=9999']},
      /doesn't listen on the recorded port 23456/,
    ],
    [
      'a process using another database',
      {
        meta: CUSTOM,
        args: [
          'java',
          '-Dhttp.port=23456',
          '-Ddb.default.url=jdbc:postgresql://127.0.0.1:54329/cf_other_bt',
        ],
      },
      /doesn't use the recorded database cf_custom_bt/,
    ],
    [
      "another checkout's record",
      {meta: {root: '/elsewhere/civiform'}},
      /written by the checkout at \/elsewhere\/civiform/,
    ],
    [
      'a record of another pid',
      {meta: {pid: '77'}},
      /records pid 77, but pid 5 is running/,
    ],
    [
      'a record from before records were checked',
      {meta: {root: '', pid: ''}},
      /missing or incomplete/,
    ],
  ] as const) {
    test(`refuses ${what}, unless --base-url names the server`, async () => {
      const ctx = runnerContext()
      await nativeServer(ctx, {
        meta: change.meta,
        args: 'args' in change ? [...change.args] : undefined,
      })

      await assert.rejects(
        runBrowserTests(ctx, []),
        (error: unknown) => error instanceof Exit && error.code === 1,
      )
      assert.equal(execLine(ctx), undefined)
      assert.match(ctx.stderr.join('\n'), reason)

      const explicit = runnerContext()
      await nativeServer(explicit, {
        meta: change.meta,
        args: 'args' in change ? [...change.args] : undefined,
      })

      assert.equal(
        await runBrowserTests(explicit, [
          '--base-url',
          'http://localhost:1234',
        ]),
        0,
      )
      assert.match(
        execLine(explicit) ?? '',
        /--env BASE_URL=http:\/\/localhost:1234 /,
      )
    })
  }

  test('a process launched from another checkout is not this one', () => {
    const meta = {
      root: '/a',
      pid: '5',
      port: '9999',
      base_url: 'http://localhost:9999',
      db_name: 'cf_x_bt',
    }
    const args = [
      '-Dhttp.port=9999',
      '-Ddb.default.url=jdbc:postgresql://127.0.0.1:1/cf_x_bt',
    ]

    assert.match(
      nativeRecordProblem('/a', 5, meta, [
        ...args,
        `-Djdk.net.hosts.file=/b/${SERVER_HOSTS_FILE}`,
      ]) ?? '',
      /wasn't launched from this checkout/,
    )
    assert.equal(
      nativeRecordProblem('/a', 5, meta, [
        ...args,
        `-Djdk.net.hosts.file=/a/${SERVER_HOSTS_FILE}`,
      ]),
      undefined,
    )
    assert.match(
      nativeRecordProblem('/a', 5, meta, undefined) ?? '',
      /can't be read/,
    )
  })

  test('browser-test helpers take the mock-web-services URL from config, never a fixed port', () => {
    const repo = join(import.meta.dirname, '../../..')
    const offenders = execFileSync(
      'git',
      ['grep', '-l', 'mock-web-services:8000', '--', 'browser-test/src'],
      {cwd: repo, encoding: 'utf8'},
    )
      .split('\n')
      .filter(Boolean)

    assert.deepEqual(offenders, ['browser-test/src/support/config.ts'])
  })
})

describe('browser-test/bin/wait_for_server_start_and_run_tests.sh', () => {
  const BROWSER_TEST = join(import.meta.dirname, '../../../browser-test')

  test('needs no sha256sum, which stock macOS lacks', () => {
    const script = readFileSync(
      join(BROWSER_TEST, 'bin/wait_for_server_start_and_run_tests.sh'),
      'utf8',
    )
    assert.doesNotMatch(script, /sha256sum|shasum/)
    assert.match(script, /node bin\/package_checksum\.mjs/)
  })

  test('package_checksum.mjs prints the digest sha256sum printed', () => {
    const dir = testContext().root
    writeFiles(dir, {
      'package.json': '{"a":1}\n',
      'package-lock.json': 'lock\n',
    })

    const printed = execFileSync(
      process.execPath,
      [join(BROWSER_TEST, 'bin/package_checksum.mjs')],
      {cwd: dir, encoding: 'utf8'},
    )
    assert.equal(
      printed,
      `${createHash('sha256').update('{"a":1}\nlock\n').digest('hex')}\n`,
    )
  })
})
