// The real Runner: child processes, HTTP and the clock.

import {spawn, spawnSync} from 'node:child_process'
import {
  accessSync,
  closeSync,
  constants,
  openSync,
  readdirSync,
  readlinkSync,
  readFileSync,
  statSync,
  writeFileSync,
} from 'node:fs'
import {delimiter, join} from 'node:path'
import {createInterface} from 'node:readline'
import {setTimeout as sleep} from 'node:timers/promises'

import {Exit} from './context.ts'
import {receivedSignal, signalExitCode, trackChild} from './signals.ts'

import type {ChildProcess, StdioOptions} from 'node:child_process'
import type {
  CaptureOptions,
  CaptureResult,
  DetachedOptions,
  Env,
  HttpOptions,
  HttpResponse,
  OutputSpec,
  RunOptions,
  Runner,
} from './context.ts'

// USE_PODMAN_FOR_CIVIFORM=1 (or true) runs podman wherever the tooling runs
// docker, as bin/lib.sh's alias did.
export function resolveCommand(cmd: string, env: Env): string {
  const podman = env.USE_PODMAN_FOR_CIVIFORM
  if (cmd === 'docker' && (podman === '1' || podman === 'true')) {
    return 'podman'
  }

  return cmd
}

function exitCode(code: number | null, signal: NodeJS.Signals | null): number {
  if (code !== null) {
    return code
  }

  return signal ? signalExitCode(signal) : 1
}

// Opens the files an OutputSpec names and returns the stdio entries for
// stdout and stderr, plus the fds to close once the child has them.
function outputStdio(
  stdout: OutputSpec,
  stderr: OutputSpec,
): {
  out: number | 'inherit' | 'ignore'
  err: number | 'inherit' | 'ignore'
  fds: number[]
} {
  const fds: number[] = []

  const open = (spec: OutputSpec): number | 'inherit' | 'ignore' | 'merge' => {
    if (typeof spec === 'object') {
      const fd = openSync(spec.file, 'w')
      fds.push(fd)
      return fd
    }

    return spec
  }

  let out = open(stdout)
  let err = open(stderr)

  if (out === 'merge' && err === 'merge') {
    out = 'inherit'
    err = 'inherit'
  } else if (out === 'merge') {
    // >&2: stdout goes wherever stderr goes.
    out = err === 'inherit' ? 2 : err
  } else if (err === 'merge') {
    // 2>&1
    err = out === 'inherit' ? 1 : out
  }

  return {
    out: out as number | 'inherit' | 'ignore',
    err: err as number | 'inherit' | 'ignore',
    fds,
  }
}

// Resolves with the exit code once the child has exited. A child that can't
// be started resolves with 127, like a shell's "command not found".
function waitFor(
  child: ChildProcess,
  cmd: string,
  quiet: boolean,
): Promise<number> {
  return new Promise((resolve) => {
    child.once('error', (error: NodeJS.ErrnoException) => {
      if (!quiet) {
        process.stderr.write(
          error.code === 'ENOENT'
            ? `${cmd}: command not found\n`
            : `${cmd}: ${error.message}\n`,
        )
      }

      resolve(127)
    })
    child.once('close', (code, signal) => resolve(exitCode(code, signal)))
  })
}

// After a child exits, stop the command if the CLI was signalled meanwhile.
function stopIfSignalled(): void {
  const signal = receivedSignal()
  if (signal) {
    throw new Exit(signalExitCode(signal))
  }
}

// The socket inodes listening on a TCP port, from /proc/net/tcp and tcp6
// (state 0A is LISTEN), or undefined when neither can be read.
export function listeningInodes(port: number): Set<string> | undefined {
  const inodes = new Set<string>()
  let read = false

  for (const table of ['/proc/net/tcp', '/proc/net/tcp6']) {
    let text: string
    try {
      text = readFileSync(table, 'utf8')
      read = true
    } catch {
      continue
    }

    for (const inode of parseListeningInodes(text, port)) {
      inodes.add(inode)
    }
  }

  return read ? inodes : undefined
}

// The inodes of the LISTEN sockets on port in a /proc/net/tcp table.
export function parseListeningInodes(table: string, port: number): string[] {
  const inodes: string[] = []

  for (const line of table.split('\n').slice(1)) {
    const fields = line.trim().split(/\s+/)
    const local = fields[1] ?? ''
    const hexPort = local.slice(local.lastIndexOf(':') + 1)

    if (fields[3] === '0A' && Number.parseInt(hexPort, 16) === port) {
      inodes.push(fields[9] ?? '')
    }
  }

  return inodes
}

export class NodeRunner implements Runner {
  private readonly env: Env

  constructor(env: Env) {
    this.env = env
  }

