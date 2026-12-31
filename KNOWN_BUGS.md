# Known Bugs

Bugs found but not fixed yet. Last updated on 2026-12-31; `git log -- KNOWN_BUGS.md` gives the history.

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

- **`JkProjectPackaging.customizeFatJarContent(...)` has no effect on a fat jar.** `JarPacker.makeFatJar` doesn't write
  the extra files given by `withExtraFiles`, unlike `makeJar`. Where: `JarPacker.makeFatJar`. Workaround: add the files with
  a `JarPostProcessor`. Evidence: *reproduced* with a unit test (`setJarType(FAT)`, a file added by
  `customizeFatJarContent`, missing in the jar).

- **`--parallel` can fail when modules import the same BOM and their dependencies are not resolved yet**
  (`Cannot read field "fLength" because "this.fNodeListCache" is null`). Several threads read the same XML document of
  the BOM, and the DOM of the JDK is not thread-safe, even to read. Where: `Pom.toVersionProvider`, called by
  `JkVersionProvider.withResolvedBoms`. Workaround: run it again, or run once without `--parallel`: the resolved classpaths are
  then cached in `.jeka-work`. Evidence: *reproduced* on 4 modules importing `spring-boot-dependencies:4.2.0@pom`, after
  deleting `.jeka-work` (17 failures out of 25 runs before #758, 21 out of 25 after #768; Linux, 2 CPUs).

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
- Known limitation: **the packages of core have cyclic dependencies.** Three causes:
  `internal.utils` uses `api.file`, `api.java` and `api.system` (e.g. `ZipUtils` uses `JkProcess` and `JkLog`);
  some `api` packages use a higher one (e.g. `JkVersionProvider` uses `internal.tooling.maven`); `tool` uses the KBeans
  of `tool.builtins` (`JkBeanDescription`, `JkRunbase`). `api` no longer uses `tool`: `ApiLayerTest` keeps it so.
  `PackageCyclicDependencyTest` prevents new cycles, and ignores the dependencies closing these ones. Cycles involving
  `internal.depmanagement.engine` are accepted, not part of this bug. Where: the 21 entries of
  `KNOWN_CYCLIC_DEPENDENCIES`, in
  `core/src/test/java/dev/jeka/core/PackageCyclicDependencyTest.java`; remove those fixed. Workaround: none needed, no
  effect for users. Evidence: *reproduced* (`jdeps` and ArchUnit on d2bbfa210).
