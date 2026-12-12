// Docker Compose file sets, compose project naming, and docker argument
// builders (what bin/lib/docker.sh had).

import {basename} from 'node:path'

import {Exit} from './context.ts'
import {loadEnv, shortHash, slotPort, wt} from './worktree.ts'

import type {Context, Tty} from './context.ts'

export const COMPOSE_FILES = {
  base: ['docker-compose.yml'],
  dev: ['docker-compose.yml', 'docker-compose.dev.yml'],
  devKeycloak: [
    'docker-compose.yml',
    'docker-compose.keycloak.yml',
    'docker-compose.dev.yml',
  ],
  devWithProd: [
    'docker-compose.yml',
    'docker-compose.dev.yml',
    'docker-compose.prod-dev.yml',
  ],
  unitTest: ['test-support/unit-test-docker-compose.yml'],
  unitTestDev: [
    'test-support/unit-test-docker-compose.yml',
    'test-support/unit-test-docker-compose.dev.yml',
  ],
  browserTest: ['docker-compose.yml', 'browser-test/browser-test-compose.yml'],
  browserTestDev: [
    'docker-compose.yml',
    'browser-test/browser-test-compose.yml',
    'browser-test/browser-test-compose.dev.yml',
  ],
  browserTestDevLocal: [
    'docker-compose.yml',
    'browser-test/browser-test-compose.yml',
    'browser-test/browser-test-compose.dev.yml',
    'browser-test/browser-test-compose.dev_local.yml',
  ],
  envVarDocs: ['env-var-docs/docker-compose.env-var-docs.yml'],
} as const

export type ComposeSet = keyof typeof COMPOSE_FILES

// The docker arguments for `docker compose -f a -f b ...args`.
export function composeArgs(set: ComposeSet, args: string[]): string[] {
  return [
    'compose',
    ...COMPOSE_FILES[set].flatMap((file) => ['-f', file]),
    ...args,
  ]
}

export function compose(
  ctx: Context,
  set: ComposeSet,
  args: string[],
): Promise<number> {
  return ctx.runner.run('docker', composeArgs(set, args), {cwd: ctx.root})
}

// Runs a compose command and fails the command if it fails, like a script
// under set -e.
export async function composeOrFail(
  ctx: Context,
  set: ComposeSet,
  args: string[],
): Promise<void> {
  await checked(compose(ctx, set, args))
}

// Ends the command with a failing exit code, the way set -e would.
export async function checked(result: Promise<number>): Promise<void> {
  const code = await result
  if (code !== 0) {
    throw new Exit(code)
  }
}

// `--progress quiet` when stdout isn't a terminal.
export function progressFlags(tty: Tty): string[] {
  return tty.stdout ? [] : ['--progress', 'quiet']
}

// -it when stdin and stdout are both terminals, -i when only stdin is
// (stdout piped, redirected, or captured by an agent's tool runner, where a
// TTY would add colors and carriage returns), nothing otherwise. Asking for
// a TTY without one fails with "the input device is not a TTY".
export function interactiveFlags(tty: Tty): string[] {
  if (tty.stdin && tty.stdout) {
    return ['-it']
  }

  return tty.stdin ? ['-i'] : []
}

// A compose project base name unique to this checkout: the directory
// basename plus a hash of its path, so two checkouts never share a project
// (and its volumes), whatever their names and slots.
export function projectBaseName(root: string): string {
  return `${sanitizedBasename(root)}-${shortHash(root)}`
}

function sanitizedBasename(root: string): string {
  return basename(root)
    .toLowerCase()
    .replace(/[^a-z0-9_-]/g, '')
}

// Base names this checkout's projects had before they carried a path hash:
// the bare basename (also what the scripts used) and, for slots >= 1,
// basename-s<slot>. Another checkout can produce the same names, so these
// projects are only touched once their containers show they are this
// checkout's (see projectOwnership).
export function legacyProjectBaseNames(root: string, slot: number): string[] {
  const base = sanitizedBasename(root)
  return slot > 0 ? [base, `${base}-s${slot}`] : [base]
}

export type ProjectKind = 'dev' | 'browserTests' | 'unitTests' | 'envVarDocs'

