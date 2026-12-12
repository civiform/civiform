// Running the CiviForm Play server natively on the host (via
// support.NativePlayServer in Mode.DEV) instead of inside a 2.3 GiB Docker
// sbt container.
//
// Shares compiled classes with bin/test-fast (and the cross-worktree sbt
// compile cache) and caches compiled Vite bundles (server/app/assets/dist) in
// ~/.cache/civiform-tools/assets-dist-<hash> so fresh worktrees skip the
// ~12s Dart Sass build whenever frontend files match.

import {createHash} from 'node:crypto'
import {
  accessSync,
  constants,
  cpSync,
  mkdirSync,
  readdirSync,
  renameSync,
  statSync,
  writeFileSync,
} from 'node:fs'
import {userInfo} from 'node:os'
import {join} from 'node:path'

import {Exit, fail, info} from './context.ts'
import {
  daemonAlive,
  httpOk,
  ownedPid,
  readPid,
  httpResponds,
  spawnDaemon,
  stopDaemon,
  tail,
  waitUntil,
} from './daemon.ts'
import {postgresImage} from './docker.ts'
import {formatterJdk} from './check-tools.ts'
import {withLock} from './lock.ts'
import {ensurePackageModules, hasModernNode} from './node-tools.ts'
import {
  bindAddress,
  toolsDir,
  worktreeBucketList,
  writeHostsFile,
} from './shared.ts'
import {
  cacheHome,
  compareBytes,
  fileExists,
  hashFiles,
  hashInputs,
  isDirectory,
  listFiles,
  orDefault,
  readText,
  removeQuietly,
} from './util.ts'

import type {Context, Env} from './context.ts'

export const STATE_DIR = 'server/project/target/fast'
// The hosts file bin/test-fast writes and server/build.sbt hands to the
// forked test JVMs. bin/test-fast --stop deletes it.
export const HOSTS_FILE = `${STATE_DIR}/hosts`
// The native Play servers' own hosts file, so bin/test-fast --stop never
// pulls it from under a running server.
export const SERVER_HOSTS_FILE = `${STATE_DIR}/native-server.hosts`
export const CLASSPATH_FILE = `${STATE_DIR}/native-server.classpath`
export const CLASSPATH_HASH_FILE = `${STATE_DIR}/native-server.classpath.sha256`

export const BT_PID_FILE = `${STATE_DIR}/browser-test-server.pid`
export const BT_LOG_FILE = `${STATE_DIR}/browser-test-server.log`
export const BT_META_FILE = `${STATE_DIR}/browser-test-server.meta`

export const DEV_PID_FILE = `${STATE_DIR}/dev-server.pid`
export const DEV_LOG_FILE = `${STATE_DIR}/dev-server.log`
export const DEV_META_FILE = `${STATE_DIR}/dev-server.meta`
export const VITE_PID_FILE = `${STATE_DIR}/vite-dev-server.pid`
export const VITE_LOG_FILE = `${STATE_DIR}/vite-dev-server.log`

// Set on the bin/sbt-native calls a launcher (bin/run-dev,
// bin/run-browser-test-env) makes for its build, so they don't count as
// someone else adopting a server the launcher borrowed.
export const BORROWER_ENV = 'CIVIFORM_SBT_BORROWER'

function borrowerEnv(ctx: Context): Env {
  return {...ctx.env, [BORROWER_ENV]: '1'}
}

export function compileCacheDir(env: Env): string {
  return orDefault(
    env.CIVIFORM_COMPILE_CACHE,
    join(cacheHome(env), 'civiform-sbt-cache'),
  )
}

// The JDK major the server needs: the one the dev image (Dockerfile) uses.
export function requiredJdk(root: string): number {
  return formatterJdk(readText(join(root, 'Dockerfile')) ?? '') ?? 25
}

