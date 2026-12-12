import assert from 'node:assert/strict'
import {mkdirSync, writeFileSync} from 'node:fs'
import {dirname} from 'node:path'
import {describe, test} from 'node:test'

import {Exit} from '../lib/context.ts'
import {oidcPidFile} from '../lib/shared.ts'
import {sharedPostgresUp, testContext} from '../lib/testing.ts'
import {loadEnv} from '../lib/worktree.ts'
import {databaseLines, formatRss, sharedServices} from './shared-services.ts'

describe('status formatting', () => {
  test('RSS in MiB', () => {
    assert.equal(formatRss('  204800\n'), '200 MiB')
    assert.equal(formatRss(''), '-')
  })

  test('database list', () => {
    assert.deepEqual(databaseLines([]), ['Worktree databases: (none)'])
    assert.deepEqual(databaseLines(['a', 'b']), [
      'Worktree databases:',
      '  a',
      '  b',
    ])
  })
})

describe('shared-services command', () => {
  test('status with everything stopped', async () => {
    const ctx = testContext()
    ctx.runner.on('docker inspect', {code: 1})

    assert.equal(await sharedServices(ctx, []), 0)
    assert.deepEqual(ctx.stdout, [
      'Shared Postgres (127.0.0.1:54329): stopped',
      'Shared dev-oidc (127.0.0.1:3391): stopped',
      'Shared mock-web-services (127.0.0.1:8000): stopped',
      'Shared Localstack (127.0.0.1:4567): stopped',
    ])
  })

  test('status with Postgres in Docker and a native dev-oidc', async () => {
    const ctx = testContext()
    sharedPostgresUp(ctx.runner)
    ctx.runner.on(
      'docker stats --no-stream --format {{.MemUsage}} civiform-shared-pg',
      {stdout: '50MiB / 1GiB\n'},
    )
    ctx.runner.on('ps -o rss= -p 77', {stdout: ' 102400\n'})
    ctx.runner.on(/-Atc SELECT datname/, {stdout: 'cf_wt0_abc_dev\n'})

    await loadEnv(ctx)
    mkdirSync(dirname(oidcPidFile(ctx.env)), {recursive: true})
    writeFileSync(oidcPidFile(ctx.env), '77\n')
    ctx.runner.alive.add(77)

    await sharedServices(ctx, ['--status'])

    assert.deepEqual(ctx.stdout, [
      'Shared Postgres (127.0.0.1:54329): running (Docker: civiform-shared-pg, 50MiB / 1GiB)',
      'Shared dev-oidc (127.0.0.1:3391): running (native pid 77, 100 MiB)',
      'Shared mock-web-services (127.0.0.1:8000): stopped',
      'Shared Localstack (127.0.0.1:4567): stopped',
      '',
      'Worktree databases:',
      '  cf_wt0_abc_dev',
    ])
  })

  const VOLUME_LS =
    'docker volume ls -q --filter name=^civiform-shared-pg-data$'

  test('--destroy removes the containers and the volume', async () => {
    const ctx = testContext()
    ctx.runner.on(VOLUME_LS, {stdout: 'civiform-shared-pg-data\n'})
    assert.equal(await sharedServices(ctx, ['--destroy']), 0)

    const captures = ctx.runner.lineList('capture')
    assert.deepEqual(captures.slice(0, 3), [
      'docker stop --time 60 civiform-shared-pg',
      'docker rm civiform-shared-pg',
      'docker rm -f civiform-shared-oidc civiform-shared-mock civiform-shared-localstack',
    ])
    assert.ok(captures.includes('docker volume rm civiform-shared-pg-data'))
    assert.deepEqual(ctx.stdout, [
      'Shared services stopped and Postgres volume removed.',
    ])
  })

  test("--destroy fails, with Docker's reason, when the volume survives", async () => {
    const ctx = testContext()
    ctx.runner.on(VOLUME_LS, {stdout: 'civiform-shared-pg-data\n'})
    ctx.runner.on('docker volume rm civiform-shared-pg-data', {
      code: 1,
      stderr:
        'Error response from daemon: remove civiform-shared-pg-data: volume is in use - [abc123]\n',
    })

    assert.equal(await sharedServices(ctx, ['--destroy']), 1)
    assert.match(ctx.stderr[0] ?? '', /volume is in use/)
    assert.match(ctx.stderr[1] ?? '', /its databases are still there/)
    assert.deepEqual(ctx.stdout, [])
  })

  test('--destroy with no volume left is a success', async () => {
    const ctx = testContext()

    assert.equal(await sharedServices(ctx, ['--destroy']), 0)
    assert.ok(
      !ctx.runner
        .lineList()
        .includes('docker volume rm civiform-shared-pg-data'),
    )
  })

  test('--destroy fails when Docker cannot say whether the volume exists', async () => {
    const ctx = testContext()
    ctx.runner.on(VOLUME_LS, {
      code: 1,
      stderr: 'Cannot connect to the Docker daemon\n',
    })

    assert.equal(await sharedServices(ctx, ['--destroy']), 1)
    assert.match(
      ctx.stderr.join('\n'),
      /Could not check for the shared Postgres volume .*Cannot connect/,
    )
    assert.deepEqual(ctx.stdout, [])
  })

  test('--stop fails when the shared containers cannot be removed', async () => {
    const ctx = testContext()
    ctx.runner.on('docker rm -f civiform-shared-oidc', {
      code: 1,
      stderr: 'permission denied\n',
    })

    assert.equal(await sharedServices(ctx, ['--stop']), 1)
    assert.match(
      ctx.stderr.join('\n'),
      /Could not remove the shared containers: permission denied/,
    )
  })

  test('--stop shuts Postgres down cleanly and never force-removes it', async () => {
    const ctx = testContext()
    assert.equal(await sharedServices(ctx, ['--stop']), 0)
    assert.deepEqual(ctx.stdout, ['Shared services stopped.'])

    const lines = ctx.runner.lineList()
    assert.ok(lines.includes('docker stop --time 60 civiform-shared-pg'))
    // Removed only after docker stop returned.
    assert.ok(
      lines.indexOf('docker rm civiform-shared-pg') >
        lines.indexOf('docker stop --time 60 civiform-shared-pg'),
    )
    assert.ok(
      !lines.some(
        (line) =>
          line.startsWith('docker rm -f') &&
          line.includes('civiform-shared-pg'),
      ),
    )
  })

  test('--stop fails, keeping the container, when Postgres would not stop', async () => {
    const ctx = testContext()
    ctx.runner.on('docker stop --time 60 civiform-shared-pg', {
      code: 1,
      stderr: 'Error response from daemon: cannot stop container\n',
    })

    assert.equal(await sharedServices(ctx, ['--stop']), 1)

    assert.ok(!ctx.runner.lineList().includes('docker rm civiform-shared-pg'))
    assert.match(ctx.stderr.join('\n'), /Could not stop civiform-shared-pg/)
  })

  test('unknown options fail', async () => {
    const ctx = testContext()
    await assert.rejects(sharedServices(ctx, ['--x']), Exit)
    assert.deepEqual(ctx.stderr, [
      'Unknown option: --x. See bin/shared-services --help',
    ])
  })
})
