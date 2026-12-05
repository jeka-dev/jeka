# Known Bugs

Bugs found but not fixed yet. Listed on 2026-11-24, after PR #261; updated on 2026-12-05, with the bugs found by the sample-maintainer and plugin-developer runs on 0.11.75.

- Read this before diagnosing a failure or documenting a feature: the problem may already be known.
- Don't fix an entry as a side effect of another task. Report it instead.
- Remove an entry in the same commit that fixes it. Add new ones with their evidence.
- **Evidence**: *reproduced* = observed by running it; *from source* = read in code, not run; *xxx agent* = observed by that agent only.

## Build and packaging

- **`app: install runtime=NATIVE` installs the executable without its shared libraries.** native-image writes the
  JDK libraries an application needs at run time next to the executable in `jeka-output` (e.g. `libawt.dylib` and
  `libjava.dylib` on macOS, for AWT). `app: install` moves only the executable to
  the apps dir, so an application loading them (e.g. AWT) would fail once installed, while `jeka -p` works. Where:
  `core/src/main/java/dev/jeka/core/tool/builtins/app/AppManager.java` (`buildAndInstall` moves `artefact` only).
  Workaround: run it with `jeka -r <repo> -p`, or install with `runtime=JVM`. Evidence: *from source* (the libraries
  were seen in `jeka-output` after `native: compile` of an app using `java.awt.image.BufferedImage`, macOS, Oracle
  GraalVM 25; the installed app was not run).

## Publication and Maven

## Versioning (Git)

## Engine and command line

- **`jeka.ps1` doesn't retry a throttled download of the JeKa distribution or a JDK.** When Maven Central throttles,
  it fails at once with HTTP 429. The `jeka` script retries (with `curl` or `wget`, 6 times, about a minute), but
  `jeka.ps1` downloads with `System.Net.WebClient.DownloadFile`, once. Where: `core/src/main/shell/jeka.ps1`
  (`ZipExtractor.Download`). Workaround: rerun the job. Fix suggested: retry the `WebException`s whose status is 408,
  429 or 5xx, waiting 1 s then doubling, 6 times. Evidence: *from source* (the `jeka` script case was reproduced on the
  jeka-dev/openapi-plugin CI, run 47496164321).
- **The `jeka` script ignores the repository credentials when only `wget` is installed.** `download_and_unpack` passes
  `jeka.repos.download.headers.Authorization` (or the Basic header built from `jeka.repos.download.username` and
  `password`) to `curl` only: with `wget`, the JeKa distribution is downloaded without credentials, so a private
  `jeka.distrib.repo` fails. Where: `core/src/main/shell/jeka`, `download_and_unpack`, wget branch. Workaround: install
  curl. Evidence: *from source*.
- **`jeka -D<x>=<y> --version` prints nothing and exits 0.** It works only when `--version` (or `-V`) comes first.
  Cause: `CmdLineArgs` only checks `args[0]`. Where: `core/src/main/java/dev/jeka/core/tool/CmdLineArgs.java:73`.
  Workaround: put `--version` first. Evidence: *plugin-developer agent* (reproduced on 0.11.71 and 0.11.75:
  `jeka -Dfoo=bar --version` gives empty output, `jeka --version -Dfoo=bar` prints `0.11.75`; reproduced again on
  0.11.74 and 0.11.75 through the pitest-plugin `jeka` script).
- **Classes of deleted or renamed `jeka-src` sources stay in `.jeka-work/jeka-src-classes`.** After renaming a test
  class in `jeka-src/_dev/test`, `jeka base: test` ran both the old and the new class, and the old one failed. Cause:
  `Engine.compileJekaSrc` compiles into `jekaSrcClassDir` without removing the classes whose sources are gone. From
  source, the same likely holds for the non-`_dev` classes packed by `base: pack` and for KBean discovery. Where:
  `core/src/main/java/dev/jeka/core/tool/Engine.java`, `compileJekaSrc`. Workaround: `--clean-work` (`-cw`).
  Evidence: *plugin-developer agent* (reproduced on 0.11.75 with jeka-dev/openapi-plugin).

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
