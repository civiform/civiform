import {defineConfig, type ReporterDescription} from '@playwright/test'
import {BASE_URL} from './src/support/config'

// For details see: https://playwright.dev/docs/api/class-testconfig

const isCI = process.env.CI === 'true'
const fullReporters = isCI || process.env.PLAYWRIGHT_FULL_REPORTERS === 'true'

type TraceMode = 'off' | 'on' | 'retain-on-failure' | 'on-first-retry'
const traceMode: TraceMode =
  (process.env.PLAYWRIGHT_TRACE as TraceMode | undefined) ??
  (isCI ? 'on-first-retry' : 'off')

const localReporter: ReporterDescription = process.env.PLAYWRIGHT_REPORTER
  ? [process.env.PLAYWRIGHT_REPORTER]
  : process.stdout.isTTY
    ? ['line']
    : ['dot']

const reporters: ReporterDescription[] = fullReporters
  ? [
      ['list', {printSteps: true}],
      ['html', {open: 'never', outputFolder: 'tmp/html-output'}],
      ['json', {outputFile: 'tmp/json-output/results.json'}],
      ['./src/reporters/file_placement_reporter.ts'],
    ]
  : [localReporter]

export default defineConfig({
  // 45s was too small when run against the staging site. Trying to lower
  // this a little bit again to find a middle ground. We could eventually
  // make the timeout an environment variable so we can have a longer
  // timeout for staging.
  timeout: 90000, // 90s
  testDir: './src',
  // Exit with error immediately if test.only() or test.describe.only()
  // was committed
  forbidOnly: !!process.env.CI,
  snapshotPathTemplate: './image_snapshots/{arg}{ext}',
  globalSetup: './src/setup/global-setup.ts',
  // Test-level sharding: individual tests are distributed across CI shards instead of whole
  // files, which evens out per-shard test counts (measured 60-129 per shard with file-level
  // sharding). This does NOT run tests concurrently within a shard: workers stays at 1 because
  // the tests share database state that is wiped between tests.
  // In CI, bin/wait_for_server_start_and_run_tests.sh replaces --shard with a duration-balanced
  // --test-list (see bin/shard_tests.mjs). The count-based split above is
  // used only when shard-durations.json doesn't exist.
  fullyParallel: true,
  workers: 1,
  retries: isCI ? 1 : 0,
  outputDir: './tmp/test-output',
  expect: {
    toHaveScreenshot: {
      maxDiffPixelRatio: 0,
      animations: 'disabled',
    },
    toMatchSnapshot: {
      maxDiffPixelRatio: 0,
    },
  },
  use: {
    // retain-on-failure may not be removing files in a timely manner
    // causing disk usage on github actions to fill the disk.
    // Locally default to off to save CPU/RAM/disk; override via PLAYWRIGHT_TRACE or --trace.
    trace: traceMode,
    video: process.env.RECORD_VIDEO === 'true' ? 'on-first-retry' : 'off',
    launchOptions: {
      args: ['--disable-dev-shm-usage'],
    },
    // Fall back support config file until it is removed
    baseURL: process.env.BASE_URL || BASE_URL, // 'http://civiform:9000'
  },
  reporter: reporters,
})
