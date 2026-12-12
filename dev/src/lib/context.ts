// The seam between commands and the outside world. Commands get a Context and
// do every side effect that touches processes, the network or the clock
// through ctx.runner, so tests can swap in a fake and assert exact command
// lines. Plain file reads and writes go straight to node:fs under ctx.root;
// tests point ctx.root and ctx.env.HOME at temp directories.

export type Env = Record<string, string | undefined>

export type StdinSpec = 'inherit' | 'ignore' | {text: string}

export type OutputSpec =
  | 'inherit'
  | 'ignore'
  // Send this stream to the other one, like 2>&1 or >&2.
  | 'merge'
  // Truncate and write to a file, like >file.
  | {file: string}

export type RunOptions = {
  cwd?: string
  // The full environment for the child. Defaults to ctx.env.
  env?: Env
  stdin?: StdinSpec
  stdout?: OutputSpec
  stderr?: OutputSpec
  // Kill the child (SIGTERM) after this long, like timeout(1).
  timeoutMs?: number
}

export type CaptureOptions = {
  cwd?: string
  env?: Env
  input?: string
  // Where stderr goes. 'pipe' (the default) captures it into the result.
  stderr?: 'pipe' | 'inherit' | 'ignore'
  timeoutMs?: number
}

export type CaptureResult = {
  // Exit code, or 128 + signal number if the child was killed, or 127 if it
  // could not be started.
  code: number
  stdout: string
  stderr: string
  // stdout and stderr interleaved in the order they arrived.
  output: string
}

export type DetachedOptions = {
  cwd?: string
  env?: Env
  // stdout and stderr both go here, truncated first.
  logFile: string
}

export type HttpOptions = {
  method?: string
  headers?: Record<string, string>
  body?: string
  timeoutMs?: number
  // 'manual' keeps 3xx responses, like curl without -L. Defaults to 'manual'.
  redirect?: 'follow' | 'manual'
}

export type HttpResponse = {
  status: number
  headers: Record<string, string>
  body: string
}

export interface Runner {
  // Runs a command and resolves with its exit code. Signals the CLI gets
  // while it runs are passed on to it (see signals.ts).
  run(cmd: string, args: string[], opts?: RunOptions): Promise<number>
  // Runs a command and collects its output.
  capture(
    cmd: string,
    args: string[],
    opts?: CaptureOptions,
  ): Promise<CaptureResult>
  // Runs a command with stdin from /dev/null and calls onLine for every line
  // of its stdout and stderr, merged. Replaces `cmd 2>&1 | sed -u ...`.
  lines(
    cmd: string,
    args: string[],
    onLine: (line: string) => void,
    opts?: {cwd?: string; env?: Env},
  ): Promise<number>
  // Starts a command in its own session and process group (setsid) with
  // stdin from /dev/null, returns its pid and lets it outlive the CLI.
  spawnDetached(cmd: string, args: string[], opts: DetachedOptions): number
  // Full path of a command on PATH, like `command -v`.
  which(cmd: string): string | undefined
  // kill -0 on a pid, or on a process group when group is true.
  isAlive(pid: number, group?: boolean): boolean
  // Sends a signal to a pid or process group. False if it didn't exist.
  // Never signals pid 0 or 1 (or their groups), which would hit the caller's
  // own group or, as -1, every process the user owns.
  signal(pid: number, signal: NodeJS.Signals, group?: boolean): boolean
  // When the process with this pid started, in epoch milliseconds, or
  // undefined if there is no such process. Lets a pid file be checked
  // against a pid the kernel has since reused.
  processStartTime(pid: number): number | undefined
  // The command line (argv) of the process with this pid, or undefined if
  // there is no such process or it can't be read. Lets a record of a
  // server be checked against the process that actually runs.
  processArgs(pid: number): string[] | undefined
  // Whether the process with this pid holds a socket listening on the TCP
  // port: false when the port's listener belongs to someone else (or there
  // is none), undefined when that can't be told on this system. Lets a
  // launcher check that its own server, not another process on the port,
  // answered.
  listensOn(pid: number, port: number): boolean | undefined
  // One HTTP request. Undefined on a connection error or timeout.
  http(url: string, opts?: HttpOptions): Promise<HttpResponse | undefined>
  // Downloads url to a new file dest (mode 0600), following redirects (fetch
  // drops Authorization on a cross-origin redirect). dest is created
  // exclusively: anything already there, a symlink included, makes it fail
  // rather than be overwritten or followed. Returns false on failure; an
  // error response's body is still written to dest, as curl -o would.
  download(
    url: string,
    dest: string,
    headers?: Record<string, string>,
  ): Promise<boolean>
  sleep(ms: number): Promise<void>
  now(): number
}

export interface Output {
  // Writes a line to stdout.
  log(text?: string): void
  // Writes a line to stderr.
  error(text?: string): void
  // Writes raw text to stdout, no newline added.
  write(text: string): void
  // Progress notes (like a lock wait) that go to the real stderr even when
  // a command collects error() into a buffer. Defaults to error().
  progress?(text: string): void
}

export type Tty = {stdin: boolean; stdout: boolean; stderr: boolean}

export type Context = {
  // The repository root, resolved through symlinks (pwd -P), and the working
  // directory for every command unless KEEP_ORIGINAL_PWD=true.
  root: string
  // The checkout holding bin/ and dev/, always, even when root is the
  // caller's directory. For shim headers and build files.
  repoRoot: string
  // The environment children inherit. Commands mutate it the way the shell
  // scripts exported variables.
  env: Env
  runner: Runner
  out: Output
  tty: Tty
  platform: NodeJS.Platform
  arch: string
}

// A command implementation: gets the arguments after the command name and
// resolves with the process exit code.
export type Command = (ctx: Context, args: string[]) => Promise<number>

// Thrown to end a command early with an exit code, like `exit N` in a
// script. The message, if any, is printed to stderr by the CLI.
export class Exit extends Error {
  readonly code: number

  constructor(code: number, message?: string) {
    super(message ?? '')
    this.code = code
  }
}

// Prints a message to stderr and ends the command with the given code.
export function fail(ctx: Context, message: string, code = 1): never {
  ctx.out.error(message)
  throw new Exit(code)
}

// Progress chatter a caller can live without (out::info). CIVIFORM_QUIET=1
// or true silences it; errors always print.
export function info(ctx: Context, text: string): void {
  if (ctx.env.CIVIFORM_QUIET !== 'true' && ctx.env.CIVIFORM_QUIET !== '1') {
    ctx.out.log(text)
  }
}
