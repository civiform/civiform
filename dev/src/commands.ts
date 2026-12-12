// The bin/ entry points that run in Node, keyed by their path under bin/.
// Each bin/<name> shim runs `bin/lib/run.sh <name> "$@"`, which runs the
// command registered here. The other bin/ scripts are bash.

import type {Command} from './lib/context.ts'

export type CommandEntry = {
  load: () => Promise<Command>
}

export const COMMANDS: Record<string, CommandEntry> = {
  check: {load: async () => (await import('./commands/check.ts')).check},
  'remove-browser-test-env': {
    load: async () =>
      (await import('./commands/browser-test-env.ts')).removeBrowserTestEnv,
  },
  'remove-dev': {
    load: async () => (await import('./commands/dev-env.ts')).removeDev,
  },
  'run-browser-test-env': {
    load: async () =>
      (await import('./commands/browser-test-env.ts')).runBrowserTestEnv,
  },
  'run-browser-tests': {
    load: async () =>
      (await import('./commands/browser-tests.ts')).runBrowserTests,
  },
  'run-dev': {load: async () => (await import('./commands/run-dev.ts')).runDev},
  'run-ts-tests': {
    load: async () => (await import('./commands/run-ts-tests.ts')).runTsTests,
  },
  'sbt-native': {
    load: async () => (await import('./commands/sbt-native.ts')).sbtNative,
  },
  'shared-services': {
    load: async () =>
      (await import('./commands/shared-services.ts')).sharedServices,
  },
  'stop-dev': {
    load: async () => (await import('./commands/dev-env.ts')).stopDev,
  },
  'test-fast': {
    load: async () => (await import('./commands/test-fast.ts')).testFast,
  },
  'worktree-env': {
    load: async () =>
      (await import('./commands/worktree-env.ts')).worktreeEnvCommand,
  },
}