export function projectName(kind: ProjectKind, base: string): string {
  switch (kind) {
    case 'dev':
      return base
    case 'browserTests':
      return `${base}-browser-test`
    case 'unitTests':
      return `${base}-test-support`
    case 'envVarDocs':
      return 'env-var-docs'
  }
}

// Sets COMPOSE_PROJECT_NAME and DOCKER_NETWORK_NAME for a kind of
// environment.
export async function setProjectName(
  ctx: Context,
  kind: ProjectKind,
): Promise<void> {
  let name = 'env-var-docs'

  if (kind !== 'envVarDocs') {
    await loadEnv(ctx)
    name = projectName(kind, projectBaseName(ctx.root))
  }

  ctx.env.COMPOSE_PROJECT_NAME = name
  ctx.env.DOCKER_NETWORK_NAME = `${name}_default`
}

export function project(ctx: Context): string {
  return ctx.env.COMPOSE_PROJECT_NAME ?? ''
}

export function serverContainer(ctx: Context): string {
  return `${project(ctx)}-civiform-1`
}

// The first output line of a command, or '' if it failed. For docker
// inspect -f lookups that the scripts ran as $(... 2>/dev/null || true).
export async function firstLine(
  ctx: Context,
  cmd: string,
  args: string[],
): Promise<string> {
  const result = await ctx.runner.capture(cmd, args)
  if (result.code !== 0) {
    return ''
  }

  return result.stdout.split('\n')[0]?.trim() ?? ''
}

export async function inspect(
  ctx: Context,
  format: string,
  target: string,
): Promise<string> {
  return firstLine(ctx, 'docker', ['inspect', '-f', format, target])
}

export async function containerRunning(
  ctx: Context,
  name: string,
): Promise<boolean> {
  return (await inspect(ctx, '{{.State.Running}}', name)) === 'true'
}

// True if any container (running or not) belongs to the compose project.
export async function projectHasContainers(ctx: Context): Promise<boolean> {
  const result = await ctx.runner.capture('docker', [
    'ps',
    '-aq',
    '--filter',
    `label=com.docker.compose.project=${project(ctx)}`,
  ])

  return result.code === 0 && result.stdout.trim() !== ''
}

export type ProjectOwnership = {
  // 'mine': every container of the project was created by Docker Compose
  // running in this checkout. 'foreign': at least one was created from
  // another directory. 'unknown': the project has no containers to tell.
  owner: 'mine' | 'foreign' | 'unknown'
  containers: {id: string; name: string; workingDir: string}[]
}

function insideRoot(root: string, dir: string): boolean {
  return dir === root || dir.startsWith(`${root}/`)
}

// Whose a compose project is, from the working directory Docker Compose
// records on each container it creates
// (com.docker.compose.project.working_dir). Ends the command if Docker
// can't list containers.
export async function projectOwnership(
  ctx: Context,
  project: string,
): Promise<ProjectOwnership> {
  const result = await ctx.runner.capture('docker', [
    'ps',
    '--all',
    '--format',
    '{{.ID}}\t{{.Names}}\t{{.Label "com.docker.compose.project.working_dir"}}',
    `--filter=label=com.docker.compose.project=${project}`,
  ])

  if (result.code !== 0) {
    ctx.out.error(result.stderr.trimEnd())
    throw new Exit(result.code)
  }

  const containers = result.stdout
    .split('\n')
    .filter((line) => line.trim() !== '')
    .map((line) => {
      const [id = '', name = '', workingDir = ''] = line.split('\t')
      return {id: id.trim(), name: name.trim(), workingDir: workingDir.trim()}
    })

  if (containers.length === 0) {
    return {owner: 'unknown', containers}
  }

  const mine = containers.every((container) =>
    insideRoot(ctx.root, container.workingDir),
  )

  return {owner: mine ? 'mine' : 'foreign', containers}
}

// True if a browser-test runner container mounts this checkout's
// browser-test directory, which is how runnerRunArgs creates it.
export async function runnerIsMine(
  ctx: Context,
  container: string,
): Promise<boolean> {
  const mounts = await ctx.runner.capture('docker', [
    'inspect',
    '-f',
    '{{range .Mounts}}{{.Source}}{{"\\n"}}{{end}}',
    container,
  ])

  return (
    mounts.code === 0 &&
    mounts.stdout
      .split('\n')
      .some((source) => source.trim() === `${ctx.root}/browser-test`)
  )
}