// True if the native dev and browser-test servers can run here: Linux with
// sbt, Node >= 24, npm >= 12, a java on the PATH (which runs the server)
// and a JDK with javac for sbt (JAVA_HOME's if set) at least as new as the
// dev image's JDK (the server uses Java features older JDKs can't compile). Other
// systems use Docker, which brings its own JDK. (The Playwright runner
// reaches a native server through host networking, and the dev-oidc login
// redirects need host names only Linux setups have.)
export async function nativeServerAvailable(ctx: Context): Promise<boolean> {
  if (ctx.platform !== 'linux') {
    return false
  }

  for (const tool of ['java', 'sbt', 'node', 'npm']) {
    if (!ctx.runner.which(tool)) {
      return false
    }
  }

  if (!(await hasModernNode(ctx))) {
    return false
  }

  const want = requiredJdk(ctx.root)
  const java = await javaMajor(ctx)
  if (java === undefined || java < want) {
    ctx.out.error(
      `java ${java ?? '?'} on the PATH is older than JDK ${want}; using Docker instead of the native server.`,
    )
    return false
  }

  // sbt compiles with the JDK in JAVA_HOME when that's set, which can be
  // another (older) one than java on the PATH, and it needs javac: a JRE
  // can run the server but not build it.
  const jdk = sbtJdk(ctx)
  if (jdk.java !== 'java') {
    const major = await javaMajor(ctx, jdk.java)
    if (major === undefined || major < want) {
      ctx.out.error(
        `sbt would build with JAVA_HOME=${ctx.env.JAVA_HOME} (java ${major ?? '?'}), older than JDK ${want}; using Docker instead of the native server. Point JAVA_HOME at JDK ${want} or newer, or unset it.`,
      )
      return false
    }
  }

  if (!jdk.javac) {
    ctx.out.error(
      `No javac ${jdk.java === 'java' ? 'on the PATH' : `in JAVA_HOME=${ctx.env.JAVA_HOME}`}: sbt needs a JDK, not just a Java runtime; using Docker instead of the native server.`,
    )
    return false
  }

  return true
}

const ASSET_FILES = [
  'server/package.json',
  'server/package-lock.json',
  'server/vite.config.mts',
  'server/tsconfig.json',
]
const ASSET_DIRS = [
  'server/app/assets/javascripts',
  'server/app/assets/stylesheets',
]

// The vite build settings that change what lands in assets/dist.
export function assetBuildOptions(env: Env): Record<string, string> {
  return {
    base: '/assets/dist/',
    DISABLE_SOURCEMAPS: orDefault(env.DISABLE_SOURCEMAPS, 'true'),
  }
}

// A content hash of every frontend input that produces server/app/assets/dist:
// file names (Vite names bundles after entry files) and contents, plus the
// build settings.
export function assetsInputHash(root: string, env: Env = {}): string {
  return hashInputs(
    root,
    [...ASSET_FILES, ...listFiles(ASSET_DIRS, root)],
    assetBuildOptions(env),
  )
}

// Held by a launcher of this checkout (bin/run-dev, bin/run-browser-test-env)
// from installing server/node_modules through building or restoring
// server/app/assets/dist to packaging the web-assets jar, so two launches at
// once can't remove modules the other runs or package the other's half
// built assets.
export const FRONTEND_LOCK = `${STATE_DIR}/frontend.lock`

export function withFrontendLock<T>(
  ctx: Context,
  fn: () => Promise<T>,
): Promise<T> {
  return withLock(
    join(ctx.root, FRONTEND_LOCK),
    {
      runner: ctx.runner,
      onWait: (owner) =>
        (ctx.out.progress ?? ctx.out.error)(
          `Waiting for another launcher in this checkout to finish the frontend build${owner ? ` (pid ${owner})` : ''}...`,
        ),
    },
    fn,
  )
}

// Moves a finished directory into place at dest: dest is renamed aside (to
// old, outside the asset tree) and replaced in two renames, never left half
// copied or half built.
function publishDir(ready: string, dest: string, old: string): void {
  removeQuietly(old)

  try {
    renameSync(dest, old)
  } catch {
    // No previous dest.
  }

  renameSync(ready, dest)
  removeQuietly(old)
}

