import assert from 'node:assert/strict'
import {readFileSync, statSync, symlinkSync, writeFileSync} from 'node:fs'
import {createServer} from 'node:http'
import {join} from 'node:path'
import {describe, test} from 'node:test'

import {
  NodeRunner,
  linuxStartTimeFrom,
  parseListeningInodes,
  resolveCommand,
} from './runner.ts'
import {testContext} from './testing.ts'

import type {AddressInfo} from 'node:net'

describe('resolveCommand', () => {
  test('maps docker to podman when asked', () => {
    assert.equal(
      resolveCommand('docker', {USE_PODMAN_FOR_CIVIFORM: 'true'}),
      'podman',
    )
    assert.equal(
      resolveCommand('docker', {USE_PODMAN_FOR_CIVIFORM: '1'}),
      'podman',
    )
    assert.equal(resolveCommand('docker', {}), 'docker')
    assert.equal(resolveCommand('git', {USE_PODMAN_FOR_CIVIFORM: '1'}), 'git')
  })
})

describe('NodeRunner', () => {
  const runner = new NodeRunner(process.env)

  test('never signals pid 1 or its group, which would be a broadcast', () => {
    assert.equal(runner.signal(1, 'SIGTERM', true), false)
    assert.equal(runner.signal(1, 'SIGTERM'), false)
    assert.equal(runner.isAlive(1, true), false)
  })

  test('processStartTime is in the past for this process, absent for a dead pid', () => {
    const started = runner.processStartTime(process.pid)

    assert.ok(started !== undefined && started <= Date.now() + 1000)
    assert.ok(started > Date.now() - 24 * 3600 * 1000)
    assert.equal(runner.processStartTime(2 ** 22 + 12345), undefined)
  })

  test('linuxStartTimeFrom reads field 22 after a command name with spaces', () => {
    const fields = Array.from({length: 20}, (_, i) => String(i + 3))
    fields[19] = '12345'
    const stat = `42 (my (odd) cmd) ${fields.join(' ')} 99 100`

    assert.equal(
      linuxStartTimeFrom(stat, 'cpu 1 2\nbtime 1700000000\n'),
      1_700_000_000_000 + 123_450,
    )
    assert.equal(linuxStartTimeFrom(stat, 'no boot time'), undefined)
  })

  test('capture collects stdout, stderr and the exit code', async () => {
    const result = await runner.capture('sh', [
      '-c',
      'echo out; echo err >&2; exit 3',
    ])

    assert.equal(result.code, 3)
    assert.equal(result.stdout, 'out\n')
    assert.equal(result.stderr, 'err\n')
  })

  test('capture feeds input', async () => {
    assert.equal(
      (await runner.capture('cat', [], {input: 'hello'})).stdout,
      'hello',
    )
  })

  test('a missing command exits 127', async () => {
    assert.equal((await runner.capture('no-such-command-xyz', [])).code, 127)
  })

  test('run can send output to a file and merge stderr', async () => {
    const {root} = testContext()
    const file = join(root, 'out.log')

    const code = await runner.run('sh', ['-c', 'echo a; echo b >&2'], {
      stdout: {file},
      stderr: 'merge',
      stdin: 'ignore',
    })

    assert.equal(code, 0)
    assert.equal(readFileSync(file, 'utf8'), 'a\nb\n')
  })

  test('lines splits merged output', async () => {
    const seen: string[] = []
    const code = await runner.lines(
      'sh',
      ['-c', 'printf "one\\ntwo"; echo three >&2'],
      (line) => seen.push(line),
    )

    assert.equal(code, 0)
    assert.deepEqual(seen.sort(), ['one', 'three', 'two'])
  })

  test('spawnDetached starts its own process group', async () => {
    const {root} = testContext()
    const pid = runner.spawnDetached('sleep', ['30'], {
      logFile: join(root, 'log'),
    })

    assert.ok(runner.isAlive(pid))
    assert.ok(runner.isAlive(pid, true))
    assert.ok(runner.signal(pid, 'SIGTERM', true))

    for (let i = 0; i < 50 && runner.isAlive(pid); i++) {
      await runner.sleep(20)
    }

    assert.equal(runner.isAlive(pid), false)
  })

  test('never signals pid 0 or negative pids', () => {
    assert.equal(runner.signal(0, 'SIGTERM'), false)
    assert.equal(runner.isAlive(-1), false)
  })

  test('which finds commands on PATH but not directories', () => {
    assert.ok(runner.which('sh'))
    assert.equal(runner.which('no-such-command-xyz'), undefined)
    assert.equal(new NodeRunner({PATH: '/'}).which('usr'), undefined)
  })

  test('http keeps redirects and reports closed ports as undefined', async () => {
    const server = createServer((req, res) => {
      res.writeHead(req.url === '/go' ? 303 : 200, {Location: '/'}).end('body')
    })
    await new Promise<void>((done) => server.listen(0, '127.0.0.1', done))
    const {port} = server.address() as AddressInfo

    try {
      assert.equal(
        (await runner.http(`http://127.0.0.1:${port}/go`))?.status,
        303,
      )
      assert.equal(
        (await runner.http(`http://127.0.0.1:${port}/`))?.body,
        'body',
      )
    } finally {
      server.close()
    }

    assert.equal(
      await runner.http(`http://127.0.0.1:${port}/`, {timeoutMs: 500}),
      undefined,
    )
  })
})

