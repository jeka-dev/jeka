# Known Bugs

Bugs found but not fixed yet. Last updated on 2026-12-17; `git log -- KNOWN_BUGS.md` gives the history.

- Read this before diagnosing a failure or documenting a feature: the problem may already be known.
- Don't fix an entry as a side effect of another task. Report it instead.
- Remove an entry in the same commit that fixes it. Add new ones with their evidence.
- **Evidence**: *reproduced* = observed by running it; *from source* = read in code, not run; *xxx agent* = observed by that agent only.

## KBeans

- **A Spring Boot native executable using springdoc 3.x stops at startup on macOS** (`NoClassDefFoundError: Could
  not initialize class org.slf4j.MarkerFactory`). Upstream bug of the GraalVM reachability metadata repository
  (`1.1.18`, `1.1.20`): the `3.0.3` folder of `org.springdoc:springdoc-openapi-starter-webmvc-ui`, applied to
  springdoc 3.x as `latest`, registers logback's `BasicConfigurator` only under a `typeReached` condition, so its
  reflective instantiation at startup fails. `native: compile` applies the same folders as the GraalVM Maven and
  Gradle plugins (#495), which fail the same way. Where: the repository folder, not JeKa. Workaround:
  `@native.metadataRepoExcludedModules=org.springdoc:springdoc-openapi-starter-webmvc-ui`. Evidence: *reproduced*
  with Maven and Gradle in the build benchmark (#495), and with JeKa (`native: compile` of a scaffolded Spring Boot
  4.2.0 app with springdoc 3.2.1, macOS arm64, repository 1.1.18).

## Dependency management

- **The in-memory resolution cache ignores the resolution parameters.** With `setUseInMemoryCache(true)` (as the
  resolver of `JkProject`), resolving the same dependencies twice on one resolver with other parameters (conflict
  resolver, `setKotlinPlatforms`, `setPreferredPackagings`) returns the result of the first call. Cause: `cachedResults`
  is keyed on the dependencies only, and changing the parameters doesn't clear it (`setRepos` does). Where:
  `JkDependencyResolver.resolve` and `cachedResult`
  (`core/src/main/java/dev/jeka/core/api/depmanagement/resolution/JkDependencyResolver.java`). Workaround: change the
  parameters before the first resolution, or use another resolver. Evidence: *from source*, found by known-bug-fixer
  while fixing the same defect of the file system cache; no caller in core or the plugins is known to change the
  parameters between two resolutions.

- **Concurrent builds sharing a JeKa cache on macOS may disable the cache lock.** Symptom: `WARN: Cannot lock
  <home>/cache/maven-repo/.jeka-resolver.lock (Resource deadlock avoided): the cache is not protected against concurrent
  builds.` The rest of the build then runs without cross-process locking. Cause (inferred from source):
  `RepoClient.CacheLock` takes byte-range `FileChannel.lock(stripe, 1, false)` locks from several threads of one JVM.
  POSIX `fcntl` locks belong to the process, so when two processes each hold one stripe and wait for the other's, the
  kernel sees a process-level cycle and returns EDEADLK. The threads themselves were not deadlocked. `lockFile` treats
  that `IOException` like a missing lock facility and calls `disableFileLock`, which turns locking off for good. A fix
  could retry on EDEADLK instead of disabling the lock. Where: `CacheLock.lockFile` and `disableFileLock` (around lines
  836-880) in `core/src/main/java/dev/jeka/core/api/depmanagement/engine/RepoClient.java`. Workaround: separate
  `JEKA_USER_HOME` per parallel build, or run them one after the other. Evidence: *plugin-developer agent*, seen once:
  4 `jeka` 0.11.83 builds started in parallel on one isolated home, on macOS (shell under Rosetta), while running the
  checkstyle sample; not reproduced on purpose.

## Not bugs, but to plan

- To plan: with a single test JVM, the XML report is per test engine (`TEST-junit-jupiter.xml`), not per test class
  as with several JVMs (`TEST-<class name>.xml`): the layout of `jeka-output/test-report` depends on the fork mode. With
  forks, `JunitPlatformDoer` runs each class apart and renames its report (`moveUnitReport`); in a single JVM, JUnit's
  `LegacyXmlReportGeneratingListener` writes one file per engine. Splitting it per class there too would give one
  layout, as Maven Surefire does. `docs/how-to/tests.md` describes both layouts: update it with the change.
- Known limitation: the Jupiter 5.9.3 jars of `core/libs/test` stay old on purpose. They must match the JUnit Platform
  1.9.3 of `core/libs/compile-only`, which JeKa's test launcher is compiled against (see `JunitCompatibilityTest`):
  IntelliJ puts it on the test classpath of core, and newer Jupiter engines fail on it (5.14.5: `NoSuchMethodError` on
  `getOutputDirectoryCreator`, 6.1.3: `NoClassDefFoundError` on `DiscoveryIssueReporter`). JeKa itself would run
  core tests with a newer Jupiter, as it adds the matching Platform. Upgrade both together, or not at all.
- Known limitation: core tests fail with `test.fork=false` (`IllegalAccessError` on package-private classes). In-process, `JkTestProcessor.launch` loads tests in a child of the JeKa classloader, so core main classes come from the running JeKa: two runtime packages. Only projects on the JeKa classpath, as core, are affected; `test.fork=true` (the default) avoids it. A fix would need child-first loading, which loads JeKa twice.
- Known limitation: **the packages of core have cyclic dependencies.** 38 packages depend on each other, directly or not. Four causes:
  `api.utils` uses `api.file`, `api.http`, `api.java` and `api.system` (e.g. `JkUtilsZip` uses `JkProcess` and `JkLog`);
  some `api` packages use a higher one (e.g. `JkAnsiConsole` uses `api.depmanagement`); `api` uses `tool` (`JkException`,
  `JkDoc`, `JkConstants`); `tool` uses the KBeans of `tool.builtins` (`JkBeanDescription`, `JkRunbase`).
  `PackageCyclicDependencyTest` prevents new cycles, and ignores the dependencies closing these ones. Cycles involving
  `api.depmanagement.engine` are accepted, not part of this bug. The test can't see the uses of `JkConstants`: the
  compiler inlines its constants. Where: the 33 entries of `KNOWN_CYCLIC_DEPENDENCIES`, in
  `core/src/test/java/dev/jeka/core/PackageCyclicDependencyTest.java`; remove those fixed. Workaround: none needed, no
  effect for users. Evidence: *reproduced* (`jdeps` and ArchUnit on d2bbfa210).
