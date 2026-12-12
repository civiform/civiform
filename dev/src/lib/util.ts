// Small helpers shared by many commands.

import {createHash} from 'node:crypto'
import {
  existsSync,
  mkdirSync,
  readdirSync,
  readFileSync,
  renameSync,
  rmSync,
  statSync,
  writeFileSync,
} from 'node:fs'
import {dirname, join} from 'node:path'

import type {Env} from './context.ts'

// "1" or "true", the way the scripts read boolean environment variables.
export function isTrue(value: string | undefined): boolean {
  return value === '1' || value === 'true'
}

// Bash's ${VAR:-default}: the default when unset or empty.
export function orDefault(value: string | undefined, fallback: string): string {
  return value === undefined || value === '' ? fallback : value
}

export function cacheHome(env: Env): string {
  return orDefault(env.XDG_CACHE_HOME, join(env.HOME ?? '', '.cache'))
}

export function sha256(data: string | Uint8Array): string {
  return createHash('sha256').update(data).digest('hex')
}

export function sha256File(path: string): string {
  return sha256(readFileSync(path))
}

// The sha256 of the concatenated contents of files, like `cat files |
// sha256sum`, cut to length hex characters.
export function hashFiles(paths: string[], length = 16): string {
  const hash = createHash('sha256')

  for (const path of paths) {
    hash.update(readFileSync(path))
  }

  return hash.digest('hex').slice(0, length)
}

// A content hash of build inputs: each file's path relative to root and its
// contents, both length-prefixed so a rename or a byte moving between files
// changes the hash, plus options (like a sourcemap mode) that change what
// gets built from them. Cut to length hex characters.
export function hashInputs(
  root: string,
  files: string[],
  options: Record<string, string> = {},
  length = 16,
): string {
  const hash = createHash('sha256')
  const field = (text: string) => `${Buffer.byteLength(text)}:${text}`

  for (const [name, value] of Object.entries(options).sort(([a], [b]) =>
    compareBytes(a, b),
  )) {
    hash.update(`option ${field(name)}${field(value)}\n`)
  }

  for (const file of files) {
    const data = readFileSync(join(root, file))
    hash.update(`file ${field(file)}${data.length}:`)
    hash.update(data)
  }

  return hash.digest('hex').slice(0, length)
}

// Every regular file under dirs (not following symlinks), sorted bytewise
// like `find dirs -type f | LC_ALL=C sort`. Paths are joined onto each dir as
// given, so relative dirs give relative paths.
export function listFiles(dirs: string[], base = ''): string[] {
  const files: string[] = []

  const walk = (dir: string): void => {
    let entries
    try {
      entries = readdirSync(join(base, dir), {withFileTypes: true})
    } catch {
      return
    }

    for (const entry of entries) {
      const path = join(dir, entry.name)
      if (entry.isDirectory()) {
        walk(path)
      } else if (entry.isFile()) {
        files.push(path)
      }
    }
  }

  for (const dir of dirs) {
    walk(dir)
  }

  return files.sort(compareBytes)
}

export function compareBytes(a: string, b: string): number {
  return Buffer.compare(Buffer.from(a), Buffer.from(b))
}

// Writes a file through a temp file and a rename, so readers never see a
// partial file.
export function writeAtomic(path: string, content: string): void {
  mkdirSync(dirname(path), {recursive: true})
  const tmp = `${path}.tmp.${process.pid}`
  writeFileSync(tmp, content)
  renameSync(tmp, path)
}

export function readText(path: string): string | undefined {
  try {
    return readFileSync(path, 'utf8')
  } catch {
    return undefined
  }
}

export function removeQuietly(path: string): void {
  rmSync(path, {recursive: true, force: true})
}

export function isDirectory(path: string): boolean {
  try {
    return statSync(path).isDirectory()
  } catch {
    return false
  }
}

// Whether a checkout at path is gone: true only when the path doesn't exist
// (ENOENT). Any other failure to stat it (no permission, an unmounted
// network share, an I/O error) is not proof, and comes back as the error
// code so callers keep what the checkout owns and say why.
export function checkoutGone(path: string): boolean | string {
  try {
    statSync(path)
    return false
  } catch (error) {
    const code = (error as NodeJS.ErrnoException).code ?? 'unknown error'
    return code === 'ENOENT' ? true : code
  }
}

export function fileExists(path: string): boolean {
  return existsSync(path)
}

// True if a is newer than b, like bash's [[ a -nt b ]]: a exists and b
// doesn't, or a's mtime is later.
export function newerThan(a: string, b: string): boolean {
  let aTime: number

  try {
    aTime = statSync(a).mtimeMs
  } catch {
    return false
  }

  try {
    return aTime > statSync(b).mtimeMs
  } catch {
    return true
  }
}

// The leading integer of a version string: "v24.1.0" -> 24, "12.2.3" -> 12.
export function majorVersion(version: string): number | undefined {
  const match = /^v?(\d+)/.exec(version.trim())
  return match ? Number(match[1]) : undefined
}

// Splits command output into non-empty lines.
export function nonEmptyLines(text: string): string[] {
  return text.split('\n').filter((line) => line !== '')
}

// Removes ANSI escape sequences, like sed 's/\x1b\[[0-9;]*[A-Za-z]//g'.
export function stripAnsi(text: string): string {
  // eslint-disable-next-line no-control-regex
  return text.replace(/\x1b\[[0-9;]*[A-Za-z]/g, '')
}
