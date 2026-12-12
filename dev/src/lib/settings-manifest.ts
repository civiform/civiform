// Generates SettingsManifest.java from env-var-docs.json for bin/check:
// natively with Python 3 and a cached, hash-checked jinja2 venv when it can,
// and otherwise through bin/generate-settings-manifest, which runs the
// generator in the env-var-docs container.

import {rmSync, writeFileSync} from 'node:fs'
import {join} from 'node:path'

import {withToolsLock} from './check-tools.ts'
import {toolsDir} from './shared.ts'
import {fileExists, orDefault, removeQuietly} from './util.ts'

import type {Context} from './context.ts'

const SCRIPT =
  'env-var-docs/parser-package/src/env_var_docs/settings_manifest.py'
export const JINJA_VENV = 'env-var-docs-jinja-3.1.6-markupsafe-3.0.3'

// Every package the generator needs, pinned, with the sha256 of each wheel
// pip may pick (CPython 3.11 to 3.14 on Linux and macOS, x86_64 and arm64).
// jinja2 matches env-var-docs/parser-package/pyproject.toml; MarkupSafe is
// its only dependency. pip runs with --require-hashes and
// --only-binary=:all:, so a tampered or unexpected release fails the install
// and the generator falls back to Docker instead of running it.
const MARKUPSAFE_SHA256 = [
  '1cc7ea17a6824959616c525620e387f6dd30fec8cb44f649e31712db02123dad',
  '4bd4cd07944443f5a265608cc6aab442e4f74dff8088b0dfc8238647b8f6ae9a',
  '6b5420a1d9450023228968e7e6a9ce57f65d148ab56d2313fcd589eee96a7a50',
  '0bf2a864d67e76e5c9a34dc26ec616a66b9888e25e7b9460e1c76d3293bd9dbf',
  '068f375c472b3e7acbe2d5318dea141359e6900156b5b2ba06a30b169086b91a',
  'f9e130248f4462aaa8e2552d547f36ddadbeaa573879158d721bbd33dfe4743a',
  'd53197da72cc091b024dd97249dfc7794d6a56530370992a5e1a08983ad9230e',
  '1872df69a4de6aead3491198eaf13810b565bdbeec3ae2dc8780f14458ec73ce',
  '3a7e8ae81ae39e62a41ec302f972ba6ae23a5c5396c8e60113e9066ef893da0d',
  'd6dd0be5b5b189d31db7cda48b91d7e0a9795f31430b7f271219ab30f1d3ac9d',
  'be8813b57049a7dc738189df53d69395eba14fb99345e0a5994914a3864c8a4b',
  '77f0643abe7495da77fb436f50f8dab76dbc6e5fd25d39589a0f1fe6548bfa2b',
  'e1cf1972137e83c5d4c136c43ced9ac51d0e124706ee1c8aa8532c1287fa8795',
  '116bb52f642a37c115f517494ea5feb03889e04df47eeff5b130b1808ce7c219',
  '133a43e73a802c5562be9bbcd03d090aa5a1fe899db609c29e8c8d815c5f6de6',
  'ccfcd093f13f0f0b7fdd0f198b90053bf7b2f02a3927a30e63f3ccc9df56b676',
  'a4afe79fb3de0b7097d81da19090f4df4f8d3a2b3adaa8764138aac2e44f3af1',
  '8485f406a96febb5140bfeca44a73e3ce5116b2501ac54fe953e488fb1d03b12',
  '218551f6df4868a8d527e3062d0fb968682fe92054e89978594c28e642c43a73',
  '3524b778fe5cfb3452a09d31e7b5adefeea8c5be1d43c4f810ba09f2ceb29d37',
  '4e885a3d1efa2eadc93c894a21770e4bc67899e3543680313b09f139e149ab19',
  '8709b08f4a89aa7586de0aadc8da56180242ee0ada3999749b183aa23df95025',
  '9b79b7a16f7fedff2495d684f2b59b0457c3b493778c9eed31111be64d58279f',
  '8f71bc33915be5186016f675cd83a1e08523649b0e33efdb898db577ef5bb009',
  'eaa9599de571d72e2daf60164784109f19978b327a3910d3e9de8c97b5b70cfe',
  'c47a551199eb8eb2121d4f0f15ae0f923d31350ab9280078d1e5f12b249e0026',
  'f34c41761022dd093b4b6896d4810782ffbabe30f2d443ff5f083e0cbbb8c737',
  '457a69a9577064c05a97c41f4e65148652db078a3a509039e64d3467b9e7ef97',
  'ec15a59cf5af7be74194f7ab02d0f59a62bdcf1a537677ce67a2537c9b87fcda',
  '2713baf880df847f2bece4230d4d094280f4e67b1e813eec43b4c0e144a34ffe',
  '1353ef0c1b138e1907ae78e2f6c63ff67501122006b0f9abad68fda5f4ffc6ab',
  '1085e7fbddd3be5f89cc898938f42c0b3c711fdcb37d75221de2666af647c175',
  '1b52b4fb9df4eb9ae465f8d0c228a00624de2334f216f178a995ccdcf82c4634',
  'fed51ac40f757d41b7c48425901843666a6677e3e8eb0abcff09e4ba6e664f50',
  'e56b7d45a839a697b5eb268c82a71bd8c7f6c94d6fd50c3d577fa39a9f1409f5',
  '5678211cb9333a6468fb8d8be0305520aa073f50d17f089b5b4b477ea6e67fdc',
]

