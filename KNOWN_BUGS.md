# Known Bugs

Bugs found but not fixed yet. Listed on 2026-11-24, after PR #261; updated on 2026-12-05, with the bugs found by the sample-maintainer and plugin-developer runs on 0.11.75.

- Read this before diagnosing a failure or documenting a feature: the problem may already be known.
- Don't fix an entry as a side effect of another task. Report it instead.
- Remove an entry in the same commit that fixes it. Add new ones with their evidence.
- **Evidence**: *reproduced* = observed by running it; *from source* = read in code, not run; *xxx agent* = observed by that agent only.

## Build and packaging

## Publication and Maven

- **`JkRepo.findVersionsOf` returns an empty list on any HTTP error, not only when the module is missing.** Since
  #421 it sends the repository credentials and logs a warning for errors other than 404/410 (e.g. a 429 from Maven
  Central), but it still returns an empty list, so callers can't tell a missing module from a repository that couldn't
  answer. Throwing instead would change documented public behaviour (`JkScaffold.lastJekaVersion` and
  `getLastJekaVersionSafely` would have to catch it): pending a decision. Where:
  `core/src/main/java/dev/jeka/core/api/depmanagement/JkRepo.java`, `findVersionsOf`. Evidence: *from source*.

- **Displaying a dependency tree downloads all the jars, although a tree only needs the POMs.** `JkProject.getDependenciesAsXml`
  (`project: depTreeAsXml`), `project: depTree`, `BaseKBean.depTreeAsXml` and `JkExternalToolApi.depsAsXml` call
  `JkDependencyResolver.resolve`, a full resolution fetching the artifacts of each purpose. Showing the trees costs as
  many requests as a build, and fails when an artifact can't be downloaded. The IntelliJ plugin, which shows the trees
  in its tool window, got: `Dependency resolution failed: .../spring-boot-starter-web-4.2.0.jar : HTTP 429 (3 attempts)`.
  A fix would need a graph-only resolution in the engine: `GraphBuilder.resolve` downloads in a separate
  `downloadArtifacts()` step that could be skipped, and Ivy has `ResolveOptions.setDownload(false)`; how to expose it
  in the public API is pending a decision. Where:
  `core/src/main/java/dev/jeka/core/api/project/JkProject.java` (`xmlDeps`, `displayDependencyTree`),
  `core/src/main/java/dev/jeka/core/tool/builtins/base/BaseKBean.java` (`xmlDeps`),
  `core/src/main/java/dev/jeka/core/tool/JkExternalToolApi.java` (`dependenciesElement`). Evidence: *from source*,
  and observed in the IntelliJ plugin.

- **The in-memory resolution cache never hits for a dependency set containing a BOM.** `JkDependencyResolver.resolve`
  reads `cachedResults` with the key `qualifiedDependencies`, but `doResolve` writes it with `bomResolvedDependencies`
  (the set after `pom` dependencies are replaced by version providers). With a BOM the two keys differ, so every
  resolution runs again. Only costs time. Where:
  `core/src/main/java/dev/jeka/core/api/depmanagement/resolution/JkDependencyResolver.java` (`resolve`, `doResolve`).
  Evidence: *from source*.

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

## Tests and CI


## Not bugs, but to plan
- Material for MkDocs reaches end of life on 2027-05-05.
- Update the old JARs vendored in `core/libs/`: the Jupiter 5.9.3 test jars of `core/libs/test` (the Platform 1.9.3
  jars of `core/libs/compile-only` stay old on purpose, see `JunitCompatibilityTest`) and the stale `-sources` jars
  (e.g. `classgraph-4.8.41-sources.jar` next to `classgraph-4.8.180.jar`).
- Known limitation: core tests fail with `test.fork=false` (`IllegalAccessError` on package-private classes). In-process, `JkTestProcessor.launch` loads tests in a child of the JeKa classloader, so core main classes come from the running JeKa: two runtime packages. Only projects on the JeKa classpath, as core, are affected; `test.fork=true` (the default) avoids it. A fix would need child-first loading, which loads JeKa twice.
