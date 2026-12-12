import assert from 'node:assert/strict'
import {spawnSync} from 'node:child_process'
import {EventEmitter} from 'node:events'
import {dirname, resolve} from 'node:path'
import {describe, test} from 'node:test'
import {fileURLToPath} from 'node:url'

import {exitOnBrokenPipe} from './pipes.ts'

const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), '../../..')

describe('exitOnBrokenPipe', () => {
  test('exits 0 on EPIPE', () => {
    const stream = new EventEmitter()
    const codes: number[] = []
    exitOnBrokenPipe(stream, (code) => codes.push(code))

    stream.emit(
      'error',
      Object.assign(new Error('write EPIPE'), {code: 'EPIPE'}),
    )
    assert.deepEqual(codes, [0])
  })

  test('other errors still throw', () => {
    const stream = new EventEmitter()
    exitOnBrokenPipe(stream, () => assert.fail('should not exit'))

    assert.throws(
      () =>
        stream.emit('error', Object.assign(new Error('nope'), {code: 'EIO'})),
      /nope/,
    )
  })

  test('bin/sbt-native --help | head exits cleanly with no stack trace', () => {
    // Without the handler this printed "Error: write EPIPE" on most runs.
    const script =
      'for i in 1 2 3 4 5; do bin/sbt-native --help | head -n 1 >/dev/null; echo "status=${PIPESTATUS[0]}"; done'
    const result = spawnSync('/bin/bash', ['-c', script], {
      cwd: ROOT,
      encoding: 'utf8',
    })

    assert.equal(result.stdout, 'status=0\n'.repeat(5))
    assert.equal(result.stderr, '')
  })
})
