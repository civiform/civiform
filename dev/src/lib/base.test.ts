import assert from 'node:assert/strict'
import {join} from 'node:path'
import {describe, test} from 'node:test'

import {worktreeEnvCommand} from '../commands/worktree-env.ts'
import {applyLibDefaults} from './base.ts'
import {testContext, writeFiles} from './testing.ts'

describe('repo files resolve against the checkout, not the working dir', () => {
  // KEEP_ORIGINAL_PWD=true makes root the caller's directory (say server/);
  // build files and shim headers still come from the checkout.
  function fromSubdirectory() {
    const repo = testContext()
    writeFiles(repo.root, {
      'server/project/build.properties': 'sbt.version=1.11.7\n',
      'bin/worktree-env': '#! /usr/bin/env bash\n\n# DOC: Ports.\n\nexec x\n',
    })

    const ctx = testContext({
      root: join(repo.root, 'server'),
      env: {HOME: repo.env.HOME},
    })
    ctx.repoRoot = repo.root
    return ctx
  }

  test('SBT_VERSION', () => {
    const ctx = fromSubdirectory()
    applyLibDefaults(ctx)

    assert.equal(ctx.env.SBT_VERSION, '1.11.7')
    assert.equal(ctx.env.COMPOSE_PROJECT_NAME, 'server')
  })

  test('--help headers', async () => {
    const ctx = fromSubdirectory()

    assert.equal(await worktreeEnvCommand(ctx, ['--help']), 0)
    assert.deepEqual(ctx.stdout, ['Ports.'])
  })
})
