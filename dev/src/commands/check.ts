// bin/check: format and lint only the files changed vs origin/main,
// natively. Silent on success; "formatted: <file>" for each rewritten file
// and "<file>:<line>:<col>: <message>" for each problem. Exit 0 clean, 1
// problems, 2 setup error.

import {
  cpSync,
  mkdtempSync,
  readFileSync,
  rmSync,
  symlinkSync,
  writeFileSync,
} from 'node:fs'
import {tmpdir} from 'node:os'
import {basename, join} from 'node:path'

import {
  GJF_VERSION,
  SCALAFMT_VERSION,
  changedFiles,
  changedLines,
  explicitFile,
  formatterModules,
  gjfJar,
  mergeBase,
  nativeUnavailableReason,
  scalafmt as scalafmtTool,
  shellcheck as shellcheckTool,
  shfmt as shfmtTool,
  yapf as yapfTool,
} from '../lib/check-tools.ts'
import {Exit} from '../lib/context.ts'
import {getopts} from '../lib/getopts.ts'
import {shimLines} from '../lib/help-text.ts'
import {ensurePackageModules} from '../lib/node-tools.ts'
import {generateSettingsManifest} from '../lib/settings-manifest.ts'
import {toolsDir} from '../lib/shared.ts'
import {receivedSignal, signalExitCode} from '../lib/signals.ts'
import {compareBytes, newerThan, sha256File} from '../lib/util.ts'

import type {Context} from '../lib/context.ts'

export const MANIFEST = 'server/app/services/settings/SettingsManifest.java'
export const ENV_VAR_DOCS = 'server/conf/env-var-docs.json'

export type CheckOptions = {
  fix: boolean
  tests: boolean
  verbose: boolean
  diffbase: string
  help: boolean
  files: string[]
}

// Parses bin/check's getopts "ntvd:h" flags. Returns an exit code for a bad
// flag (getopts prints its message and the script exits 2).
export function parseCheckArgs(
  args: string[],
): {options: CheckOptions} | {error: string; code: number} {
  const options: CheckOptions = {
    fix: true,
    tests: false,
    verbose: false,
    diffbase: 'origin/main',
    help: false,
    files: [],
  }
  const {events, rest} = getopts('ntvd:h', args, 'bin/check')

  for (const event of events) {
    if (event.flag === '?') {
      return {error: 'message' in event ? event.message : '', code: 2}
    }

    if (event.flag === 'n') {
      options.fix = false
    } else if (event.flag === 't') {
      options.tests = true
    } else if (event.flag === 'v') {
      options.verbose = true
    } else if (event.flag === 'd') {
      options.diffbase = 'value' in event ? (event.value ?? '') : ''
    } else if (event.flag === 'h') {
      options.help = true
      return {options}
    }
  }

  options.files = rest
  return {options}
}