// Ensures server/app/assets/dist is built and current, restoring it from the
// cross-worktree asset cache in about 0.1s when another worktree already
// built identical assets. Either way the result is assembled next to dist
// and swapped in complete. Call it under withFrontendLock.
export async function ensureAssetsDist(ctx: Context): Promise<void> {
  const dist = join(ctx.root, 'server/app/assets/dist')
  const marker = join(dist, '.asset-build.sha256')
  const hash = assetsInputHash(ctx.root, ctx.env)

  if (readText(marker)?.trim() === hash) {
    return
  }

  const cache = join(toolsDir(ctx.env), `assets-dist-${hash}`)
  const staging = join(ctx.root, STATE_DIR, `assets-dist.${process.pid}`)
  const old = `${staging}.old`
  removeQuietly(staging)
  mkdirSync(join(ctx.root, STATE_DIR), {recursive: true})

  if (fileExists(join(cache, '.asset-build.sha256'))) {
    cpSync(cache, staging, {recursive: true})
    publishDir(staging, dist, old)
    return
  }

  if (!(await ensurePackageModules(ctx, 'server'))) {
    throw new Exit(1)
  }

  info(ctx, 'Building frontend assets (server/app/assets/dist)...')

  const options = assetBuildOptions(ctx.env)
  const code = await ctx.runner.run(
    './node_modules/.bin/vite',
    ['build', `--base=${options.base}`, `--outDir=${staging}`, '--emptyOutDir'],
    {
      cwd: join(ctx.root, 'server'),
      env: {...ctx.env, DISABLE_SOURCEMAPS: options.DISABLE_SOURCEMAPS},
      stdout: 'ignore',
    },
  )

  if (code !== 0) {
    removeQuietly(staging)
    throw new Exit(code)
  }

  writeFileSync(join(staging, '.asset-build.sha256'), `${hash}\n`)

  // Save into the shared asset cache atomically so other worktrees skip the
  // build.
  mkdirSync(toolsDir(ctx.env), {recursive: true})
  const tmp = `${cache}.tmp.${process.pid}`
  removeQuietly(tmp)
  cpSync(staging, tmp, {recursive: true})

  try {
    renameSync(tmp, cache)
  } catch {
    removeQuietly(tmp)
  }

  publishDir(staging, dist, old)
}

// The files whose content decides the exported classpath.
export function buildFiles(root: string): string[] {
  const project = join(root, 'server/project')
  let sbtFiles: string[] = []

  try {
    sbtFiles = readdirSync(project)
      .filter((name) => name.endsWith('.sbt'))
      .sort(compareBytes)
      .map((name) => join(project, name))
  } catch {
    // No project dir.
  }

  return [
    join(root, 'server/build.sbt'),
    join(project, 'build.properties'),
    ...sbtFiles,
  ]
}

// Picks the classpath out of `sbt export Test/fullClasspath` output: the last
// line that isn't a log line and has a path separator.
export function parseExportedClasspath(output: string): string {
  const lines = output
    .split('\n')
    .map((line) => line.replace(/\r/g, ''))
    .filter((line) => !line.startsWith('[') && line.includes(':'))

  return lines.at(-1) ?? ''
}

async function sbtNative(ctx: Context, args: string[]): Promise<void> {
  const code = await ctx.runner.run('bin/sbt-native', args, {
    cwd: ctx.root,
    env: borrowerEnv(ctx),
  })
  if (code !== 0) {
    throw new Exit(code)
  }
}

// Seeds the cross-worktree compile cache if it's empty so later worktrees
// get cache hits.
export async function maybeSeedCompileCache(ctx: Context): Promise<void> {
  if (ctx.env.CIVIFORM_SKIP_CACHE_SEED === '1') {
    return
  }

  if (!isDirectory(join(compileCacheDir(ctx.env), 'civiform-server'))) {
    await ctx.runner.run('bin/sbt-native', ['--push-cache'], {
      cwd: ctx.root,
      env: borrowerEnv(ctx),
      stdout: 'ignore',
      stderr: 'ignore',
    })
  }
}

