// Test doubles: a fake Runner that records every command line and answers
// from rules, and a Context factory that points root and HOME at a temp dir.

import {
  mkdirSync,
  mkdtempSync,
  realpathSync,
  rmSync,
  writeFileSync,
} from 'node:fs'
import {tmpdir} from 'node:os'
import {dirname, join} from 'node:path'

import type {
  CaptureOptions,
  CaptureResult,
  Context,
  DetachedOptions,
  Env,
  HttpOptions,
  HttpResponse,
  RunOptions,
  Runner,
  Tty,
} from './context.ts'

export type Call = {
  method: 'run' | 'capture' | 'lines' | 'spawnDetached'
  cmd: string
  args: string[]
  // The command line joined with spaces, for easy assertions.
  line: string
  opts:
    RunOptions | CaptureOptions | DetachedOptions | {cwd?: string; env?: Env}
}

export type Reply = {code?: number; stdout?: string; stderr?: string}

type Matcher = string | RegExp | ((call: Call) => boolean)

type Rule = {
  matcher: Matcher
  reply: Reply | ((call: Call) => Reply)
  times: number
}

function matches(matcher: Matcher, text: string, call: Call): boolean {
  if (typeof matcher === 'string') {
    return text === matcher || text.startsWith(`${matcher} `)
  }

  if (matcher instanceof RegExp) {
    return matcher.test(text)
  }

  return matcher(call)
}

export class FakeRunner implements Runner {
  readonly calls: Call[] = []
  readonly httpCalls: {url: string; opts: HttpOptions}[] = []
  readonly downloadCalls: {
    url: string
    dest: string
    headers?: Record<string, string>
  }[] = []
  readonly signals: {pid: number; signal: string; group: boolean}[] = []
  readonly alive = new Set<number>()
  // When alive pids started (epoch ms). Pids missing here started at the
  // moment they are asked about.
  readonly startTimes = new Map<number, number>()
  // The command lines of pids: spawnDetached records each one it starts.
  readonly commandLines = new Map<number, string[]>()
  readonly missing = new Set<string>()
  readonly slept: number[] = []
  clock = 1_700_000_000_000
  // Pids that die when they get SIGTERM or SIGKILL.
  dieOnSignal = true

  private nextPid = 4000
  private readonly rules: Rule[] = []
  private readonly httpRules: {
    matcher: string | RegExp
    reply: (url: string, opts: HttpOptions) => HttpResponse | undefined
  }[] = []
  private readonly downloads = new Map<string, string>()

  // Answers command lines that equal the matcher or start with it plus a
  // space (or match a RegExp/predicate). Later rules win. times limits how
  // often a rule applies.
  on(
    matcher: Matcher,
    reply: Reply | ((call: Call) => Reply),
    times = Infinity,
  ): this {
    this.rules.unshift({matcher, reply, times})
    return this
  }

  // Answers HTTP requests whose URL starts with the matcher (or matches a
  // RegExp). Unmatched requests get no response, like a closed port.
  onHttp(
    matcher: string | RegExp,
    reply:
      | HttpResponse
      | number
      | ((url: string, opts: HttpOptions) => HttpResponse | number | undefined),
  ): this {
    const toResponse = (
      value: HttpResponse | number | undefined,
    ): HttpResponse | undefined =>
      typeof value === 'number' ? {status: value, headers: {}, body: ''} : value

    this.httpRules.unshift({
      matcher,
      reply: (url, opts) =>
        toResponse(typeof reply === 'function' ? reply(url, opts) : reply),
    })
    return this
  }

  onDownload(url: string, content: string): this {
    this.downloads.set(url, content)
    return this
  }

  lineList(method?: Call['method']): string[] {
    return this.calls
      .filter((call) => !method || call.method === method)
      .map((call) => call.line)
  }

  // Awaited before run/capture/lines answer, to make a command take time.
  beforeReply?: (call: Call) => Promise<void>

