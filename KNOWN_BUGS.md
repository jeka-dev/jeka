# Known Bugs

Bugs found but not fixed yet. Listed on 2026-11-24, after PR #261; updated on 2026-12-05, with the bugs found by the sample-maintainer and plugin-developer runs on 0.11.75.

- Read this before diagnosing a failure or documenting a feature: the problem may already be known.
- Don't fix an entry as a side effect of another task. Report it instead.
- Remove an entry in the same commit that fixes it. Add new ones with their evidence.
- **Evidence**: *reproduced* = observed by running it; *from source* = read in code, not run; *xxx agent* = observed by that agent only.

## Build and packaging

## Publication and Maven

- **`JkRepo.findVersionsOf` returns an empty list on any HTTP error, not only when the module is missing.** A 429
  (Maven Central rate limiting), 401/403 or 5xx is returned as "no versions" (5xx with a warning, 4xx silently), so
  callers can't tell a missing module from a repository that couldn't answer. It also doesn't send the repository
  credentials, only its HTTP headers. The IntelliJ plugin reported `Module 'org.springframework.boot:spring-boot-dependencies'
  not found in the download repositories (https://repo.maven.apache.org/maven2)` this way; it now reads
  `maven-metadata.xml` itself and treats only 404/410 as missing. `JkRepoSet.findVersionsOf` and `JkScaffold` (latest
  versions of dependencies and of JeKa) still rely on it. Where: `core/src/main/java/dev/jeka/core/api/depmanagement/JkRepo.java`,
  `findVersionsOf`. Evidence: *from source*, and observed in the IntelliJ plugin (the HTTP status was not recorded).

- **Displaying a dependency tree downloads all the jars, although a tree only needs the POMs.** `JkProject.getDependenciesAsXml`
  (`project: depTreeAsXml`), `project: depTree`, `BaseKBean.depTreeAsXml` and `JkExternalToolApi.depsAsXml` call
  `JkDependencyResolver.resolve`, a full resolution fetching the artifacts of each purpose. Showing the trees costs as
  many requests as a build, and fails when an artifact can't be downloaded. The IntelliJ plugin, which shows the trees
  in its tool window, got: `Dependency resolution failed: .../spring-boot-starter-web-4.2.0.jar : HTTP 429 (3 attempts)`.
  A fix would need a graph-only resolution in the engine. Where:
  `core/src/main/java/dev/jeka/core/api/project/JkProject.java` (`xmlDeps`, `displayDependencyTree`),
  `core/src/main/java/dev/jeka/core/tool/builtins/base/BaseKBean.java` (`xmlDeps`),
  `core/src/main/java/dev/jeka/core/tool/JkExternalToolApi.java` (`dependenciesElement`). Evidence: *from source*,
  and observed in the IntelliJ plugin.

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

- **Embedded in another tool, dependency resolution fails with `Fail at loading class
  dev.jeka.core.api.depmanagement.engine.NativeInternalDepResolverFactory`.** `JkInternalDependencyResolver.of`
  loads the native engine factory through `JkClassLoader.ofCurrent()`, the thread context class loader, although the
  class is in jeka-core itself. When jeka-core is used as a library from a thread whose context class loader can't see
  it, the load fails. It happens in an IntelliJ background task: its context class loader is the IDE's, not the
  plugin's. It breaks since the native engine became the default (#367). Fix: load it with
  `JkInternalDependencyResolver.class.getClassLoader()`. The IntelliJ plugin works around it by setting the context
  class loader around `JkExternalToolApi.depsAsXml`. Where:
  `core/src/main/java/dev/jeka/core/api/depmanagement/resolution/JkInternalDependencyResolver.java`, `of`.
  Evidence: observed in the IntelliJ plugin (dependencies of jeka-src in the explorer), and *from source*.

## KBeans

## Tests and CI


## Not bugs, but to plan
- Material for MkDocs reaches end of life on 2027-05-05.
- Update the old JARs vendored in `core/libs/`: the Jupiter 5.9.3 test jars of `core/libs/test` (the Platform 1.9.3
  jars of `core/libs/compile-only` stay old on purpose, see `JunitCompatibilityTest`) and the stale `-sources` jars
  (e.g. `classgraph-4.8.41-sources.jar` next to `classgraph-4.8.180.jar`).
- Known limitation: core tests fail with `test.fork=false` (`IllegalAccessError` on package-private classes). In-process, `JkTestProcessor.launch` loads tests in a child of the JeKa classloader, so core main classes come from the running JeKa: two runtime packages. Only projects on the JeKa classpath, as core, are affected; `test.fork=true` (the default) avoids it. A fix would need child-first loading, which loads JeKa twice.
