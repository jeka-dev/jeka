# Known Bugs

Bugs found but not fixed yet. Listed on 2026-11-24, after PR #261; updated on 2026-12-05, with the bugs found by the sample-maintainer and plugin-developer runs on 0.11.75; updated on
2026-12-06, with the bugs found by the javadoc pass (*from source, not re-checked* = reported while reading the code
for the javadoc, not checked a second time); updated on 2026-12-06, with the bug found by the SonarCloud cycle; updated on 2026-12-07, with the bugs found by
the sample-maintainer run on 0.11.77; updated on 2026-12-08, with the bug found by the samples bump and the bug found by
the benchmark campaign on 0.11.77.

- Read this before diagnosing a failure or documenting a feature: the problem may already be known.
- Don't fix an entry as a side effect of another task. Report it instead.
- Remove an entry in the same commit that fixes it. Add new ones with their evidence.
- **Evidence**: *reproduced* = observed by running it; *from source* = read in code, not run; *xxx agent* = observed by that agent only.

## Build and packaging

- **A `JkProject` used outside `ProjectKBean` ignores `jeka.jdk.<n>`, and its fallback hides target-version errors.**
  When `JkProject.of()` is used directly (e.g. in a `jeka-src` script), the `jeka.jdk.<n>` properties are not read:
  JeKa tries to download the JDK of the target version and, if the download fails, compiles with the running javac
  and `--release <n>`, which accepts dependencies compiled for a newer Java. A local build can then pass where a build
  on the real JDK fails (`class file has wrong version 61.0, should be 52.0`). Where: `ProjectKBean.java:430` is the
  only reader of `jeka.jdk.*` for compilation. Workaround: run the build where the JDK can be downloaded. Evidence:
  *claude agent* (samples bump, PR #488): `jeka cleanPack -v` in `samples/samples.project-flat-facade-api` with
  `jeka.jdk.8` set and no download prints `Downloading JDK temurin 8 ... failed. Will use embedded compiler 21 with
  --release 8`; the JUnit 6 bump passed locally and failed on CI.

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

- **On Windows, the e2e executor can't pass a `-D` option placed after the KBean arguments to the `jeka.ps1` of the
  base dir.** `JekaCmdLineExecutor.prepareJeka(true, ...)` runs `powershell.exe <base dir>\jeka.ps1 <args>`: with
  `project: runJar -Djeka.java.version=25`, JeKa receives `.java.version=25` and fails with `Unmatched argument at
  index 0: '.java.version=25'`. Adding `-ExecutionPolicy ByPass -File`, as `jeka.bat` does, changes nothing. The same
  arguments work through the distrib `jeka.bat`, and `-D` options placed first work through the base dir `jeka.ps1`
  (core e2e tests). Not checked: whether users running `.\jeka.ps1 ... -Dx.y=z` from a PowerShell 5.1 console are
  affected. Where: `core/src/test/java/e2e/JekaCmdLineExecutor.java`, `core/src/main/shell/jeka.ps1`. Workaround: the
  Spring Boot `ScaffoldTest` builds and runs through the distrib `jeka.bat` on Windows. Evidence: *reproduced* (Windows
  CI of #493, runs of commits c6cc78e8e and 1c585da3f).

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
