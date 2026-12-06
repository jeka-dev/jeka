# Known Bugs

Bugs found but not fixed yet. Listed on 2026-11-24, after PR #261; updated on 2026-12-05, with the bugs found by the sample-maintainer and plugin-developer runs on 0.11.75; updated on
2026-12-06, with the bugs found by the javadoc pass (*from source, not re-checked* = reported while reading the code
for the javadoc, not checked a second time).

- Read this before diagnosing a failure or documenting a feature: the problem may already be known.
- Don't fix an entry as a side effect of another task. Report it instead.
- Remove an entry in the same commit that fixes it. Add new ones with their evidence.
- **Evidence**: *reproduced* = observed by running it; *from source* = read in code, not run; *xxx agent* = observed by that agent only.

## Build and packaging

- **Jars in `libs/runtime-only` are ignored.** The project scaffold creates `libs/runtime-only` (and `libs-readme.txt`
  documents it), but the local-dependency parser reads `libs/runtime/*.jar`. Where:
  `core/src/main/java/dev/jeka/core/api/project/scaffold/JkProjectScaffold.java` (`createDirectories(... "runtime-only")`),
  `LocalAndTxtDependencies.Parser`. Workaround: put the jars in `libs/runtime`. Evidence: *from source*.
- **SNAPSHOT jars are missing from the classpath of a JVM Docker image.** `JkDockerJvmBuild` copies `*-SNAPSHOT.jar`
  libs to `/app/snapshot-libs`, but `classpath.txt` lists every lib under `/app/libs/`. Where:
  `core/src/main/java/dev/jeka/core/api/tooling/docker/JkDockerJvmBuild.java` (`createClasspathArgs`). Workaround: none.
  Evidence: *from source*.
- **`JkJavaCompileSpec.setReleaseVersion` sets `-release`, which javac rejects** (javac expects `--release`). The
  toolchain adds its own `--release`, which `getReleaseVersion()` doesn't see. Where:
  `core/src/main/java/dev/jeka/core/api/java/JkJavaCompileSpec.java` (`RELEASE_OPTS`). Workaround: add the
  `--release` option directly. Evidence: *from source*.
- **WAR libraries are copied to `lib/` instead of `WEB-INF/lib/`.** Where:
  `core/src/main/java/dev/jeka/core/api/j2e/JkJ2eWarArchiver.java` (`generateWarDir`). Evidence: *from source*.
- **Kotlin compiler options are passed twice, and `getPluginOptions()` always returns an empty list.** `compile`
  inserts the compiler options into the caller's spec, then `run()` adds them again; `getPluginOptions` loops over a new
  empty local list. Where: `core/src/main/java/dev/jeka/core/api/kotlin/JkKotlinCompiler.java`. Evidence: *from source*
  (`getPluginOptions`), *from source, not re-checked* (options twice).
- **Forked compilation accumulates options**: `JkJavaCompilerToolChain` adds module-export options to the caller's spec
  and parameters to a reused `JkProcess`. `JkJavadocProcessor.addOptions` drops duplicate items, breaking repeated
  options (`-tag a -tag b`). `JkJdeps.getModuleDeps` never passes its added options. Where: `api/java/`. Evidence:
  *from source, not re-checked*.
- **`JkManifest.merge` throws an NPE** when the other manifest has a named section this one lacks. Where:
  `core/src/main/java/dev/jeka/core/api/java/JkManifest.java` (`merge`). Evidence: *from source, not re-checked*.
- **Native compilation never matches reachability metadata exactly**: `JkNativeCompilation.inferCoordinateFromPath`
  keeps `.jar` in the version (`1.2.3.jar`), so it falls back to the latest metadata. Evidence: *from source, not
  re-checked*.
- **`JkPathFile.copyReplacingTokens` and `PropFile` (app and setup) write without `TRUNCATE_EXISTING`**: a shorter new
  content leaves the old trailing bytes. Where: `api/file/JkPathFile.java`,
  `tool/builtins/app/PropFile.java`, `tool/builtins/setup/PropFile.java`. Evidence: *from source* (`PropFile`).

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
  `SonarqubeKBean.version` says a blank version uses an embedded client (it downloads the default version);
  `AppKBean` prints the app name instead of the tag in "Remote tag ... has been delete". Evidence: *from source, not
  re-checked*.

## Public API

- **`JkUnaryOperator.andThen(JkUnaryOperator)` calls itself: `StackOverflowError`.** Where:
  `core/src/main/java/dev/jeka/core/api/function/JkUnaryOperator.java`. Evidence: *from source*.
- **`JkProcResult.getStdout()`/`getStderr()` throw `MissingFormatArgumentException`** instead of the intended
  `IllegalStateException` when the output wasn't collected (`NO_COLLECT_MSG` has `%s` but no argument is passed);
  `getStderr` also tests `hasCollectedStdout()`. Same in `JkProcHandler.getOutput`. Where:
  `core/src/main/java/dev/jeka/core/api/system/JkProcResult.java`. Evidence: *from source*.
- **`JkCoordinate.resolveConflict` with `TAKE_LOWEST` always takes the other version**, even when higher. Where:
  `core/src/main/java/dev/jeka/core/api/depmanagement/JkCoordinate.java`. Evidence: *from source*.
- **`JkDependencySet`**: `Hint.lastAndIf(condition)` ignores `condition`; the `tokens` argument of `and(...)` is
  ignored; `and(Hint, JkDependencySet)` drops the other set's exclusions and version provider unless the hint is
  `before`. `JkQualifiedDependency.equals` compares qualifiers by reference. Evidence: *from source* (`lastAndIf`,
  `equals`), *from source, not re-checked* (others).
