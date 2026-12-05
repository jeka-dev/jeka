# Known Bugs

Bugs found but not fixed yet. Listed on 2026-11-24, after PR #261; updated on 2026-12-05, with the bugs found by the sample-maintainer and plugin-developer runs on 0.11.75.

- Read this before diagnosing a failure or documenting a feature: the problem may already be known.
- Don't fix an entry as a side effect of another task. Report it instead.
- Remove an entry in the same commit that fixes it. Add new ones with their evidence.
- **Evidence**: *reproduced* = observed by running it; *from source* = read in code, not run; *xxx agent* = observed by that agent only.

## Build and packaging

- **A Spring Boot native executable built on macOS with 0.11.75 crashes at startup; built with 0.11.74 it starts.**
  `native: compile` exits with 0, then the executable stops with
  `NoClassDefFoundError: Could not initialize class org.slf4j.MarkerFactory` (from
  `SpringApplication.<init>` → `SpringFactoriesLoader.load` → `SLF4JLogger.convertMarker`). Cause: the default
  GraalVM reachability metadata repository moved from 1.0.0 to 1.1.20 (#377): with 1.1.20 the build applies metadata
  to about 50 dependencies instead of 6, and the executable fails; which metadata entry breaks the `slf4j`
  initialization is not identified. Not seen on Linux: the same project built on GitHub Actions
  (ubuntu, Oracle GraalVM 25.0.4) and the image of `docker: buildNative` (`native-image-community:25.0.2`) start.
  Where: `core/src/main/java/dev/jeka/core/api/tooling/nativ/JkNativeCompilation.java` (`DEFAULT_REPO_VERSION`).
  Workaround: `-D@native.metadataRepoVersion=1.0.0` (or `@native.metadataRepoVersion=1.0.0` in `jeka.properties`).
  Evidence: *reproduced* (macOS 26.6.2 arm64, Oracle GraalVM 25.0.5.1, Spring Boot 4.2.0 web + GraphQL app of
  `jeka-dev/benchmark-jeka-maven-gradle`, `springboot` plugin: 0.11.75 crashes twice, 0.11.74 starts twice, 0.11.75
  with `metadataRepoVersion=1.0.0` starts).

## Publication and Maven

## Versioning (Git)

## Engine and command line

- **With only `wget` installed, the `jeka` script doesn't follow a redirection when the repository has credentials.**
  wget sends the `Authorization` header to the host of a redirection too (unlike curl), so `download_and_unpack` runs
  it with `--max-redirect=0` when `jeka.repos.download.headers.Authorization` (or `username` and `password`) is set: a
  private repository that redirects the download (e.g. to a storage service) fails with `0 redirections exceeded`.
  BusyBox `wget` doesn't know `--max-redirect` and fails with credentials. Where: `core/src/main/shell/jeka`,
  `download_and_unpack`, wget branch. Workaround: install curl. Fix suggested: follow the redirections in the script,
  sending the header to the same origin only. Evidence: *reproduced* (GNU Wget 1.25, Alpine, local server redirecting
  to another host).

## KBeans

## Tests and CI


## Not bugs, but to plan
- Material for MkDocs reaches end of life on 2027-05-05.
- Move the protobuf plugin from the unmaintained `com.github.os72:protoc-jar` (default 3.11.4, last released in 2019;
  `JkProtoc.PROTOC_JAR_VERSION`) to the official `protoc` binaries (`com.google.protobuf:protoc`, per-platform
  classifiers) and protobuf 4.x. protoc-jar exits with 0 when it has no `protoc` for the platform, and blocks the
  `protobuf-java` default at 3.x.
- Update the old JARs vendored in `core/libs/`, BouncyCastle first: `bcprov-jdk15on` and `bcpg-jdk15on` 1.70 are the
  last of the discontinued `jdk15on` line (now `jdk18on`); `JkInternalGpgDoer` also downloads them by these coordinates
  at runtime. Also JUnit Platform 1.9.3 / Jupiter 5.9.3 and the stale
  `-sources` jars (e.g. `classgraph-4.8.41-sources.jar` next to `classgraph-4.8.180.jar`, `bcpg-jdk15on-152-sources.jar`).
- Known limitation: core tests fail with `test.fork=false` (`IllegalAccessError` on package-private classes). In-process, `JkTestProcessor.launch` loads tests in a child of the JeKa classloader, so core main classes come from the running JeKa: two runtime packages. Only projects on the JeKa classpath, as core, are affected; `test.fork=true` (the default) avoids it. A fix would need child-first loading, which loads JeKa twice.
