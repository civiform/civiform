import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'
import {join} from 'node:path'
import {describe, test} from 'node:test'

import {
  COMPOSE_FILES,
  composeArgs,
  composeServiceImage,
  interactiveFlags,
  progressFlags,
  legacyProjectBaseNames,
  projectBaseName,
  projectOwnership,
  runnerIsMine,
  projectName,
  sbtExecArgs,
  setProjectName,
  setUnitTestHostPorts,
} from './docker.ts'
import {testContext} from './testing.ts'
import {shortHash} from './worktree.ts'

describe('compose arguments', () => {
  test('dev uses the base and dev files', () => {
    assert.deepEqual(composeArgs('dev', ['up', '-d']), [
      'compose',
      '-f',
      'docker-compose.yml',
      '-f',
      'docker-compose.dev.yml',
      'up',
      '-d',
    ])
  })

  test('browser test dev local stacks four files', () => {
    assert.equal(
      composeArgs('browserTestDevLocal', []).filter((arg) => arg === '-f')
        .length,
      4,
    )
  })

  test('progress is quiet without a terminal', () => {
    assert.deepEqual(
      progressFlags({stdin: true, stdout: false, stderr: true}),
      ['--progress', 'quiet'],
    )
    assert.deepEqual(
      progressFlags({stdin: true, stdout: true, stderr: true}),
      [],
    )
  })

  test('interactive flags follow stdin and stdout', () => {
    assert.deepEqual(
      interactiveFlags({stdin: true, stdout: true, stderr: false}),
      ['-it'],
    )
    assert.deepEqual(
      interactiveFlags({stdin: true, stdout: false, stderr: false}),
      ['-i'],
    )
    assert.deepEqual(
      interactiveFlags({stdin: false, stdout: true, stderr: false}),
      [],
    )
  })
})

describe('project names', () => {
  test('the sanitized basename plus a hash of the checkout path', () => {
    assert.equal(
      projectBaseName('/x/My.Repo_1'),
      `myrepo_1-${shortHash('/x/My.Repo_1')}`,
    )
  })

  test('two checkouts never share a project, whatever their names and slots', () => {
    // Before the path hash, foo-s1 in slot 0 and foo in slot 1 both
    // became foo-s1, and a reset in either removed the other's volumes.
    assert.notEqual(projectBaseName('/a/foo-s1'), projectBaseName('/b/foo'))
    assert.notEqual(
      projectBaseName('/a/civiform'),
      projectBaseName('/b/civiform'),
    )
    assert.deepEqual(legacyProjectBaseNames('/a/foo-s1', 0), ['foo-s1'])
    assert.deepEqual(legacyProjectBaseNames('/b/foo', 1), ['foo', 'foo-s1'])
  })

  test('kinds', () => {
    assert.equal(projectName('dev', 'c'), 'c')
    assert.equal(projectName('browserTests', 'c'), 'c-browser-test')
    assert.equal(projectName('unitTests', 'c'), 'c-test-support')
    assert.equal(projectName('envVarDocs', 'c'), 'env-var-docs')
  })

  test('setProjectName exports compose project and network', async () => {
    const ctx = testContext({env: {CIVIFORM_WORKTREE_SLOT: '1'}})
    await setProjectName(ctx, 'browserTests')

    const base = projectBaseName(ctx.root)
    assert.equal(ctx.env.COMPOSE_PROJECT_NAME, `${base}-browser-test`)
    assert.equal(ctx.env.DOCKER_NETWORK_NAME, `${base}-browser-test_default`)
  })
})

