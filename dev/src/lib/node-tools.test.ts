import assert from 'node:assert/strict'
import {chmodSync, existsSync, mkdirSync, utimesSync} from 'node:fs'
import {join} from 'node:path'
import {describe, test} from 'node:test'

import {
  canRunNativeNode,
  ensurePackageModules,
  hasModernNode,
  mountPattern,
} from './node-tools.ts'
import {testContext, writeFiles} from './testing.ts'

import type {TestContext} from './testing.ts'

function staleServer(): TestContext {
  const ctx = testContext()
  writeFiles(ctx.root, {
    'server/node_modules/.package-lock.json': '{}',
    'server/package-lock.json': '{}',
  })

  // The lock file changed after the last install.
  const old = new Date(Date.now() - 60_000)
  utimesSync(join(ctx.root, 'server/node_modules/.package-lock.json'), old, old)
  return ctx
}

describe('ensurePackageModules', () => {
  test('a current install needs nothing', async () => {
    const ctx = staleServer()
    utimesSync(
      join(ctx.root, 'server/package-lock.json'),
      new Date(0),
      new Date(0),
    )

    assert.equal(await ensurePackageModules(ctx, 'server'), true)
    assert.deepEqual(ctx.runner.calls, [])
  })

  test("won't touch node_modules while a container mounts the package", async () => {
    const ctx = staleServer()
    ctx.runner.on('docker ps -q', {stdout: 'abc\ndef\n'})
    ctx.runner.on(
      'docker inspect -f {{range .Mounts}}{{println .Source}}{{end}} abc def',
      {
        stdout: `/elsewhere\n${ctx.root}/server\n`,
      },
    )

    assert.equal(await ensurePackageModules(ctx, 'server'), false)
    assert.match(
      ctx.stderr[0] ?? '',
      /can't eslint server\/: .*a running container mounts this checkout/,
    )
    assert.ok(!ctx.runner.lineList().some((line) => line.startsWith('npm')))
  })

  test('a container mounting another package is fine', async () => {
    const ctx = staleServer()
    ctx.runner.on('docker ps -q', {stdout: 'abc\n'})
    ctx.runner.on('docker inspect', {stdout: `${ctx.root}/browser-test\n`})

    assert.equal(await ensurePackageModules(ctx, 'server'), true)
    const install = ctx.runner.calls.at(-1)
    assert.equal(install?.line, 'npm ci --silent --no-audit --no-fund')
    assert.equal(install?.opts.cwd, join(ctx.root, 'server'))
  })

  test('removes an empty root-owned node_modules left by Docker, then installs', async () => {
    const ctx = testContext()
    writeFiles(ctx.root, {'server/package-lock.json': '{}'})
    const modules = join(ctx.root, 'server/node_modules')
    mkdirSync(modules)
    chmodSync(modules, 0o555)
    ctx.runner.missing.add('docker')

    assert.equal(await ensurePackageModules(ctx, 'server'), true)
    assert.equal(existsSync(modules), false)
    assert.equal(
      ctx.runner.lineList().at(-1),
      'npm ci --silent --no-audit --no-fund',
    )
  })

  test('a failed npm ci is reported', async () => {
    const ctx = staleServer()
    ctx.runner.missing.add('docker')
    ctx.runner.on('npm ci', {code: 1})

    assert.equal(await ensurePackageModules(ctx, 'server'), false)
    assert.deepEqual(ctx.stderr, ['check: npm ci failed in server'])
  })

  test('mount patterns match the checkout or the package, escaped', () => {
    assert.ok(mountPattern('/a.b', 'server').test('/a.b/server/x'))
    assert.ok(mountPattern('/a.b', 'server').test('/a.b'))
    assert.ok(!mountPattern('/a.b', 'server').test('/aXb/server'))
    assert.ok(!mountPattern('/a.b', 'server').test('/a.b/server-old'))
  })
})

describe('node versions', () => {
  test('needs Node 24 and npm 12', async () => {
    const ctx = testContext()
    ctx.runner.on('node -v', {stdout: 'v24.0.0\n'})
    ctx.runner.on('npm -v', {stdout: '11.9.0\n'})
    assert.equal(await hasModernNode(ctx), false)

    ctx.runner.on('npm -v', {stdout: '12.0.0\n'})
    assert.equal(await hasModernNode(ctx), true)

    ctx.env.CIVIFORM_SHARED_DOCKER = 'true'
    assert.equal(await canRunNativeNode(ctx), false)
  })
})