// Compiles the server and support.NativePlayServer, packages web assets
// (needed when the bundler dev server is off), and exports the runtime
// classpath when the build definition changed. Goes through bin/sbt-native
// so the shared compile cache hydrates fresh worktrees.
export async function prepareBuild(
  ctx: Context,
  withAssets: boolean,
): Promise<void> {
  mkdirSync(join(ctx.root, STATE_DIR), {recursive: true})

  const buildHash = hashFiles(buildFiles(ctx.root))
  const classpathFile = join(ctx.root, CLASSPATH_FILE)
  const hashFile = join(ctx.root, CLASSPATH_HASH_FILE)
  const needClasspath =
    !readText(classpathFile)?.length || readText(hashFile)?.trim() !== buildHash

  await sbtNative(
    ctx,
    withAssets ? ['Test/compile', 'Assets/packageBin'] : ['Test/compile'],
  )

  if (needClasspath) {
    // The full test classpath includes Runtime/fullClasspath plus
    // support.NativePlayServer.
    const result = await ctx.runner.capture(
      'bin/sbt-native',
      ['export Test/fullClasspath'],
      {cwd: ctx.root, env: borrowerEnv(ctx)},
    )
    const classpath = parseExportedClasspath(result.stdout)

    if (!classpath) {
      fail(ctx, 'Failed to export server classpath from sbt.')
    }

    writeFileSync(classpathFile, `${classpath}\n`)
    writeFileSync(hashFile, `${buildHash}\n`)
  }

  await maybeSeedCompileCache(ctx)
}

// The Java classpath for NativePlayServer, with the packaged web-assets jar
// first so Play's AssetsFinder finds digested assets under /public/.
export function serverClasspath(root: string): string {
  const base = (readText(join(root, CLASSPATH_FILE)) ?? '').replace(/\n+$/, '')
  const scalaTarget = join(root, 'server/target/scala-2.13')
  let jar: string | undefined

  try {
    jar = readdirSync(scalaTarget)
      .filter((name) => name.endsWith('-web-assets.jar'))
      .sort(compareBytes)[0]
  } catch {
    // Not packaged yet.
  }

  return jar ? `${join(scalaTarget, jar)}:${base}` : base
}

// Makes server/logs/application.log writable. A Docker run of the server
// leaves it owned by root, and then logback prints a long stack trace at the
// start of every test class.
export async function fixLogOwner(ctx: Context): Promise<void> {
  const logs = join(ctx.root, 'server/logs')
  const log = join(logs, 'application.log')

  if (!fileExists(log) || writableFile(log)) {
    return
  }

  const {uid, gid} = userInfo()
  await ctx.runner.run('docker', [
    'run',
    '--rm',
    '-u',
    'root',
    '--entrypoint',
    'chown',
    '-v',
    `${logs}:/logs`,
    await postgresImage(ctx),
    `${uid}:${gid}`,
    '/logs/application.log',
  ])
}

function writableFile(path: string): boolean {
  try {
    accessSync(path, constants.W_OK)
    return true
  } catch {
    return false
  }
}

// The major version of the java on PATH, from `java -version`.
// The java and javac sbt builds with: JAVA_HOME's when it is set (as the
// sbt launcher does), else the ones on the PATH. javac is undefined when
// missing.
export function sbtJdk(ctx: Context): {java: string; javac?: string} {
  const home = ctx.env.JAVA_HOME
  if (home) {
    const javac = join(home, 'bin/javac')
    return {
      java: join(home, 'bin/java'),
      javac: fileExists(javac) ? javac : undefined,
    }
  }

  return {java: 'java', javac: ctx.runner.which('javac')}
}

export async function javaMajor(
  ctx: Context,
  java = 'java',
): Promise<number | undefined> {
  const result = await ctx.runner.capture(java, ['-version'])
  const match = /version "(\d+)/.exec(result.output)
  return match ? Number(match[1]) : undefined
}

export type PlayServerOptions = {
  pidFile: string
  logFile: string
  // Relative to server/, e.g. conf/application.dev-browser-tests.conf.
  configFile: string
  httpPort: string
  // undefined when the server has no debug port.
  debugPort?: string
  jdbcUrl: string
  // Extra environment for the server.
  env: Env
}

