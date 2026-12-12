// Prints the sha256 of package.json and package-lock.json in the current
// directory, concatenated (the same digest as
// `cat package.json package-lock.json | sha256sum`). Node instead of
// sha256sum, which stock macOS doesn't have.

import {createHash} from 'node:crypto'
import {readFileSync} from 'node:fs'

const hash = createHash('sha256')

for (const file of ['package.json', 'package-lock.json']) {
  hash.update(readFileSync(file))
}

process.stdout.write(`${hash.digest('hex')}\n`)