describe('listening sockets', () => {
  test('parseListeningInodes keeps LISTEN sockets on the port', () => {
    const table = [
      '  sl  local_address rem_address   st tx_queue rx_queue tr tm->when retrnsmt   uid  timeout inode',
      '   0: 0100007F:2328 00000000:0000 0A 00000000:00000000 00:00000000 00000000  1000        0 111 1',
      '   1: 0100007F:2328 0100007F:9C40 01 00000000:00000000 00:00000000 00000000  1000        0 222 1',
      '   2: 0100007F:270F 00000000:0000 0A 00000000:00000000 00:00000000 00000000  1000        0 333 1',
    ].join('\n')

    assert.deepEqual(parseListeningInodes(table, 9000), ['111'])
    assert.deepEqual(parseListeningInodes(table, 9999), ['333'])
  })

  test(
    "listensOn tells this process's listener from another one",
    {skip: process.platform !== 'linux' && 'reads /proc'},
    async () => {
      const runner = new NodeRunner(process.env)
      const server = createServer()
      await new Promise<void>((done) => server.listen(0, '127.0.0.1', done))
      const {port} = server.address() as AddressInfo

      try {
        assert.equal(runner.listensOn(process.pid, port), true)
        assert.equal(runner.listensOn(process.pid, port + 1), false)
      } finally {
        server.close()
      }
    },
  )
})

describe('NodeRunner.download', () => {
  const runner = new NodeRunner(process.env)

  async function serve(statuses: number[]) {
    let requests = 0
    const server = createServer((_req, res) => {
      const status = statuses[Math.min(requests, statuses.length - 1)] ?? 200
      requests++
      res.writeHead(status).end(`body ${status}`)
    })
    await new Promise<void>((done) => server.listen(0, '127.0.0.1', done))
    const {port} = server.address() as AddressInfo
    return {
      url: `http://127.0.0.1:${port}/tool`,
      requests: () => requests,
      close: () => server.close(),
    }
  }

  test('keeps the body of a client error and reports failure without retrying', async () => {
    const {root} = testContext()
    const dest = join(root, 'out')
    const server = await serve([403])

    try {
      assert.equal(await runner.download(server.url, dest), false)
      assert.equal(readFileSync(dest, 'utf8'), 'body 403')
      assert.equal(server.requests(), 1)
    } finally {
      server.close()
    }
  })

  test('never writes through a planted symlink or over an existing file', async () => {
    const {root} = testContext()
    const victim = join(root, 'victim')
    writeFileSync(victim, 'precious')
    const dest = join(root, 'out.zip')
    symlinkSync(victim, dest)
    const existing = join(root, 'existing')
    writeFileSync(existing, 'old')
    const server = await serve([200])

    try {
      assert.equal(await runner.download(server.url, dest), false)
      assert.equal(readFileSync(victim, 'utf8'), 'precious')
      assert.equal(await runner.download(server.url, existing), false)
      assert.equal(readFileSync(existing, 'utf8'), 'old')
    } finally {
      server.close()
    }
  })

  test('a new download is private to this user', async () => {
    const {root} = testContext()
    const dest = join(root, 'out')
    const server = await serve([200])

    try {
      assert.equal(await runner.download(server.url, dest), true)
      assert.equal(statSync(dest).mode & 0o777, 0o600)
    } finally {
      server.close()
    }
  })

  test('retries a server error and keeps the good body', async () => {
    const {root} = testContext()
    const dest = join(root, 'out')
    const server = await serve([503, 200])

    try {
      assert.equal(await runner.download(server.url, dest), true)
      assert.equal(readFileSync(dest, 'utf8'), 'body 200')
      assert.equal(server.requests(), 2)
    } finally {
      server.close()
    }
  })
})
