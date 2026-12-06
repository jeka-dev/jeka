# Known Bugs

Bugs found but not fixed yet. Listed on 2026-11-24, after PR #261; updated on 2026-12-05, with the bugs found by the sample-maintainer and plugin-developer runs on 0.11.75; updated on
2026-12-06, with the bugs found by the javadoc pass (*from source, not re-checked* = reported while reading the code
for the javadoc, not checked a second time).

- Read this before diagnosing a failure or documenting a feature: the problem may already be known.
- Don't fix an entry as a side effect of another task. Report it instead.
- Remove an entry in the same commit that fixes it. Add new ones with their evidence.
- **Evidence**: *reproduced* = observed by running it; *from source* = read in code, not run; *xxx agent* = observed by that agent only.

## Build and packaging

## Versioning (Git)

## Engine and command line

- **A `@JkPropValue` field gets `null` when its property is set elsewhere than in an environment variable.**
  `getDefaultFromProps` tests `properties.get(name)` but returns `System.getenv(name)`. Where:
  `core/src/main/java/dev/jeka/core/tool/JkRunbase.java` (`getDefaultFromProps`). Workaround: set it as an environment
  variable. Evidence: *from source*.
- **A `@JkRequire` method returning `null` adds `null` to the required classes.** Where:
  `core/src/main/java/dev/jeka/core/tool/InitClassesResolver.java` (~line 223). Evidence: *from source, not re-checked*.
- **`JkBeanDescription.of(cls, true)` can return a cached description without the hidden members**, so
  `Main.validateKBeanProps` may warn about a valid hidden property. Evidence: *from source, not re-checked*.
- **`--doc-md` on an unknown KBean exits with 0**, while `--doc` exits with an error. Where:
  `core/src/main/java/dev/jeka/core/tool/Main.java` (`performDocMdKBean`). Evidence: *from source, not re-checked*.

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

- **`IntellijKBean.excludeJekaLib()` has no effect**: it sets the flag on a new generator that is thrown away. Where:
  `core/src/main/java/dev/jeka/core/tool/builtins/tooling/ide/IntellijKBean.java` (`excludeJekaLib`). Evidence:
  *from source*.
- **`base: runMain` leaks its temporary class dir**: it ends with `createIfNotExist()` where `deleteRoot()` is
  probably meant. Where: `core/src/main/java/dev/jeka/core/tool/builtins/base/BaseKBean.java` (`runMain`). Evidence:
  *from source*.
- **`app:` never detects BUNDLE apps**: `AppManager.isBundle()` looks for `jeka-output/jpackage-input` in the shared
  cache root instead of the app's repo dir. Where: `core/src/main/java/dev/jeka/core/tool/builtins/app/AppManager.java`
  (~line 461). Evidence: *from source, not re-checked*.
- **`maven:` throws `ArrayIndexOutOfBoundsException` on a `developers` entry without `:`.** Where:
  `core/src/main/java/dev/jeka/core/tool/builtins/tooling/maven/MavenKBean.java` (~line 291). Evidence: *from source,
  not re-checked*.
- **Wrong help texts**: `NativeKBean.compile` says the image is built from the main jar (it uses the class dir and the
  dependencies); `BundleKBean` suggests `--icon` and `--type` for jlink (they are jpackage options);
  `AppKBean` prints the app name instead of the tag in "Remote tag ... has been delete". Evidence: *from source, not
  re-checked*.

## Public API

## Plugins

## Tests and CI


## Not bugs, but to plan
- Material for MkDocs reaches end of life on 2027-05-05.
- Update the old JARs vendored in `core/libs/`: the Jupiter 5.9.3 test jars of `core/libs/test` (the Platform 1.9.3
  jars of `core/libs/compile-only` stay old on purpose, see `JunitCompatibilityTest`) and the stale `-sources` jars
  (e.g. `classgraph-4.8.41-sources.jar` next to `classgraph-4.8.180.jar`).
- Known limitation: core tests fail with `test.fork=false` (`IllegalAccessError` on package-private classes). In-process, `JkTestProcessor.launch` loads tests in a child of the JeKa classloader, so core main classes come from the running JeKa: two runtime packages. Only projects on the JeKa classpath, as core, are affected; `test.fork=true` (the default) avoids it. A fix would need child-first loading, which loads JeKa twice.
