import assert from 'node:assert/strict'
import {
  chmodSync,
  existsSync,
  mkdirSync,
  readFileSync,
  symlinkSync,
  utimesSync,
  writeFileSync,
} from 'node:fs'
import {basename, join} from 'node:path'
import {describe, test} from 'node:test'

import {
  check,
  checkHelp,
  combineStatus,
  eslintFiles,
  filterFindings,
  gjfArchiveName,
  needsFormatting,
  parseCheckArgs,
  rewritten,
  routeFiles,
  skipSql,
  tscProblems,
  stepContext,
} from './check.ts'
import {Exit} from '../lib/context.ts'
import {handleSignal, resetSignalsForTests} from '../lib/signals.ts'
import {tempDir, testContext, writeFiles} from '../lib/testing.ts'
import {sha256} from '../lib/util.ts'

import type {TestContext} from '../lib/testing.ts'

describe('argument parsing', () => {
  test('defaults', () => {
    assert.deepEqual(parseCheckArgs([]), {
      options: {
        fix: true,
        tests: false,
        verbose: false,
        diffbase: 'origin/main',
        help: false,
        files: [],
      },
    })
  })

  test('flags and files', () => {
    const parsed = parseCheckArgs(['-ntv', '-d', 'main', 'a.java', '-x'])
    assert.ok('options' in parsed)
    assert.equal(parsed.options.fix, false)
    assert.equal(parsed.options.tests, true)
    assert.equal(parsed.options.diffbase, 'main')
    assert.deepEqual(parsed.options.files, ['a.java', '-x'])
  })

  test('a bad flag exits 2 with the getopts message', () => {
    assert.deepEqual(parseCheckArgs(['-z']), {
      error: 'bin/check: illegal option -- z',
      code: 2,
    })
  })
})

describe('help', () => {
  test('prints the header from the DOC lines through the file option', () => {
    const lines = [
      '#! /usr/bin/env bash',
      '',
      '# DOC: One.',
      '# DOC: Two.',
      '#',
      '# Options:',
      '#   -n  check only',
      '#   file...  these files',
      '#',
      '# Not shown.',
    ]

    assert.equal(
      checkHelp(lines),
      'One.\nTwo.\n\nOptions:\n  -n  check only\n  file...  these files',
    )
  })
})

describe('routing', () => {
  test('sends each file to its tools', () => {
    const groups = routeFiles([
      'server/app/A.java',
      'server/app/assets/javascripts/a.ts',
      'dev/src/cli.ts',
      'dev/package.json',
      'README.md',
      'server/app/views/x.scala.html',
      '.github/scripts/post.js',
      'other.js',
      'env-var-docs/x.py',
      'server/conf/evolutions/default/200.sql',
      'server/build.sbt',
      'server/project/Foo.scala',
      'bin/check',
      'server/node_modules/x.ts',
      'env-var-docs/venv/lib.py',
    ])

    assert.deepEqual(groups, {
      java: ['server/app/A.java'],
      prettier: [
        'server/app/assets/javascripts/a.ts',
        'dev/src/cli.ts',
        'dev/package.json',
        'README.md',
        '.github/scripts/post.js',
      ],
      ts: ['server/app/assets/javascripts/a.ts', 'dev/src/cli.ts'],
      python: ['env-var-docs/x.py'],
      sql: ['server/conf/evolutions/default/200.sql'],
      scala: ['server/build.sbt', 'server/project/Foo.scala'],
      other: ['other.js', 'bin/check'],
      dev: true,
    })
  })

  test('dev/node_modules does not trigger the dev step', () => {
    assert.equal(routeFiles(['dev/node_modules/x/index.ts']).dev, false)
  })

  test('eslint files are relative to their package, and server only lints app/', () => {
    const ts = [
      'server/app/a.ts',
      'server/vite.config.ts',
      'browser-test/src/b.ts',
      'dev/src/c.ts',
    ]

    assert.deepEqual(eslintFiles('server', ts), ['app/a.ts'])
    assert.deepEqual(eslintFiles('browser-test', ts), ['src/b.ts'])
    assert.deepEqual(eslintFiles('mock-web-services', ts), [])
  })

  test('old evolutions are skipped', () => {
    assert.equal(skipSql('server/conf/evolutions/default/91.sql'), true)
    assert.equal(skipSql('server/conf/evolutions/default/92.sql'), false)
    assert.equal(skipSql('x/0.sql'), false)
    assert.equal(skipSql('x/schema.sql'), false)
  })
})

