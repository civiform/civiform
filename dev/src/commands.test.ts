// Shim parity: every Node shim under bin/ is a thin script with a DOC line
// that runs a registered command, and every registered command has a shim.
// The other bin/ entry points are bash or Python scripts and need no shim.

import assert from 'node:assert/strict'
import {spawnSync} from 'node:child_process'
import {
  accessSync,
  chmodSync,
  constants,
  mkdirSync,
  readdirSync,
  readFileSync,
  writeFileSync,
} from 'node:fs'
import {dirname, join, relative, resolve} from 'node:path'
import {describe, test} from 'node:test'
import {fileURLToPath} from 'node:url'

import {COMMANDS} from './commands.ts'
import {docLines} from './lib/help-text.ts'
import {tempDir} from './lib/testing.ts'

const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), '../..')
const BIN = join(ROOT, 'bin')

// The files bin/help documents: everything under bin/ but *.sh, *.py, *.pyc.
function entryPoints(): string[] {
  const found: string[] = []

  const walk = (dir: string): void => {
    for (const entry of readdirSync(dir, {withFileTypes: true})) {
      const path = join(dir, entry.name)
      if (entry.isDirectory()) {
        walk(path)
      } else if (entry.isFile() && !/\.(sh|py|pyc)$/i.test(entry.name)) {
        found.push(relative(BIN, path))
      }
    }
  }

  walk(BIN)
  return found.sort()
}

function shimTarget(name: string): string {
  const prefix = name.includes('/') ? '../lib/run.sh' : 'lib/run.sh'
  return `exec "$(dirname "$0")/${prefix}" ${name} "$@"`
}

function isShim(name: string): boolean {
  return readFileSync(join(BIN, name), 'utf8').includes('/lib/run.sh"')
}

describe('bin/ shims', () => {
  const entries = entryPoints()
  const shims = entries.filter(isShim)

  test('there is a shim for every command and a command for every shim', () => {
    assert.deepEqual(shims, Object.keys(COMMANDS).sort())
  })

  for (const name of shims) {
    test(`bin/${name} is an executable shim with a DOC line`, () => {
      const path = join(BIN, name)
      const text = readFileSync(path, 'utf8')
      const lines = text.trimEnd().split('\n')

      accessSync(path, constants.X_OK)
      assert.equal(lines[0], '#! /usr/bin/env bash')
      assert.ok(
        docLines(text).some((line) => line.trim() !== ''),
        'has a # DOC: line',
      )
      assert.equal(lines.at(-1), shimTarget(name))

      // Only comments, blank lines and the exec line.
      for (const line of lines.slice(1, -1)) {
        assert.ok(
          line === '' || line.startsWith('#'),
          `unexpected shell in bin/${name}: ${line}`,
        )
      }
    })
  }

  test('every command loads', async () => {
    for (const [name, entry] of Object.entries(COMMANDS)) {
      assert.equal(typeof (await entry.load()), 'function', name)
    }
  })

  test('the bash scripts are left alone', () => {
    // Entry points that aren't Node shims, such as bin/fmt and bin/help, stay
    // bash (or Python) and keep the shell libraries they source.
    const scripts = entries.filter((name) => !isShim(name))

    assert.ok(scripts.includes('fmt') && scripts.includes('help'))
    for (const name of scripts) {
      accessSync(join(BIN, name), constants.X_OK)
      assert.ok(
        docLines(readFileSync(join(BIN, name), 'utf8')).length > 0,
        `bin/${name} has a # DOC: line`,
      )
    }
  })
})

describe('bin/lib/run.sh', () => {
  // A PATH holding only a fake node that reports the given version (or no
  // node at all). Nothing else is on it, so a system node in /usr/bin can't
  // leak in; run.sh needs only bash builtins before it execs node.
  function fakeNode(version: string | undefined): string {
    const dir = tempDir('civiform-node-')
    mkdirSync(join(dir, 'bin'))

    if (version) {
      const node = join(dir, 'bin', 'node')
      writeFileSync(node, `#!/bin/sh\necho ${version}\n`)
      chmodSync(node, 0o755)
    }

    return join(dir, 'bin')
  }

  function runShim(path: string) {
    return spawnSync('/bin/bash', [join(BIN, 'lib/run.sh'), 'check'], {
      env: {PATH: path},
      encoding: 'utf8',
    })
  }

  test('refuses Node older than 24', () => {
    const result = runShim(fakeNode('v22.11.0'))

    assert.equal(result.status, 2)
    assert.match(
      result.stderr,
      /bin\/check: needs Node\.js 24 or newer, but node on the PATH is v22\.11\.0/,
    )
  })

  test('explains a missing node', () => {
    const result = runShim(fakeNode(undefined))

    assert.equal(result.status, 2)
    assert.match(result.stderr, /node isn't on the PATH/)
  })

  test('runs the CLI on Node 24+', () => {
    const result = spawnSync(join(BIN, 'lib/run.sh'), ['no-such-command'], {
      encoding: 'utf8',
    })

    assert.equal(result.status, 2)
    assert.match(result.stderr, /unknown command no-such-command/)
  })
})

describe('.claude/settings.json', () => {
  const settings = JSON.parse(
    readFileSync(
      join(
        dirname(fileURLToPath(import.meta.url)),
        '../../.claude/settings.json',
      ),
      'utf8',
    ),
  ) as {permissions: {allow: string[]; ask: string[]}}

  // Commands that delete data shared by every worktree (or this one's
  // databases) always need a person to approve them.
  for (const command of [
    'bin/shared-services --prune',
    'bin/shared-services --destroy',
    'bin/docker-reset',
    'bin/remove-dev',
    'bin/dev-restore-db',
  ]) {
    test(`${command} asks first`, () => {
      const prefix = command.split(' ')[0] ?? ''
      const allowed = settings.permissions.allow.filter(
        (rule) => rule === `Bash(${command})` || rule === `Bash(${prefix}:*)`,
      )

      assert.deepEqual(allowed, [])
      assert.ok(
        settings.permissions.ask.some((rule) =>
          rule.startsWith(`Bash(${command}`),
        ),
      )
    })
  }

  test('--prune --yes asks first too', () => {
    assert.ok(
      settings.permissions.ask.includes('Bash(bin/shared-services --prune:*)'),
    )
  })

  test('bin/run-ts-tests stays automatic: it refuses unsafe arguments itself', () => {
    assert.ok(settings.permissions.allow.includes('Bash(bin/run-ts-tests:*)'))
  })
})
