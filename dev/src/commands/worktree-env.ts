// bin/worktree-env: print this worktree's ports, URLs and database names.

import {fail} from '../lib/context.ts'
import {headerHelp} from '../lib/help-text.ts'
import {readText} from '../lib/util.ts'
import {
  loadEnv,
  parseSlots,
  pruneRegistry,
  slotsFile,
  WORKTREE_VARS,
} from '../lib/worktree.ts'

import type {Command, Env} from '../lib/context.ts'

// A shell word that is exactly text: single quotes, with each ' written as
// '\''. Nothing inside single quotes is expanded, so a worktree path with
// $(...), backticks or quotes can't run anything when the lines are eval'd.
export function shellQuote(text: string): string {
  return `'${text.replaceAll("'", "'\\''")}'`
}

export function exportLines(env: Env): string {
  return WORKTREE_VARS.map(
    (name) => `export ${name}=${shellQuote(env[name] ?? '')}`,
  ).join('\n')
}

export function summary(env: Env): string {
  const v = (name: string) => env[name] ?? ''

  return `Worktree: ${v('CIVIFORM_WORKTREE_ROOT')}
Slot:     ${v('CIVIFORM_WORKTREE_SLOT')} (id: ${v('CIVIFORM_WORKTREE_ID')})

Dev server:
  App URL:        ${v('CIVIFORM_DEV_URL')}
  Vite dev URL:   ${v('BUNDLER_DEV_SERVER_URL')}
  Debug / JMX:    ${v('CIVIFORM_DEV_DEBUG_PORT')} / ${v('CIVIFORM_DEV_JMX_PORT')}
  Database:       ${v('CIVIFORM_DEV_DB_NAME')} (shared Postgres on 127.0.0.1:${v('CIVIFORM_SHARED_PG_PORT')})
  Docker ports:   oidc=${v('CIVIFORM_DEV_OIDC_PORT')} localstack=${v('CIVIFORM_DEV_LOCALSTACK_PORT')} azurite=${v('CIVIFORM_DEV_AZURITE_PORT')}

Browser tests:
  App URL:        ${v('CIVIFORM_BROWSER_TEST_URL')}
  Debug port:     ${v('CIVIFORM_BROWSER_TEST_DEBUG_PORT')}
  Database:       ${v('CIVIFORM_BROWSER_TEST_DB_NAME')} (shared Postgres on 127.0.0.1:${v('CIVIFORM_SHARED_PG_PORT')})
  Docker ports:   localstack=${v('CIVIFORM_BROWSER_TEST_LOCALSTACK_PORT')} azurite=${v('CIVIFORM_BROWSER_TEST_AZURITE_PORT')} oidc=${v('CIVIFORM_BROWSER_TEST_OIDC_PORT')}

Unit tests:
  DB prefix:      ${v('CIVIFORM_UNIT_TEST_DB_PREFIX')}_<fork> (shared Postgres on 127.0.0.1:${v('CIVIFORM_SHARED_PG_PORT')})
  Docker ports:   http=${v('CIVIFORM_TEST_HTTP_HOST_PORT')} debug=${v('CIVIFORM_TEST_DEBUG_HOST_PORT')}

Shared services (across all worktrees):
  Postgres:       127.0.0.1:${v('CIVIFORM_SHARED_PG_PORT')}
  dev-oidc:       http://dev-oidc:${v('CIVIFORM_SHARED_OIDC_PORT')} (127.0.0.1:${v('CIVIFORM_SHARED_OIDC_PORT')})
  mock-services:  http://mock-web-services:${v('CIVIFORM_SHARED_MOCK_PORT')} (127.0.0.1:${v('CIVIFORM_SHARED_MOCK_PORT')})
  Localstack:     http://localhost.localstack.cloud:${v('CIVIFORM_SHARED_LOCALSTACK_PORT')} (127.0.0.1:${v('CIVIFORM_SHARED_LOCALSTACK_PORT')})`
}

// printf '%-6s %s\n' SLOT PATH, then one row per registered worktree.
export function slotTable(text: string): string {
  const rows = parseSlots(text).map(
    (entry) => `${String(entry.slot).padEnd(6)} ${entry.path}`,
  )
  return [`${'SLOT'.padEnd(6)} PATH`, ...rows].join('\n')
}

export const worktreeEnvCommand: Command = async (ctx, args) => {
  await loadEnv(ctx)

  const option = args[0] ?? ''

  switch (option) {
    case '--help':
    case '-h':
      ctx.out.log(headerHelp(ctx.repoRoot, 'worktree-env'))
      return 0

    case '--prune':
      await pruneRegistry(ctx)
      ctx.out.log(`Pruned stale worktrees from ${slotsFile(ctx.env)}`)
      return 0

    case '--all': {
      await pruneRegistry(ctx)

      const text = readText(slotsFile(ctx.env)) ?? ''
      if (text === '') {
        ctx.out.log('No worktrees registered.')
        return 0
      }

      ctx.out.log(slotTable(text))
      return 0
    }

    case '--export':
      ctx.out.log(exportLines(ctx.env))
      return 0

    case '':
      ctx.out.log(summary(ctx.env))
      return 0

    default:
      fail(ctx, `Unknown option: ${option}. See bin/worktree-env --help`)
  }
}