describe('reporting', () => {
  test('needs formatting lines', () => {
    assert.deepEqual(needsFormatting(['a.ts'], 'prettier'), [
      'a.ts: needs formatting (prettier); run bin/check',
    ])
  })

  test('shellcheck findings only on changed lines', () => {
    const output =
      'bin/x:3:1: warning: a [SC1]\nbin/x:9:1: warning: b [SC2]\nbin/lib/y.sh:3:1: note [SC3]\n'

    assert.deepEqual(filterFindings(output, 'bin/x', new Set([9])), [
      'bin/x:9:1: warning: b [SC2]',
    ])
    assert.equal(filterFindings(output, 'bin/x', 'all').length, 2)
  })

  test('tsc problems in bin/check format', () => {
    assert.deepEqual(
      tscProblems("src/a.ts(12,5): error TS2322: Type 'x'.\n  more detail\n"),
      ["dev/src/a.ts:12:5: error TS2322: Type 'x'.", '  more detail'],
    )
  })

  test('the class-data archive is keyed by the java version line', () => {
    assert.equal(
      gjfArchiveName(
        '1.37.0',
        'openjdk version "25.0.1" 2025-10-21\nOpenJDK Runtime',
      ),
      'gjf-1.37.0-25.0.1202510.jsa',
    )
  })

  test('rewritten files are the changed or new ones, sorted', () => {
    const before = new Map([
      ['b', '1'],
      ['a', '1'],
    ])
    const after = new Map([
      ['b', '2'],
      ['a', '1'],
      ['c', '3'],
    ])

    assert.deepEqual(rewritten(before, after), ['b', 'c'])
  })

  test('status 2 wins over failures', () => {
    assert.equal(combineStatus([0, 0], 0), 0)
    assert.equal(combineStatus([0, 1], 0), 1)
    assert.equal(combineStatus([1, 2, 1], 0), 2)
    assert.equal(combineStatus([0], 1), 1)
  })
})

// A repo where native checks can run, with the formatter node modules and
// a safe tool cache already in place.
function nativeRepo(
  options: Parameters<typeof testContext>[0] = {},
): TestContext {
  const ctx = testContext({platform: 'freebsd', ...options})
  const tools = join(ctx.root, 'tools')
  ctx.env.CIVIFORM_TOOLS_DIR = tools
  mkdirSync(tools)
  chmodSync(tools, 0o755)

  writeFiles(ctx.root, {
    'formatter/formatter.Dockerfile': 'FROM eclipse-temurin:25.0.5-jdk\n',
    'formatter/package-lock.json': '{}',
  })
  writeFiles(tools, {
    [`formatter-node-${sha256('{}').slice(0, 16)}/.installed`]: '',
  })

  ctx.runner.on('java -version', {
    stderr: 'openjdk version "25.0.1" 2025-10-21\n',
  })
  ctx.runner.on('node -v', {stdout: 'v24.1.0\n'})
  ctx.runner.on('npm -v', {stdout: '12.1.0\n'})
  return ctx
}

const modules = (ctx: TestContext) =>
  join(
    ctx.root,
    'tools',
    `formatter-node-${sha256('{}').slice(0, 16)}`,
    'node_modules',
  )

