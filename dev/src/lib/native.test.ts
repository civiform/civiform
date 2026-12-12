import assert from 'node:assert/strict'
import {
  chmodSync,
  existsSync,
  readdirSync,
  readFileSync,
  renameSync,
  utimesSync,
} from 'node:fs'
import {userInfo} from 'node:os'
import {join} from 'node:path'
import {describe, test} from 'node:test'

import {Exit} from './context.ts'
import {
  assetsInputHash,
  ensureAssetsDist,
  fixLogOwner,
  FRONTEND_LOCK,
  nativeServerAvailable,
  parseExportedClasspath,
  parseMeta,
  playJvmArgs,
  prepareBuild,
  requiredJdk,
  serverClasspath,
  serverInputsFingerprint,
  staleServerReason,
  startViteDevServer,
  STATE_DIR,
  urlPort,
  waitForHttp,
  withFrontendLock,
} from './native.ts'
import {withLock} from './lock.ts'
import {toolsDir} from './shared.ts'
import {testContext, writeFiles} from './testing.ts'

import type {TestContext} from './testing.ts'

const DIST = 'server/app/assets/dist'

function frontend(): TestContext {
  const ctx = testContext({env: {CIVIFORM_WORKTREE_SLOT: '0'}})
  writeFiles(ctx.root, {
    'server/package.json': '{}',
    'server/package-lock.json': '{}',
    'server/vite.config.mts': '',
    'server/tsconfig.json': '{}',
    'server/app/assets/javascripts/main.ts': 'console.log(1)',
    'server/node_modules/.package-lock.json': '{}',
  })

  // package-lock older than the install marker: node_modules is current.
  const old = new Date(Date.now() - 60_000)
  utimesSync(join(ctx.root, 'server/package-lock.json'), old, old)
  return ctx
}

