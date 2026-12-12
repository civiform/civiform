// ESLint formatter used by bin/check: one "path:line:col: message (rule)"
// line per problem, paths relative to the repo root, nothing when clean.
const path = require('path')

module.exports = (results) => {
  const root = path.resolve(__dirname, '..')
  const lines = []

  for (const result of results) {
    const file = path.relative(root, result.filePath)
    for (const m of result.messages) {
      lines.push(
        `${file}:${m.line ?? 0}:${m.column ?? 0}: ${m.message} (${m.ruleId ?? 'eslint'})`,
      )
    }
  }

  return lines.join('\n')
}
