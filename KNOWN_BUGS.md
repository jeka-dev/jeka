# Known Bugs

Bugs found but not fixed yet. Listed on 2026-11-24, after PR #261; updated on 2026-12-05, with the bugs found by the sample-maintainer and plugin-developer runs on 0.11.75; updated on
2026-12-06, with the bugs found by the javadoc pass (*from source, not re-checked* = reported while reading the code
for the javadoc, not checked a second time); updated on 2026-12-06, with the bug found by the SonarCloud cycle.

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

## Plugins

- **`sonarqube: run` ignores `sonar.projectKey`, `sonar.projectName` and `sonar.projectVersion` set in
  `jeka.properties`.** The analysis is always sent under the module id in dot notation (e.g. `dev.jeka.jeka-core`), with
  no warning, although the KBean doc says the `sonar.` properties are added to the configuration. Cause:
  `SonarqubeKBean.init()` sets the `sonar.` properties of the runbase, then `run()` calls `JkSonarqube.configureFor`,
  whose `setProjectId` overwrites the key, name and version; only the `-Dsonar.*` system properties are applied again
  after it. Where: `plugins/plugins.sonarqube/src/dev/jeka/plugins/sonarqube/JkSonarqube.java`, `setProjectId` and
  `configureFor`. Workaround: pass them as system properties, e.g. `-Dsonar.projectKey=my-key`. Evidence: *from
  source*, and seen on JeKa's own CI: the root `jeka.properties` has held `sonar.projectKey=jeka-dev_jeka` since
  2025-07-07, yet every analysis went to `dev.jeka.jeka-core` and `jeka-dev_jeka` has none.

## Tests and CI


## Not bugs, but to plan
- Material for MkDocs reaches end of life on 2027-05-05.
- Update the old JARs vendored in `core/libs/`: the Jupiter 5.9.3 test jars of `core/libs/test` (the Platform 1.9.3
  jars of `core/libs/compile-only` stay old on purpose, see `JunitCompatibilityTest`) and the stale `-sources` jars
  (e.g. `classgraph-4.8.41-sources.jar` next to `classgraph-4.8.180.jar`).
- Known limitation: core tests fail with `test.fork=false` (`IllegalAccessError` on package-private classes). In-process, `JkTestProcessor.launch` loads tests in a child of the JeKa classloader, so core main classes come from the running JeKa: two runtime packages. Only projects on the JeKa classpath, as core, are affected; `test.fork=true` (the default) avoids it. A fix would need child-first loading, which loads JeKa twice.