export function playJvmArgs(
  env: Env,
  opts: Pick<
    PlayServerOptions,
    'configFile' | 'httpPort' | 'debugPort' | 'jdbcUrl'
  >,
  hostsFile: string,
  java: number | undefined,
): string[] {
  const args = [
    `-Xmx${orDefault(env.CIVIFORM_NATIVE_SERVER_HEAP, '768m')}`,
    '-Xms128m',
    '-Xss2m',
    '-XX:+UseSerialGC',
    '-XX:MinHeapFreeRatio=10',
    '-XX:MaxHeapFreeRatio=30',
    '-XX:-UsePerfData',
    '-Duser.timezone=UTC',
    `-Dconfig.file=${opts.configFile}`,
    `-Dhttp.port=${opts.httpPort}`,
    // Loopback unless CIVIFORM_NATIVE_BIND_ADDRESS says otherwise: in dev
    // mode the server has an unauthenticated database reset route.
    `-Dhttp.address=${bindAddress(env)}`,
    `-Ddb.default.url=${opts.jdbcUrl}`,
    `-Djdk.net.hosts.file=${hostsFile}`,
    '-Djava.awt.headless=true',
  ]

  if (java !== undefined && java >= 23) {
    args.push('--sun-misc-unsafe-memory-access=allow')
  }

  // application.dev.conf points the Esri lookups at mock-web-services:8000.
  // Indexed system properties replace those lists for another shared mock
  // port.
  const mockPort = orDefault(env.CIVIFORM_SHARED_MOCK_PORT, '8000')
  if (mockPort !== '8000') {
    const mock = `http://mock-web-services:${mockPort}`
    args.push(
      `-Desri_find_address_candidates_urls.0=${mock}/esri/findAddressCandidates`,
      `-Desri_address_service_area_validation_urls.0=${mock}/esri/serviceAreaFeatures`,
    )
  }

  if (opts.debugPort !== undefined && env.CIVIFORM_NATIVE_DEBUG === '1') {
    args.push(
      `-agentlib:jdwp=transport=dt_socket,server=y,suspend=n,address=127.0.0.1:${opts.debugPort}`,
    )
  }

  return args
}

// Launches NativePlayServer in the background inside server/ and records its
// pid.
export async function startPlayServer(
  ctx: Context,
  opts: PlayServerOptions,
): Promise<number> {
  const hostsFile = join(ctx.root, SERVER_HOSTS_FILE)
  writeHostsFile(hostsFile, [
    ...worktreeBucketList(ctx.env, 'dev'),
    ...worktreeBucketList(ctx.env, 'bt'),
  ])
  await fixLogOwner(ctx)

  const args = [
    ...playJvmArgs(ctx.env, opts, hostsFile, await javaMajor(ctx)),
    '-cp',
    serverClasspath(ctx.root),
    'support.NativePlayServer',
  ]

  return spawnDaemon(
    ctx,
    join(ctx.root, opts.pidFile),
    join(ctx.root, opts.logFile),
    'java',
    args,
    {
      cwd: join(ctx.root, 'server'),
      env: {
        ...ctx.env,
        ...opts.env,
        MALLOC_ARENA_MAX: orDefault(ctx.env.MALLOC_ARENA_MAX, '2'),
      },
    },
  )
}

// Fails, before a native server is launched, when something else already
// answers on its URL (say this worktree's Docker stack): the new JVM
// couldn't bind the port, and its readiness check would pass against the
// other server.
export async function ensurePortFree(
  ctx: Context,
  url: string,
  stopHint: string,
): Promise<void> {
  if (await httpResponds(ctx, url)) {
    fail(
      ctx,
      `Something else is already serving ${url}, so the native server can't use its port. Stop it first (${stopHint}).`,
    )
  }
}

// Waits until the native Play server this command launched responds on its
// HTTP port, failing fast if the JVM exits (for example because it couldn't
// bind the port) before or while it answers.
// The TCP port of an http(s) URL.
export function urlPort(url: string): number {
  const parsed = new URL(url)
  return Number(parsed.port || (parsed.protocol === 'https:' ? 443 : 80))
}

