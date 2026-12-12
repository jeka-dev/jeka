# Known Bugs

Bugs found but not fixed yet. Listed on 2026-11-24, after PR #261; updated on 2026-12-05, with the bugs found by the sample-maintainer and plugin-developer runs on 0.11.75; updated on
2026-12-06, with the bugs found by the javadoc pass (*from source, not re-checked* = reported while reading the code
for the javadoc, not checked a second time); updated on 2026-12-06, with the bug found by the SonarCloud cycle; updated on 2026-12-07, with the bugs found by
the sample-maintainer run on 0.11.77; updated on 2026-12-08, with the bug found by the samples bump and the bug found by
the benchmark campaign on 0.11.77; updated on 2026-12-11, with the bugs found by the port of ReactiveX/RxJava on 0.11.79,
with the bug found while adding parallel test forks, and with the bug found while building the Android plugin.

- Read this before diagnosing a failure or documenting a feature: the problem may already be known.
- Don't fix an entry as a side effect of another task. Report it instead.
- Remove an entry in the same commit that fixes it. Add new ones with their evidence.
- **Evidence**: *reproduced* = observed by running it; *from source* = read in code, not run; *xxx agent* = observed by that agent only.

## Build and packaging

## Versioning (Git)

## Engine and command line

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

## Public API

## Plugins

## Tests and CI

- **The packages of core have cyclic dependencies.** 38 packages depend on each other, directly or not. Four causes:
  `api.utils` uses `api.file`, `api.http`, `api.java` and `api.system` (e.g. `JkUtilsZip` uses `JkProcess` and `JkLog`);
  some `api` packages use a higher one (e.g. `JkAnsiConsole` uses `api.depmanagement`); `api` uses `tool` (`JkException`,
  `JkDoc`, `JkConstants`); `tool` uses the KBeans of `tool.builtins` (`JkBeanDescription`, `JkRunbase`).
  `PackageCyclicDependencyTest` prevents new cycles, and ignores the dependencies closing these ones. Cycles involving
  `api.depmanagement.engine` are accepted, not part of this bug. The test can't see the uses of `JkConstants`: the
  compiler inlines its constants. Where: the 33 entries of `KNOWN_CYCLIC_DEPENDENCIES`, in
  `core/src/test/java/dev/jeka/core/PackageCyclicDependencyTest.java`; remove those fixed. Workaround: none needed, no
  effect for users. Evidence: *reproduced* (`jdeps` and ArchUnit on d2bbfa210).



## Not bugs, but to plan
- Material for MkDocs reaches end of life on 2027-05-05.
- Known limitation: the Jupiter 5.9.3 jars of `core/libs/test` stay old on purpose. They must match the JUnit Platform
  1.9.3 of `core/libs/compile-only`, which JeKa's test launcher is compiled against (see `JunitCompatibilityTest`):
  IntelliJ puts it on the test classpath of core, and newer Jupiter engines fail on it (5.14.5: `NoSuchMethodError` on
  `getOutputDirectoryCreator`, 6.1.3: `NoClassDefFoundError` on `DiscoveryIssueReporter`). JeKa itself would run
  core tests with a newer Jupiter, as it adds the matching Platform. Upgrade both together, or not at all.
- Known limitation: core tests fail with `test.fork=false` (`IllegalAccessError` on package-private classes). In-process, `JkTestProcessor.launch` loads tests in a child of the JeKa classloader, so core main classes come from the running JeKa: two runtime packages. Only projects on the JeKa classpath, as core, are affected; `test.fork=true` (the default) avoids it. A fix would need child-first loading, which loads JeKa twice.