// The -h text: the shim header from the first DOC line through the "file..."
// option, like sed -n '/^# DOC: /,/^#   file/{s/^# DOC: //;s/^# \{0,1\}//;p;}'.
export function checkHelp(lines: string[]): string {
  const start = lines.findIndex((line) => line.startsWith('# DOC: '))
  if (start < 0) {
    return ''
  }

  const out: string[] = []
  for (let index = start; index < lines.length; index++) {
    const line = lines[index] ?? ''
    out.push(line.replace(/^# DOC: /, '').replace(/^# ?/, ''))

    if (index > start && /^# {3}file/.test(line)) {
      break
    }
  }

  return out.join('\n')
}

export type FileGroups = {
  java: string[]
  prettier: string[]
  ts: string[]
  python: string[]
  sql: string[]
  scala: string[]
  other: string[]
  // True when a file under dev/ changed, so the dev/ tests and tsc run.
  dev: boolean
}

// Routes files to the tools that check them, like the shell's case
// statement (whose * also matches /).
export function routeFiles(files: string[]): FileGroups {
  const groups: FileGroups = {
    java: [],
    prettier: [],
    ts: [],
    python: [],
    sql: [],
    scala: [],
    other: [],
    dev: false,
  }

  for (const file of files) {
    if (
      /\/node_modules\//.test(file) ||
      file.startsWith('env-var-docs/venv/') ||
      file.startsWith('mock-web-services/.venv/')
    ) {
      continue
    }

    if (file.startsWith('dev/')) {
      groups.dev = true
    }

    if (file.endsWith('.java')) {
      groups.java.push(file)
    } else if (file.endsWith('.ts')) {
      groups.prettier.push(file)
      groups.ts.push(file)
    } else if (file.endsWith('.scala.html')) {
      // Prettier breaks embedded Scala in Twirl templates.
    } else if (
      /\.(json|md|html|scss)$/.test(file) ||
      /^\.github\/scripts\/.*\.js$/.test(file)
    ) {
      groups.prettier.push(file)
    } else if (file.endsWith('.py')) {
      groups.python.push(file)
    } else if (file.endsWith('.sql')) {
      groups.sql.push(file)
    } else if (
      /^server\/.*\.sbt$/.test(file) ||
      /^server\/project\/.*\.scala$/.test(file)
    ) {
      groups.scala.push(file)
    } else {
      groups.other.push(file)
    }
  }

  return groups
}

// "<file>: needs formatting (<tool>); run bin/check" for each line.
export function needsFormatting(lines: string[], tool: string): string[] {
  return lines.map(
    (line) => `${line}: needs formatting (${tool}); run bin/check`,
  )
}

// Evolutions 1-91 predate the SQL formatter; bin/fmt leaves them alone too.
export function skipSql(file: string): boolean {
  const name = basename(file, '.sql')
  return /^[0-9]+$/.test(name) && Number(name) >= 1 && Number(name) <= 91
}

// The eslint files for a package, relative to it. server only lints app/.
export function eslintFiles(pkg: string, tsFiles: string[]): string[] {
  const prefix = pkg === 'server' ? 'server/app/' : `${pkg}/`
  return tsFiles
    .filter((file) => file.startsWith(prefix))
    .map((file) => file.slice(pkg.length + 1))
}

// Keeps shellcheck gcc-format findings for file on the given lines.
export function filterFindings(
  output: string,
  file: string,
  lines: Set<number> | 'all',
): string[] {
  return output.split('\n').filter((line) => {
    const [name, number] = line.split(':')
    return name === file && (lines === 'all' || lines.has(Number(number)))
  })
}

// tsc --pretty false prints "src/x.ts(12,5): error TS2322: msg"; bin/check
// reports "dev/src/x.ts:12:5: error TS2322: msg".
export function tscProblems(output: string): string[] {
  return output
    .split('\n')
    .filter((line) => line !== '')
    .map((line) => line.replace(/^(.+?)\((\d+),(\d+)\): /, 'dev/$1:$2:$3: '))
}

// The google-java-format class-data archive name, keyed by the first line
// of `java -version` with everything but digits and dots removed, cut to 12
// characters (as the shell's tr -cd '0-9.' | cut -c1-12 did).
export function gjfArchiveName(
  version: string,
  javaVersionOutput: string,
): string {
  const key = (javaVersionOutput.split('\n')[0] ?? '')
    .replace(/[^0-9.]/g, '')
    .slice(0, 12)
  return `gjf-${version}-${key}.jsa`
}

// A Context whose output goes into a step's buffer, like the shell's
// "run_step >step.out 2>&1".
export function stepContext(ctx: Context, lines: string[]): Context {
  const sink = (text = '') => void lines.push(text)
  return {
    ...ctx,
    out: {
      log: sink,
      error: sink,
      write: (text) => void lines.push(text.replace(/\n$/, '')),
      progress: (text) => (ctx.out.progress ?? ctx.out.error)(text),
    },
  }
}

type Step = (
  ctx: Context,
  groups: FileGroups,
  options: CheckOptions,
  base: string,
) => Promise<number>

const runJava: Step = async (ctx, groups, options) => {
  if (groups.java.length === 0) {
    return 0
  }

  const jar = await gjfJar(ctx)
  if (!jar) {
    return 2
  }

  // Short-lived JVM: skip the optimizing JIT and reuse a class-data archive
  // across runs. Together they roughly halve startup.
  const javaVersion = await ctx.runner.capture('java', ['-version'])
  const flags = [
    '-XX:+UseSerialGC',
    '-XX:TieredStopAtLevel=1',
    '-Xss4m',
    `-XX:SharedArchiveFile=${join(toolsDir(ctx.env), gjfArchiveName(GJF_VERSION, javaVersion.output))}`,
    '-XX:+AutoCreateSharedArchive',
    '-Xlog:cds=off',
    '-Xlog:cds+dynamic=off',
  ]

  if (options.fix) {
    const result = await ctx.runner.capture('java', [
      ...flags,
      '-jar',
      jar,
      '--replace',
      ...groups.java,
    ])
    emit(ctx, result.output)
    return result.code
  }

  const result = await ctx.runner.capture('java', [
    ...flags,
    '-jar',
    jar,
    '--dry-run',
    ...groups.java,
  ])
  emit(ctx, result.stderr)

  const files = result.stdout.split('\n').filter((line) => line !== '')
  for (const line of needsFormatting(files, 'google-java-format')) {
    ctx.out.log(line)
  }

  return files.length > 0 ? 1 : result.code
}

// Appends captured tool output to the step's output.
function emit(ctx: Context, text: string): void {
  if (text !== '') {
    ctx.out.write(text)
  }
}

const PRETTIER_FLAGS = [
  '--config',
  '.prettierrc.js',
  '--ignore-path',
  '.prettierignore',
  '--ignore-unknown',
]

// Whether CI would leave each mock-web-services TypeScript file as it is.
// CI's bin/fmt runs prettier --write and then that package's eslint --fix,
// whose google style can undo some of prettier's choices, so neither verdict
// alone is CI's. This runs the same two steps in the same order without
// touching the checkout: prettier on each file's contents through stdin,
// then eslint --fix-dry-run on a copy of the package in a private temp
// directory (its type-aware parser reads the program from disk, so it can't
// lint changed contents through stdin). Per file: true when the result
// equals the file, false when CI would rewrite it, or a message when a tool
// failed.
export async function ciFormatVerdicts(
  ctx: Context,
  modules: string,
  files: string[],
): Promise<Map<string, boolean | string>> {
  const pkg = 'mock-web-services'
  const verdicts = new Map<string, boolean | string>()
  const originals = new Map<string, string>()
  const formatted = new Map<string, string>()

  for (const file of files) {
    let original: string
    try {
      original = readFileSync(join(ctx.root, file), 'utf8')
    } catch {
      verdicts.set(file, 'could not be read')
      continue
    }

    const prettier = await ctx.runner.capture(
      join(modules, '.bin/prettier'),
      [...PRETTIER_FLAGS, '--stdin-filepath', file],
      {cwd: ctx.root, input: original},
    )
    if (prettier.code !== 0) {
      verdicts.set(
        file,
        `prettier failed: ${prettier.stderr.trim() || `exit ${prettier.code}`}`,
      )
      continue
    }

    originals.set(file, original)
    formatted.set(file, prettier.stdout)
  }

  if (formatted.size === 0) {
    return verdicts
  }

  const copy = mkdtempSync(join(tmpdir(), 'civiform-check-'))
  try {
    const source = join(ctx.root, pkg)
    cpSync(source, copy, {
      recursive: true,
      filter: (path) => !path.startsWith(join(source, 'node_modules')),
    })
    symlinkSync(join(source, 'node_modules'), join(copy, 'node_modules'))

    const relative = [...formatted.keys()].map((file) =>
      file.slice(pkg.length + 1),
    )
    for (const [file, text] of formatted) {
      writeFileSync(join(copy, file.slice(pkg.length + 1)), text)
    }

    const eslint = await ctx.runner.capture(
      'node_modules/.bin/eslint',
      [
        '--no-warn-ignored',
        '--fix-dry-run',
        '--format',
        'json',
        '--',
        ...relative,
      ],
      {cwd: copy},
    )

    // eslint exits 1 for problems it can't fix; the lint step reports those.
    let results: {filePath?: string; output?: string}[]
    try {
      results = JSON.parse(eslint.stdout) as typeof results
    } catch {
      const reason = `eslint failed: ${eslint.stderr.trim() || `exit ${eslint.code}`}`
      for (const file of formatted.keys()) {
        verdicts.set(file, reason)
      }

      return verdicts
    }

    for (const [file, text] of formatted) {
      const path = `/${file.slice(pkg.length + 1)}`
      const result = results.find((entry) => entry.filePath?.endsWith(path))
      verdicts.set(file, (result?.output ?? text) === originals.get(file))
    }
  } finally {
    rmSync(copy, {recursive: true, force: true})
  }

  return verdicts
}

const runWeb: Step = async (ctx, groups, options) => {
  let status = 0

  if (groups.prettier.length > 0) {
    const modules = await formatterModules(ctx)
    if (!modules) {
      return 2
    }

    if (options.fix) {
      const result = await ctx.runner.capture(join(modules, '.bin/prettier'), [
        ...PRETTIER_FLAGS,
        '--log-level',
        'warn',
        '--write',
        '--',
        ...groups.prettier,
      ])
      emit(ctx, result.output)
      status = result.code === 0 ? status : 1
    } else {
      // CI's bin/fmt runs mock-web-services' own eslint --fix after
      // prettier, so prettier alone can't judge those files; see
      // ciFormatVerdicts.
      const ciPipeline = (file: string) =>
        file.startsWith('mock-web-services/') && file.endsWith('.ts')
      const listed = groups.prettier.filter((file) => !ciPipeline(file))

      // At the default log level --list-different prints each file that
      // needs formatting on stdout; --log-level warn would hide them.
      const result =
        listed.length === 0
          ? {code: 0, stdout: '', stderr: ''}
          : await ctx.runner.capture(join(modules, '.bin/prettier'), [
              ...PRETTIER_FLAGS,
              '--list-different',
              '--',
              ...listed,
            ])
      emit(ctx, result.stderr)
      status = result.code === 0 ? status : 1

      for (const line of needsFormatting(
        result.stdout.split('\n').filter(Boolean),
        'prettier',
      )) {
        ctx.out.log(line)
      }

      const pipelined = groups.prettier.filter(ciPipeline)
      if (pipelined.length > 0) {
        if (!(await ensurePackageModules(ctx, 'mock-web-services'))) {
          return 2
        }

        const verdicts = await ciFormatVerdicts(ctx, modules, pipelined)
        for (const file of pipelined) {
          const verdict = verdicts.get(file)
          if (verdict !== true) {
            ctx.out.log(
              verdict === false
                ? needsFormatting([file], 'prettier, then eslint --fix')[0]
                : `${file}: ${verdict}`,
            )
            status = 1
          }
        }
      }
    }
  }

  for (const pkg of ['server', 'browser-test', 'mock-web-services']) {
    const files = eslintFiles(pkg, groups.ts)
    if (files.length === 0) {
      continue
    }

    if (!(await ensurePackageModules(ctx, pkg))) {
      return 2
    }

    const flags = [
      '--quiet',
      '--no-warn-ignored',
      '--format',
      '../formatter/eslint-terse.cjs',
    ]
    if (options.fix) {
      flags.push('--fix')
    }

    const result = await ctx.runner.capture(
      'node_modules/.bin/eslint',
      [...flags, '--', ...files],
      {cwd: join(ctx.root, pkg)},
    )
    emit(ctx, result.output)
    status = result.code === 0 ? status : 1
  }

  return status
}

const runShell: Step = async (ctx, groups, options, base) => {
  if (groups.other.length === 0) {
    return 0
  }

  const shfmt = await shfmtTool(ctx)
  if (!shfmt) {
    return 2
  }

  const listed = await ctx.runner.capture(shfmt, ['-f', ...groups.other], {
    stderr: 'ignore',
  })
  const shellFiles = listed.stdout.split('\n').filter(Boolean)
  if (shellFiles.length === 0) {
    return 0
  }

  let status = 0

  if (options.fix) {
    const result = await ctx.runner.capture(shfmt, [
      '-bn',
      '-ci',
      '-i',
      '2',
      '-w',
      ...shellFiles,
    ])
    emit(ctx, result.output)
    status = result.code === 0 ? 0 : 1
  } else {
    const result = await ctx.runner.capture(shfmt, [
      '-bn',
      '-ci',
      '-i',
      '2',
      '-l',
      ...shellFiles,
    ])
    emit(ctx, result.stderr)

    const files = result.stdout.split('\n').filter(Boolean)
    for (const line of needsFormatting(files, 'shfmt')) {
      ctx.out.log(line)
    }

    status = result.code !== 0 || files.length > 0 ? 1 : 0
  }

  // CI doesn't run shellcheck and older scripts have findings, so only
  // report findings on lines this change touched. SC2154 (variable not
  // assigned) is off because most variables come from sourced files.
  const shellcheck = await shellcheckTool(ctx)
  if (!shellcheck) {
    return 2
  }

  for (const file of shellFiles) {
    const lines = await changedLines(ctx, base, file)
    if (lines !== 'all' && lines.size === 0) {
      continue
    }

    const result = await ctx.runner.capture(shellcheck, [
      '-x',
      '-S',
      'warning',
      '-e',
      'SC2154',
      '-f',
      'gcc',
      file,
    ])
    const findings = filterFindings(result.output, file, lines)

    if (findings.length > 0) {
      for (const finding of findings) {
        ctx.out.log(finding)
      }

      status = 1
    }
  }

  return status
}

const YAPF_STYLE = '{based_on_style: google, SPLIT_BEFORE_FIRST_ARGUMENT:true}'

const runPython: Step = async (ctx, groups, options) => {
  if (groups.python.length === 0) {
    return 0
  }

  const yapf = await yapfTool(ctx)
  if (!yapf) {
    return 2
  }

  if (options.fix) {
    const result = await ctx.runner.capture(yapf, [
      `--style=${YAPF_STYLE}`,
      '--in-place',
      ...groups.python,
    ])
    emit(ctx, result.output)
    return result.code
  }

  let status = 0
  for (const file of groups.python) {
    const result = await ctx.runner.capture(yapf, [
      `--style=${YAPF_STYLE}`,
      '--quiet',
      file,
    ])
    emit(ctx, result.output)

    if (result.code !== 0) {
      ctx.out.log(needsFormatting([file], 'yapf')[0])
      status = 1
    }
  }

  return status
}

const runSql: Step = async (ctx, groups, options) => {
  if (groups.sql.length === 0) {
    return 0
  }

  const modules = await formatterModules(ctx)
  if (!modules) {
    return 2
  }

  const formatter = join(modules, '.bin/sql-formatter')
  const config = ['--config', 'formatter/.sql-formatter.json']
  let status = 0

  for (const file of groups.sql) {
    if (skipSql(file)) {
      continue
    }

    if (options.fix) {
      const result = await ctx.runner.capture(formatter, [
        ...config,
        '--fix',
        file,
      ])
      emit(ctx, result.output)
      status = result.code === 0 ? status : 1
      continue
    }

    const result = await ctx.runner.capture(formatter, [...config, file])
    emit(ctx, result.stderr)

    let current = ''
    try {
      current = readFileSync(join(ctx.root, file), 'utf8')
    } catch {
      // Compared as different below.
    }

    if (result.code !== 0 || result.stdout !== current) {
      ctx.out.log(needsFormatting([file], 'sql-formatter')[0])
      status = 1
    }
  }

  return status
}

const runScala: Step = async (ctx, groups, options) => {
  if (groups.scala.length === 0) {
    return 0
  }

  const scalafmt = await scalafmtTool(ctx)
  if (!scalafmt) {
    for (const file of groups.scala) {
      ctx.out.log(
        `${file}: not checked, no scalafmt ${SCALAFMT_VERSION} here; run bin/fmt-sbt`,
      )
    }

    return 1
  }

  const args = [
    '--config',
    'server/.scalafmt.conf',
    '--quiet',
    '--non-interactive',
  ]

  if (options.fix) {
    const result = await ctx.runner.capture(scalafmt, [
      ...args,
      ...groups.scala,
    ])
    if (result.code === 0) {
      return 0
    }

    for (const line of result.output.split('\n').filter(Boolean)) {
      ctx.out.log(line)
    }

    return 1
  }

  // --list prints the files that need formatting, and parse errors.
  const result = await ctx.runner.capture(scalafmt, [
    ...args,
    '--list',
    ...groups.scala,
  ])
  for (const line of needsFormatting(
    result.output.split('\n').filter(Boolean),
    'scalafmt',
  )) {
    ctx.out.log(line)
  }

  return result.code === 0 ? 0 : 1
}

// The dev/ tooling's own checks: its unit tests and tsc.
const runDev: Step = async (ctx, groups) => {
  if (!groups.dev) {
    return 0
  }

  if (!(await ensurePackageModules(ctx, 'dev'))) {
    return 2
  }

  const cwd = join(ctx.root, 'dev')
  const [tests, tsc] = await Promise.all([
    ctx.runner.capture(
      'node',
      ['--test', '--test-reporter=dot', 'src/**/*.test.ts'],
      {cwd},
    ),
    ctx.runner.capture(
      'node_modules/.bin/tsc',
      ['-p', '.', '--pretty', 'false'],
      {cwd},
    ),
  ])

  let status = 0

  if (tests.code !== 0) {
    ctx.out.log('dev/: unit tests failed (cd dev && npm test):')
    emit(ctx, tests.output)
    status = 1
  }

  if (tsc.code !== 0) {
    for (const line of tscProblems(tsc.output)) {
      ctx.out.log(line)
    }

    status = 1
  }

  return status
}

const STEPS: [string, Step][] = [
  ['java', runJava],
  ['web', runWeb],
  ['shell', runShell],
  ['python', runPython],
  ['sql', runSql],
  ['scala', runScala],
]

// Runs after STEPS: the dev/ tests and tsc read the files the formatters
// above rewrite (dev/*.ts, and bin/ shims through the parity test).
const AFTER_FORMAT_STEPS: [string, Step][] = [['dev', runDev]]

// Checksums of the files that exist, keyed by path.
export function snapshot(root: string, files: string[]): Map<string, string> {
  const sums = new Map<string, string>()

  for (const file of files) {
    try {
      sums.set(file, sha256File(join(root, file)))
    } catch {
      // Missing files aren't reported.
    }
  }

  return sums
}

// The files whose checksum changed or that appeared, sorted.
export function rewritten(
  before: Map<string, string>,
  after: Map<string, string>,
): string[] {
  return [...after]
    .filter(([file, sum]) => before.get(file) !== sum)
    .map(([file]) => file)
    .sort(compareBytes)
}

// Combines step statuses: any 2 wins, otherwise any failure is 1.
export function combineStatus(statuses: number[], initial: number): number {
  let code = initial

  for (const status of statuses) {
    if (status === 2) {
      code = 2
    } else if (status !== 0 && code === 0) {
      code = 1
    }
  }

  return code
}

export async function check(ctx: Context, args: string[]): Promise<number> {
  const parsed = parseCheckArgs(args)
  if ('error' in parsed) {
    ctx.out.error(parsed.error)
    return parsed.code
  }

  const {options} = parsed

  if (options.help) {
    ctx.out.log(checkHelp(shimLines(ctx.repoRoot, 'check')))
    return 0
  }

  const reason = await nativeUnavailableReason(ctx)
  if (reason) {
    ctx.out.error(
      `check: can't run natively: ${reason}. Use bin/fmt (Docker) instead.`,
    )
    return 2
  }

  const verify = await ctx.runner.capture('git', [
    'rev-parse',
    '--verify',
    '--quiet',
    `${options.diffbase}^{commit}`,
  ])
  if (verify.code !== 0) {
    ctx.out.error(
      `check: unknown diffbase ${options.diffbase}; pass one with -d (e.g. -d upstream/main)`,
    )
    return 2
  }

  const base = await mergeBase(ctx, options.diffbase)
  const files: string[] = []

  if (options.files.length > 0) {
    // Refuse every bad path before any formatter writes anything.
    const refused: string[] = []
    for (const path of options.files) {
      const result = explicitFile(ctx.root, path)
      if ('error' in result) {
        refused.push(`check: refusing ${result.error}`)
      } else if (!files.includes(result.file)) {
        files.push(result.file)
      }
    }

    if (refused.length > 0) {
      for (const line of refused) {
        ctx.out.error(line)
      }

      return 2
    }
  } else {
    const changed = await changedFiles(ctx, base)
    if ('error' in changed) {
      ctx.out.error(`check: can't list the changed files: ${changed.error}`)
      return 2
    }

    files.push(...changed.files)
  }

  if (files.length === 0) {
    return 0
  }

  // Snapshot checksums to report which files the formatters rewrote. Agents
  // need this: an edited file must be re-read before the next edit.
  const before = options.fix
    ? snapshot(ctx.root, [...files, MANIFEST])
    : new Map<string, string>()
  const outputs = new Map<string, string[]>()
  let manifestStale = false

  // SettingsManifest.java is generated from env-var-docs.json, as bin/fmt does.
  // In -n mode, flag the manifest when it's older than the JSON, since CI
  // regenerates it.
  if (files.includes(ENV_VAR_DOCS)) {
    if (options.fix) {
      // check already decided the JSON changed (against its own diffbase,
      // say -d HEAD), so the generator must not second-guess that against
      // origin/main.
      const code = await generateSettingsManifest(ctx)
      if (code !== 0) {
        return code
      }

      files.push(MANIFEST)
    } else if (
      newerThan(join(ctx.root, ENV_VAR_DOCS), join(ctx.root, MANIFEST))
    ) {
      outputs.set('manifest', [
        `${MANIFEST}: may be stale after ${ENV_VAR_DOCS} changed; run bin/check`,
      ])
      manifestStale = true
    }
  }

  const groups = routeFiles(files)

  const runStep = async ([name, step]: [string, Step]): Promise<number> => {
    const lines: string[] = []
    outputs.set(name, lines)

    const start = ctx.runner.now()
    let status: number
    try {
      status = await step(stepContext(ctx, lines), groups, options, base)
    } catch (error) {
      // A signal ends the whole check, not just this step.
      if (receivedSignal()) {
        throw error
      }

      lines.push(error instanceof Error ? error.message : String(error))
      status = 2
    }

    if (options.verbose) {
      ctx.out.error(
        `check: ${name} exit=${status} ${ctx.runner.now() - start}ms`,
      )
    }

    return status
  }

  const statuses = await Promise.all(STEPS.map(runStep))

  for (const step of AFTER_FORMAT_STEPS) {
    const signal = receivedSignal()
    if (signal) {
      throw new Exit(signalExitCode(signal))
    }

    statuses.push(await runStep(step))
  }

  let code = combineStatus(statuses, manifestStale ? 1 : 0)

  if (options.fix) {
    for (const file of rewritten(
      before,
      snapshot(ctx.root, [...files, MANIFEST]),
    )) {
      ctx.out.log(`formatted: ${file}`)
    }
  }

  // Like `cat out_dir/*.out`: step outputs in name order.
  for (const name of [...outputs.keys()].sort(compareBytes)) {
    for (const line of outputs.get(name) ?? []) {
      ctx.out.log(line.replace(/\n$/, ''))
    }
  }

  // Tests only make sense once the code is formatted and lint-clean.
  if (options.tests && code === 0 && groups.java.length > 0) {
    if (
      (await ctx.runner.run('bin/test-fast', ['--changed'], {
        cwd: ctx.root,
      })) !== 0
    ) {
      code = 1
    }
  }

  return code
}
