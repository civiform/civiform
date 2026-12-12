// A bash getopts work-alike, for the scripts that parsed flags with it:
// short options only, clusters like -nt, option arguments as -dVALUE or
// -d VALUE, and parsing stops at the first non-option or after "--".

export type GetoptsEvent =
  | {flag: string; value?: string}
  // An unknown option or a missing argument. bash prints message to stderr
  // when the loop reaches it and sets the flag to "?".
  | {flag: '?'; message: string}

export type GetoptsResult = {events: GetoptsEvent[]; rest: string[]}

// spec is the getopts optstring, e.g. "ntvd:h". name is how bash names the
// script in error messages ($0, e.g. "bin/check").
export function getopts(
  spec: string,
  args: string[],
  name: string,
): GetoptsResult {
  const events: GetoptsEvent[] = []
  let index = 0

  while (index < args.length) {
    const arg = args[index] ?? ''

    if (arg === '--') {
      index++
      break
    }

    if (!arg.startsWith('-') || arg === '-') {
      break
    }

    index++

    for (let position = 1; position < arg.length; position++) {
      const flag = arg[position] ?? ''
      const at = spec.indexOf(flag)

      if (flag === ':' || at < 0) {
        events.push({flag: '?', message: `${name}: illegal option -- ${flag}`})
        continue
      }

      if (spec[at + 1] !== ':') {
        events.push({flag})
        continue
      }

      const inline = arg.slice(position + 1)
      if (inline) {
        events.push({flag, value: inline})
      } else if (index < args.length) {
        events.push({flag, value: args[index]})
        index++
      } else {
        events.push({
          flag: '?',
          message: `${name}: option requires an argument -- ${flag}`,
        })
      }

      break
    }
  }

  return {events, rest: args.slice(index)}
}