describe('bin/check', () => {
  test('-h prints the shim header', async () => {
    const ctx = testContext()
    writeFiles(ctx.root, {
      'bin/check': '#! /usr/bin/env bash\n\n# DOC: Hi.\n#   file...  files\n',
    })

    assert.equal(await check(ctx, ['-h']), 0)
    assert.deepEqual(ctx.stdout, ['Hi.\n  file...  files'])
  })

  test('exits 2 when the native tools are too old', async () => {
    const ctx = nativeRepo()
    ctx.runner.on('node -v', {stdout: 'v22.0.0\n'})

    assert.equal(await check(ctx, []), 2)
    assert.deepEqual(ctx.stderr, [
      "check: can't run natively: node 22 is older than 24. Use bin/fmt (Docker) instead.",
    ])
  })

  test('exits 2 for an unknown diffbase', async () => {
    const ctx = nativeRepo()
    ctx.runner.on('git rev-parse --verify --quiet nope^{commit}', {code: 1})

    assert.equal(await check(ctx, ['-d', 'nope']), 2)
    assert.deepEqual(ctx.stderr, [
      'check: unknown diffbase nope; pass one with -d (e.g. -d upstream/main)',
    ])
  })

  test('nothing changed is a silent success', async () => {
    const ctx = nativeRepo()

    assert.equal(await check(ctx, []), 0)
    assert.deepEqual(ctx.stdout, [])
    assert.ok(
      ctx.runner
        .lineList()
        .includes('git diff --diff-filter=d --name-only HEAD --') === false,
    )
  })

  test('diffs against the merge base', async () => {
    const ctx = nativeRepo()
    ctx.runner.on('git merge-base HEAD origin/main', {stdout: 'base1\n'})

    await check(ctx, [])
    assert.ok(
      ctx.runner
        .lineList()
        .includes('git diff --diff-filter=d --name-only base1 --'),
    )
  })

  test('-n reports prettier and sql files that need formatting', async () => {
    const ctx = nativeRepo()
    writeFiles(ctx.root, {
      'a.md': '# a\n',
      'server/conf/evolutions/default/200.sql': 'select 1;\n',
    })
    ctx.runner.on(`${modules(ctx)}/.bin/prettier`, {code: 1, stdout: 'a.md\n'})
    ctx.runner.on(`${modules(ctx)}/.bin/sql-formatter`, {
      stdout: 'SELECT\n  1;\n',
    })

    assert.equal(
      await check(ctx, [
        '-n',
        'a.md',
        'server/conf/evolutions/default/200.sql',
      ]),
      1,
    )
    assert.deepEqual(ctx.stdout, [
      'server/conf/evolutions/default/200.sql: needs formatting (sql-formatter); run bin/check',
      'a.md: needs formatting (prettier); run bin/check',
    ])

    const prettier = ctx.runner.calls.find((call) =>
      call.cmd.endsWith('.bin/prettier'),
    )
    assert.deepEqual(prettier?.args, [
      '--config',
      '.prettierrc.js',
      '--ignore-path',
      '.prettierignore',
      '--ignore-unknown',
      '--list-different',
      '--',
      'a.md',
    ])
  })

  test('-n names the file prettier lists (no --log-level warn hiding it)', async () => {
    const ctx = nativeRepo()
    writeFiles(ctx.root, {'a.md': '# a\n', 'b.md': '# b\n'})
    ctx.runner.on(
      (call) =>
        call.cmd.endsWith('.bin/prettier') &&
        !call.args.includes('--log-level'),
      {code: 1, stdout: 'b.md\n'},
    )

    assert.equal(await check(ctx, ['-n', 'a.md', 'b.md']), 1)
    assert.deepEqual(ctx.stdout, [
      'b.md: needs formatting (prettier); run bin/check',
    ])
  })

  describe('-n on mock-web-services TypeScript, as CI formats it', () => {
    const FILE = 'mock-web-services/src/config.ts'

    // prettier answers through stdin like the real tool, printing what it
    // would write. eslint --fix-dry-run runs on a temp copy of the package:
    // it sees the prettier output there and prints a JSON result with
    // "output" when it would change something.
    function mockRepo(
      original: string,
      afterPrettier: string,
      afterEslint?: string,
    ): TestContext {
      const ctx = nativeRepo()
      writeFiles(ctx.root, {
        [FILE]: original,
        'mock-web-services/package.json': '{}',
        'mock-web-services/node_modules/.package-lock.json': '{}',
      })
      ctx.runner.on(
        (call) =>
          call.cmd.endsWith('.bin/prettier') &&
          call.args.includes('--stdin-filepath'),
        {stdout: afterPrettier},
      )
      ctx.runner.on(
        (call) =>
          call.cmd === 'node_modules/.bin/eslint' &&
          call.args.includes('--fix-dry-run'),
        (call) => {
          const cwd = call.opts.cwd ?? ''
          seenByEslint.push(readFileSync(join(cwd, 'src/config.ts'), 'utf8'))
          return {
            stdout: JSON.stringify([
              afterEslint === undefined
                ? {filePath: join(cwd, 'src/config.ts')}
                : {filePath: join(cwd, 'src/config.ts'), output: afterEslint},
            ]),
          }
        },
      )
      return ctx
    }

    const seenByEslint: string[] = []

    test('a file CI would leave alone passes', async () => {
      const ctx = mockRepo('const a = f(1)\n', 'const a = f(1)\n')

      assert.equal(await check(ctx, ['-n', FILE]), 0)
      assert.deepEqual(ctx.stdout, [])
    })

    test('a line prettier wraps and eslint keeps wrapped fails, though eslint alone passes it', async () => {
      const long = `const a = someFunction(${'x'.repeat(60)}, ${'y'.repeat(20)})\n`
      const wrapped = `const a = someFunction(\n  ${'x'.repeat(60)},\n  ${'y'.repeat(20)},\n)\n`
      const ctx = mockRepo(long, wrapped, wrapped.replace(',\n)', '\n)'))

      assert.equal(await check(ctx, ['-n', FILE]), 1)
      assert.deepEqual(ctx.stdout, [
        `${FILE}: needs formatting (prettier, then eslint --fix); run bin/check`,
      ])
    })

    test('a prettier change that eslint --fix undoes passes, as in CI', async () => {
      const ctx = mockRepo(
        'const a = {b: 1}\n',
        'const a = { b: 1 }\n',
        'const a = {b: 1}\n',
      )

      assert.equal(await check(ctx, ['-n', FILE]), 0)
    })

    test('runs prettier then eslint on the contents, in that order, writing nothing', async () => {
      const ctx = mockRepo('a\n', 'b\n', 'a\n')
      seenByEslint.length = 0

      await check(ctx, ['-n', FILE])

      const prettier = ctx.runner.calls.find((call) =>
        call.args.includes('--stdin-filepath'),
      )
      const eslint = ctx.runner.calls.find((call) =>
        call.args.includes('--fix-dry-run'),
      )
      assert.ok(prettier && eslint)
      assert.ok(
        ctx.runner.calls.indexOf(prettier) < ctx.runner.calls.indexOf(eslint),
      )
      assert.equal((prettier.opts as {input?: string}).input, 'a\n')
      assert.deepEqual(prettier.args.slice(-2), ['--stdin-filepath', FILE])

      // eslint linted prettier's output in a copy of the package outside the
      // checkout, which is gone afterwards.
      assert.deepEqual(seenByEslint, ['b\n'])
      const copy = eslint.opts.cwd ?? ''
      assert.ok(!copy.startsWith(ctx.root))
      assert.equal(existsSync(copy), false)
      assert.deepEqual(eslint.args, [
        '--no-warn-ignored',
        '--fix-dry-run',
        '--format',
        'json',
        '--',
        'src/config.ts',
      ])
      assert.ok(
        !ctx.runner.calls.some(
          (call) =>
            call.args.includes('--write') || call.args.includes('--fix'),
        ),
      )
      assert.equal(readFileSync(join(ctx.root, FILE), 'utf8'), 'a\n')
    })

    test('a prettier failure names the file', async () => {
      const ctx = mockRepo('a\n', '')
      ctx.runner.on((call) => call.args.includes('--stdin-filepath'), {
        code: 2,
        stderr: '[error] SyntaxError: x\n',
      })

      assert.equal(await check(ctx, ['-n', FILE]), 1)
      assert.deepEqual(ctx.stdout, [
        `${FILE}: prettier failed: [error] SyntaxError: x`,
      ])
    })
  })

  describe('explicit paths', () => {
    test('a path outside the checkout is refused before any tool runs', async () => {
      const ctx = nativeRepo()
      writeFiles(ctx.root, {'a.md': ''})
      writeFiles(join(ctx.root, '..'), {
        [`${basename(ctx.root)}-sibling/Foo.java`]: 'class Foo {}',
      })

      assert.equal(
        await check(ctx, ['a.md', `../${basename(ctx.root)}-sibling/Foo.java`]),
        2,
      )
      assert.deepEqual(ctx.stderr, [
        `check: refusing ../${basename(ctx.root)}-sibling/Foo.java: outside the checkout`,
      ])
      assert.ok(
        !ctx.runner.calls.some(
          (call) => call.cmd === 'java' && call.args.includes('--replace'),
        ),
      )
      assert.ok(
        !ctx.runner.calls.some((call) => call.cmd.endsWith('.bin/prettier')),
      )
    })

    test('an absolute path outside, a symlink, and a path through a symlinked directory are refused', async () => {
      const ctx = nativeRepo()
      const outside = tempDir()
      writeFiles(outside, {'Foo.java': 'class Foo {}'})
      writeFiles(ctx.root, {'server/A.java': ''})
      symlinkSync(join(outside, 'Foo.java'), join(ctx.root, 'server/Link.java'))
      symlinkSync(outside, join(ctx.root, 'server/out'))

      assert.equal(
        await check(ctx, [
          join(outside, 'Foo.java'),
          'server/Link.java',
          'server/out/Foo.java',
          'server/A.java',
        ]),
        2,
      )
      assert.deepEqual(ctx.stderr, [
        `check: refusing ${join(outside, 'Foo.java')}: outside the checkout`,
        'check: refusing server/Link.java: a symlink; name the file it points to',
        'check: refusing server/out/Foo.java: resolves outside the checkout',
      ])
      assert.ok(
        !ctx.runner.calls.some(
          (call) => call.cmd === 'java' && call.args.includes('--replace'),
        ),
      )
    })

    test('paths inside are normalized and checked', async () => {
      const ctx = nativeRepo()
      writeFiles(ctx.root, {'docs/a.md': ''})

      assert.equal(await check(ctx, ['./docs/../docs/a.md', 'docs/a.md']), 0)

      const prettier = ctx.runner.calls.find((call) =>
        call.cmd.endsWith('.bin/prettier'),
      )
      assert.deepEqual(prettier?.args.slice(-2), ['--', 'docs/a.md'])
    })
  })

  describe('a failing git is not "nothing changed"', () => {
    test('the diff', async () => {
      const ctx = nativeRepo()
      ctx.runner.on('git diff --diff-filter=d --name-only', {
        code: 128,
        stderr: 'fatal: bad object abc\n',
      })

      assert.equal(await check(ctx, []), 2)
      assert.deepEqual(ctx.stderr, [
        "check: can't list the changed files: git diff --diff-filter=d --name-only origin/main -- failed: fatal: bad object abc",
      ])
    })

    test('the untracked files', async () => {
      const ctx = nativeRepo()
      ctx.runner.on('git ls-files --others', {
        code: 128,
        stderr: 'fatal: index file corrupt\n',
      })

      assert.equal(await check(ctx, []), 2)
      assert.match(ctx.stderr[0] ?? '', /fatal: index file corrupt/)
    })
  })

  test('fix mode reports the files the formatters rewrote', async () => {
    const ctx = nativeRepo()
    writeFiles(ctx.root, {'a.md': 'x\n', 'b.md': 'y\n'})
    ctx.runner.on(`${modules(ctx)}/.bin/prettier`, () => {
      writeFileSync(join(ctx.root, 'b.md'), 'fixed\n')
      return {}
    })

    assert.equal(await check(ctx, ['a.md', 'b.md']), 0)
    assert.deepEqual(ctx.stdout, ['formatted: b.md'])
  })

  test('scala files are flagged when there is no scalafmt', async () => {
    const ctx = nativeRepo({platform: 'darwin', arch: 'arm64'})
    writeFiles(ctx.root, {'server/build.sbt': ''})
    ctx.runner.missing.add('scalafmt')

    assert.equal(await check(ctx, ['-n', 'server/build.sbt']), 1)
    assert.deepEqual(ctx.stdout, [
      'server/build.sbt: not checked, no scalafmt 3.11.5 here; run bin/fmt-sbt',
    ])
  })

  test('shell scripts get shfmt and shellcheck on changed lines', async () => {
    const ctx = nativeRepo()
    writeFiles(ctx.root, {'bin/x': '#!/bin/bash\n'})
    ctx.runner.on('/usr/bin/shellcheck', {
      stdout: 'bin/x:1:1: warning: old [SC1]\nbin/x:2:3: warning: new [SC2]\n',
      code: 1,
    })
    ctx.runner.on('/usr/bin/shfmt --version', {stdout: 'v3.13.1'})
    ctx.runner.on('/usr/bin/shellcheck --version', {stdout: 'version: 0.11.0'})
    ctx.runner.on('/usr/bin/shfmt -f bin/x', {stdout: 'bin/x\n'})
    ctx.runner.on('git diff -U0 HEAD -- bin/x', {stdout: '@@ -1 +2 @@\n'})
    ctx.runner.on('git merge-base', {stdout: 'HEAD\n'})

    assert.equal(await check(ctx, ['bin/x']), 1)
    assert.deepEqual(ctx.stdout, ['bin/x:2:3: warning: new [SC2]'])
    assert.ok(
      ctx.runner.lineList().includes('/usr/bin/shfmt -bn -ci -i 2 -w bin/x'),
    )
    assert.ok(
      ctx.runner
        .lineList()
        .includes('/usr/bin/shellcheck -x -S warning -e SC2154 -f gcc bin/x'),
    )
  })

  test('dev/ changes run the dev tests and tsc', async () => {
    const ctx = nativeRepo()
    writeFiles(ctx.root, {
      'dev/src/a.ts': '',
      'dev/package-lock.json': '{}',
      'dev/node_modules/.package-lock.json': '{}',
    })
    const old = new Date(Date.now() - 60_000)
    utimesSync(join(ctx.root, 'dev/package-lock.json'), old, old)
    ctx.runner.on('node --test', {code: 1, stdout: 'X\nFailed tests:\n'})
    ctx.runner.on('node_modules/.bin/tsc', {
      code: 2,
      stdout: 'src/a.ts(1,2): error TS1005: oops\n',
    })

    assert.equal(await check(ctx, ['-n', 'dev/src/a.ts']), 1)

    const dev = ctx.stdout.slice(0, 3)
    assert.deepEqual(dev, [
      'dev/: unit tests failed (cd dev && npm test):',
      'X\nFailed tests:',
      'dev/src/a.ts:1:2: error TS1005: oops',
    ])

    const tests = ctx.runner.calls.find(
      (call) => call.cmd === 'node' && call.args[0] === '--test',
    )
    assert.deepEqual(tests?.args, [
      '--test',
      '--test-reporter=dot',
      'src/**/*.test.ts',
    ])
    assert.equal(tests?.opts.cwd, join(ctx.root, 'dev'))
  })

  test('the dev step starts only after the formatters have finished', async () => {
    const ctx = nativeRepo()
    writeFiles(ctx.root, {
      'dev/src/a.ts': '',
      'dev/package-lock.json': '{}',
      'dev/node_modules/.package-lock.json': '{}',
    })
    const old = new Date(Date.now() - 60_000)
    utimesSync(join(ctx.root, 'dev/package-lock.json'), old, old)

    // prettier takes a while; record what starts while it's still writing.
    let formatting = false
    const startedDuringFormat: string[] = []
    ctx.runner.beforeReply = async (call) => {
      if (formatting) {
        startedDuringFormat.push(call.line)
      }

      if (call.line.includes('/.bin/prettier')) {
        formatting = true
        await new Promise((resolve) => setTimeout(resolve, 30))
        formatting = false
      }
    }

    assert.equal(await check(ctx, ['dev/src/a.ts']), 0)

    const lines = ctx.runner.lineList()
    assert.ok(lines.some((line) => line.includes('/.bin/prettier')))
    assert.ok(lines.some((line) => line.startsWith('node --test')))
    assert.deepEqual(
      startedDuringFormat.filter(
        (line) => line.startsWith('node') || line.includes('tsc'),
      ),
      [],
    )
  })

  test('a signal during a step ends the check without the dev step', async () => {
    const ctx = nativeRepo()
    writeFiles(ctx.root, {
      'dev/src/a.ts': '',
      'dev/package-lock.json': '{}',
      'dev/node_modules/.package-lock.json': '{}',
    })
    const old = new Date(Date.now() - 60_000)
    utimesSync(join(ctx.root, 'dev/package-lock.json'), old, old)

    // Ctrl-C arrives while prettier runs; the real runner then throws Exit
    // with the signal's code once prettier exits.
    ctx.runner.beforeReply = async (call) => {
      if (call.line.includes('/.bin/prettier')) {
        handleSignal('SIGINT', () => {})
        throw new Exit(130)
      }
    }

    try {
      await assert.rejects(
        check(ctx, ['dev/src/a.ts']),
        (error: unknown) => error instanceof Exit && error.code === 130,
      )
      assert.equal(
        ctx.runner
          .lineList()
          .some(
            (line) => line.startsWith('node --test') || line.includes('tsc'),
          ),
        false,
      )
    } finally {
      resetSignalsForTests()
    }
  })

  test('lock waits in a step go to stderr, not the step output', async () => {
    const ctx = nativeRepo()
    const step = stepContext(ctx, [])
    step.out.progress?.('Waiting for the tool cache lock (pid 7)...')

    assert.deepEqual(ctx.stdout, [])
    assert.deepEqual(ctx.stderr, ['Waiting for the tool cache lock (pid 7)...'])
  })

  test('-n flags a manifest older than env-var-docs.json', async () => {
    const ctx = nativeRepo()
    writeFiles(ctx.root, {
      'server/app/services/settings/SettingsManifest.java': '',
      'server/conf/env-var-docs.json': '{}',
    })
    const old = new Date(Date.now() - 60_000)
    utimesSync(
      join(ctx.root, 'server/app/services/settings/SettingsManifest.java'),
      old,
      old,
    )

    assert.equal(await check(ctx, ['-n', 'server/conf/env-var-docs.json']), 1)
    assert.ok(
      ctx.stdout.includes(
        'server/app/services/settings/SettingsManifest.java: may be stale after server/conf/env-var-docs.json changed; run bin/check',
      ),
    )
  })

  test('fix mode regenerates the manifest and checks it too', async () => {
    const ctx = nativeRepo()
    writeFiles(ctx.root, {'server/conf/env-var-docs.json': '{}'})
    ctx.runner.missing.add('python3')
    ctx.runner.on('bin/generate-settings-manifest', () => {
      writeFiles(ctx.root, {
        'server/app/services/settings/SettingsManifest.java': 'class X {}',
      })
      return {}
    })
    ctx.runner.download = async () => false

    const code = await check(ctx, ['server/conf/env-var-docs.json'])

    // check picked the JSON itself, so the script mustn't re-decide against
    // origin/main (absent, or not the -d base): CI=true makes it regenerate.
    // Without python3 here the native generator falls back to the script.
    const generate = ctx.runner.calls.find((call) =>
      call.line.startsWith('bin/generate-settings-manifest'),
    )
    assert.equal(
      (generate?.opts as {env?: Record<string, string>}).env?.CI,
      'true',
    )

    // The manifest is a .java file, so the java step needs google-java-format,
    // which can't download here: a setup error.
    assert.equal(code, 2)
    assert.equal(
      ctx.stdout[0],
      'formatted: server/app/services/settings/SettingsManifest.java',
    )
    assert.match(
      readFileSync(
        join(ctx.root, 'server/app/services/settings/SettingsManifest.java'),
        'utf8',
      ),
      /class X/,
    )
  })

  test('-v times each step on stderr', async () => {
    const ctx = nativeRepo()
    writeFiles(ctx.root, {'a.md': ''})

    await check(ctx, ['-v', 'a.md'])
    assert.equal(
      ctx.stderr.filter((line) => /^check: \w+ exit=\d+ \d+ms$/.test(line))
        .length,
      7,
    )
  })
})