  private answer(call: Call): Reply {
    this.calls.push(call)

    for (const rule of this.rules) {
      if (rule.times > 0 && matches(rule.matcher, call.line, call)) {
        rule.times--
        return typeof rule.reply === 'function' ? rule.reply(call) : rule.reply
      }
    }

    return {}
  }

  private call(
    method: Call['method'],
    cmd: string,
    args: string[],
    opts: Call['opts'],
  ): Call {
    return {method, cmd, args, line: [cmd, ...args].join(' '), opts}
  }

  async run(
    cmd: string,
    args: string[],
    opts: RunOptions = {},
  ): Promise<number> {
    const call = this.call('run', cmd, args, opts)
    await this.beforeReply?.(call)
    return this.answer(call).code ?? 0
  }

  async capture(
    cmd: string,
    args: string[],
    opts: CaptureOptions = {},
  ): Promise<CaptureResult> {
    const call = this.call('capture', cmd, args, opts)
    await this.beforeReply?.(call)
    const reply = this.answer(call)
    const stdout = reply.stdout ?? ''
    const stderr = reply.stderr ?? ''
    return {code: reply.code ?? 0, stdout, stderr, output: stdout + stderr}
  }

  async lines(
    cmd: string,
    args: string[],
    onLine: (line: string) => void,
    opts: {cwd?: string; env?: Env} = {},
  ): Promise<number> {
    const call = this.call('lines', cmd, args, opts)
    await this.beforeReply?.(call)
    const reply = this.answer(call)
    const text = (reply.stdout ?? '') + (reply.stderr ?? '')

    for (const line of text.split('\n')) {
      onLine(line)
    }

    return reply.code ?? 0
  }

  spawnDetached(cmd: string, args: string[], opts: DetachedOptions): number {
    this.answer(this.call('spawnDetached', cmd, args, opts))
    mkdirSync(dirname(opts.logFile), {recursive: true})
    writeFileSync(opts.logFile, '')

    const pid = this.nextPid++
    this.alive.add(pid)
    this.startTimes.set(pid, Date.now())
    this.commandLines.set(pid, [cmd, ...args])
    return pid
  }

  which(cmd: string): string | undefined {
    if (this.missing.has(cmd)) {
      return undefined
    }

    // A path that can't exist, so npmVersion asks the fake `npm -v` instead
    // of reading the package.json of a real npm in /usr/bin.
    return cmd === 'npm' ? '/nonexistent/fake-bin/npm' : `/usr/bin/${cmd}`
  }

  isAlive(pid: number): boolean {
    return this.alive.has(pid)
  }

  signal(pid: number, signal: NodeJS.Signals, group = false): boolean {
    // Like the real runner, pids 0 and 1 are never signaled.
    if (pid <= 1) {
      return false
    }

    this.signals.push({pid, signal, group})

    if (!this.alive.has(pid)) {
      return false
    }

    if (this.dieOnSignal && (signal === 'SIGTERM' || signal === 'SIGKILL')) {
      this.alive.delete(pid)
    }

    return true
  }

  processStartTime(pid: number): number | undefined {
    if (!this.alive.has(pid)) {
      return undefined
    }

    // A pid with no start time set started just now, as if its pid file
    // had just been written for it.
    return this.startTimes.get(pid) ?? Date.now()
  }

  processArgs(pid: number): string[] | undefined {
    return this.alive.has(pid) ? this.commandLines.get(pid) : undefined
  }

  // Which pid listens on a port. A port missing here counts as held by
  // whichever live pid is asked about.
  readonly listeners = new Map<number, number>()

  listensOn(pid: number, port: number): boolean | undefined {
    if (!this.alive.has(pid)) {
      return false
    }

    const owner = this.listeners.get(port)
    return owner === undefined || owner === pid
  }

  async http(
    url: string,
    opts: HttpOptions = {},
  ): Promise<HttpResponse | undefined> {
    this.httpCalls.push({url, opts})

    for (const rule of this.httpRules) {
      const hit =
        typeof rule.matcher === 'string'
          ? url.startsWith(rule.matcher)
          : rule.matcher.test(url)
      if (hit) {
        return rule.reply(url, opts)
      }
    }

    return undefined
  }