  async run(
    cmd: string,
    args: string[],
    opts: RunOptions = {},
  ): Promise<number> {
    const env = opts.env ?? this.env
    const stdin = opts.stdin ?? 'inherit'
    const {out, err, fds} = outputStdio(
      opts.stdout ?? 'inherit',
      opts.stderr ?? 'inherit',
    )
    const stdio: StdioOptions = [
      typeof stdin === 'object' ? 'pipe' : stdin,
      out,
      err,
    ]

    const child = spawn(resolveCommand(cmd, env), args, {
      cwd: opts.cwd,
      env: env as NodeJS.ProcessEnv,
      stdio,
      timeout: opts.timeoutMs,
    })
    trackChild(child)

    for (const fd of fds) {
      closeSync(fd)
    }

    if (typeof stdin === 'object' && child.stdin) {
      child.stdin.on('error', () => {})
      child.stdin.end(stdin.text)
    }

    const code = await waitFor(child, cmd, false)
    stopIfSignalled()
    return code
  }

  async capture(
    cmd: string,
    args: string[],
    opts: CaptureOptions = {},
  ): Promise<CaptureResult> {
    const env = opts.env ?? this.env
    const stderrMode = opts.stderr ?? 'pipe'

    const child = spawn(resolveCommand(cmd, env), args, {
      cwd: opts.cwd,
      env: env as NodeJS.ProcessEnv,
      stdio: [opts.input === undefined ? 'ignore' : 'pipe', 'pipe', stderrMode],
      timeout: opts.timeoutMs,
    })
    trackChild(child)

    let stdout = ''
    let stderr = ''
    let output = ''

    child.stdout?.setEncoding('utf8').on('data', (chunk: string) => {
      stdout += chunk
      output += chunk
    })
    child.stderr?.setEncoding('utf8').on('data', (chunk: string) => {
      stderr += chunk
      output += chunk
    })

    if (opts.input !== undefined && child.stdin) {
      child.stdin.on('error', () => {})
      child.stdin.end(opts.input)
    }

    const code = await waitFor(child, cmd, true)
    stopIfSignalled()
    return {code, stdout, stderr, output}
  }

  async lines(
    cmd: string,
    args: string[],
    onLine: (line: string) => void,
    opts: {cwd?: string; env?: Env} = {},
  ): Promise<number> {
    const env = opts.env ?? this.env

    const child = spawn(resolveCommand(cmd, env), args, {
      cwd: opts.cwd,
      env: env as NodeJS.ProcessEnv,
      stdio: ['ignore', 'pipe', 'pipe'],
    })
    trackChild(child)

    const done: Promise<void>[] = []
    for (const stream of [child.stdout, child.stderr]) {
      if (stream) {
        const reader = createInterface({input: stream, crlfDelay: Infinity})
        reader.on('line', onLine)
        done.push(
          new Promise((resolve) => reader.once('close', () => resolve())),
        )
      }
    }

    const code = await waitFor(child, cmd, false)
    await Promise.all(done)
    stopIfSignalled()
    return code
  }

  spawnDetached(cmd: string, args: string[], opts: DetachedOptions): number {
    const env = opts.env ?? this.env
    const fd = openSync(opts.logFile, 'w')

    try {
      const child = spawn(resolveCommand(cmd, env), args, {
        cwd: opts.cwd,
        env: env as NodeJS.ProcessEnv,
        detached: true,
        stdio: ['ignore', fd, fd],
      })
      child.on('error', () => {})
      child.unref()

      if (!child.pid) {
        writeFileSync(opts.logFile, `${cmd}: command not found\n`)
        throw new Exit(1, `Could not start ${cmd}. See ${opts.logFile}`)
      }

      return child.pid
    } finally {
      closeSync(fd)
    }
  }

  which(cmd: string): string | undefined {
    const name = resolveCommand(cmd, this.env)

    if (name.includes('/')) {
      return isExecutable(name) ? name : undefined
    }

    for (const dir of (this.env.PATH ?? '').split(delimiter)) {
      if (dir) {
        const candidate = join(dir, name)
        if (isExecutable(candidate)) {
          return candidate
        }
      }
    }

    return undefined
  }

  isAlive(pid: number, group = false): boolean {
    return this.signal(pid, 0 as unknown as NodeJS.Signals, group)
  }

  signal(pid: number, signal: NodeJS.Signals, group = false): boolean {
    // Never signal pid 0, 1 or a negative pid by accident: process.kill(0)
    // would hit our own process group and process.kill(-1) every process
    // the user owns.
    if (!Number.isInteger(pid) || pid <= 1) {
      return false
    }

    try {
      process.kill(group ? -pid : pid, signal)
      return true
    } catch (error) {
      return (error as NodeJS.ErrnoException).code === 'EPERM'
    }
  }

  processStartTime(pid: number): number | undefined {
    if (!Number.isInteger(pid) || pid <= 0) {
      return undefined
    }

    return process.platform === 'linux' ? linuxStartTime(pid) : psStartTime(pid)
  }