// Picks the host ports for the unit test environment so that a worktree's
// test environment can start while another worktree's is running. A port
// the caller set (any value, the slot default included) is used as given.
// For the ones loadEnv computed from the slot (CIVIFORM_WORKTREE_COMPUTED):
//   * If this project's civiform container exists, reuse the port it was
//     configured with. A different value would make compose recreate the
//     container and kill any sbt running in it.
//   * Otherwise, if another container already publishes the slot's default
//     port, use 0 so Docker picks a free one.
//   * Otherwise, keep the slot default.
export async function setUnitTestHostPorts(ctx: Context): Promise<void> {
  await setUnitTestHostPort(ctx, 'CIVIFORM_TEST_HTTP_HOST_PORT', 9000)
  await setUnitTestHostPort(ctx, 'CIVIFORM_TEST_DEBUG_HOST_PORT', 8459)
}

async function setUnitTestHostPort(
  ctx: Context,
  name: string,
  containerPort: number,
): Promise<void> {
  const defaultHostPort = slotPort(
    name,
    Number(ctx.env.CIVIFORM_WORKTREE_SLOT ?? '0'),
  )
  const value = ctx.env[name]
  const computed = (ctx.env.CIVIFORM_WORKTREE_COMPUTED ?? '').split(' ')

  // The caller's own choice, even the slot default, is used as given.
  if (value && !computed.includes(name)) {
    return
  }

  const configured = await inspect(
    ctx,
    `{{range (index .HostConfig.PortBindings "${containerPort}/tcp")}}{{.HostPort}}{{end}}`,
    serverContainer(ctx),
  )

  if (configured) {
    ctx.env[name] = configured
    return
  }

  const users = await ctx.runner.capture('docker', [
    'ps',
    '-q',
    '--filter',
    `publish=${defaultHostPort}`,
  ])
  if (users.stdout.trim() !== '') {
    ctx.out.log(
      `Host port ${defaultHostPort} is in use by another container, letting Docker pick one for ${name}`,
    )
    ctx.env[name] = '0'
  }
}

// docker exec arguments for sbt in the dev or unit test server container,
// with the debugger on debugPort and JMX on 50000.
export function sbtExecArgs(
  container: string,
  ip: string,
  debugPort: string,
  tty: Tty,
  sbtArgs: string[],
): string[] {
  return [
    'exec',
    ...interactiveFlags(tty),
    container,
    './entrypoint.sh',
    '-jvm-debug',
    `${ip}:${debugPort}`,
    '-Dcom.sun.management.jmxremote',
    '-Dcom.sun.management.jmxremote.port=50000',
    '-Dcom.sun.management.jmxremote.ssl=false',
    '-Dcom.sun.management.jmxremote.authenticate=false',
    '-Dcom.sun.management.jmxremote.rmi.port=50000',
    '-Djava.rmi.server.hostname=0.0.0.0',
    // Run sbt offline so it doesn't download dependencies again.
    '-Dsbt.offline',
    ...sbtArgs,
  ]
}

// Runs sbt inside the already running dev or unit test server container.
export async function serverSbt(
  ctx: Context,
  debugPort: string,
  sbtArgs: string[],
): Promise<number> {
  const container = serverContainer(ctx)
  const ip = await firstLine(ctx, 'docker', [
    'inspect',
    '-f',
    '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}',
    container,
  ])

  return ctx.runner.run(
    'docker',
    sbtExecArgs(container, ip, debugPort, ctx.tty, sbtArgs),
  )
}

// Logs in to Docker Hub with DOCKER_HUB_USERNAME and DOCKER_HUB_ACCESS_TOKEN.
export async function dockerHubLogin(ctx: Context): Promise<void> {
  await checked(
    ctx.runner.run(
      'docker',
      [
        'login',
        '--username',
        ctx.env.DOCKER_HUB_USERNAME ?? '',
        '--password-stdin',
        'docker.io',
      ],
      {
        stdin: {text: `${ctx.env.DOCKER_HUB_ACCESS_TOKEN ?? ''}\n`},
      },
    ),
  )
}

