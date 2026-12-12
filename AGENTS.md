# CiviForm agent guide

CiviForm is a benefits-application platform. Server: Java 25, Play 3, Ebean, Postgres, Guice, in `server/`. Views: Thymeleaf (J2HTML is legacy). Frontend: TypeScript bundled by Vite, styled with USWDS. Browser tests: Playwright in `browser-test/`. Dev tooling: the main dev and test loop (`bin/check`, `bin/test-fast`, `bin/sbt-native`, `bin/run-ts-tests`, `bin/run-dev`, `bin/stop-dev`, `bin/remove-dev`, `bin/run-browser-test-env`, `bin/run-browser-tests`, `bin/remove-browser-test-env`, `bin/worktree-env`, `bin/shared-services`) is shims over a zero-dependency TypeScript CLI in `dev/` (needs Node 24+, no npm install). Every other `bin/` script is bash (or Python), most of them over Docker. Run every `bin/` script from the repo root. `bin/help -s` lists them all. `CLAUDE.md` imports this file.

## Verify

Run the smallest command that covers the change. Exit code 0 means pass.

- Any change, before you finish: `bin/check`. Formats and lints the files changed vs `origin/main` natively (no Docker) in a few seconds and prints nothing when clean. `-n` checks without writing (mock-web-services TypeScript is judged by running prettier then its eslint `--fix` on the contents, as CI does); `-t` also runs `bin/test-fast --changed`. Named files must be regular files inside the checkout (no symlinks); anything else exits 2 before a formatter runs. Regenerates `SettingsManifest.java` when `env-var-docs.json` changed: natively with Python 3.11+, otherwise through `bin/generate-settings-manifest` in Docker.
- Java compiles: `bin/test-fast --compile` (hydrates fresh worktrees from `~/.cache/civiform-sbt-cache`; refresh with `bin/sbt-native --push-cache`)
- Java tests: `bin/test-fast FooTest`, `bin/test-fast 'FooTest#method*'`, `bin/test-fast 'services.program.*'`, `bin/test-fast --changed`
- Whole Java suite: `bin/test-fast --all --services` (about 2.5 min across parallel forks; override with `--forks N` or `CIVIFORM_TEST_FORKS`)
- Other sbt tasks: `bin/sbt-native "<sbt command>"`
- TypeScript unit tests: `bin/run-ts-tests [app/assets/javascripts/util.test.ts] [-t "name"]` (runs Vitest natively on the host; path relative to `server/`; `TS_TEST_DOCKER=1` forces Docker). It takes only test paths under `server/`, `-t`/`--testNamePattern` and a builtin `--reporter`, and exits 2 on anything else (coverage, `--outputFile`, `--config`, setup files, ...); run `server/node_modules/.bin/vitest` directly for those.
- Browser tests: `bin/run-browser-test-env --wait`, then `bin/run-browser-tests --no-screenshots src/applicant/footer.test.ts [-g "title"]` (path relative to `browser-test/`)
- Click around: `bin/run-dev --no-bundler --wait`, then open the worktree's dev URL printed by `bin/worktree-env` (slot 0: http://localhost:9000)
- `bin/` tooling (`dev/`): `cd dev && npm test` (node:test, no install needed) and `npm run typecheck` (needs `npm ci` in `dev/` once). `bin/check` runs both when `dev/` files changed.

Notes:

- `bin/check` prints `formatted: <file>` for each file it rewrote; re-read those before editing them again. Problems print as `file:line:col: message`.
- `bin/test-fast`, `bin/sbt-native`, `bin/run-browser-test-env`, and `bin/run-dev` run Java/Play on the host against shared local infrastructure (`civiform-shared-pg` Postgres container + shared native Node `dev-oidc` and `mock-web-services` daemons). The dev and browser-test servers run natively only on Linux; elsewhere, or with `--docker`, `bin/run-browser-test-env` and `bin/run-dev` use full Docker Compose mode (`bin/sbt-test`/`bin/run-test` are the Docker sbt equivalents).
- Playwright stays in Docker (`civiform-browser-test:latest`) so browser version, `browser-test/fonts.conf`, and system libs match the golden images in `browser-test/image_snapshots/`. The persistent runner container reaches the host-native server via host networking on this worktree's port. Pass `--no-screenshots` unless you changed UI on purpose.
- Both start the shared Localstack container (one for all worktrees). Submitting an application sends email through it, so only pass `--no-emulator` when no test submits, uploads or emails; otherwise those tests hang for 90 s and fail.
- Run one `bin/test-fast` at a time per worktree (different worktrees can run `bin/test-fast`, `bin/run-dev`, and browser tests simultaneously). `bin/test-fast --help` and `bin/sbt-native --help` explain all options.
- `bin/check` needs JDK 25+ (matching `formatter/formatter.Dockerfile`), Node 24+, and npm 12+. Otherwise it exits 2 and says why; `bin/fmt` then does the same job in Docker.
- `bin/generate-settings-manifest` (Docker) regenerates the manifest only when `env-var-docs.json` differs from `origin/main`, or always when `CI` is set. `bin/fmt` runs it first.
- Docker equivalents: `bin/fmt`, `bin/fmt-sbt`, `TS_TEST_DOCKER=1 bin/run-ts-tests` (Docker whenever `CI` is set), `bin/run-test`, `bin/sbt-test "testOnly ..."`. CI runs `bin/fmt`, `bin/run-ts-tests`, `bin/run-test-ci`, and `bin/run-browser-test-env --ci` followed by `bin/run-browser-tests-ci`. Java coverage (jacoco) is on in these Docker runs and off in `bin/test-fast`/`bin/sbt-native`, which pass `-Dciviform.fast=true`.

## Worktrees and shared services

- Each worktree is assigned a deterministic slot in `~/.cache/civiform-worktrees/slots.tsv` (slot 0 keeps classic ports 9000/9999/5173; slots 1+ get 20-port blocks starting at 20000) and isolated databases (`cf_<id>_dev`, `cf_<id>_bt`, `cf_<id>_ut_<fork>`) in the single shared Postgres container. Docker Compose projects and the browser-test runner are named `<dir>-<path hash>`, so two checkouts never share one. The bash scripts use the same names (`docker::project_base_name` in `bin/lib/docker.sh`). Tools with fixed host ports assume slot 0: `bin/run-dev --keycloak` and `--prod` (9000, 3390), `bin/dev-pgadmin` (8012), `bin/dev-grafana` (8013) and `bin/localstack/get-emails` (4566).
- Inspect this worktree's URLs, ports, and DB names: `bin/worktree-env` (`--export`, `--all`, `--prune`).
- Inspect or manage shared infrastructure across all worktrees: `bin/shared-services` (`--status`, `--start`, `--start-localstack`, `--stop`, `--prune`, `--destroy`).
- The shared Postgres keeps Postgres's durable defaults (fsync, full_page_writes and synchronous_commit on); only the disposable unit-test and browser-test databases turn off synchronous commits for themselves. Every SQL step first checks that `civiform-shared-pg` publishes exactly `127.0.0.1:<shared port>` and stops with an error if it doesn't.
- Compiled classes (`~/.cache/civiform-sbt-cache`) and Vite bundles (`~/.cache/civiform-tools/assets-dist-*`) are shared across worktrees so fresh worktrees skip cold Java and Sass builds.
- Shared ports: Postgres 54329, dev-oidc 3391, mock-web-services 8000, Localstack 4567 (off slot 0's Docker dev ports 3390/4566). Native servers and daemons listen on 127.0.0.1 only; `CIVIFORM_NATIVE_BIND_ADDRESS` opts in to another address. The address is recorded: a later run with another address (a default run after an opt-in, say) restarts this worktree's Play and Vite, and reports a shared daemon bound elsewhere as a conflict (`CIVIFORM_SHARED_RESTART=1` replaces it).
- A shell that ran `eval "$(bin/worktree-env --export)"` in another worktree is safe: `bin/` commands drop variables exported for a different `CIVIFORM_WORKTREE_ROOT` and print a warning.
- Native mail goes through the one shared Localstack with a per-worktree sender (`noreply+<id>-dev@` / `-bt@fake.identity`). Browser tests only see this worktree's mail. `bin/localstack/get-emails`/`delete-emails` read the Docker dev stack's Localstack on port 4566. For native mail use `curl -s http://localhost:4567/_aws/ses` and look for this worktree's sender (the dev tools page links there too).
- Each native server also gets its own S3 buckets in the shared Localstack, `civiform-local-s3-<id>-dev|bt` and `...-public` (the worktree id with `_` as `-`), created on demand when the server starts and passed to Play as `AWS_S3_BUCKET_NAME`/`AWS_S3_PUBLIC_BUCKET_NAME`. One server's unused-image cleanup job never sees another's files. The default `civiform-local-s3` buckets stay for the Docker stacks.
- A running native dev or browser-test server is reused only if its sources, config, public files, build and bundler/frontend settings (asset build options included) match; otherwise `--wait` rebuilds and restarts it. Reuse still brings up what the run asks for (Localstack after a `--no-emulator` start, a dead Vite, the shared daemons checked against this checkout's build). A healthy Docker browser-test stack is reused only when its containers match the resolved Compose config (`--local` included). A launch is ready only once its own JVM listens on the port. npm ci, the asset build and packaging hold a per-checkout lock, so concurrent dev and browser-test launches take turns. If something else already serves the port (say this worktree's Docker stack), the command fails and says what to stop.
- `bin/run-browser-tests` always targets this worktree's server; an exported `BASE_URL` is ignored (the tests reset that server's database). For a native server it uses the URL, database, Localstack and sender recorded in `browser-test-server.meta`, after checking that record against the running process (pid, port, database, checkout); it refuses on any disagreement. Use `--base-url URL` for another server, or to override the check. `--trace <mode>` goes to Playwright (every mode it takes); `--trace-on-failure` (or a bare `--trace`) records failure traces.
- A shared dev-oidc or mock-web-services daemon built from another checkout's files is a reported conflict; `CIVIFORM_SHARED_RESTART=1` replaces it.