export async function waitForHttp(
  ctx: Context,
  pidFile: string,
  logFile: string,
  url: string,
  timeoutSeconds = 120,
): Promise<void> {
  const deadline = ctx.runner.now() + timeoutSeconds * 1000
  const alive = () => daemonAlive(ctx, join(ctx.root, pidFile))
  let foreign = false

  // Ready only when the launched JVM itself listens on the port: something
  // else that took the port while the JVM was still compiling or starting
  // answers HTTP too, but isn't this server.
  const ours = (): boolean => {
    const pid = ownedPid(ctx, join(ctx.root, pidFile))
    const listens =
      pid === undefined ? false : ctx.runner.listensOn(pid, urlPort(url))
    foreign = listens === false
    return listens !== false
  }

  while (!((await httpOk(ctx, url, {method: 'HEAD'})) && alive() && ours())) {
    if (!alive()) {
      ctx.out.error(
        `Native Play server exited before becoming ready. Last lines of ${logFile}:`,
      )
      ctx.out.error(tail(join(ctx.root, logFile), 40))
      throw new Exit(1)
    }

    if (ctx.runner.now() > deadline) {
      ctx.out.error(
        foreign
          ? `Timed out waiting for native Play server at ${url}: another process answers on that port, not pid ${readPid(join(ctx.root, pidFile)) ?? '?'}. Last lines of ${logFile}:`
          : `Timed out waiting for native Play server at ${url}. Last lines of ${logFile}:`,
      )
      ctx.out.error(tail(join(ctx.root, logFile), 40))
      throw new Exit(1)
    }

    await ctx.runner.sleep(500)
  }
}

// Starts the Vite dev server natively on CIVIFORM_DEV_VITE_PORT, for
// USE_BUNDLER_DEV_SERVER=true.
export async function startViteDevServer(ctx: Context): Promise<void> {
  if (!(await ensurePackageModules(ctx, 'server'))) {
    throw new Exit(1)
  }

  const pidFile = join(ctx.root, VITE_PID_FILE)
  const port = ctx.env.CIVIFORM_DEV_VITE_PORT
  const client = `http://localhost:${port}/@vite/client`

  if (daemonAlive(ctx, pidFile) && (await httpResponds(ctx, client))) {
    return
  }

  await stopDaemon(ctx, pidFile)

  spawnDaemon(
    ctx,
    pidFile,
    join(ctx.root, VITE_LOG_FILE),
    './node_modules/.bin/vite',
    [],
    {
      cwd: join(ctx.root, 'server'),
      env: {
        ...ctx.env,
        CIVIFORM_DEV_VITE_PORT: port,
        CIVIFORM_DEV_VITE_HOST: bindAddress(ctx.env),
        NODE_OPTIONS: orDefault(
          ctx.env.CIVIFORM_NODE_OPTIONS,
          '--max-old-space-size=512',
        ),
      },
    },
  )

  let exited = false
  const ready = await waitUntil(
    ctx,
    () => httpResponds(ctx, client),
    60,
    500,
    () => {
      exited = !daemonAlive(ctx, pidFile)
      return !exited
    },
  )

  if (exited) {
    ctx.out.error(
      `Native Vite dev server exited. Last lines of ${VITE_LOG_FILE}:`,
    )
    ctx.out.error(tail(join(ctx.root, VITE_LOG_FILE), 30))
    throw new Exit(1)
  }

  if (!ready) {
    fail(ctx, `Timed out waiting for Vite dev server on port ${port}.`)
  }
}

// Directories whose files a running native server was built from: its Java
// and Scala sources, config, and the test support classes NativePlayServer
// lives in. The native launcher has no sbt reloader, so a change here needs
// a rebuild and restart.
const SERVER_INPUT_DIRS = [
  'server/app',
  'server/conf',
  'server/test/support',
  'server/project',
]

// Under those: build output, and the frontend (served live by Vite, or
// counted separately when packaged).
function isServerInput(file: string): boolean {
  return (
    !file.startsWith('server/app/assets/') &&
    !file.startsWith('server/project/target/') &&
    !file.startsWith('server/project/project/')
  )
}

// Files Assets/packageBin puts into the web-assets jar the server reads
// /public/ from: Play's public/ directory, always packaged.
const PUBLIC_DIRS = ['server/public']

