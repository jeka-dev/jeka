# Known Bugs

Bugs found but not fixed yet. Listed on 2026-11-24, after PR #261; updated on 2026-12-05, with the bugs found by the sample-maintainer and plugin-developer runs on 0.11.75; updated on
2026-12-06, with the bugs found by the javadoc pass (*from source, not re-checked* = reported while reading the code
for the javadoc, not checked a second time); updated on 2026-12-06, with the bug found by the SonarCloud cycle; updated on 2026-12-07, with the bugs found by
the sample-maintainer run on 0.11.77.

- Read this before diagnosing a failure or documenting a feature: the problem may already be known.
- Don't fix an entry as a side effect of another task. Report it instead.
- Remove an entry in the same commit that fixes it. Add new ones with their evidence.
- **Evidence**: *reproduced* = observed by running it; *from source* = read in code, not run; *xxx agent* = observed by that agent only.

## Build and packaging

## Versioning (Git)

## Engine and command line

- **With BusyBox `wget` only (no curl), the `jeka` script can't download the distribution when the repository has
  credentials.** BusyBox `wget` follows the redirections itself, sends the `Authorization` header to their host too,
  and has no option to stop at a redirection (no `--max-redirect`): when `jeka.repos.download.headers.Authorization`
  (or `username` and `password`) is set, `download_and_unpack` stops with `This wget (BusyBox?) can't download with
  credentials without sending them to the host of a redirection.` GNU Wget works: the script follows the redirections
  and sends the header to the same origin only. Where: `core/src/main/shell/jeka`, `download_and_unpack`, wget branch.
  Workaround: install curl or GNU Wget (`apk add curl`). Evidence: *reproduced* (BusyBox 1.38.0, Alpine: a local
  server redirecting to another port received the credentials).

## KBeans

## Public API

- **The Docker e2e app tester logs an error when it stops the container.** After the end-to-end tests pass on
  Docker, JeKa prints `Error: Process exited with error code 137`, with the `docker run` command, before `Application
  stopped`. The build still succeeds (exit 0). Cause: `stopGracefully()` runs `docker rm -f <container>`, which kills
  the `docker run` started in `startApp()`; that `docker run` exits with 137 and `exec()` logs it as an error. Where:
  `core/src/main/java/dev/jeka/core/api/tooling/docker/JkDockerAppTester.java`, `startApp()` (around line 89) and
  `stopGracefully()` (around line 108). Workaround: none; it is cosmetic. Evidence: *sample-maintainer agent*,
  reproduced on 0.11.75 and 0.11.77 with demo-project-springboot-angular, `./jeka e2eTest custom: e2eTestOnDocker=true`.

## Plugins

- **nodejs: a native executable or image misses the front-end (404 on `/`).** With `@nodeJs.configureProject=true`,
  the JS build output is copied into `jeka-output/classes/static` by `pack` only. A later `process-resources` (run by
  `native: compile`, `project: compile`...) empties it, and `native: compile` / `docker: buildNative` don't run the JS
  build again. Where: `plugins/plugins.nodejs`, the project configuration. Workaround: run `pack` right before the
  native build. Evidence: *sample-maintainer agent* (demo-project-springboot-angular, release-prep of 0.11.77); same on
  0.11.76; reproduced on 0.11.77 (demo-project-springboot-angular and working-examples springboot-kotlin-reactjs).

## Tests and CI


## Not bugs, but to plan
- Material for MkDocs reaches end of life on 2027-05-05.
- Update the old JARs vendored in `core/libs/`: the Jupiter 5.9.3 test jars of `core/libs/test` (the Platform 1.9.3
  jars of `core/libs/compile-only` stay old on purpose, see `JunitCompatibilityTest`) and the stale `-sources` jars
  (e.g. `hamcrest-core-1.3-sources.jar`, whose jar is no longer in `core/libs`).
- Known limitation: core tests fail with `test.fork=false` (`IllegalAccessError` on package-private classes). In-process, `JkTestProcessor.launch` loads tests in a child of the JeKa classloader, so core main classes come from the running JeKa: two runtime packages. Only projects on the JeKa classpath, as core, are affected; `test.fork=true` (the default) avoids it. A fix would need child-first loading, which loads JeKa twice.