## Clean up

Memory is tight. Stop what you started:

- `bin/sbt-native --stop`: stops this worktree's sbt server (holds 1.6-1.8 GB; auto-stops after 30 idle minutes). While `bin/run-dev` or `bin/run-browser-test-env` builds with it, the last of them stops it instead. `bin/test-fast --stop` does the same and clears fast-test state files.
- `bin/remove-browser-test-env`, `bin/stop-dev`: stop this worktree's native or Docker servers and Playwright runner.
- `bin/shared-services --stop`: stops the shared Postgres (a clean shutdown with `docker stop`, data kept in its volume), native `dev-oidc`/`mock-web-services`, and Localstack across all worktrees (only when no other worktree is using them). `bin/shared-services --prune` drops only DBs whose recorded owner checkout is missing (an unreadable one is kept) and that nobody is connected to; it lists them and asks `[y/N]` on the terminal, and without a terminal refuses (exit 2) unless given `--yes`. Other DBs are listed and kept.
- `bin/remove-dev` (without `--keep-volumes`) also drops this worktree's native dev DB; with the shared Postgres stopped it says the DB was kept and exits 1. It checks ownership first: a project with a container Compose created from another directory is kept, and a project under a pre-hash name (`<dir>`, `<dir>-s<slot>`) is removed only when its containers show it is this checkout's. `bin/docker-reset` removes every container, volume and network whose name contains this checkout's project base name (`<dir>-<path hash>`); the shared services' `civiform-shared-*` names never match it.
- `bin/dev-dump-db`, `bin/dev-restore-db`, `bin/dev-pgadmin`, `bin/dev-grafana` and `bin/dev-psql` work on the Docker dev stack's `db` service, starting it if needed, not on the native dev DB. For that one use `docker exec -it -e PGPASSWORD=example civiform-shared-pg psql -U postgres -d <db>`, with `<db>` from `bin/worktree-env`.

## Where things live