export const JINJA_REQUIREMENTS = [
  'jinja2==3.1.6 --hash=sha256:85ece4451f492d0c13c5dd7c13a64681a86afae63a5f347908daf103ce6d2f67',
  [
    'markupsafe==3.0.3',
    ...MARKUPSAFE_SHA256.map((hash) => `--hash=sha256:${hash}`),
  ].join(' '),
  '',
].join('\n')

// Installs the pinned, hash-checked packages into a shared venv in the tool
// cache. Called under the tools lock.
async function installVenv(ctx: Context, venv: string): Promise<boolean> {
  if (fileExists(join(venv, '.installed'))) {
    return true
  }

  // The hash list covers CPython 3.11+.
  const version = await ctx.runner.capture('python3', [
    '-c',
    'import sys; sys.exit(sys.version_info < (3, 11))',
  ])
  if (version.code !== 0) {
    return false
  }

  removeQuietly(venv)

  const requirements = `${venv}.requirements.${process.pid}.txt`
  writeFileSync(requirements, JINJA_REQUIREMENTS)

  const quiet = {stdout: 'ignore', stderr: 'ignore'} as const
  let ok = false
  try {
    ok =
      (await ctx.runner.run('python3', ['-m', 'venv', venv], quiet)) === 0 &&
      (await ctx.runner.run(
        join(venv, 'bin/pip'),
        [
          'install',
          '-q',
          '--disable-pip-version-check',
          '--require-hashes',
          '--only-binary=:all:',
          '-r',
          requirements,
        ],
        quiet,
      )) === 0
  } finally {
    rmSync(requirements, {force: true})
  }

  if (!ok) {
    removeQuietly(venv)
    return false
  }

  writeFileSync(join(venv, '.installed'), '')
  return true
}

// Generates the manifest with host python3. False when that isn't possible,
// so the caller falls back to Docker.
async function runNative(ctx: Context): Promise<boolean> {
  if (!ctx.runner.which('python3')) {
    return false
  }

  const venv = join(toolsDir(ctx.env), JINJA_VENV)
  if (!(await withToolsLock(ctx, () => installVenv(ctx, venv)))) {
    return false
  }

  const code = await ctx.runner.run(join(venv, 'bin/python'), [SCRIPT], {
    cwd: ctx.root,
    stdout: 'ignore',
    env: {
      ...ctx.env,
      ENV_VAR_DOCS_PATH: orDefault(
        ctx.env.ENV_VAR_DOCS_PATH,
        'server/conf/env-var-docs.json',
      ),
      LOCAL_OUTPUT: orDefault(ctx.env.LOCAL_OUTPUT, 'false'),
      PYTHONPATH: join(ctx.root, 'env-var-docs/parser-package/src'),
    },
  })

  return code === 0
}

// Regenerates the manifest, whatever the diff base says, and returns the
// exit code. Falls back to bin/generate-settings-manifest (Docker) when the
// native run isn't possible; CI=true makes that script regenerate
// unconditionally.
export async function generateSettingsManifest(ctx: Context): Promise<number> {
  if (await runNative(ctx)) {
    return 0
  }

  return ctx.runner.run('bin/generate-settings-manifest', [], {
    cwd: ctx.root,
    env: {...ctx.env, CI: 'true'},
    stdout: 'ignore',
  })
}
