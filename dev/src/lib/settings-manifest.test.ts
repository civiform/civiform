import assert from 'node:assert/strict'
import {chmodSync, mkdirSync, readFileSync} from 'node:fs'
import {join} from 'node:path'
import {describe, test} from 'node:test'

import {
  JINJA_REQUIREMENTS,
  JINJA_VENV,
  generateSettingsManifest,
} from './settings-manifest.ts'
import {testContext, writeFiles} from './testing.ts'

import type {TestContext} from './testing.ts'

const SCRIPT_RUN = 'bin/generate-settings-manifest'

function withTools(ctx: TestContext): string {
  const tools = join(ctx.root, 'tools')
  ctx.env.CIVIFORM_TOOLS_DIR = tools
  mkdirSync(tools)
  chmodSync(tools, 0o755)
  return tools
}

describe('generateSettingsManifest', () => {
  test('generates natively with the cached jinja venv', async () => {
    const ctx = testContext()
    const tools = withTools(ctx)
    writeFiles(tools, {[`${JINJA_VENV}/.installed`]: ''})

    assert.equal(await generateSettingsManifest(ctx), 0)

    const run = ctx.runner.calls.at(-1)
    assert.equal(
      run?.line,
      `${tools}/${JINJA_VENV}/bin/python env-var-docs/parser-package/src/env_var_docs/settings_manifest.py`,
    )
    assert.equal(run?.opts.env?.LOCAL_OUTPUT, 'false')
    assert.equal(
      run?.opts.env?.PYTHONPATH,
      join(ctx.root, 'env-var-docs/parser-package/src'),
    )
  })

  test('builds the venv on first use', async () => {
    const ctx = testContext()
    const tools = withTools(ctx)
    ctx.runner.on('python3 -m venv', () => {
      mkdirSync(join(tools, JINJA_VENV))
      return {}
    })

    let requirements = ''
    ctx.runner.on(/bin\/pip install/, (call) => {
      requirements = readFileSync(call.args.at(-1) ?? '', 'utf8')
      return {}
    })

    assert.equal(await generateSettingsManifest(ctx), 0)
    assert.deepEqual(ctx.runner.lineList().slice(0, 3), [
      'python3 -c import sys; sys.exit(sys.version_info < (3, 11))',
      `python3 -m venv ${tools}/${JINJA_VENV}`,
      `${tools}/${JINJA_VENV}/bin/pip install -q --disable-pip-version-check --require-hashes --only-binary=:all: -r ${tools}/${JINJA_VENV}.requirements.${process.pid}.txt`,
    ])
    assert.equal(requirements, JINJA_REQUIREMENTS)
  })

  test('every package, MarkupSafe included, is pinned with hashes', () => {
    const lines = JINJA_REQUIREMENTS.trim().split('\n')

    assert.deepEqual(
      lines.map((line) => line.split(' ')[0]),
      ['jinja2==3.1.6', 'markupsafe==3.0.3'],
    )
    for (const line of lines) {
      assert.match(line, /^\S+==\S+( --hash=sha256:[0-9a-f]{64})+$/)
    }
  })

  test('a Python too old for the hashed wheels falls back to the script', async () => {
    const ctx = testContext()
    withTools(ctx)
    ctx.runner.on('python3 -c', {code: 1})

    assert.equal(await generateSettingsManifest(ctx), 0)
    assert.ok(
      !ctx.runner.lineList().some((line) => line.includes('pip install')),
    )
    assert.equal(ctx.runner.lineList().at(-1), SCRIPT_RUN)
  })

  test('without python3 the script regenerates, forced with CI=true', async () => {
    const ctx = testContext()
    ctx.runner.missing.add('python3')
    ctx.runner.on(SCRIPT_RUN, {code: 3})

    assert.equal(await generateSettingsManifest(ctx), 3)
    const run = ctx.runner.calls.at(-1)
    assert.equal(run?.line, SCRIPT_RUN)
    assert.equal(run?.opts.env?.CI, 'true')
  })
})