describe('ensureAssetsDist', () => {
  test('does nothing when the marker matches the inputs', async () => {
    const ctx = frontend()
    writeFiles(ctx.root, {
      [`${DIST}/.asset-build.sha256`]: `${assetsInputHash(ctx.root)}\n`,
    })

    await ensureAssetsDist(ctx)
    assert.deepEqual(ctx.runner.calls, [])
  })

  test('restores from the shared cache without building', async () => {
    const ctx = frontend()
    const hash = assetsInputHash(ctx.root)
    writeFiles(toolsDir(ctx.env), {
      [`assets-dist-${hash}/.asset-build.sha256`]: `${hash}\n`,
      [`assets-dist-${hash}/app.js`]: 'cached',
    })
    writeFiles(ctx.root, {[`${DIST}/stale.js`]: 'old'})

    await ensureAssetsDist(ctx)

    assert.deepEqual(ctx.runner.calls, [])
    assert.equal(readFileSync(join(ctx.root, DIST, 'app.js'), 'utf8'), 'cached')
    assert.equal(existsSync(join(ctx.root, DIST, 'stale.js')), false)
  })

  test('builds with Vite on a miss into a staging dir, swaps it in whole, then fills the cache', async () => {
    const ctx = frontend()
    const hash = assetsInputHash(ctx.root)
    writeFiles(ctx.root, {[`${DIST}/old.js`]: 'previous'})
    let distDuringBuild: string[] = []
    ctx.runner.on('./node_modules/.bin/vite build', (call) => {
      // The live dist stays the previous build while Vite writes.
      distDuringBuild = readdirSync(join(ctx.root, DIST))
      const outDir = (
        call.args.find((arg) => arg.startsWith('--outDir=')) ?? ''
      ).slice(9)
      writeFiles(outDir, {'app.js': 'built'})
      return {}
    })

    await ensureAssetsDist(ctx)

    const build = ctx.runner.calls[0]
    const staging = join(ctx.root, STATE_DIR, `assets-dist.${process.pid}`)
    assert.equal(
      build?.line,
      `./node_modules/.bin/vite build --base=/assets/dist/ --outDir=${staging} --emptyOutDir`,
    )
    assert.equal(build?.opts.cwd, join(ctx.root, 'server'))
    assert.equal(
      (build?.opts.env as Record<string, string>).DISABLE_SOURCEMAPS,
      'true',
    )
    assert.deepEqual(distDuringBuild, ['old.js'])
    assert.deepEqual(readdirSync(join(ctx.root, DIST)).sort(), [
      '.asset-build.sha256',
      'app.js',
    ])
    assert.equal(
      readFileSync(join(ctx.root, DIST, '.asset-build.sha256'), 'utf8'),
      `${hash}\n`,
    )
    assert.equal(
      readFileSync(
        join(toolsDir(ctx.env), `assets-dist-${hash}`, 'app.js'),
        'utf8',
      ),
      'built',
    )
    assert.equal(existsSync(staging), false)
    assert.equal(existsSync(`${staging}.old`), false)
  })

  test('launchers in one checkout take turns with the frontend build', async () => {
    const ctx = frontend()
    const order: string[] = []
    let releaseFirst: () => void = () => {}
    const firstHolds = new Promise<void>((resolve) => {
      releaseFirst = resolve
    })

    // The real clock and sleep, so the second waiter polls until the first
    // lets go.
    const runner = ctx.runner
    runner.sleep = (ms: number) =>
      new Promise((resolve) => setTimeout(resolve, Math.min(ms, 5)))

    const first = withFrontendLock(ctx, async () => {
      order.push('first in')
      await firstHolds
      order.push('first out')
    })
    // A second launcher: another process with its own pid.
    runner.alive.add(process.pid)
    const second = (async () => {
      await new Promise((resolve) => setTimeout(resolve, 10))
      await withLock(
        join(ctx.root, FRONTEND_LOCK),
        {runner, pid: 999_001, pollMs: 5},
        async () => {
          order.push('second in')
        },
      )
    })()

    await new Promise((resolve) => setTimeout(resolve, 40))
    assert.deepEqual(order, ['first in'])

    releaseFirst()
    await Promise.all([first, second])
    assert.deepEqual(order, ['first in', 'first out', 'second in'])
  })

  test('a failed build fails the command and caches nothing', async () => {
    const ctx = frontend()
    ctx.runner.on('./node_modules/.bin/vite build', {code: 4})

    await assert.rejects(
      ensureAssetsDist(ctx),
      (error: unknown) => error instanceof Exit && error.code === 4,
    )
    assert.equal(
      existsSync(
        join(toolsDir(ctx.env), `assets-dist-${assetsInputHash(ctx.root)}`),
      ),
      false,
    )
  })

  test('renaming an entry file is a different hash even with the same contents', () => {
    const ctx = frontend()
    writeFiles(ctx.root, {'server/app/assets/javascripts/pages/a.ts': 'x'})
    const before = assetsInputHash(ctx.root)

    renameSync(
      join(ctx.root, 'server/app/assets/javascripts/pages/a.ts'),
      join(ctx.root, 'server/app/assets/javascripts/pages/b.ts'),
    )
    assert.notEqual(assetsInputHash(ctx.root), before)
  })

  test('moving bytes between files, or sourcemaps on, is a different hash', () => {
    const ctx = frontend()
    writeFiles(ctx.root, {
      'server/app/assets/javascripts/a.ts': 'ab',
      'server/app/assets/javascripts/b.ts': 'c',
    })
    const before = assetsInputHash(ctx.root)

    assert.notEqual(
      assetsInputHash(ctx.root, {DISABLE_SOURCEMAPS: 'false'}),
      before,
    )

    writeFiles(ctx.root, {
      'server/app/assets/javascripts/a.ts': 'a',
      'server/app/assets/javascripts/b.ts': 'bc',
    })
    assert.notEqual(assetsInputHash(ctx.root), before)
  })

  test('any frontend source change is a different hash', () => {
    const ctx = frontend()
    const before = assetsInputHash(ctx.root)
    writeFiles(ctx.root, {'server/app/assets/stylesheets/a.scss': 'a {}'})

    assert.notEqual(assetsInputHash(ctx.root), before)
  })
})