// A fingerprint of a native server's inputs: path, size and mtime of every
// source and build file and of the public files it packages, plus, when the
// server serves packaged assets (without the Vite dev server), every
// frontend input under server/app/assets (images included, dist/ excluded)
// and the effective asset build options (DISABLE_SOURCEMAPS). Cheap enough
// to compute on every launch.
export function serverInputsFingerprint(
  root: string,
  withAssets: boolean,
  env: Env = {},
): string {
  const assetInputs = withAssets
    ? [
        ...ASSET_FILES,
        ...listFiles(['server/app/assets'], root).filter(
          (file) => !file.startsWith('server/app/assets/dist/'),
        ),
      ]
    : []
  const files = [
    ...buildFiles(root).map((file) => file.slice(root.length + 1)),
    ...listFiles(SERVER_INPUT_DIRS, root).filter(isServerInput),
    ...listFiles(PUBLIC_DIRS, root),
    ...assetInputs,
  ]
  const hash = createHash('sha256')

  for (const file of files) {
    try {
      const stat = statSync(join(root, file))
      hash.update(`${file}\0${stat.size}\0${stat.mtimeMs}\n`)
    } catch {
      hash.update(`${file}\0missing\n`)
    }
  }

  if (withAssets) {
    hash.update(JSON.stringify(assetBuildOptions(env)))
  }

  return hash.digest('hex').slice(0, 16)
}

// The key=value lines of a native server's meta file.
export function parseMeta(text: string | undefined): Record<string, string> {
  const meta: Record<string, string> = {}

  for (const line of (text ?? '').split('\n')) {
    const at = line.indexOf('=')
    if (at > 0) {
      meta[line.slice(0, at)] = line.slice(at + 1)
    }
  }

  return meta
}

// Why a running native server can't be reused for this launch, or undefined
// if it can: its recorded meta must match what this launch would write.
export function staleServerReason(
  running: Record<string, string>,
  wanted: Record<string, string>,
): string | undefined {
  for (const [key, value] of Object.entries(wanted)) {
    if (running[key] !== value) {
      return key === 'inputs'
        ? 'its sources or build changed'
        : `its ${key} differs (${running[key] ?? 'unset'} vs ${value})`
    }
  }

  return undefined
}

// Why a native Play server's record can't be trusted (as the target of
// tests that reset its database, or as the backend a database or mail
// command acts on), or undefined if it can: the record must be this
// checkout's and name the running pid, and that process's command line must
// listen on the recorded port, use the recorded database and be launched
// from this checkout (its hosts file lives here).
export function nativeRecordProblem(
  root: string,
  pid: number,
  meta: Record<string, string>,
  args: string[] | undefined,
  metaFile: string = BT_META_FILE,
): string | undefined {
  const {base_url: baseUrl, db_name: db, port} = meta

  if (!baseUrl || !db || !port || !meta.root || !meta.pid) {
    return `${metaFile} is missing or incomplete`
  }

  if (meta.root !== root) {
    return `${metaFile} was written by the checkout at ${meta.root}`
  }

  if (meta.pid !== String(pid)) {
    return `${metaFile} records pid ${meta.pid}, but pid ${pid} is running`
  }

  let urlPort: string
  try {
    const url = new URL(baseUrl)
    urlPort = url.port || (url.protocol === 'https:' ? '443' : '80')
  } catch {
    return `the recorded base URL ${baseUrl} is not a URL`
  }

  if (urlPort !== port) {
    return `the recorded base URL ${baseUrl} is not on the recorded port ${port}`
  }

  if (args === undefined) {
    return `the command line of pid ${pid} can't be read`
  }

  if (!args.includes(`-Dhttp.port=${port}`)) {
    return `pid ${pid} doesn't listen on the recorded port ${port}`
  }

  if (
    !args.some(
      (arg) => arg.startsWith('-Ddb.default.url=') && arg.endsWith(`/${db}`),
    )
  ) {
    return `pid ${pid} doesn't use the recorded database ${db}`
  }

  if (!args.includes(`-Djdk.net.hosts.file=${join(root, SERVER_HOSTS_FILE)}`)) {
    return `pid ${pid} wasn't launched from this checkout`
  }

  return undefined
}