describe('project ownership', () => {
  test('a project whose containers Compose created here is mine', async () => {
    const ctx = testContext()
    ctx.runner.on(/^docker ps --all .*project=p$/, {
      stdout: `a\tp-db-1\t${ctx.root}\nb\tp-civiform-1\t${ctx.root}/test-support\n`,
    })

    assert.equal((await projectOwnership(ctx, 'p')).owner, 'mine')
  })

  test('one container from another checkout makes it foreign', async () => {
    const ctx = testContext()
    ctx.runner.on(/^docker ps --all .*project=p$/, {
      stdout: `a\tp-db-1\t${ctx.root}\nb\tp-civiform-1\t${ctx.root}-other\n`,
    })

    assert.equal((await projectOwnership(ctx, 'p')).owner, 'foreign')
  })

  test('no containers: unknown', async () => {
    const ctx = testContext()

    assert.equal((await projectOwnership(ctx, 'p')).owner, 'unknown')
  })

  test('a runner is mine only if it mounts this browser-test directory', async () => {
    const ctx = testContext()
    ctx.runner.on(
      'docker inspect -f {{range .Mounts}}{{.Source}}{{"\\n"}}{{end}} r1',
      {
        stdout: `${ctx.root}/browser-test\n`,
      },
    )
    ctx.runner.on(
      'docker inspect -f {{range .Mounts}}{{.Source}}{{"\\n"}}{{end}} r2',
      {
        stdout: '/elsewhere/browser-test\n',
      },
    )

    assert.equal(await runnerIsMine(ctx, 'r1'), true)
    assert.equal(await runnerIsMine(ctx, 'r2'), false)
  })
})

describe('unit test host ports', () => {
  test('reuses the port the existing container has', async () => {
    const ctx = testContext({env: {COMPOSE_PROJECT_NAME: 'p'}})
    ctx.runner.on(/^docker inspect -f .*9000\/tcp/, {stdout: '9200\n'})

    await setUnitTestHostPorts(ctx)

    assert.equal(ctx.env.CIVIFORM_TEST_HTTP_HOST_PORT, '9200')
    assert.equal(ctx.runner.calls[0]?.args.at(-1), 'p-civiform-1')
  })

  test('lets Docker pick when another container has the default port', async () => {
    const ctx = testContext({env: {COMPOSE_PROJECT_NAME: 'p'}})
    ctx.runner.on('docker inspect', {code: 1})
    ctx.runner.on('docker ps -q --filter publish=8459', {stdout: 'abc\n'})

    await setUnitTestHostPorts(ctx)

    assert.equal(ctx.env.CIVIFORM_TEST_HTTP_HOST_PORT, undefined)
    assert.equal(ctx.env.CIVIFORM_TEST_DEBUG_HOST_PORT, '0')
  })

  test('a slot default filled in by loadEnv is still probed for collisions', async () => {
    const ctx = testContext({env: {CIVIFORM_WORKTREE_SLOT: '0'}})
    await setProjectName(ctx, 'unitTests')
    assert.equal(ctx.env.CIVIFORM_TEST_HTTP_HOST_PORT, '9100')
    ctx.runner.on('docker inspect', {code: 1})
    ctx.runner.on('docker ps -q --filter publish=9100', {stdout: 'other\n'})

    await setUnitTestHostPorts(ctx)

    assert.equal(ctx.env.CIVIFORM_TEST_HTTP_HOST_PORT, '0')
    assert.equal(ctx.env.CIVIFORM_TEST_DEBUG_HOST_PORT, '8459')
  })

  test('a slot 2 default is probed on its own port', async () => {
    const ctx = testContext({env: {CIVIFORM_WORKTREE_SLOT: '2'}})
    await setProjectName(ctx, 'unitTests')
    ctx.runner.on('docker inspect', {code: 1})
    ctx.runner.on('docker ps -q --filter publish=20033', {stdout: 'other\n'})

    await setUnitTestHostPorts(ctx)

    assert.equal(ctx.env.CIVIFORM_TEST_HTTP_HOST_PORT, '0')
  })

  test('a caller who asks for the slot default gets it, not an old dynamic binding', async () => {
    const ctx = testContext({
      env: {CIVIFORM_WORKTREE_SLOT: '0', CIVIFORM_TEST_HTTP_HOST_PORT: '9100'},
    })
    await setProjectName(ctx, 'unitTests')
    // The existing container was created with a Docker-picked port.
    ctx.runner.on('docker inspect', {stdout: '32768\n'})

    await setUnitTestHostPorts(ctx)

    assert.equal(ctx.env.CIVIFORM_TEST_HTTP_HOST_PORT, '9100')
    // The debug port wasn't chosen, so it follows the container.
    assert.equal(ctx.env.CIVIFORM_TEST_DEBUG_HOST_PORT, '32768')
  })

  test('nested loadEnv runs keep knowing which ports were computed', async () => {
    const ctx = testContext({env: {CIVIFORM_WORKTREE_SLOT: '0'}})
    await setProjectName(ctx, 'unitTests')
    const child = testContext({
      root: ctx.root,
      env: {...ctx.env, WORKTREE_ENV_FORCE: '1'},
    })
    await setProjectName(child, 'unitTests')

    assert.match(
      child.env.CIVIFORM_WORKTREE_COMPUTED ?? '',
      /\bCIVIFORM_TEST_HTTP_HOST_PORT\b/,
    )
  })

  test('leaves caller values alone', async () => {
    const ctx = testContext({
      env: {
        CIVIFORM_TEST_HTTP_HOST_PORT: '1',
        CIVIFORM_TEST_DEBUG_HOST_PORT: '2',
      },
    })
    await setUnitTestHostPorts(ctx)
    assert.equal(ctx.runner.calls.length, 0)
  })
})