describe('native server build', () => {
  test('picks the classpath out of sbt export output', () => {
    assert.equal(
      parseExportedClasspath(
        '[info] welcome\r\n/a.jar:/b.jar\r\n[success] done\n',
      ),
      '/a.jar:/b.jar',
    )
    assert.equal(parseExportedClasspath('[error] no\n'), '')
  })

  test('puts the web-assets jar first on the classpath', () => {
    const ctx = testContext()
    writeFiles(ctx.root, {
      'server/project/target/fast/native-server.classpath': '/a.jar:/b.jar\n',
      'server/target/scala-2.13/civiform-server-web-assets.jar': '',
    })

    assert.equal(
      serverClasspath(ctx.root),
      `${ctx.root}/server/target/scala-2.13/civiform-server-web-assets.jar:/a.jar:/b.jar`,
    )
  })

  test('fixLogOwner chowns a root-owned log through Docker', async (t) => {
    if (process.getuid?.() === 0) {
      t.skip('root can write anything')
      return
    }

    const ctx = testContext()
    writeFiles(ctx.root, {'server/logs/application.log': ''})
    chmodSync(join(ctx.root, 'server/logs/application.log'), 0o444)
    ctx.runner.on('docker compose', {
      stdout: JSON.stringify({services: {db: {image: 'postgres:16'}}}),
    })

    await fixLogOwner(ctx)

    const {uid, gid} = userInfo()
    assert.equal(
      ctx.runner.lineList('run').at(-1),
      `docker run --rm -u root --entrypoint chown -v ${ctx.root}/server/logs:/logs postgres:16 ${uid}:${gid} /logs/application.log`,
    )
  })

  test('fixLogOwner leaves a writable log alone', async () => {
    const ctx = testContext()
    writeFiles(ctx.root, {'server/logs/application.log': ''})

    await fixLogOwner(ctx)
    assert.deepEqual(ctx.runner.calls, [])
  })
})

describe('prepareBuild', () => {
  const EXPORT = 'bin/sbt-native export Test/fullClasspath'

  function build(): TestContext {
    const ctx = testContext({env: {CIVIFORM_SKIP_CACHE_SEED: '1'}})
    writeFiles(ctx.root, {
      'server/build.sbt': 'name := "x"',
      'server/project/build.properties': 'sbt.version=1.13.2',
    })
    ctx.runner.on(EXPORT, {stdout: '[info] exporting\n/a.jar:/b.jar\n'})
    return ctx
  }

  test('exports the classpath once, then only compiles', async () => {
    const ctx = build()

    await prepareBuild(ctx, false)
    await prepareBuild(ctx, false)

    assert.deepEqual(ctx.runner.lineList(), [
      'bin/sbt-native Test/compile',
      EXPORT,
      'bin/sbt-native Test/compile',
    ])
    assert.equal(
      readFileSync(
        join(ctx.root, 'server/project/target/fast/native-server.classpath'),
        'utf8',
      ),
      '/a.jar:/b.jar\n',
    )
  })

  test('re-exports when the build definition changes', async () => {
    const ctx = build()
    await prepareBuild(ctx, false)

    writeFiles(ctx.root, {'server/build.sbt': 'name := "y"'})
    await prepareBuild(ctx, true)

    assert.deepEqual(ctx.runner.lineList().slice(2), [
      'bin/sbt-native Test/compile Assets/packageBin',
      EXPORT,
    ])
  })

  test('a compile failure ends with its exit code', async () => {
    const ctx = build()
    ctx.runner.on('bin/sbt-native Test/compile', {code: 3})

    await assert.rejects(
      prepareBuild(ctx, false),
      (error: unknown) => error instanceof Exit && error.code === 3,
    )
    assert.equal(ctx.runner.lineList().includes(EXPORT), false)
  })

  test('fails when sbt prints no classpath', async () => {
    const ctx = build()
    ctx.runner.on(EXPORT, {stdout: '[error] nope\n'})

    await assert.rejects(prepareBuild(ctx, false), Exit)
    assert.deepEqual(ctx.stderr, [
      'Failed to export server classpath from sbt.',
    ])
  })
})

