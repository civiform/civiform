// Help text that lives in the comment header of a bin/ shim. Several scripts
// printed their --help with sed over their own header; these helpers do the
// same over the shim, so the header stays the one place the text is written.

import {readFileSync} from 'node:fs'
import {join} from 'node:path'

export function shimLines(root: string, bin: string): string[] {
  return readFileSync(join(root, 'bin', bin), 'utf8').split('\n')
}

// Like `sed -n 'START,/END/s/PATTERN//p'`: from 1-based line start through
// the next line matching end, prints each line where pattern matches, with
// the match removed.
export function sedRange(
  lines: string[],
  start: number,
  end: RegExp,
  pattern: RegExp,
): string[] {
  const out: string[] = []

  for (let index = start - 1; index < lines.length; index++) {
    const line = lines[index] ?? ''

    if (pattern.test(line)) {
      out.push(line.replace(pattern, ''))
    }

    if (index > start - 1 && end.test(line)) {
      break
    }
  }

  return out
}

// `sed -n '3,/^$/s/^# \(DOC: \)\?//p'`: the header from line 3 to the first
// blank line, with "# " and "# DOC: " prefixes removed and bare "#" lines
// dropped.
export function headerHelp(root: string, bin: string): string {
  return sedRange(shimLines(root, bin), 3, /^$/, /^# (DOC: )?/).join('\n')
}

// `sed -n '3,/^$/s/^# \{0,1\}//p'`: the same range, keeping "DOC: " and
// printing bare "#" lines as blank lines.
export function rawHeaderHelp(root: string, bin: string): string {
  return sedRange(shimLines(root, bin), 3, /^$/, /^# ?/).join('\n')
}

// The DOC lines of a bin/ file, without the "# DOC: " prefix, the way
// bin/help reads them (grep "^# DOC:" | sed "s/^# DOC: //").
export function docLines(text: string): string[] {
  return text
    .split('\n')
    .filter((line) => line.startsWith('# DOC:'))
    .map((line) => line.replace(/^# DOC: /, ''))
}