  async download(
    url: string,
    dest: string,
    headers?: Record<string, string>,
  ): Promise<boolean> {
    this.downloadCalls.push({url, dest, headers})
    const content = this.downloads.get(url)
    if (content === undefined) {
      return false
    }

    // Like the real runner: a new file only, never over an existing one.
    writeFileSync(dest, content, {flag: 'wx', mode: 0o600})
    return true
  }

  async sleep(ms: number): Promise<void> {
    this.slept.push(ms)
    this.clock += ms
  }

  now(): number {
    return this.clock
  }
}

export type TestContext = Context & {
  runner: FakeRunner
  stdout: string[]
  stderr: string[]
}

// A Context rooted in a fresh temp directory, with HOME inside it and no CI.
const tempDirs: string[] = []

// A temp directory removed when the test process exits.
export function tempDir(prefix = 'civiform-dev-test-'): string {
  if (tempDirs.length === 0) {
    process.on('exit', () => {
      for (const dir of tempDirs) {
        rmSync(dir, {recursive: true, force: true})
      }
    })
  }

  const dir = realpathSync(mkdtempSync(join(tmpdir(), prefix)))
  tempDirs.push(dir)
  return dir
}

export function testContext(
  options: {
    env?: Env
    tty?: Partial<Tty>
    root?: string
    platform?: NodeJS.Platform
    arch?: string
  } = {},
): TestContext {
  const root = options.root ?? tempDir()
  const stdout: string[] = []
  const stderr: string[] = []
  const runner = new FakeRunner()

  return {
    root,
    repoRoot: root,
    env: {HOME: join(root, '.home'), PATH: '/usr/bin:/bin', ...options.env},
    runner,
    stdout,
    stderr,
    out: {
      log: (text = '') => stdout.push(text),
      error: (text = '') => stderr.push(text),
      write: (text) => stdout.push(text),
    },
    tty: {stdin: false, stdout: false, stderr: false, ...options.tty},
    platform: options.platform ?? 'linux',
    arch: options.arch ?? 'x64',
  }
}

// Writes files under ctx.root, creating directories.
export function writeFiles(root: string, files: Record<string, string>): void {
  for (const [path, content] of Object.entries(files)) {
    const full = join(root, path)
    mkdirSync(dirname(full), {recursive: true})
    writeFileSync(full, content)
  }
}

// The shared Postgres container running and publishing 5432 on published
// (127.0.0.1 and the default shared port unless given), as docker inspect
// reports them.
export function sharedPostgresUp(
  runner: FakeRunner,
  published = '127.0.0.1:54329',
): FakeRunner {
  return runner
    .on('docker inspect -f {{.State.Running}} civiform-shared-pg', {
      stdout: 'true\n',
    })
    .on(
      'docker inspect -f {{range (index .NetworkSettings.Ports "5432/tcp")}}{{.HostIp}}:{{.HostPort}} {{end}} civiform-shared-pg',
      {stdout: `${published} \n`},
    )
}

// A live native Play server of this checkout whose pid file, meta file and
// command line agree, as nativeRecordProblem checks them.
export function liveNativeServer(
  ctx: Context & {runner: FakeRunner},
  files: {pid: string; meta: string; hosts: string},
  record: {port: string; db: string; baseUrl: string},
  pid = 4321,
): number {
  ctx.runner.alive.add(pid)
  ctx.runner.commandLines.set(pid, [
    'java',
    `-Dhttp.port=${record.port}`,
    `-Ddb.default.url=jdbc:postgresql://127.0.0.1:54329/${record.db}`,
    `-Djdk.net.hosts.file=${join(ctx.root, files.hosts)}`,
  ])
  writeFiles(ctx.root, {
    [files.pid]: `${pid}\n`,
    [files.meta]: [
      `root=${ctx.root}`,
      `port=${record.port}`,
      `base_url=${record.baseUrl}`,
      `db_name=${record.db}`,
      `pid=${pid}`,
      '',
    ].join('\n'),
  })
  return pid
}