describe('playJvmArgs', () => {
  const opts = {
    configFile: 'conf/application.dev.conf',
    httpPort: '9000',
    debugPort: '8457',
    jdbcUrl: 'jdbc:postgresql://127.0.0.1:54329/db',
  }

  test('defaults: small serial-GC heap, the worktree port and database', () => {
    const args = playJvmArgs({}, opts, '/h', 21)

    assert.ok(args.includes('-Xmx768m'))
    assert.ok(args.includes('-XX:+UseSerialGC'))
    assert.ok(args.includes('-Dhttp.port=9000'))
    assert.ok(
      args.includes('-Ddb.default.url=jdbc:postgresql://127.0.0.1:54329/db'),
    )
    assert.ok(args.includes('-Djdk.net.hosts.file=/h'))
    assert.equal(
      args.some((arg) => arg.startsWith('--sun-misc')),
      false,
    )
    assert.equal(
      args.some((arg) => arg.startsWith('-agentlib')),
      false,
    )
  })

  test('listens on loopback unless CIVIFORM_NATIVE_BIND_ADDRESS opts in', () => {
    assert.ok(
      playJvmArgs({}, opts, '/h', 25).includes('-Dhttp.address=127.0.0.1'),
    )
    assert.ok(
      playJvmArgs(
        {CIVIFORM_NATIVE_BIND_ADDRESS: '0.0.0.0'},
        opts,
        '/h',
        25,
      ).includes('-Dhttp.address=0.0.0.0'),
    )
  })

  test('another shared mock port points the Esri lookups at it', () => {
    assert.equal(
      playJvmArgs({}, opts, '/h', 25).some((arg) => arg.startsWith('-Desri')),
      false,
    )
    assert.ok(
      playJvmArgs({CIVIFORM_SHARED_MOCK_PORT: '8100'}, opts, '/h', 25).includes(
        '-Desri_find_address_candidates_urls.0=http://mock-web-services:8100/esri/findAddressCandidates',
      ),
    )
  })

  test('heap override, the Java 23+ flag and opt-in debugging', () => {
    const args = playJvmArgs(
      {CIVIFORM_NATIVE_SERVER_HEAP: '2g', CIVIFORM_NATIVE_DEBUG: '1'},
      opts,
      '/h',
      25,
    )

    assert.ok(args.includes('-Xmx2g'))
    assert.ok(args.includes('--sun-misc-unsafe-memory-access=allow'))
    assert.ok(
      args.includes(
        '-agentlib:jdwp=transport=dt_socket,server=y,suspend=n,address=127.0.0.1:8457',
      ),
    )
  })

  test('no debug agent without a debug port', () => {
    const args = playJvmArgs(
      {CIVIFORM_NATIVE_DEBUG: '1'},
      {...opts, debugPort: undefined},
      '/h',
      25,
    )
    assert.equal(
      args.some((arg) => arg.startsWith('-agentlib')),
      false,
    )
  })
})

describe('waitForHttp', () => {
  const URL = 'http://localhost:9999/'
  const PID = 'state/server.pid'
  const LOG = 'state/server.log'

  function server(): TestContext {
    const ctx = testContext()
    ctx.runner.alive.add(42)
    writeFiles(ctx.root, {[PID]: '42\n', [LOG]: 'line 1\nboom\n'})
    return ctx
  }

  test('polls until the server answers', async () => {
    const ctx = server()
    let polls = 0
    ctx.runner.onHttp(URL, () => (++polls >= 3 ? 200 : undefined))

    await waitForHttp(ctx, PID, LOG, URL)
    assert.deepEqual(ctx.runner.slept, [500, 500])
  })

  test('fails fast with the log tail when the JVM exits', async () => {
    const ctx = server()
    ctx.runner.alive.clear()

    await assert.rejects(waitForHttp(ctx, PID, LOG, URL), Exit)
    assert.equal(ctx.runner.slept.length, 0)
    assert.match(ctx.stderr.join('\n'), /exited before becoming ready/)
    assert.match(ctx.stderr.join('\n'), /boom/)
  })

  test('another server answering does not count once the JVM died', async () => {
    const ctx = server()
    // Say a Docker stack holds the port, so the JVM failed to bind and quit.
    ctx.runner.onHttp(URL, 200)
    ctx.runner.alive.clear()

    await assert.rejects(waitForHttp(ctx, PID, LOG, URL), Exit)
    assert.match(ctx.stderr.join('\n'), /exited before becoming ready/)
  })

  test('another process that took the port while the JVM starts is not ready', async () => {
    const ctx = server()
    ctx.runner.onHttp(URL, 200)
    // Something else listens on the port; the JVM is alive but not bound.
    ctx.runner.alive.add(7777)
    ctx.runner.listeners.set(urlPort(URL), 7777)

    await assert.rejects(waitForHttp(ctx, PID, LOG, URL, 1), Exit)
    assert.match(
      ctx.stderr.join('\n'),
      /another process answers on that port, not pid 42/,
    )
  })

  test('ready once the JVM itself listens on the port', async () => {
    const ctx = server()
    let polls = 0
    ctx.runner.onHttp(URL, 200)
    ctx.runner.alive.add(7777)
    ctx.runner.listeners.set(urlPort(URL), 7777)
    ctx.runner.beforeReply = undefined
    const sleep = ctx.runner.sleep.bind(ctx.runner)
    ctx.runner.sleep = async (ms) => {
      if (++polls === 2) {
        ctx.runner.listeners.set(urlPort(URL), 42)
      }

      await sleep(ms)
    }

    await waitForHttp(ctx, PID, LOG, URL)
    assert.equal(polls, 2)
  })

  test('times out with the log tail', async () => {
    const ctx = server()

    await assert.rejects(waitForHttp(ctx, PID, LOG, URL, 1), Exit)
    assert.deepEqual(ctx.runner.slept, [500, 500, 500])
    assert.match(
      ctx.stderr.join('\n'),
      /Timed out waiting for native Play server/,
    )
  })
})

