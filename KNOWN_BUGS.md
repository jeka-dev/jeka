# Known Bugs

Bugs found but not fixed yet. Listed on 2026-11-24, after PR #261; updated on 2026-11-28, after fixing the bugs found by the sample-maintainer run of that day, and with those found by the plugin-developer runs.

- Read this before diagnosing a failure or documenting a feature: the problem may already be known.
- Don't fix an entry as a side effect of another task. Report it instead.
- Remove an entry in the same commit that fixes it. Add new ones with their evidence.
- **Evidence**: *reproduced* = observed by running it; *from source* = read in code, not run; *xxx agent* = observed by that agent only.

## Build and packaging

- **`bootstrap.sh` run with a JDK newer than 21 builds a JeKa that can't start.** With Java 25 first on PATH,
  `bash bootstrap.sh project: pack --clean` produces class version 69; the distrib's `jeka`, launched with Java 21
  (`jeka.java.version=21`), then fails with `UnsupportedClassVersionError`. Cause: `bootstrap.sh` runs `project: pack`
  with the `java` on PATH (`bootstrap.sh:46`), and `core/jeka.properties` sets no `@project.javaVersion`, so the build
  targets the running JDK. Workaround: put a Java 21 first on PATH before `bootstrap.sh`. Fix: set
  `@project.javaVersion=21` in `core/jeka.properties`, or run the bootstrap with the JDK of `jeka.java.version`.
  Evidence: *plugin-developer agent* (reproduced; class version 65 with temurin-21 first on PATH).

## Publication and Maven

- **Native engine gives up too fast when Maven Central throttles (HTTP 429).** `RepoClient` retries a download 3 times
  in all, after 500 ms then 1000 ms, and ignores the `Retry-After` header; `HttpPublishTarget` does the same for uploads.
  With 8 parallel downloads, a burst of resolutions (e.g. the e2e tests) hits 429s and fails with
  `Dependency ... not resolved`. Location: `core/.../depmanagement/engine/RepoClient.java` (`MAX_ATTEMPTS`,
  `retryDelay`). Workaround: rerun the build. Evidence: *reproduced* in CI on PR #367 (39 HTTP 429s in one run,
  the same commit passing in another run); retry delays *from source*.
- **The Ivy engine fails with `NoClassDefFoundError` in a JVM without Ivy on its classpath**, e.g. the JVM forked by
  `base: test`: any resolution fails with `NoClassDefFoundError: org/apache/ivy/util/url/URLHandler` at
  `IvyInternalDepResolverFactory.of`. Cause: `JkInternalDependencyResolver.of` finds `IvyInternalDepResolverFactory` with
  `loadIfExist`, as it is in jeka-core, so it never falls back to the Ivy classloader (`JkInternalDependencyResolver.java`,
  lines 133-137). Only with `jeka.dep.engine=ivy` since the native engine became the default. Workaround:
  `jeka.dep.engine=native`. Evidence: *plugin-developer agent* (reproduced on 0.11.74, and on `master` with
  `JEKA_DEP_ENGINE=ivy`); cause *from source*.

## Versioning (Git)

## Engine and command line

## KBeans

## Tests and CI


## Not bugs, but to plan
- Material for MkDocs reaches end of life on 2027-05-05.
- Known limitation: core tests fail with `test.fork=false` (`IllegalAccessError` on package-private classes). In-process, `JkTestProcessor.launch` loads tests in a child of the JeKa classloader, so core main classes come from the running JeKa: two runtime packages. Only projects on the JeKa classpath, as core, are affected; `test.fork=true` (the default) avoids it. A fix would need child-first loading, which loads JeKa twice.
