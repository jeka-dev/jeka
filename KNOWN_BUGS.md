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

- **`project: scaffold` in an existing Maven or Gradle project adds misleading content.** It writes `src/main/java/app/Main.java`
  and `src/test/java/app/MainTest.java` next to the existing sources, an `AGENTS.md` stating "there is no `pom.xml`
  nor `build.gradle`" while they are kept, and `@project.pack.jarType=FAT` with `detectMainClass=true`, which don't fit
  a library. Workaround: delete the sample classes and `AGENTS.md`, edit `jeka.properties`. Evidence: *reproduced*
  (0.11.79, on a fork of ReactiveX/RxJava).

- **With BusyBox `wget` only (no curl), the `jeka` script can't download the distribution when the repository has
  credentials.** BusyBox `wget` follows the redirections itself, sends the `Authorization` header to their host too,
  and has no option to stop at a redirection (no `--max-redirect`): when `jeka.repos.download.headers.Authorization`
  (or `username` and `password`) is set, `download_and_unpack` stops with `This wget (BusyBox?) can't download with
  credentials without sending them to the host of a redirection.` GNU Wget works: the script follows the redirections
  and sends the header to the same origin only. Where: `core/src/main/shell/jeka`, `download_and_unpack`, wget branch.
  Workaround: install curl or GNU Wget (`apk add curl`). Evidence: *reproduced* (BusyBox 1.38.0, Alpine: a local
  server redirecting to another port received the credentials).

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

- **`project: test` fails for a project targeting Java 17 or lower when a JDK of that version is available.** The
  forked test JVM stops with `UnsupportedClassVersionError: dev/jeka/core/api/testing/JkTestProcessor has been compiled
  by a more recent version of the Java Runtime (class file version 65.0)`, right after the log `Tests run on Java 21,
  the JDK running JeKa: its test launcher needs Java 21 or higher, and the target is Java 17.` `JkTestProcessor` keeps
  the running JDK for targets below 21, but `ProjectKBean.configureTestProcessor` has already set the forking process
  to the target JDK (`javaProcess.setParamAt(0, javaHome.resolve("bin/java"))`). Where:
  `core/src/main/java/dev/jeka/core/tool/builtins/project/ProjectKBean.java`, `configureTestProcessor`. Workaround:
  `@project.test.fork=false`, or target Java 21. Evidence: *reproduced* (0.11.79 and master `f187f035a`, on a
  project with `@project.javaVersion=17`, `jeka.java.version=21` and `jeka.jdk.17` declared).

- **Forked tests see the build classpath (`jeka-src` classes and `@JkDep` libraries).** The forked test JVM gets the
  test classpath followed by JeKa's whole current classpath, which includes `.jeka-work/jeka-src-classes` and the jars
  of `@JkDep`/`jeka.classpath` (e.g. bndlib and slf4j-api 1.7.25 in the RxJava port). A class missing from the test
  dependencies is then silently found in a build library, and tests can pass under JeKa and fail elsewhere. Where:
  `core/src/main/java/dev/jeka/core/api/testing/JkTestProcessor.java`, forked launch
  (`JkClassLoader.ofCurrent().getClasspath().andPrepend(...)`). Fix constraint: the fork needs part of that classpath,
  so filtering it is not enough: jeka-core to start `JkTestProcessor.main`, and the `jeka-src` classes to deserialize
  the callbacks defined there and sent to the fork (e.g. a `JkTestSelection.setDiscoveryConfigurer` lambda, with the
  `@JkDep` jars its types come from). Possible fixes: keep jeka-core and load the tests in a separate classloader in
  the fork, or add the `jeka-src` classes only when a callback needs them. Workaround: none. Evidence: *reproduced*
  (0.11.79, command line of the forked JVM shown on failure; a `setDiscoveryConfigurer` lambda of `jeka-src` runs in
  the fork) and *from source*.

- **`FULL` and `PLAIN` test progress give wrong counts and times for classes holding `@Nested` classes.** The line
  `-> Success, run: N, ..., Time elapsed: ... -- in MyTest` of a class whose `@Nested` class runs first shows only the
  tests run after it (e.g. `run: 1` for 3 tests) and a time of a few milliseconds for a class of 1.5 s: the counters and
  the start time are shared by all class containers, and reset when the nested class starts. The summary and the XML
  reports are right. Where: `core/src/main/java/dev/jeka/core/api/testing/embedded/junitplatform/ProgressListeners.java`,
  `MavenLikeProgressExecutionListener` (single fields instead of a stack per class container). Workaround: read the
  summary or the XML reports. Evidence: *reproduced* (master of 2026-12-11, test classes with a `@Nested` class, with
  one fork and with `test.forkCount=4`).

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
- Update the old JARs vendored in `core/libs/`: the Jupiter 5.9.3 test jars of `core/libs/test` (the Platform 1.9.3
  jars of `core/libs/compile-only` stay old on purpose, see `JunitCompatibilityTest`) and the stale `-sources` jars
  (e.g. `hamcrest-core-1.3-sources.jar`, whose jar is no longer in `core/libs`).
- Known limitation: core tests fail with `test.fork=false` (`IllegalAccessError` on package-private classes). In-process, `JkTestProcessor.launch` loads tests in a child of the JeKa classloader, so core main classes come from the running JeKa: two runtime packages. Only projects on the JeKa classpath, as core, are affected; `test.fork=true` (the default) avoids it. A fix would need child-first loading, which loads JeKa twice.
