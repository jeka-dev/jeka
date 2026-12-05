# Known Bugs

Bugs found but not fixed yet. Listed on 2026-11-24, after PR #261; updated on 2026-12-05, with the bugs found by the sample-maintainer and plugin-developer runs on 0.11.75.

- Read this before diagnosing a failure or documenting a feature: the problem may already be known.
- Don't fix an entry as a side effect of another task. Report it instead.
- Remove an entry in the same commit that fixes it. Add new ones with their evidence.
- **Evidence**: *reproduced* = observed by running it; *from source* = read in code, not run; *xxx agent* = observed by that agent only.

## Build and packaging

- **A `SHADE` jar can't be built when JeKa runs from `bootstrap.sh`.** Packing fails with
  `NoClassDefFoundError: org/codehaus/plexus/util/io/CachingOutputStream`, so no module of the repo can use
  `@project.pack.jarType=SHADE`, and CI (whose first step is `bootstrap.sh`) fails on such a module (e.g.
  `plugins.jib`, PR #422). `bootstrap.sh` (line 46) puts the compiled core classes and `core/libs/compile-only` on the
  system classpath; that folder holds `maven-shade-plugin` and `maven-plugin-api` but not their dependencies.
  `JkInternalChildFirstClassLoader.loadClass` asks the system loader first, so `MavenJarShader` and `DefaultShader`
  are loaded there and can't reach plexus-utils. Where: `bootstrap.sh`,
  `core/src/main/java/dev/jeka/core/api/utils/JkInternalChildFirstClassLoader.java`, `JkInternalJarShader.Cache`.
  Workaround: pack with a built distribution. Evidence: *reproduced* (plugin-developer agent).

- **A shade jar's manifest gets the OSGi headers of the first dependency.** With `plugins.jib`, the jar's manifest has
  `Bundle-SymbolicName: org.objectweb.asm` and its `Export-Package`. Where: `MavenJarShader.modifyManifest`, which
  merges the shader's manifest. Evidence: *reproduced* (plugin-developer agent).

- **`SHADE` doesn't relocate `META-INF/versions/<n>/…` entries, nor filter `META-INF/versions/9/module-info.class`.**
  Unrelocated Jackson internal classes stay in the `plugins.jib` jar; harmless while the jar is not `Multi-Release`.
  Where: `MavenJarShader` relocators and filter. Evidence: *reproduced* (plugin-developer agent).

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
