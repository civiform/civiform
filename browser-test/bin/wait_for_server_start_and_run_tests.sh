#!/usr/bin/env bash

set -euo pipefail

START_TIME=$(date +%s)
DEADLINE=$(($START_TIME + 500))

# Allow callers to override BASE_URL if they want (e.g. for run-browser-tests-local).
# Defaults civiform:9000 when running from within docker.
export BASE_URL="${BASE_URL:-http://civiform:9000}"

export TEST_USER_AUTH_STRATEGY="${TEST_USER_AUTH_STRATEGY:-fake-oidc}"
export TEST_USER_LOGIN="${TEST_USER_LOGIN:-testuser}"
export TEST_USER_PASSWORD="${TEST_USER_PASSWORD:-anotsecretpassword}"
# The display name returned by test_oidc_provider.js is <username>@example.com.
export TEST_USER_DISPLAY_NAME="${TEST_USER_DISPLAY_NAME:-testuser@example.com}"

if ! node -v >/dev/null 2>&1; then
  echo "You must have node installed locally to run this command. Go to https://nodejs.org/en/download/package-manager/ for installation instructions." >&2
  exit 1
fi

# Sanity check that this script was called from within browser-test directory.
# This is done by checking whether the current directory looks like browser-test:
# it should contain the image_snapshots subdirectory.
if [[ ! -d "image_snapshots" ]]; then
  echo "$(basename "$0") must be run from within browser-test directory." >&2
  exit 1
fi

# Only run `npm ci` when package.json / package-lock.json differ from the
# packages already installed in node_modules (which live in the image or volume).
readonly LOCKFILE_CHECKSUM_FILE="node_modules/.package-files.sha256"
package_files_checksum="$(node bin/package_checksum.mjs)"

if [[ "${FORCE_NPM_CI:-}" == "1" || "$(cat "${LOCKFILE_CHECKSUM_FILE}" 2>/dev/null || true)" != "${package_files_checksum}" ]]; then
  if [[ "${FORCE_NPM_CI:-}" != "1" && -f "node_modules/.package-lock.json" ]] && node -e '
    const fs = require("fs");
    const a = JSON.parse(fs.readFileSync("package-lock.json", "utf8")).packages || {};
    const b = JSON.parse(fs.readFileSync("node_modules/.package-lock.json", "utf8")).packages || {};
    const ok =
      Object.keys(a).every(k => !k || a[k].optional || (b[k] && b[k].version === a[k].version && b[k].integrity === a[k].integrity)) &&
      Object.keys(b).every(k => !k || (a[k] && b[k].version === a[k].version && b[k].integrity === a[k].integrity));
    process.exit(ok ? 0 : 1);
  '; then
    echo "${package_files_checksum}" >"${LOCKFILE_CHECKSUM_FILE}"
  else
    npm ci --no-audit --no-fund --quiet
    echo "${package_files_checksum}" >"${LOCKFILE_CHECKSUM_FILE}"
  fi
fi

# Only install Playwright Chromium (and its apt dependencies) when the expected
# browser binary is missing from the container or host cache.
if [[ "${FORCE_PLAYWRIGHT_INSTALL:-}" == "1" ]] || ! node -e '
  const fs = require("fs");
  const {chromium} = require("@playwright/test");
  process.exit(fs.existsSync(chromium.executablePath()) ? 0 : 1);
' 2>/dev/null; then
  npx playwright install --with-deps chromium
fi

if ! curl --output /dev/null --silent --head --fail --max-time 2 "${BASE_URL}"; then
  echo "Waiting for server at ${BASE_URL}..."

  until curl --output /dev/null --silent --head --fail --max-time 2 "${BASE_URL}"; do
    if (($(date +%s) > "${DEADLINE}")); then
      echo "Deadline exceeded waiting for server start at ${BASE_URL}" >&2
      exit 1
    fi
    sleep 1
  done

  echo "Detected server start"
fi

# Balance shards by expected test duration instead of by test count. Replaces
# --shard=N/M with a --test-list file for that shard (see bin/shard_tests.mjs).
# Without shard-durations.json, every shard uses Playwright's own sharding.
# If the list can't be built, fail this shard instead of falling back: one
# shard on Playwright's split while the others use the balanced lists would
# run some tests twice and skip others without any test failing.
args=()
shard=""
for arg in "$@"; do
  if [[ "${arg}" =~ ^--shard=([0-9]+/[0-9]+)$ && -f shard-durations.json ]]; then
    shard="${BASH_REMATCH[1]}"
  else
    args+=("${arg}")
  fi
done

if [[ -n "${shard}" ]]; then
  shard_list_file="$(mktemp)"
  if ! node bin/shard_tests.mjs "${shard}" "${shard_list_file}" ${args[@]+"${args[@]}"}; then
    echo "Could not build the duration-balanced test list for shard ${shard}." >&2
    echo "To turn balancing off, delete browser-test/shard-durations.json." >&2
    exit 1
  fi
  args+=("--test-list=${shard_list_file}")
fi

if [[ "${NO_COLOR:-}" == "1" ]]; then
  unset FORCE_COLOR
fi

exec ./node_modules/.bin/playwright test ${args[@]+"${args[@]}"}