// Starts the civiform-shell container (the "shell" compose profile).
export function startShellContainer(ctx: Context): Promise<void> {
  return composeOrFail(ctx, 'dev', [
    '--profile',
    'shell',
    'up',
    'civiform-shell',
    '--wait',
    '-d',
  ])
}

export function shellCommand(ctx: Context, command: string[]): Promise<number> {
  return compose(ctx, 'dev', [
    '--profile',
    'shell',
    'exec',
    '-it',
    'civiform-shell',
    ...command,
  ])
}

export function stopShellContainer(ctx: Context): Promise<void> {
  return composeOrFail(ctx, 'dev', [
    '--profile',
    'shell',
    'stop',
    'civiform-shell',
  ])
}

// The image of a compose service, read with `docker compose config` (all
// profiles, no interpolation) rather than by parsing YAML.
export async function composeServiceImage(
  ctx: Context,
  file: string,
  service: string,
): Promise<string> {
  const result = await ctx.runner.capture(
    'docker',
    [
      'compose',
      '--profile',
      '*',
      '-f',
      file,
      'config',
      '--no-interpolate',
      '--format',
      'json',
    ],
    {cwd: ctx.root},
  )

  if (result.code !== 0) {
    return ''
  }

  try {
    const config = JSON.parse(result.stdout) as {
      services?: Record<string, {image?: string}>
    }
    return config.services?.[service]?.image ?? ''
  } catch {
    return ''
  }
}

// The Postgres image the unit test compose file uses, for throwaway
// containers (shared Postgres, chown helpers).
export function postgresImage(ctx: Context): Promise<string> {
  return composeServiceImage(
    ctx,
    'test-support/unit-test-docker-compose.yml',
    'db',
  )
}

export type WorktreeProject = {
  name: string
  kind: 'dev' | 'browserTests' | 'unitTests'
  // A name from before project names carried the checkout's path hash.
  // Another checkout can have the same one.
  legacy: boolean
}

const PROJECT_KINDS = ['dev', 'browserTests', 'unitTests'] as const

// This worktree's Docker Compose projects (dev, browser tests, unit tests),
// then the names those projects had before they included a hash of the
// checkout's path.
export async function worktreeProjects(
  ctx: Context,
): Promise<WorktreeProject[]> {
  await loadEnv(ctx)

  const current = PROJECT_KINDS.map((kind) => ({
    name: projectName(kind, projectBaseName(ctx.root)),
    kind,
    legacy: false,
  }))
  const legacy = legacyProjectBaseNames(
    ctx.root,
    Number(wt(ctx, 'CIVIFORM_WORKTREE_SLOT')),
  ).flatMap((base) =>
    PROJECT_KINDS.map((kind) => ({
      name: projectName(kind, base),
      kind,
      legacy: true,
    })),
  )

  return [...current, ...legacy]
}

// Whether remove-dev may delete a project: never one with a
// container created from another directory, and a legacy-named project only
// when its containers prove it is this checkout's (its volumes alone can't
// say whose they are). Says why when not.
export async function mayRemoveProject(
  ctx: Context,
  project: WorktreeProject,
): Promise<boolean> {
  const {owner, containers} = await projectOwnership(ctx, project.name)

  if (owner === 'foreign') {
    const other = containers.find(
      (container) =>
        container.workingDir !== ctx.root &&
        !container.workingDir.startsWith(`${ctx.root}/`),
    )
    ctx.out.error(
      `Keeping Docker project ${project.name}: it belongs to ${other?.workingDir || 'another checkout'}.`,
    )
    return false
  }

  if (owner === 'unknown' && project.legacy) {
    ctx.out.log(
      `Keeping legacy Docker project ${project.name}: no container shows it is this checkout's. Remove its volumes by hand if it is.`,
    )
    return false
  }

  return true
}

// True if anything (a container or a volume) still carries a project's
// label.
export async function legacyHasResources(
  ctx: Context,
  project: string,
): Promise<boolean> {
  for (const args of [
    ['ps', '--all', '--quiet'],
    ['volume', 'list', '--quiet'],
  ]) {
    const result = await ctx.runner.capture('docker', [
      ...args,
      `--filter=label=com.docker.compose.project=${project}`,
    ])

    if (result.code === 0 && result.stdout.trim() !== '') {
      return true
    }
  }

  return false
}