describe('nativeServerAvailable', () => {
  function linux(java: string): TestContext {
    const ctx = testContext()
    writeFiles(ctx.root, {
      Dockerfile: 'FROM eclipse-temurin:25.0.5.1_2-jdk-alpine@sha256:x\n',
    })
    ctx.runner
      .on('node -v', {stdout: 'v24.2.0\n'})
      .on('npm -v', {stdout: '12.1.0\n'})
      .on('java -version', {stderr: `openjdk version "${java}" 2025-10-21\n`})
    return ctx
  }

  test('a JDK older than the dev image falls back to Docker', async () => {
    const ctx = linux('17.0.9')

    assert.equal(await nativeServerAvailable(ctx), false)
    assert.match(
      ctx.stderr[0] ?? '',
      /java 17 .* older than JDK 25; using Docker/,
    )
  })

  test('the dev image JDK or newer runs natively', async () => {
    assert.equal(await nativeServerAvailable(linux('25.0.1')), true)
    assert.equal(await nativeServerAvailable(linux('26')), true)
  })

  test('an older JDK in JAVA_HOME, which sbt builds with, falls back to Docker', async () => {
    const ctx = linux('25.0.1')
    const home = join(ctx.root, 'jdk17')
    writeFiles(home, {'bin/java': '', 'bin/javac': ''})
    ctx.env.JAVA_HOME = home
    ctx.runner.on(`${home}/bin/java -version`, {
      stderr: 'openjdk version "17.0.9" 2023-10-17\n',
    })

    assert.equal(await nativeServerAvailable(ctx), false)
    assert.match(
      ctx.stderr[0] ?? '',
      /JAVA_HOME=.*jdk17 \(java 17\), older than JDK 25/,
    )
  })

  test('a JAVA_HOME JDK new enough, with javac, runs natively', async () => {
    const ctx = linux('25.0.1')
    const home = join(ctx.root, 'jdk25')
    writeFiles(home, {'bin/java': '', 'bin/javac': ''})
    ctx.env.JAVA_HOME = home
    ctx.runner.on(`${home}/bin/java -version`, {
      stderr: 'openjdk version "25.0.1" 2025-10-21\n',
    })

    assert.equal(await nativeServerAvailable(ctx), true)
  })

  test('a Java runtime without javac falls back to Docker', async () => {
    const ctx = linux('25.0.1')
    ctx.runner.missing.add('javac')

    assert.equal(await nativeServerAvailable(ctx), false)
    assert.match(ctx.stderr[0] ?? '', /No javac on the PATH: sbt needs a JDK/)

    const jre = linux('25.0.1')
    const home = join(jre.root, 'jre25')
    writeFiles(home, {'bin/java': ''})
    jre.env.JAVA_HOME = home
    jre.runner.on(`${home}/bin/java -version`, {
      stderr: 'openjdk version "25.0.1" 2025-10-21\n',
    })

    assert.equal(await nativeServerAvailable(jre), false)
    assert.match(jre.stderr[0] ?? '', /No javac in JAVA_HOME=/)
  })

  test('the required JDK comes from the dev image', () => {
    const ctx = testContext()
    writeFiles(ctx.root, {Dockerfile: 'FROM eclipse-temurin:27-jdk\n'})
    assert.equal(requiredJdk(ctx.root), 27)
  })
})