- **Wrong coordinates in `JkPopularLibs`**: `javax:avaee-api`, `logback-classicJava`, `jackson-core`/`jackson-databind`
  with a leading space, `jmysql-connector-java`, group `net.fs.ehcache` (`net.sf`), and the groups of
  `JAVAX_CDI_API`, `JAVAX_JSR250_API`, `SPRING_SECURITY_CORE`. `JkPomMetadata.addApache2License` uses a URL ending in
  `.htmll`. Evidence: *from source*.
- **`JkMvn.settingsXmlDoc()` reads `~/.m2/settings`, not `settings.xml`**, so it always returns null. Where:
  `core/src/main/java/dev/jeka/core/api/tooling/maven/JkMvn.java`. Evidence: *from source*.
- **`JkUtilsReflect`**: `PRIMITIVE_TO_WRAPPER` maps `short` and `void` to primitives, so `isCompatible` on a `short`
  parameter recurses until `StackOverflowError`; `methodWithSameNameAndArgType` compares a method's types with
  themselves. Evidence: *from source* (map), *from source, not re-checked* (method lookup).
- **`Jk3ColumnsText.of(...)` swaps `maxSize` and `middleSize`.** Evidence: *from source*.
- **`JkDockerBuild`**: `DockerfileTemplate.addCopy` ignores `optional` and uses `--chown=nonroot:nonrootg` (the group
  is `nonrootgroup`); `interpolate` tests `redoResult.equals(redoResult)`, so nested tokens aren't resolved again.
  Evidence: *from source, not re-checked*.
- **Repositories**: `JkRepo.copy()` drops the HTTP headers; named repos ignore `jeka.repos.<name>.headers.*`; an
  unknown name in `jeka.repos.download` puts `null` in the repo set; `JkRepoSet.withDefaultSigner` throws an NPE on
  read-only repos. Evidence: *from source, not re-checked*.
- **Publication and metadata**: `JkMavenPublication.publishLocal`/`publishLocalM2` skip the pre/post actions and the
  default signer; `JkMavenMetadata.addVersion` sorts versions as strings and takes the last added as `latest`;
  `JkCoordinateSearch.search` sends `wt=xm`; `JkResolvedDependencyNode.toStrings()`/`getChildren(JkModuleId)` throw on
  file nodes; `PomResolver.RESOLVED_POMS` is a non-thread-safe static cache keyed by coordinate only. Evidence: *from
  source, not re-checked*.
- **Other API bugs** (*from source, not re-checked*): `JkProperties.getTrimmedNonBlank` doesn't trim;
  `JkScaffold.lastJekaVersion()` returns the oldest version; `JkLog.consume` reflects on `accept` while decorators
  have `handle`; the legacy dependency-file parser tests `@` before `@@`, so global exclusions are never recognized;
  `JkColumnText` repeats the same text on wrapped lines; `JkHttpRequest.MultipartPart` can't hold a second part;
  `JkUrlFileProxy.get()` downloads twice; `JkAbstractPathTree.getWatchKeys` matches absolute paths;
  `JkInternalChildFirstClassLoader.getResources` misses parent resources; `JkUtilsNet.checkUntilOk` sets timeouts
  after `connect()`; `JkUtilsSystem.disableUnsafeWarning` looks up `Long.class` instead of `long.class`;
  `JkMavenProject.mvnDep` throws on lines with fewer than 3 parts; `JkUtilsPath.createFileSafely` logs with `{}`;
  `BcGpgDoer` logs the key with `%n`; `JkResourceProcessor.addInterpolators` takes a private type.

## Plugins

- **nexus**: `NexusKBean` applies `closeTimeout`/`readTimeout` after the configurators (overwriting them), and
  `closeAndRelease()` ignores both; the base URL drops a non-default port; with no credentials it sends
  `Authorization: basic null`. Where: `plugins/plugins.nexus/src/dev/jeka/plugins/nexus/`. Evidence: *from source*
  (port), *from source, not re-checked* (others).
- **sonarqube**: `setLogOutput` (and `logOutput`) has no effect; `setPathProperty` throws an NPE when
  `projectBaseDir` isn't set first. Evidence: *from source, not re-checked*.
- **jacoco**: source dirs are never passed to the report (HTML report without sources); the XML report path is logged
  even when no XML report is requested. Evidence: *from source, not re-checked*.
- **nodejs**: `NodeJsKBean.clean()` throws an NPE when no project is configured; `JkNodeJsProject.test()` logs
  "NodeJS build started". **kotlin**: `JkKotlinJvm.of()` creates an instance with a null compiler. Evidence: *from
  source, not re-checked*.

## Tests and CI


## Not bugs, but to plan
- Material for MkDocs reaches end of life on 2027-05-05.
- Update the old JARs vendored in `core/libs/`: the Jupiter 5.9.3 test jars of `core/libs/test` (the Platform 1.9.3
  jars of `core/libs/compile-only` stay old on purpose, see `JunitCompatibilityTest`) and the stale `-sources` jars
  (e.g. `classgraph-4.8.41-sources.jar` next to `classgraph-4.8.180.jar`).
- Known limitation: core tests fail with `test.fork=false` (`IllegalAccessError` on package-private classes). In-process, `JkTestProcessor.launch` loads tests in a child of the JeKa classloader, so core main classes come from the running JeKa: two runtime packages. Only projects on the JeKa classpath, as core, are affected; `test.fork=true` (the default) avoids it. A fix would need child-first loading, which loads JeKa twice.
