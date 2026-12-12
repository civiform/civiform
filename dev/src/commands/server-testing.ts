// Test fixtures for the dev and browser-test environment commands: a
// context where the native path is available and every shared service
// answers.

import {assetsInputHash} from '../lib/native.ts'
import {sharedPostgresUp, testContext, writeFiles} from '../lib/testing.ts'

import type {TestContext} from '../lib/testing.ts'
import type {Tty} from '../lib/context.ts'

export function nativeReadyContext(
  options: {tty?: Partial<Tty>; env?: Record<string, string>} = {},
): TestContext {
  const ctx = testContext({
    env: {CIVIFORM_WORKTREE_SLOT: '0', ...options.env},
    tty: options.tty,
  })

  writeFiles(ctx.root, {
    'init_postgres.sql': '',
    'server/build.sbt': 'build',
    'server/project/build.properties': 'sbt.version=1.11.7\n',
    'server/project/plugins.sbt': 'plugins',
    'server/package-lock.json': '{}',
    'server/package.json': '{}',
    'server/vite.config.mts': '',
    'server/tsconfig.json': '{}',
    'server/app/assets/javascripts/main.ts': '',
  })
  writeFiles(ctx.root, {
    'server/app/assets/dist/.asset-build.sha256': `${assetsInputHash(ctx.root, ctx.env)}\n`,
  })
  writeFiles(ctx.root, {'server/node_modules/.package-lock.json': '{}'})

  sharedPostgresUp(ctx.runner)
  ctx.runner
    .on('node -v', {stdout: 'v26.1.0\n'})
    .on('npm -v', {stdout: '12.2.3\n'})
    .on('bin/sbt-native export Test/fullClasspath', {
      stdout: '[info] exporting\n/cp/a.jar:/cp/b.jar\n',
    })
    .on('java -version', {stderr: 'openjdk version "25.0.1" 2025-10-21\n'})

  // The shared dev-oidc and mock-web-services answer as their fallback
  // containers, which aren't build-checked.
  ctx.runner
    .on('docker inspect -f {{.State.Running}} civiform-shared-oidc', {
      stdout: 'true\n',
    })
    .on('docker inspect -f {{.State.Running}} civiform-shared-mock', {
      stdout: 'true\n',
    })

  ctx.runner
    // SES identity verification; later, more specific rules win.
    .onHttp('http://127.0.0.1:4567/', 200)
    .onHttp('http://127.0.0.1:3391/.well-known/openid-configuration', 200)
    .onHttp('http://127.0.0.1:8000/api-bridge/health-check', 200)
    .onHttp('http://127.0.0.1:4567/_localstack/health', {
      status: 200,
      headers: {},
      body: JSON.stringify({services: {s3: 'running', ses: 'available'}}),
    })
    .onHttp('http://127.0.0.1:4567/civiform-local-s3', 200)
    .onHttp('http://localhost:5173/@vite/client', 200)

  return ctx
}

// Answers url only once a native Play server (java) has been launched, like
// a port nothing else listens on.
export function serveAfterLaunch(ctx: TestContext, url: string): void {
  ctx.runner.onHttp(url, () =>
    ctx.runner
      .lineList('spawnDetached')
      .some((line) => line.startsWith('java '))
      ? 200
      : undefined,
  )
}
