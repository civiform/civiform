// Reading a reply from the person at the terminal.

import {createInterface} from 'node:readline'

import type {Context} from './context.ts'

// One line from stdin, like `read -r`. Undefined at end of input. The
// prompt goes to stderr, and only when stdin is a terminal (like read -p).
export function readLine(
  ctx: Context,
  prompt: string,
): Promise<string | undefined> {
  return new Promise((resolve) => {
    if (ctx.tty.stdin) {
      process.stderr.write(prompt)
    }

    const reader = createInterface({input: process.stdin})
    let answered = false

    reader.once('line', (line) => {
      answered = true
      reader.close()
      resolve(line)
    })
    reader.once('close', () => {
      if (!answered) {
        resolve(undefined)
      }
    })
  })
}
