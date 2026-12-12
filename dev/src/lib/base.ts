// What bin/lib.sh did for every script that sourced it: default compose
// project and network names, and SBT_VERSION from the build.

import {basename, join} from 'node:path'

import {orDefault, readText} from './util.ts'

import type {Context} from './context.ts'

export function sbtVersion(root: string): string {
  const properties =
    readText(join(root, 'server/project/build.properties')) ?? ''
  const line = properties
    .split('\n')
    .find((text) => text.includes('sbt.version'))
  return line ? line.replace(/^sbt\.version=/, '').trim() : ''
}

export function applyLibDefaults(ctx: Context): void {
  // Control the name that `docker compose` prepends resources with.
  ctx.env.COMPOSE_PROJECT_NAME = orDefault(
    ctx.env.COMPOSE_PROJECT_NAME,
    basename(ctx.root),
  )
  ctx.env.DOCKER_NETWORK_NAME = orDefault(
    ctx.env.DOCKER_NETWORK_NAME,
    `${ctx.env.COMPOSE_PROJECT_NAME}_default`,
  )
  ctx.env.SBT_VERSION = sbtVersion(ctx.repoRoot)
}