describe('server reuse', () => {
  test('a running server is stale when its recorded meta differs', () => {
    const wanted = {use_bundler: 'true', inputs: 'a'}

    assert.equal(
      staleServerReason({use_bundler: 'true', inputs: 'a'}, wanted),
      undefined,
    )
    assert.match(
      staleServerReason({use_bundler: 'true', inputs: 'b'}, wanted) ?? '',
      /sources or build changed/,
    )
    assert.match(
      staleServerReason({use_bundler: 'false', inputs: 'a'}, wanted) ?? '',
      /use_bundler differs/,
    )
    assert.match(staleServerReason({}, wanted) ?? '', /differs/)
  })

  test('built assets and sbt output are not server inputs; sources and config are', () => {
    const ctx = testContext()
    writeFiles(ctx.root, {'server/app/A.java': 'a', 'server/conf/x.conf': 'c'})
    const before = serverInputsFingerprint(ctx.root, false)

    writeFiles(ctx.root, {
      'server/app/assets/dist/main.js': 'built',
      'server/project/target/x': 'sbt',
    })
    assert.equal(serverInputsFingerprint(ctx.root, false), before)

    writeFiles(ctx.root, {'server/conf/x.conf': 'changed'})
    assert.notEqual(serverInputsFingerprint(ctx.root, false), before)
  })

  test('a changed public file or packaged image makes the server stale', () => {
    const ctx = testContext()
    writeFiles(ctx.root, {
      'server/public/images/logo.svg': '<svg/>',
      'server/app/assets/Images/icon.svg': '<svg/>',
    })
    const bundled = serverInputsFingerprint(ctx.root, false)
    const packaged = serverInputsFingerprint(ctx.root, true)

    writeFiles(ctx.root, {'server/public/images/logo.svg': '<svg></svg>'})
    assert.notEqual(serverInputsFingerprint(ctx.root, false), bundled)

    const before = serverInputsFingerprint(ctx.root, true)
    assert.notEqual(before, packaged)
    writeFiles(ctx.root, {'server/app/assets/Images/icon.svg': '<svg></svg>'})
    assert.notEqual(serverInputsFingerprint(ctx.root, true), before)
  })

  test('packaged assets built with other options make the server stale', () => {
    const ctx = testContext()
    writeFiles(ctx.root, {'server/app/assets/javascripts/main.ts': ''})

    assert.notEqual(
      serverInputsFingerprint(ctx.root, true, {DISABLE_SOURCEMAPS: 'false'}),
      serverInputsFingerprint(ctx.root, true, {}),
    )
    assert.equal(
      serverInputsFingerprint(ctx.root, true, {DISABLE_SOURCEMAPS: 'true'}),
      serverInputsFingerprint(ctx.root, true, {}),
    )
    // The Vite dev server builds on the fly; its options don't matter.
    assert.equal(
      serverInputsFingerprint(ctx.root, false, {DISABLE_SOURCEMAPS: 'false'}),
      serverInputsFingerprint(ctx.root, false, {}),
    )
  })

  test('meta files parse back into fields', () => {
    assert.deepEqual(parseMeta('mode=native\nbase_url=http://a=b\n'), {
      mode: 'native',
      base_url: 'http://a=b',
    })
  })
})

describe('startViteDevServer', () => {
  const CLIENT = 'http://localhost:5173/@vite/client'

  function vite(): TestContext {
    const ctx = frontend()
    ctx.env.CIVIFORM_DEV_VITE_PORT = '5173'
    return ctx
  }

  const spawned = (ctx: TestContext) =>
    ctx.runner.lineList('spawnDetached').length > 0

  test('reuses a running dev server', async () => {
    const ctx = vite()
    ctx.runner.alive.add(7)
    writeFiles(ctx.root, {
      'server/project/target/fast/vite-dev-server.pid': '7\n',
    })
    ctx.runner.onHttp(CLIENT, 200)

    await startViteDevServer(ctx)
    assert.equal(spawned(ctx), false)
  })

  test('starts vite in server/ and waits for its client', async () => {
    const ctx = vite()
    ctx.runner.onHttp(CLIENT, () => (spawned(ctx) ? 200 : undefined))

    await startViteDevServer(ctx)

    const start = ctx.runner.calls.find(
      (call) => call.method === 'spawnDetached',
    )
    assert.equal(start?.line, './node_modules/.bin/vite')
    assert.equal(start?.opts.cwd, join(ctx.root, 'server'))
  })

  test('reports the log when vite exits during startup', async () => {
    const ctx = vite()
    ctx.runner.onHttp(CLIENT, () => {
      if (spawned(ctx)) {
        ctx.runner.alive.clear()
      }
      return undefined
    })

    await assert.rejects(startViteDevServer(ctx), Exit)
    assert.match(ctx.stderr.join('\n'), /Native Vite dev server exited/)
  })

  test('times out when vite never answers', async () => {
    const ctx = vite()

    await assert.rejects(startViteDevServer(ctx), Exit)
    assert.deepEqual(ctx.stderr, [
      'Timed out waiting for Vite dev server on port 5173.',
    ])
  })
})