- Routes: `server/conf/routes`
- Controllers: `server/app/controllers/{admin,applicant,api,ti,dev}/`. Guard actions with `@Secure(authorizers = Authorizers.Labels.CIVIFORM_ADMIN)` and friends from `server/app/auth/Authorizers.java`.
- Business logic: `server/app/services/<area>/`
- Database access: `server/app/repository/`
- Ebean entities, named `*Model`: `server/app/models/`
- Migrations: `server/conf/evolutions/default/<N>.sql`. N is the highest existing number plus one. Sections `# --- !Ups` and `# --- !Downs`.
- Thymeleaf pages: `FooPage.html`, `FooPageView.java` and `FooPageViewModel.java` side by side under `server/app/views/`. Exemplar: `server/app/views/admin/reporting/AdminReportingPage*`. Partials extend `BaseView`.
- `cf:*` form tags: processors in `server/app/views/tags/`, schemas in `server/schemas/`, live examples in `server/app/views/dev/componentcatalog/`.
- Settings and feature flags: add to `server/conf/env-var-docs.json`. `server/app/services/settings/SettingsManifest.java` is generated from it by `bin/check` or `bin/generate-settings-manifest`; don't edit it by hand.
- Config: `server/conf/application.conf`, `server/conf/helper/*.conf`
- UI strings: `server/conf/i18n/messages` (English). Never edit `messages.<lang>`; Transifex owns those.
- Guice modules: `server/app/modules/`
- Background jobs: `server/app/durablejobs/`
- TypeScript: `server/app/assets/javascripts/`, page entry points in `pages/`, Vitest tests next to the source as `*.test.ts`. Build config: `server/vite.config.mts`.
- Styles: `server/app/assets/stylesheets/{uswds,northstar}/`
- Java tests: `server/test/`, same package as the code, so `app/a/Foo.java` is tested by `test/a/FooTest.java`. DB tests extend `repository.ResetPostgres`. Helpers in `server/test/support/` (`ProgramBuilder`, `ResourceCreator`, `FakeRequestBuilder`).
- Browser tests: `browser-test/src/**/*.test.ts`, page helpers in `browser-test/src/support/`.
- Custom Error Prone checks: `server/errorprone-checks/`
- `bin/` tooling: each Node command's `bin/<name>` is a shim (its `# DOC:` header, then `exec bin/lib/run.sh <name>`) for a command registered in `dev/src/commands.ts` and implemented in `dev/src/commands/`. The other scripts are bash and source `bin/lib.sh` (helpers in `bin/lib/*.sh`). Shared code in `dev/src/lib/`; side effects go through the injected `Runner` (`dev/src/lib/context.ts`) so tests use `FakeRunner` (`dev/src/lib/testing.ts`). Tests are `*.test.ts` next to the source.
- Formatters: `formatter/` (the Docker image CI uses), `dev/src/lib/check-tools.ts` (native tools for `bin/check`).
- Worktree and shared-service code: `dev/src/lib/worktree.ts`, `dev/src/lib/shared.ts`, `dev/src/lib/native.ts`.

## Conventions

- Google Java Style, enforced by google-java-format. Classes are `final` unless built for inheritance. Constructor injection with `checkNotNull` on each dependency. Prefer `Optional` and Guava immutable collections.
- Tests use JUnit 4 (`org.junit.Test`), AssertJ and Mockito. No JUnit 5.
- New pages use Thymeleaf, not J2HTML. In templates: no `<h1>` (the layout renders it), no inline styles, `cf:*` tags for every non-hidden input, USWDS classes only. Don't add Tailwind.
- User-visible strings go in `messages`.
- Every `bin/` script needs a `# DOC:` comment; CI runs `bin/help` to check. A new Node command is a shim plus an entry in `dev/src/commands.ts`; `dev/src/commands.test.ts` checks they match. Keep Node for the dev and test loop; other scripts stay bash.
- `dev/` is TypeScript run by Node's type stripping: explicit `.ts` imports, `import type` for types, no enums, namespaces or parameter properties, Node built-ins only (no runtime dependencies).

## Gotchas

- CI fails if `bin/fmt` would change anything. `bin/check` pins google-java-format, prettier, eslint, sql-formatter and scalafmt to the versions CI uses. shfmt and yapf are pinned to what the current formatter image ships (Alpine packages, unpinned there), so they can drift when that image is rebuilt; `dev/src/lib/check-tools.ts` says how to re-read them.
- Docker runs leave root-owned files in the checkout (`server/node_modules`, `server/app/assets/dist`, `server/logs`, `browser-test/tmp`). `bin/check` removes an empty root-owned `node_modules`. Anything else needs `docker run --rm -v "$PWD/<dir>:/d" alpine rm -rf /d/<subdir>`.
- The first `bin/check` downloads google-java-format, shfmt, shellcheck, scalafmt and yapf into `~/.cache/civiform-tools` (shared by all checkouts) and runs `npm ci` where eslint needs it. It won't run `npm ci` in a package while a Docker container mounts that package directory; stop the container or use `bin/fmt`.
- Changes to `.prettierrc.js`, `.prettierignore` or `formatter/` reach CI only after `bin/build-formatter`.
