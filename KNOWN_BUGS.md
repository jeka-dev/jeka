# Known Bugs

Bugs found but not fixed yet. Last updated on 2026-12-13; `git log -- KNOWN_BUGS.md` gives the history.

- Read this before diagnosing a failure or documenting a feature: the problem may already be known.
- Don't fix an entry as a side effect of another task. Report it instead.
- Remove an entry in the same commit that fixes it. Add new ones with their evidence.
- **Evidence**: *reproduced* = observed by running it; *from source* = read in code, not run; *xxx agent* = observed by that agent only.

## Build and packaging

- **The JeKa core jar is not reproducible: its content changes on each build.** Two builds of the same commit give a
  `dev.jeka.jeka-core.jar` whose entries differ (manifest put aside), while the plugin jars are identical. Cause:
  `CoreCustom#doPackWithEmbeddedJar` zips the embedded classes into `embedded.jar` with the files' timestamps, then
  names it after its MD5 (`META-INF/jeka-embedded-<md5>.jar`), so both the name and the content of this entry change
  with the build time. Where: `core/jeka-src/dev/jeka/core/CoreCustom.java`, building JeKa itself only. Workaround:
  none needed for users; compare the core jars without this entry. Evidence: *reproduced* (content checksums of 9
  builds of the root in the #555 benchmark, sequential and parallel: the core jar differs in all of them) and *from
  source* for the cause.

## Engine and command line

- **`jeka-update <version>` installs next to a symlinked `jeka` instead of in the install directory.** When the
  `jeka` found on the `PATH` is a symlink (e.g. `/usr/local/bin/jeka` pointing to `~/.jeka/bin/jeka`), the update
  unpacks the whole distribution (jars, scripts, `LICENSE`) into the symlink's directory, replaces the symlink by a
  copy of the script, and leaves the install directory at the old version, while reporting `Jeka updated to version
  <version>`. Cause: `update()` takes `$(dirname "$(which jeka)")` without resolving the symlink
  (`core/src/main/shell/jeka-update`, `update()`). Workaround: run `jeka-update` with the install directory first
  on the `PATH`, or reinstall with the install script. Evidence: *reproduced* on master (499bcab39), with a symlinked
  `jeka` and `echo y | jeka-update 0.11.79`.
- **A `+`-prefixed property is ignored when no parent directory has a `jeka.properties`.** `+@probe.value=plus` leaves
  the field at its declared value, without warning; `jeka --inspect` lists the key as `+my.x`, and `${my.x}` is
  undefined. With a parent `jeka.properties`, `+` appends as documented. Cause: the `+` prefix is only handled while
  merging with the parent properties (`PropertiesHandler#resolvePlus`). Workaround: drop the `+` in a standalone
  runbase. Evidence: *reproduced* on master-SNAPSHOT (2026-12-12), first seen by the naive agent.
- **A property defined only with `-D` can't be referenced by `${}` in `jeka.properties`.** `my.ref=${my.donly}/y` with
  `jeka show -Dmy.donly=D` fails with `Property 'my.ref' references '${my.donly}' which is not defined`. The same value
  from the environment (`MY_DONLY=E`), `global.properties`, or a `-D` overriding a key of a file, works. Where:
  interpolation of the `jeka.properties` files (`PropertiesHandler#interpolate`). Workaround: pass it as an environment
  variable. Evidence: *reproduced* on master-SNAPSHOT (2026-12-12), first seen by the naive agent.
- **The upper-case environment form doesn't map `_` back to `-`.** With `MY_DASH_KEY=E`, the property `my-dash.key`
  is `null`, and `${my-dash.key}` undefined; the exact name `my-dash.key` in the environment works.
  `JkProperties` builds `MY_DASH_KEY` from `my-dash.key`, but maps environment names back with `_` to `.` only.
  Workaround: use the exact name, or avoid `-` in property names read from the environment. Evidence: *reproduced* on
  master-SNAPSHOT (2026-12-12).
- **`-Djeka.repos.download` is ignored when resolving the dependencies of `jeka-src`.** `jeka go -cw
  -Djeka.repos.download=https://example.invalid/maven` resolves an `@JkDep` from Maven Central. The same value as an
  environment variable, or in `jeka.properties`, is used; project-mode resolution honors the `-D` value, and
  `getRunbase().getProperties()` returns it. Cause: unknown, probably the `jeka-src` classpath is resolved
  (`Engine.resolveClassPaths`) with the repositories read before the `-D` values apply. Workaround: set it in the
  environment or in a file. Evidence: *reproduced* on master-SNAPSHOT (2026-12-12), first seen by the naive agent.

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

## Dependency resolution

- **A malformed `<jdk>` profile activation in a parent POM fails the whole resolution.**
  `org.apache.commons:commons-lang3:3.13.0` fails with `Invalid POM: Invalid version range [9`: its parent
  `commons-parent-58.pom` has `<jdk>[9</jdk>` in a profile activation, and the POM reader throws instead of ignoring
  that profile, as Maven does. Where: profile-activation parsing of the native engine, under
  `JkDependencyResolver.doResolve`. Workaround: use commons-lang3 3.14.0 or later (parent 64). Evidence: *reproduced*
  on master-SNAPSHOT (2026-12-12), first seen by the naive agent.

## Tests and CI

- **A test report of an earlier run stays in `jeka-output/test-report`.** After a single-JVM run, then a run with
  `test.forkCount=4`, the old `TEST-junit-jupiter.xml` sits next to the new per-class `TEST-app.*.xml` files: tools
  reading every XML file of the folder count those tests twice. Cause: the report folder seems not cleared before the
  tests run. Workaround: `--clean`. Evidence: *naive agent* (0.11.79 run, then master-SNAPSHOT with forks), not
  re-checked with a single version.

## Code structure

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

- Known limitation: the Jupiter 5.9.3 jars of `core/libs/test` stay old on purpose. They must match the JUnit Platform
  1.9.3 of `core/libs/compile-only`, which JeKa's test launcher is compiled against (see `JunitCompatibilityTest`):
  IntelliJ puts it on the test classpath of core, and newer Jupiter engines fail on it (5.14.5: `NoSuchMethodError` on
  `getOutputDirectoryCreator`, 6.1.3: `NoClassDefFoundError` on `DiscoveryIssueReporter`). JeKa itself would run
  core tests with a newer Jupiter, as it adds the matching Platform. Upgrade both together, or not at all.
- Known limitation: core tests fail with `test.fork=false` (`IllegalAccessError` on package-private classes). In-process, `JkTestProcessor.launch` loads tests in a child of the JeKa classloader, so core main classes come from the running JeKa: two runtime packages. Only projects on the JeKa classpath, as core, are affected; `test.fork=true` (the default) avoids it. A fix would need child-first loading, which loads JeKa twice.
