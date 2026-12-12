import assert from 'node:assert/strict'
import {describe, test} from 'node:test'

import {getopts} from './getopts.ts'

describe('getopts', () => {
  test('parses clusters and stops at the first operand', () => {
    assert.deepEqual(getopts('ntvd:h', ['-nt', 'file', '-v'], 'bin/check'), {
      events: [{flag: 'n'}, {flag: 't'}],
      rest: ['file', '-v'],
    })
  })

  test('takes an option argument inline or from the next word', () => {
    assert.deepEqual(getopts('d:', ['-dmain', '-d', 'HEAD^'], 'x').events, [
      {flag: 'd', value: 'main'},
      {flag: 'd', value: 'HEAD^'},
    ])
  })

  test('an argument may look like a flag', () => {
    assert.deepEqual(getopts('d:n', ['-d', '-n'], 'x'), {
      events: [{flag: 'd', value: '-n'}],
      rest: [],
    })
  })

  test('reports unknown options and missing arguments the way bash does', () => {
    assert.deepEqual(getopts('d:', ['-z', '-d'], 'bin/check').events, [
      {flag: '?', message: 'bin/check: illegal option -- z'},
      {flag: '?', message: 'bin/check: option requires an argument -- d'},
    ])
  })

  test('-- ends options and a lone - is an operand', () => {
    assert.deepEqual(getopts('n', ['--', '-n'], 'x').rest, ['-n'])
    assert.deepEqual(getopts('n', ['-', '-n'], 'x').rest, ['-', '-n'])
  })
})
