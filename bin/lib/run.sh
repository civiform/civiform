#! /usr/bin/env bash

# Runs a command of the Node CLI in dev/. The main dev and test loop
# commands (bin/check, bin/test-fast, bin/run-dev, ...) are shims that exec
# this with their own path under bin/, e.g.
#   exec "$(dirname "$0")/lib/run.sh" check "$@"
# The other bin/ scripts are bash and don't use it.
# The CLI is TypeScript run by Node's built-in type stripping, so it needs
# Node.js 24 or newer and nothing else: no build step and no npm install.

node_version="$(node --version 2>/dev/null)" || node_version=""
node_major="${node_version#v}"
node_major="${node_major%%.*}"

if [[ ! "${node_major}" =~ ^[0-9]+$ ]] || ((node_major < 24)); then
  if [[ -z "${node_version}" ]]; then
    echo "bin/${1}: needs Node.js 24 or newer, and node isn't on the PATH." >&2
  else
    echo "bin/${1}: needs Node.js 24 or newer, but node on the PATH is ${node_version}." >&2
  fi

  echo "Install it from https://nodejs.org or with a version manager (nvm, fnm, mise)." >&2
  exit 2
fi

exec node --disable-warning=ExperimentalWarning "$(dirname "$0")/../../dev/src/cli.ts" "$@"