describe('sbt in the server container', () => {
  test('builds the docker exec line', () => {
    const args = sbtExecArgs(
      'p-civiform-1',
      '172.1.2.3',
      '8457',
      {stdin: false, stdout: false, stderr: false},
      ['run'],
    )

    assert.deepEqual(args.slice(0, 5), [
      'exec',
      'p-civiform-1',
      './entrypoint.sh',
      '-jvm-debug',
      '172.1.2.3:8457',
    ])
    assert.deepEqual(args.slice(-2), ['-Dsbt.offline', 'run'])
  })
})

describe('composeServiceImage', () => {
  test('reads the image from docker compose config', async () => {
    const ctx = testContext()
    ctx.runner.on('docker compose --profile * -f docker-compose.yml config', {
      stdout: JSON.stringify({
        services: {localstack: {image: 'localstack/localstack:4'}},
      }),
    })

    assert.equal(
      await composeServiceImage(ctx, 'docker-compose.yml', 'localstack'),
      'localstack/localstack:4',
    )
  })

  test('is empty when compose fails', async () => {
    const ctx = testContext()
    ctx.runner.on('docker compose', {code: 1})

    assert.equal(await composeServiceImage(ctx, 'x.yml', 'db'), '')
  })
})

describe('worktree OIDC ports in the local compose files', () => {
  const REPO = join(import.meta.dirname, '../../..')
  const read = (file: string) => readFileSync(join(REPO, file), 'utf8')

  // The provider links the browser to dev-oidc:<the port it was reached
  // on>, so every reference must use the worktree's port, in and out of the
  // container alike. A literal 3390 next to it sends a slot's browser to
  // another worktree's provider.
  for (const [file, variable] of [
    ['docker-compose.dev.yml', 'CIVIFORM_DEV_OIDC_PORT'],
    [
      'browser-test/browser-test-compose.dev_local.yml',
      'CIVIFORM_BROWSER_TEST_OIDC_PORT',
    ],
  ] as const) {
    test(`${file} uses ${variable} for every OIDC port`, () => {
      const text = read(file).replace(/^\s*#.*$/gm, '')
      const port = `\${${variable}:-3390}`

      assert.doesNotMatch(text, /(?<![-{])\b3390\b(?!})/)
      assert.ok(
        text.includes(`${port}:${port}`),
        'host and container port match',
      )
    })
  }

  // docker-compose.keycloak.yml is the scripts' original, which listens on
  // 3390 and redirects to localhost:9000, so it only serves slot 0. The dev
  // overlay goes last, as the scripts ordered the files.
  test('Keycloak keeps the original compose file order', () => {
    assert.deepEqual(COMPOSE_FILES.devKeycloak, [
      'docker-compose.yml',
      'docker-compose.keycloak.yml',
      'docker-compose.dev.yml',
    ])
  })
})