  listensOn(pid: number, port: number): boolean | undefined {
    if (process.platform !== 'linux' || !Number.isInteger(pid) || pid <= 1) {
      return undefined
    }

    const inodes = listeningInodes(port)
    if (inodes === undefined) {
      return undefined
    }

    let fds: string[]
    try {
      fds = readdirSync(`/proc/${pid}/fd`)
    } catch {
      return undefined
    }

    for (const fd of fds) {
      try {
        const target = readlinkSync(`/proc/${pid}/fd/${fd}`)
        const match = /^socket:\[(\d+)\]$/.exec(target)
        if (match && inodes.has(match[1] ?? '')) {
          return true
        }
      } catch {
        // Closed meanwhile.
      }
    }

    return false
  }

  processArgs(pid: number): string[] | undefined {
    if (!Number.isInteger(pid) || pid <= 0) {
      return undefined
    }

    if (process.platform === 'linux') {
      try {
        const args = readFileSync(`/proc/${pid}/cmdline`, 'utf8').split('\0')
        if (args.at(-1) === '') {
          args.pop()
        }

        return args.length > 0 ? args : undefined
      } catch {
        return undefined
      }
    }

    // Elsewhere ps joins the arguments with spaces.
    const result = spawnSync('ps', ['-o', 'args=', '-p', String(pid)], {
      encoding: 'utf8',
    })
    const line = result.stdout?.trim() ?? ''

    return result.status === 0 && line ? line.split(/\s+/) : undefined
  }

  async http(
    url: string,
    opts: HttpOptions = {},
  ): Promise<HttpResponse | undefined> {
    try {
      const response = await fetch(url, {
        method: opts.method ?? 'GET',
        headers: opts.headers,
        body: opts.body,
        redirect: opts.redirect ?? 'manual',
        signal: AbortSignal.timeout(opts.timeoutMs ?? 2000),
      })

      const body = await response.text()
      return {
        status: response.status,
        headers: Object.fromEntries(response.headers),
        body,
      }
    } catch {
      return undefined
    }
  }

  async download(
    url: string,
    dest: string,
    headers?: Record<string, string>,
  ): Promise<boolean> {
    // Like curl --retry 2: up to three attempts, backing off 1s then 2s.
    for (let attempt = 0; attempt < 3; attempt++) {
      if (attempt > 0) {
        await sleep(1000 * attempt)
      }

      let response: Response
      let body: Uint8Array
      try {
        response = await fetch(url, {
          headers,
          redirect: 'follow',
          signal: AbortSignal.timeout(300_000),
        })

        if (
          !response.ok &&
          (response.status >= 500 || response.status === 429)
        ) {
          continue
        }

        body = new Uint8Array(await response.arrayBuffer())
      } catch {
        // Retry network errors.
        continue
      }

      // Like curl -o, keep the body even on an error status, so callers can
      // show an error response; the result still says it failed. wx: a new
      // file only, never over or through what is already there (a planted
      // symlink included); that is a failure, not something to retry.
      try {
        writeFileSync(dest, body, {flag: 'wx', mode: 0o600})
      } catch {
        return false
      }

      return response.ok
    }

    return false
  }

  sleep(ms: number): Promise<void> {
    return sleep(ms)
  }

  now(): number {
    return Date.now()
  }
}

function isExecutable(path: string): boolean {
  try {
    accessSync(path, constants.X_OK)
    return statSync(path).isFile()
  } catch {
    return false
  }
}

// Linux reports clock ticks since boot in /proc/<pid>/stat. USER_HZ is 100
// on every architecture Linux supports.
const LINUX_TICKS_PER_SECOND = 100

// The start time of a Linux process from /proc: field 22 of its stat line
// (counted after the command name, which may contain spaces) plus the boot
// time.
export function linuxStartTimeFrom(
  stat: string,
  procStat: string,
): number | undefined {
  const fields = stat.slice(stat.lastIndexOf(')') + 2).split(' ')
  const ticks = Number(fields[19])
  const boot = /^btime (\d+)$/m.exec(procStat)

  if (!Number.isFinite(ticks) || !boot) {
    return undefined
  }

  return Number(boot[1]) * 1000 + (ticks * 1000) / LINUX_TICKS_PER_SECOND
}

function linuxStartTime(pid: number): number | undefined {
  try {
    return linuxStartTimeFrom(
      readFileSync(`/proc/${pid}/stat`, 'utf8'),
      readFileSync('/proc/stat', 'utf8'),
    )
  } catch {
    return undefined
  }
}

// ps reports the start time to the second elsewhere (macOS).
function psStartTime(pid: number): number | undefined {
  const result = spawnSync('ps', ['-o', 'lstart=', '-p', String(pid)], {
    encoding: 'utf8',
    env: {...process.env, LC_ALL: 'C'},
  })
  const started = Date.parse(result.stdout?.trim() ?? '')

  return result.status === 0 && Number.isFinite(started) ? started : undefined
}
