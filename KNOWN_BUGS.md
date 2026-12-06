# Known Bugs

Bugs found but not fixed yet. Listed on 2026-11-24, after PR #261; updated on 2026-12-05, with the bugs found by the sample-maintainer and plugin-developer runs on 0.11.75.

- Read this before diagnosing a failure or documenting a feature: the problem may already be known.
- Don't fix an entry as a side effect of another task. Report it instead.
- Remove an entry in the same commit that fixes it. Add new ones with their evidence.
- **Evidence**: *reproduced* = observed by running it; *from source* = read in code, not run; *xxx agent* = observed by that agent only.

## Build and packaging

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
- **The last build run in a JVM through `Main.exec` stays in memory until another base directory is built.**
  A build is released (engine, runbase, KBeans, classloader) only when the next `Main.exec` starts on another base
  directory, and nothing closes its classloader: its jar files stay open until a GC, which keeps them locked on
  Windows. Cause: `Main.exec` returns the `JkRunbase`, that `JkInit` callers use afterward, with the static registries
  (`Engines`, `Engine.MAP`, `RunbaseGraph.Node.ALL`, `JkRunbase.MASTER`) and the context classloader: releasing or
  closing them at the end of `Main.exec` would break these callers. Needs a decision: an explicit release in the
  public API, or `Main.exec` releasing at its end with `JkInit` kept apart. Where:
  `core/src/main/java/dev/jeka/core/tool/Engines.java` (`startRun`, `releaseRun`), `Main.exec`. Workaround: none
  needed for a CLI run; a JVM running many builds keeps one build only. Evidence: *reproduced* (60 bases with a 1 MB
  static each: 59 classloaders collected, the last one kept).
- **A second `Main.exec` on the same base directory, in the same JVM, runs the commands of the first one.** Its own
  arguments are ignored, and the same `JkRunbase` is returned. Cause: `Engine.of` returns the engine cached for the
  base directory, and `Engine.getOrCreateRunbase` returns its runbase without looking at the new commands. `JkInit`,
  which always uses the working directory, is concerned when called twice. Where:
  `core/src/main/java/dev/jeka/core/tool/Engine.java` (`of`, `getOrCreateRunbase`, `run`). Workaround: one JVM per
  build of a given base. Evidence: *reproduced* (`Main.exec(dir, "hello")` then `Main.exec(dir, "base:", "info")`:
  `hello` runs twice, `info` never).

## KBeans

## Tests and CI


## Not bugs, but to plan
- Material for MkDocs reaches end of life on 2027-05-05.
- Update the old JARs vendored in `core/libs/`: the Jupiter 5.9.3 test jars of `core/libs/test` (the Platform 1.9.3
  jars of `core/libs/compile-only` stay old on purpose, see `JunitCompatibilityTest`) and the stale `-sources` jars
  (e.g. `classgraph-4.8.41-sources.jar` next to `classgraph-4.8.180.jar`).
- Known limitation: core tests fail with `test.fork=false` (`IllegalAccessError` on package-private classes). In-process, `JkTestProcessor.launch` loads tests in a child of the JeKa classloader, so core main classes come from the running JeKa: two runtime packages. Only projects on the JeKa classpath, as core, are affected; `test.fork=true` (the default) avoids it. A fix would need child-first loading, which loads JeKa twice.
