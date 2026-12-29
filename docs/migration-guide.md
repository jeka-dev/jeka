---
description: "Upgrade JeKa: the steps to move to 0.12 and the changes of its API cleanup, the removed deprecated elements, and the move from 0.10 to 0.11."
---

# Migration Guide

This page helps you upgrade JeKa. To migrate from Maven, see [Migrate a Maven Project](how-to/migrate-from-maven.md).

## From JeKa 0.11 to 0.12

JeKa 0.12 cleans up its public API before 1.0: some classes and members are renamed, removed or moved to internal
packages. A build or a plugin using them no longer compiles. A few KBean fields, one method and some options are renamed
too. Start with the steps below, then read the part that matches your build.

### Upgrade Steps

1. Upgrade to the last 0.11 release (0.11.83) first, and fix what it reports. From a version older than 0.11.75, first
   replace the elements of [Removed Deprecated Elements](#removed-deprecated-elements-after-jeka-01174): they are
   gone since 0.11.75.
2. Set the new version in `jeka.properties`:
   ```properties title="jeka.properties"
   jeka.version=0.12.0
   ```
3. Plugins released with JeKa (`dev.jeka:springboot-plugin`, `dev.jeka:jacoco-plugin`…, without version) follow the
   JeKa version: nothing to change. For a plugin with its own version (`dev.jeka:javafx-plugin:<version>`, third-party
   plugins), use a release built for JeKa 0.12: one built for 0.11 can fail to load if it uses a class that moved.
4. Run your usual commands and read the warnings: a property that no longer matches a field is reported, then ignored.
   ```text
   WARN: Property '@openapi.helpGenerator' does not match any field in openapi KBean. Execute 'jeka openapi: --doc' to see available fields.
   ```
5. If your IDE shows errors in `jeka-src`, run `jeka intellij: sync` (or `jeka eclipse: sync`) to load the new JeKa jar.

### If You Use Only `jeka.properties` and the Command Line

Most builds have nothing to change. Check these names in `jeka.properties`, your scripts and your CI:

| Before | In 0.12 | If you don't change it |
|---|---|---|
| The `base` KBean (`base: test pack`, `@base=on`, `@base.…`, `jeka.kbean.default=base`) | `jekasrc`: it builds the code of `jeka-src`; "base mode" is now "jeka-src mode" | Still works, with the warning `KBean name 'base' is deprecated: use 'jekasrc' instead.` |
| The `nodeJs` KBean (`nodeJs: build`, `@nodeJs=on`, `@nodeJs.…`) | `nodejs`, one lowercase word as the other KBeans | Still works, with the warning `KBean name 'nodeJs' is deprecated: use 'nodejs' instead.` |
| `@nodeJs.version` | `@nodejs.nodeVersion` | Warning; the default Node.js version is used. |
| `@openapi.helpGenerator` | `@openapi.generatorName` | Warning; the property is ignored. |
| `@maven.pub.predefinedRepo=OSSRH` | The [`centralportal` plugin](https://github.com/jeka-dev/jeka/blob/master/plugins/plugins.centralportal/README.md) | Warning; Sonatype OSSRH was shut down in 2025. |
| `jeka eclipse: all` | `jeka eclipse: syncAll`, as `intellij: syncAll` | Error: `Unmatched argument at index 0: 'all'`. |
| `--duration`, `--animations`, `--stderr` | `--log-duration`, `--log-animations`, `--log-stderr` | Still works: the former names are kept as hidden aliases. |
| `jeka-output/j2e-war` (exploded WAR) | `jeka-output/exploded-war` | A script or `Dockerfile` reading the folder doesn't find it. |

### Properties Renamed in 0.12.5

The options of the KBeans follow the same rules before 1.0: options on the same subject are grouped, a list has a plural name,
and the version of a tool is `xxxVersion`. A former name is reported by a warning, then ignored:

| Before | Since 0.12.5 |
|---|---|
| `@docker.jvmImageName`, `jvmBaseImage`, `jvmOptions`, `jvmNonRootUser`, `jvmAgents` | `@docker.jvmImage.name`, `jvmImage.base`, `jvmImage.jvmOptions`, `jvmImage.nonRootUser`, `jvmImage.agents` |
| `@docker.nativeImageName`, `nativeBaseImage`, `nativeNonRootUser` | `@docker.nativeImage.name`, `nativeImage.base`, `nativeImage.nonRootUser` |
| `@native.useMetadataRepo`, `metadataRepoVersion`, `metadataRepoExcludedModules`, `metadataRepoModuleVersions` | `@native.metadataRepo.enable`, `metadataRepo.version`, `metadataRepo.excludedModules`, `metadataRepo.moduleVersions` |
| `@jib.registryUsername`, `registryPassword`, `allowInsecureRegistries` | `@jib.registry.username`, `registry.password`, `registry.allowInsecure`; the environment variables are unchanged |
| `@kotlin.plugin.N`, `pluginOption.N`, `preset.N` | `@kotlin.plugins.N`, `pluginOptions.N`, `presets.N` |
| `@owasp.version` | `@owasp.owaspVersion` |

On the command line, a former name is an error: `jeka docker: build jvmImageName=my-app` becomes
`jeka docker: build jvmImage.name=my-app`. In `jeka-src`, the fields of the KBeans follow the same names:
`dockerKBean.jvmImage.base`.

The next releases of the external plugins do the same:

| Plugin | Before | After |
|---|---|---|
| `checkstyle`, `pmd`, `javafx` | `version` | `checkstyleVersion`, `pmdVersion`, `javafxVersion` |
| `pitest` | `outputFormats` | `formats` |
| `spotbugs` | `spotbugs: run`, `failOnBugs` (`false` by default) | `spotbugs: check`, `failOnViolation` (`true` by default). It runs with `project: checkQuality` and `project: build`, no longer after each compilation |

### If Your Build Has Java Code in `jeka-src`

Run your usual command with `--clean`, so that `jeka-src` is compiled again. For each compile error, find the class or method in the tables of
[API Changes by Package](#api-changes-by-package). The changes you are most likely to meet:

| Before | In 0.12 |
|---|---|
| `JkInit.kbean(...)`, `JkInit.runbase(...)` in a `main` method | `JkLauncher.kbean(...)`, `JkLauncher.runbase(...)` |
| `JkUtilsString`, `JkUtilsPath`, `JkUtilsSystem`… | The JDK or a public `Jk*` class (`JkPathTree`, `JkPathFile`, `JkOs`…): the `JkUtils*` classes are internal |
| A lookup returning `null` when it finds nothing (`JkGit.getCurrentBranch()`, `JkDependencySet.get(...)`…) | A `find…` method returning an `Optional`: add `.orElse(null)` to keep the former behavior |
| `dev.jeka.core.tool.JkException` | `dev.jeka.core.api.system.JkException` |
| `JkConstants.OUTPUT_PATH`, `JEKA_SRC_DIR`… | `JkLocator.OUTPUT_PATH`, `JkLocator.JEKA_SRC_DIR`… |
| `JkProcResult.hasSucceed()`, `assertSucceed()` | `isSuccess()`, `assertSuccess()` |
| `ProjectKBean.JkPackOptions`, `JkTestOptions`… | `ProjectKBean.PackOptions`, `TestOptions`… (`jeka.properties` is unchanged) |
| `dev.jeka.core.tool.builtins.base.BaseKBean`, as in `load(BaseKBean.class)` | `dev.jeka.core.tool.builtins.jekasrc.JekasrcKBean` |

Two changes don't show at compile time:

- `find(SomeKBean.class)` called from `init()` now returns only the KBeans already loaded at that time, and logs a
  warning. Move that code to a `@JkPostInit` method.
- A method that returned `null` and now returns an `Optional` (as `JkPathSequence.findEntryContainingClass(...)`) still
  compiles in `x.findEntryContainingClass(c) != null`, but an `Optional` is never `null`: the test is always true.
  Search your code for `!= null` and `== null` after a `find…` call, and use `isPresent()` or `isEmpty()`.

### If You Maintain a Plugin

Build the plugin against JeKa 0.12 and release a version for it, as step 3 says. Besides the changes above:

- Classes listed in [Classes moved to `dev.jeka.core.internal`](#classes-moved-to-devjekacoreinternal) are no longer
  public API: use the public replacement given there. Internal classes may change in any release. Their packages are
  annotated with JetBrains' `@ApiStatus.Internal`, so IntelliJ flags their use.
- Packages renamed: `api.tooling.nativ` → `api.tooling.nativeimage`, `api.j2e` → `api.war`; `api.http` is gone (use
  `java.net.http.HttpClient`).
- The API (`dev.jeka.core.api`) no longer depends on the KBean engine (`dev.jeka.core.tool`).

### API Changes by Package

The sections below list every change of the public API, with its replacement and the reason for it.

### Processes, properties and logs (`dev.jeka.core.api.system`)

| Removed or changed | Replacement | Why |
|---|---|---|
| `JkAbstractProcess.execCmd(...)`, `execCmdLine(...)` returning the process | They return the `JkProcResult` of the run | The result (exit code, output) was dropped. To run several commands, call them one after the other on the same process. |
| `JkAbstractProcess.setEnv(name, value)` | `addEnv(name, value)` | It adds one variable. |
| `JkAbstractProcess.redirectErrorStream(boolean)` | `setRedirectErrorStream(boolean)` | Same prefix as the other options. |
| `JkProcResult.hasSucceed()`, `assertSucceed()` | `isSuccess()`, `assertSuccess()` | English. |
| `JkProcHandler.getOutput()`, `getOutputMultiline()` | `getStdoutAsString()`, `getStdoutAsMultiline()` | Same names as `JkProcResult`. |
| `JkProperties.load(InputStream)`, `load(Supplier<InputStream>)`, `loadFromUrl(String)` | `JkProperties.ofInputStream(...)`, `ofUrl(String)` | All factories start with `of`. |
| `JkProperties.EMPTY`, `JkProperties.ENVIRONMENT_VARIABLES` | `JkProperties.of()`, `JkProperties.ofEnvironmentVariables()` | Factories, as in the rest of the API. |
| `JkInfo.getVersion()` | `JkInfo.getJekaVersion()` | `getVersion()` could return `null`. |
| `JkLocator.getJekaRepositoryCache()` | `JkLocator.getJekaRepositoryCacheDir()` | Same suffix as the other folders. |
| `JkLog.verbosity()`, `JkLog.isAnimationAccepted()` | `JkLog.getVerbosity()`, `JkLog.isAcceptAnimation()` | Getter names matching their setters. |
| `JkAnsi.yellow(s)`, `magenta(s)`, `green(s)` | `JkAnsi.colorize(JkAnsi.Color.YELLOW, s)`, ... | One way to colour text. |
| `JkAnsi.eraseAllLine()`, `moveCursorUp(n)`, `moveCursorLeft(n)` | `System.out.print(JkAnsi.of().eraseLine(JkAnsi.EraseKind.ALL))`, `JkAnsi.of().cursorUp(n)`, `JkAnsi.of().cursorLeft(n)` | The builder already does it. |
| `JkUtilsSystem.IS_WINDOWS`, `IS_MACOS`, `IS_LINUX` (in plugins) | `JkOs.isWindows()`, `isMacOs()`, `isLinux()` | `JkUtils*` classes are not part of the public API. |

### Utility classes (`dev.jeka.core.api.utils`)

The `JkUtils*` classes move to the internal package `dev.jeka.core.internal.utils`, without the `Jk` prefix
(`JkUtilsString` becomes `StringUtils`, `JkUtilsPath` becomes `PathUtils`...). Internal classes may change in any
release: use the public API instead.

| Removed | Replacement | Why |
|---|---|---|
| `JkUtilsPath.createDirectories(dir)`, `deleteIfExists(file)`, `deleteQuietly(...)`, `copy(...)` | `JkPathTree.of(dir).createIfNotExists()`, `JkPathTree.of(dir).deleteRoot()`, `JkPathFile.of(file).deleteIfExists()`, `JkPathFile.of(file).copyToDir(dir)` | `JkUtils*` classes are not part of the public API. |
| `JkUtilsZip.unzip(zip, dir)` | `JkZipTree.of(zip).copyTo(dir)` | Same. |
| `JkUtilsString.isBlank(s)` | `s == null \|\| s.isBlank()` | The JDK does it. |
| `JkUtilsString.parseCommandline(line)` | `JkProcess.ofCmdLine(...)`, `addParamsAsCmdLine(...)` | `JkUtils*` classes are not part of the public API. |
| `JkUtilsSystem.IS_WINDOWS`, `IS_MACOS`, `IS_LINUX` | `JkOs.isWindows()`, `isMacOs()`, `isLinux()` | Same. |
| `JkUtilsJdk.getJdk(distrib, majorVersion)` | `JkJdkCache.getJdk(distrib, majorVersion)` (`dev.jeka.core.api.java`) | The only `JkUtilsJdk` method plugins need: it stays public. |
| Other `JkUtils*` methods | The JDK, or a public `Jk*` class doing the same | Same. |

### File API (`dev.jeka.core.api.file`)

| Removed | Replacement | Why |
|---|---|---|
| `JkAbstractPathTree.of(Path)`, `of(String)` | `JkPathTree.of(...)` | `JkAbstractPathTree` is now abstract. |
| `streamBreathFirst()` | `streamBreadthFirst()` | Typo. |
| `createIfNotExist()` | `createIfNotExists()` | Aligned with the JDK (`Files.deleteIfExists`). |
| `deleteIfExist()`, `deleteRootIfExist()` | `deleteIfExists()`, `deleteRootIfExists()` | Same. |
| `JkPathFile.getChecksum(algorithm)` | `JkPathFile.checksum(algorithm)` | Trees and tree sets already use `checksum`. |
| `JkPathTreeSet.ofEmpty()` | `JkPathTreeSet.of()` | `JkPathSequence` and `JkPathMatcher` use `of()` for the empty instance. |
| `JkPathTree.withMatcher(JkPathMatcher)` | `withMatcher(PathMatcher)` (a `JkPathMatcher` is a `PathMatcher`) | Same signature as `JkPathTreeSet`. |
| `importFiles(Iterable<Path>, StandardCopyOption...)` | `importFiles(Iterable<Path>, CopyOption...)` | Same options as the other copy methods. |

### Java API (`dev.jeka.core.api.java`)

| Removed | Replacement | Why |
|---|---|---|
| `JkUrlClassLoader.of(paths)`, `of(paths, parent)` | `JkClassLoader.of(paths)`, `JkClassLoader.of(paths, parent)` | One wrapper for class loaders. |
| `JkUrlClassLoader.toJkClassLoader()`, `get()` | The `JkClassLoader` itself, `JkClassLoader.get()` | Same. |
| `JkManifest.of().loadFromFile(path)`, `loadFromJar(jar)`, `loadFromClass(clazz)`, `loadFromInputStream(in)` | `JkManifest.ofFile(path)`, `ofJar(jar)`, `ofClass(clazz)`, `ofInputStream(in)` | They read like factories: they are factories now. |
| `JkManifest.asTrimedString()` | `JkManifest.asTrimmedString()` | Typo. |

### Dependency management API (`dev.jeka.core.api.depmanagement`)

| Removed | Replacement | Why |
|---|---|---|
| `JkRepo.ofMavenOssrhDownloadAndDeploySnapshot`, `ofMavenOssrhDeployRelease`, `ofMavenOssrhPublicDownload`, `JkRepoSet.ofOssrhSnapshotAndRelease` | The [`centralportal` plugin](https://github.com/jeka-dev/jeka/blob/master/plugins/plugins.centralportal/README.md) to publish to Maven Central; `JkRepo.of(url)` for another Nexus | Sonatype OSSRH was shut down in 2025. |
| `@maven.pub.predefinedRepo=OSSRH`, `MavenKBean.createStandardOssrhRepos()`, `JkRepo.MAVEN_OSSRH_*` URLs | The [`centralportal` plugin](https://github.com/jeka-dev/jeka/blob/master/plugins/plugins.centralportal/README.md) | Same: these repositories no longer exist. |
| `JkRepo.getHeaders()` | `JkRepo.getHttpHeaders()` | Duplicate. |
| `JkCoordinate.withClassifiers(String)` | `JkCoordinate.withClassifier(String)` | Duplicate. |
| `JkRepoSet.getRepoConfigHavingUrl(String)` | Iterate `JkRepoSet.getRepos()` | Unused leftover. |
| `JkVersionProvider.getVersionOf(String)` returning `String` | Returns `JkVersion` (call `getValue()` for the text) | Same type as `getVersionOf(JkModuleId)`. |
| `JkVersionProvider.version(JkDependency)` | `JkVersionProvider.applyTo(JkDependency)` | Clearer name. |
| `JkQualifiedDependencySet.remove(...)` | `JkQualifiedDependencySet.minus(...)` | `and` / `minus` for immutable sets, as `JkDependencySet`. |
| `JkModuleId.getDotNotation()` | `JkModuleId.toDotNotation()` | Same prefix as `toColonNotation()`. |
| `JkQualifiedDependencySet.findByCoordinateGroupId(String)` | `findByModuleId(String)` | It takes a module id (`group:name`). |
| `JkDependencySet.normalised(...)` | `JkDependencySet.normalized(...)` | US spelling, as the rest of the API. |
| `JkDependencySet.toJavaCode(...)`, `toTxt(...)` | None: internal (`internal.depmanagement.DependencyTexts`) | Scaffolding helpers. |
| `JkDependencySet.withIdeProjectDir(Path)`, `getIdePathDirs()`, `minusModuleDependenciesHavingIdeProjectDir()` | None (`withIdeProjectDir` stays on each dependency) | IDE generation details, unused. |
| `JkQualifiedDependencySet.computeIdeDependencies(...)` | None: internal (`internal.depmanagement.IdeDependencies`); `JkIdeSupport` computes them | Same. |
| `JkCoordinate.cachePath()`, `cacheFileName()` | None: internal (`internal.depmanagement.CoordinateCache`) | Layout of the local cache. |
| `JkDependencySet.withGlobalTransitivityReplacement`, `hasDynamicVersions`, `hasDynamicAndResolvableVersions`, `getVersionResolvedCoordinateDependencies`, `withModuleDependenciesOnly` | None | Unused. |
| `JkDependencySet.withLocalExclusionsOn(moduleId, excluded...)` | Declare the exclusions on the dependency: `and(JkCoordinateDependency.of(...).andExclusions(...))` | Same. |

### Testing API (`dev.jeka.core.api.testing`)

| Removed | Replacement | Why |
|---|---|---|
| `JkTestProcessor.setForkingProcess(boolean)` | `JkTestProcessor.setFork(boolean)`; `isFork()` reads it | `setForkingProcess(JkJavaProcess)` keeps setting the process itself: two meanings, one name. |
| `JkTestProcessor.isEngineTestPresent()` | `JkClassLoader.ofCurrent().isDefined("org.junit.platform.engine.TestEngine")` | Internal check of the `jekasrc:` KBean. |
| `JkTestResult.getTimeStarted()`, `getTimeFinished()` returning `long` | Return `Instant`; `getDuration()` gives the difference | Typed times. |

`JkTestSelection` gets `setExcludePatterns(Collection)`, as `setIncludePatterns`.

### Project API (`dev.jeka.core.api.project`)

| Removed | Replacement | Why |
|---|---|---|
| `JkProjectFlatFacade.setBaseDir(Path)` | `JkProjectFlatFacade.setBaseDir(String)`, or `JkProject.setBaseDir(Path)` | The facade takes simple types; the typed model stays on `JkProject`. |
| `JkCompileLayout.emptySources()`, `setEmptyResources()` | `clearSources()`, `clearResources()` | Consistent names for the same kind of action. |
| `JkProject.ideSupportModifier` (a `Function`) | `JkProject.ideSupportCustomizer.append(ideSupport -> ...)` | A `JkConsumers` as the other customizers: several plugins can each add a change. |
| `JkProjectCompilation.skipJavaCompilation()` | `setSkipJavaCompilation(true)` | Setter, reversible, as the other options. |
| `JkProject.getDependenciesAsXml()` | `jeka project: depTreeAsXml` | Only used by this command. |

Added: `JkProjectFlatFacade.setJvmTargetVersion(int)` and `JkProjectPackaging.createShadeJar()` (conventional location, as
`createFatJar()`).

### Tooling API (`dev.jeka.core.api.tooling`)

| Removed | Replacement | Why |
|---|---|---|
| `JkGit.diiff(...)` | `JkGit.diff(...)` | Typo. |
| `JkGit.getVersionFromTag()` / `getVersionFromTag(prefix)` returning `String`, `JkGit.getJkVersionFromTag()` | `getVersionFromTag()` / `getVersionFromTag(prefix)` return `JkVersion` (call `getValue()` for the text) | One accessor per version, typed. |
| `JkVersionFromGit.getVersion()` returning `String`, `getVersionAsJkVersion()` | `getVersion()` returns `JkVersion` | Same. |
| Static `JkVersionFromGit.handleVersioning(buildable, prefix)` | `JkVersionFromGit.ofShared(baseDir, prefix).handleVersioning(buildable)` | Same method, static and instance. |
| `JkGit.getRemoteTagAsStrings(url)` | `JkGit.getRemoteTagNames(url)` | Clearer next to `getRemoteTags(url)`. |
| `JkDockerBuild.setExposedPorts(Integer...)` | `setExposedPorts(int...)` | Primitive type. |
| `JkDockerJvmBuild.setDownloadMavenRepos(...)` returning `JkDockerBuild` | Returns `JkDockerJvmBuild` | Chaining with the JVM build setters. |
| `JkDockerAppTester.getDockerBuild()` returning an unchecked `<T extends JkDockerBuild> T` | Returns `JkDockerBuild`: cast it if needed | No unchecked cast. |
| `JkIntelliJImlGenerator` | `JkIntellijImlGenerator` | Same casing as `JkIntellijIml` and `JkIntellijJdk`. |
| `JkIntelliJImlGenerator.computeIml2(includeJekaSrc, includeProject)` | `JkIntellijImlGenerator.computeModuleIml(includeJekaSrc, includeProject)` | Not a numbered name. |
| Package `dev.jeka.core.api.tooling.nativ` | `dev.jeka.core.api.tooling.nativeimage` | `nativ` only dodged the `native` keyword. |
| `JkNativeCompilation.toArgFileContent(...)` | None: internal | Command-line detail. |

### KBean engine API (`dev.jeka.core.tool`)

| Removed | Replacement | Why |
|---|---|---|
| `JkInit` | `JkLauncher` (same methods) | `JkInit` read like an annotation, next to `JkPreInit` and `JkPostInit`. |
| `JkRunbase.findRunbase(String)` returning `JkRunbase` | Returns `Optional<JkRunbase>`, empty when there is none (it used to throw) | `find…` returns an `Optional`, as for KBeans. |
| `JkRunbase.getChildRunbase(String)` | `JkRunbase.findChildRunbase(String)`, returning `Optional<JkRunbase>` | Same. |
| `JkRunbase.registerCLeanAction(...)` | `JkRunbase.registerCleanAction(...)` | Typo. |
| `JkRunbase.toRelPathName()` | `JkRunbase.getRelativeBaseDirName()` | Says what it returns. |
| `KBean.getBasePath(String)` | `KBean.resolve(String)` | It resolves a path against the base directory. |
| Overriding `KBean.cleanOutput()` | None: it is `final`, as the other base methods | |
| `PicocliMainCommand` | None: package-private | Command-line plumbing. |

### Crypto API (`dev.jeka.core.api.crypto`)

| Removed | Replacement | Why |
|---|---|---|
| `JkGpgSigner.ofStandardProject(Path)` | `JkGpgSigner.ofSecretRing(path, passphrase)`, or `ofStandardProperties()` for an armored key | Third variant of reading the configuration; unused. |

The parameters of `JkGpgSigner.ofSecretRing(Path, String)` and `ofDefaultGnuPg(String, String)` are renamed
`passphrase`, as everywhere else: no change in calls.

### Function, WAR and scaffold APIs

| Removed | Replacement | Why |
|---|---|---|
| `JkConsumers.append(JkConsumers)` (raw type) | `append(JkConsumers<T>)` | Typed. |
| `JkRunnables.fillWith(...)` returning `void` | Returns the `JkRunnables` | Chaining. |
| Package `dev.jeka.core.api.j2e`, `JkJ2eWarProjectAdapter` | Package `dev.jeka.core.api.war`, `JkWarProjectAdapter` | Names what it builds; J2EE is now Jakarta EE. |
| `JkJ2eWarProjectAdapter.setWebappPath(String)`, `setExtraStaticResourcePath(Path)` | `JkWarProjectAdapter.setWebappDir(Path)` (relative to the base dir), `setExtraStaticResourceDir(Path)` | `Path` and `…Dir`, as elsewhere. |
| `JkScaffold.createShellScripts(Path)` | None: internal | Used by the `setup` KBean only. |
| `JkScaffold.readResource(...)` public | `protected`, for scaffold subclasses | Helper. |

Added: `JkConsumers.insertBefore`, `insertAfter`, `replaceOrAppend`, `remove` and `contains`, as in `JkRunnables`.

### Lookups return an `Optional`

A lookup that may find nothing is named `find…` and returns an `Optional`, as `JkRunbase.findRunbase` and the KBean
`find` methods. Call `orElse(null)` to keep the former behavior. Getters of settings that may be unset still return
`null`, as documented.

| Removed | Replacement |
|---|---|
| `JkGit.getCurrentBranch()` | `findCurrentBranch()` (empty on detached HEAD) |
| `JkGit.getLatestTag()` | `findLatestTag()` |
| `JkGit.getRemoteTagCommit(url, tag)` | `findRemoteTagCommit(url, tag)` |
| `JkGit.getRemoteDefaultBranch(url)` | `findRemoteDefaultBranch(url)` |
| `JkGit.extractSuffixFromLastCommitMessage(prefix)` | `findSuffixInLastCommitMessage(prefix)` |
| `JkClassLoader.loadIfExist(className)` | `findClass(className)` |
| `JkRepoProperties.getRepoByName(name)` | `findRepoByName(name)` |
| `JkDependencySet.get(moduleId)` | `findByModuleId(moduleId)` |
| `JkDependencySet.getMatching(dependency)` | `findMatching(dependency)` |
| `JkVersionProvider.getVersionOf(...)` | `findVersionOf(...)`; `getVersionOfOrUnspecified(...)` is kept |
| `JkResolveResult.getVersionOf(moduleId)` | `findVersionOf(moduleId)` |
| `JkResolvedDependencyNode.getChild(moduleId)`, `getFirst(moduleId)` | `findChild(moduleId)`, `findFirst(moduleId)` |
| `JkMavenPublication.findFirstNonLocalRepo()` returning `null` | Returns an `Optional` |
| `JkPathSequence.findEntryContainingClass(className)` returning `null` | Returns an `Optional` |
| `JkQualifiedDependencySet.findExplicitDeclaredVersion(moduleId)` returning an unspecified version | Returns an empty `Optional` |

### API review: other changes

| Removed | Replacement | Why |
|---|---|---|
| Package `dev.jeka.core.api.http` (`JkHttpRequest`, `JkHttpResponse`) | None: internal (`internal.http.HttpRequest`, `HttpResponse`); use the JDK `java.net.http.HttpClient` in build code | Used only by JeKa itself. |
| `@nodeJs.version` | `@nodejs.nodeVersion` | `version` read as the project version; the other tool versions are `xxxVersion`. |
| `BaseKBean` (KBean `base`), package `dev.jeka.core.tool.builtins.base` | `JekasrcKBean` (KBean `jekasrc`), package `dev.jeka.core.tool.builtins.jekasrc`; `base` still works on the command line and in properties, with a warning | `base` was mistaken for runbase, base directory and child base; the KBean builds `jeka-src`. |
| `JkBaseScaffold`, `BaseKBean.BaseScaffoldOptions`, `BaseKBean.getBaseScaffold()` | `JkJekasrcScaffold`, `JekasrcKBean.JekasrcScaffoldOptions`, `JekasrcKBean.getJekasrcScaffold()` | Same. |
| `NodeJsKBean` (KBean `nodeJs`) | `NodejsKBean` (KBean `nodejs`); `nodeJs` still works, with a warning | The only KBean name in camelCase; the artifact and package are `nodejs`. |
| `@openapi.helpGenerator` (property) | `@openapi.generatorName` | The property had the name of the `helpGenerator` command. |
| `DockerKBean.JvmConfig` | `@docker.jvmImage.name`, `jvmImage.base`, `jvmImage.jvmOptions`, `jvmImage.agents` | Unused class duplicating these properties. |
| `jeka eclipse: all` | `jeka eclipse: syncAll` | Same name as `intellij: syncAll`. |
| Option classes of the KBeans with a `Jk` prefix: `ProjectKBean.JkPackOptions`, `JkTestOptions`, `JkLayoutOptions`, `JkCompilationOptions`, `JkRunOptions`, `JkProjectScaffoldOptions`, `JkPublishOptions`, `MavenKBean.JkPublicationOptions`, `JkScaffoldOptions`, `JkGitVersioning` | The same names without `Jk` (`ProjectKBean.PackOptions`, `ScaffoldOptions`, `GitVersioning`…); `jeka.properties` is unchanged | Engine classes have no `Jk` prefix, as `JekasrcKBean.JekasrcScaffoldOptions` or `BundleKBean.JlinkOptions`. |
| `--duration`, `--animations`, `--stderr` | `--log-duration`, `--log-animations`, `--log-stderr` (short options `-ld` and `-la` unchanged); the former names still work, hidden from the help | All log options start with `--log-`, as `--log-style`. |
| `dev.jeka.core.tool.JkException` | `dev.jeka.core.api.system.JkException` | The API no longer depends on the KBean engine. |
| `JkConstants.OUTPUT_PATH`, `JEKA_WORK_PATH`, `JEKA_SRC_DIR`, `JEKA_SRC_CLASSES_DIR`, `PROPERTIES_FILE` | `JkLocator.OUTPUT_PATH`, ... (same names) | Same. The other `JkConstants` (property names) stay in `dev.jeka.core.tool`. |
| Packages `dev.jeka.core.api.*.embedded` | `dev.jeka.core.internal.*.embedded` (`JkJsonImpl` → `JsonImpl`, `JkAnsiConsoleImpl` → `AnsiConsoleImpl`) | Implementations loaded by JeKa, not API. |
| Package `dev.jeka.core.tool.builtins.tooling.nativ` | `dev.jeka.core.tool.builtins.tooling.nativeimage` (the `native:` KBean name is unchanged) | Same name as `api.tooling.nativeimage`. |
| `jeka-output/j2e-war` (exploded WAR) | `jeka-output/exploded-war` | `j2e` is gone. |
| `JkCompileLayout.addResource(...)` | `addResources(...)` | Same name as `addSources(...)`. |
| `JkCompileLayout.getClassDirPath()` | `resolveClassDir()` | Duplicate. |
| `JkProject.fullBuildTask()` | `fullBuild()` | Duplicate, unused. |
| `JkResourceProcessor.addInterpolation(String...)` | `addInterpolator(Map)`, or `addInterpolator("**", key1, value1, ...)` | Duplicate. |
| `JkPathTree.copyTo(...)` returning the number of copied files | Returns the tree, as `JkPathTreeSet.copyTo(...)` | Chaining, one behavior. |

### Engine entry points and `find()` (#470)

| Removed | Replacement |
|---|---|
| `Main.exec(...)`, `Main.release()` (deprecated) | `JkLauncher.runbase(...)`, `JkLauncher.kbean(...)`, `JkLauncher.release()` |
| `JkRunbase.find(Class)` loading a KBean of the command line or of the properties while the runbase initializes | `find()` returns only the KBeans already loaded at that time, with a warning: move the code from `init()` to a `@JkPostInit` method |

### Tooling API review

| Removed | Replacement | Why |
|---|---|---|
| `JkGit.getVersionFromCommitMessage(prefix)` returning `String` | Returns `JkVersion` | Same type as `getVersionFromTag()`. |
| Static `JkGit.exec(Object...)` | `JkGit.of().execCmd(...)` | Duplicate of the instance methods. |
| `JkGit.tagRemote()` | `jeka git: tagRemote` | It prompts the user: a command, not API. |
| `JkGit.Tag.ofGitCmdlineResult(...)` | None: package-private | Parsing detail. |
| `JkDocker.prepareExecJekaInDocker(...)`, `execJekaInDocker(...)` | `JkDocker.of().addParams("run", ...).exec()` | Unused. |
| `DockerfileTemplate.render(JkDockerBuild)` | `render()` | The parameter was not used. |
| `JkIntellijJdk.of(String)` | `JkIntellijJdk.ofName(String)` | Duplicate. |
| `JkIntellijIml.setIsModuleBaseJekaSrc(boolean)` | `setForJekaSrc(boolean)` | Clearer name. |
| `JkIntellijIml.Content.excludePattern`, `url` fields | `setExcludePattern(...)`, `setUrl(...)` and getters | No public mutable fields. |
| `JkIntellijIml.SourceFolder.getUrl()` | `getPath()` | It returns a `Path`, as `ExcludeFolder.getPath()`. |
| `new JkIntellijIml.ExcludeFolder(path)` | `ExcludeFolder.of(path)` | Factory, as `SourceFolder.of(...)`. |
| `JkIntellijImlGenerator.computeIml(includeJekaSrc, includeProject)` | `computeModuleIml(includeJekaSrc, includeProject)` | Not mistaken for `computeIml(isForJekaSrc)`. |
| `JkNativeCompilation.setIncludesAllResources(boolean)` | `setIncludeAllResources(boolean)` | Grammar. |

### Classes moved to `dev.jeka.core.internal`

These classes are not part of the public API anymore. They move to `dev.jeka.core.internal`, in a sub-package named
like their former one, without the `Jk` prefix. Internal classes may change in any release.

| Moved class | New internal class | Public replacement |
|---|---|---|
| `api.crypto.gpg.JkGpgVerifier` | `internal.crypto.gpg.GpgVerifier` | |
| `api.crypto.gpg.JkInternalGpgDoer` | `internal.crypto.gpg.GpgDoer` | `JkGpgSigner` |
| `api.file.JkUrlFileProxy` | `internal.file.UrlFileProxy` | `java.net.http.HttpClient` |
| `api.function.JkStreamDecorator` | `internal.function.StreamDecorator` | `JkPathTree.stream()` |
| `api.j2e.JkJ2eWarArchiver` | `internal.war.WarArchiver` | `JkWarProjectAdapter` |
| `api.marshalling.json.JkJson` | `internal.marshalling.json.Json` | |
| `api.java.JkInternalChildFirstClassLoader`, `JkInternalEmbeddedClassloader`, `JkInternalJarShader`, `JkJarPacker`, `JkJarWriter` | `internal.java.ChildFirstClassLoader`, `EmbeddedClassloader`, `JarShader`, `JarPacker`, `JarWriter` | `project: pack`, `JkProjectPackaging` |
| `api.java.JkInternalClassFile` | `internal.java.classfile.ClassFile` | `JkClassLoader.findClassesHavingMainMethod()` |
| `api.java.tools.JkJdeps`, `JkJlink`, `JkJpackage` | `internal.java.tools.Jdeps`, `Jlink`, `Jpackage` | `bundle:` KBean |
| `api.marshalling.xml.JkDomDocument`, `JkDomElement`, `JkDomXPath` | `internal.marshalling.xml.DomDocument`, `DomElement`, `DomXPath` | |
| `api.project.JkDependenciesTxt` | `internal.project.DependenciesTxt` | `jeka.project.deps` file, `JkProject` |
| `api.system.JkAnsiConsole` | `internal.system.AnsiConsoleSupport` | `JkAnsi` |
| `api.system.JkBusyIndicator`, `JkConsoleSpinner`, `JkPrompt` | `internal.system.BusyIndicator`, `ConsoleSpinner`, `Prompt` | |
| `api.text.Jk2ColumnsText`, `Jk3ColumnsText` | `internal.text.TwoColumnsText`, `ThreeColumnsText` | `JkColumnText` |
| `api.tooling.eclipse.JkEclipseClasspathGenerator`, `JkEclipseProjectGenerator` | `internal.tooling.eclipse.EclipseClasspathGenerator`, `EclipseProjectGenerator` | `eclipse:` KBean |
| `api.tooling.intellij.JkIntellijCompilerXml`, `JkIntellijImlReader`, `JkIntellijMiscXml`, `JkIntellijModulesXml` | `internal.tooling.intellij.IntellijCompilerXml`, `IntellijImlReader`, `IntellijMiscXml`, `IntellijModulesXml` | `JkIntelliJImlGenerator`, `intellij:` KBean |
| `api.depmanagement.JkCoordinateSearch` | `internal.depmanagement.CoordinateSearch` | |
| `api.depmanagement.engine.*` | `internal.depmanagement.engine.*` | `JkDependencyResolver`, `JkMavenPublication` |
| `api.depmanagement.publication.JkArtifactPublisher`, `JkInternalPublisher`, `JkMavenMetadata`, `JkPomTemplateGenerator` | `internal.depmanagement.engine.ArtifactPublisher`, `Publisher`, `MavenMetadata`, `PomTemplateGenerator` | `JkMavenPublication` |
| `api.depmanagement.resolution.JkInternalDependencyResolver` | `internal.depmanagement.engine.DependencyResolver` | `JkDependencyResolver` |
| `api.tooling.maven.JkMavenProject`, `JkMvn`, `JkPom` | `internal.tooling.maven.MavenProject`, `Mvn`, `Pom` | `maven:` KBean, `JkMavenPublication` |

`JkIntellijIml.toDoc()` is replaced by `toXml()`, returning the XML text.
`JkInfo.setVersion` is removed from the public API: the version is the one of the running JeKa.

## Removed Deprecated Elements (after JeKa 0.11.74)

The API, properties, commands and annotations deprecated in previous versions have been removed. A build still using
one of them no longer compiles or runs. All replacements already exist in JeKa 0.11.74, so you can switch before
upgrading.

### Properties and Files

JeKa stops with a message naming the replacement when it finds one of these:

| Removed | Replacement |
|---|---|
| `jeka.inject.classpath` | `jeka.classpath` |
| `jeka.default.kbean` | `jeka.kbean.default` |
| `dependencies.txt` file | `jeka.project.deps` file |

### Commands and KBean Properties

| Removed | Replacement |
|---|---|
| `intellij: iml` | `intellij: sync` |
| `intellij: allIml` | `intellij: syncAll` |
| `eclipse: files` | `eclipse: sync` |
| `gradle: wrapBuild` | `gradle: wrapPackage` |
| `@project.compilation.javaVersion` | `@project.javaVersion` |
| `@intellij.suggestedJdkName` | None: it had no effect. |

### Annotations

| Removed | Replacement |
|---|---|
| `@JkInjectClasspath` | `@JkDep` |
| `@JkInjectCompileOption` | `@JkCompileOption` |
| `@JkInjectProperty` | `@JkPropValue` |
| `@JkInjectRunbase` | `@JkInject` |

### Java API

| Removed | Replacement |
|---|---|
| `JkProject.testing` | `JkProject.test` |
| `JkProject.packaging` | `JkProject.pack` |
| `JkProject.packActions` | `JkProject.pack.actions` |
| `JkProject.pack()` | `JkProject.pack.run()` |
| `JkProject.setJarMaker(...)` | `JkProject.pack.setJarMaker(...)` |
| `JkProject.CREATE_JAR_ACTION` | `JkProjectPackaging.CREATE_JAR_ACTION` |
| `JkProject.DEPENDENCIES_TXT_FILE` | `JkProject.PROJECT_DEPENDENCIES_FILE` |
| `JkProjectTesting.testProcessor` | `JkProjectTesting.processor` |
| `JkProjectTesting.testSelection` | `JkProjectTesting.selection` |
| `JkTestProcessor.launch()` | `JkTestProcessor.run()` |
| `JkPathSequence.getEntries()` | `JkPathSequence.toList()` |
| `JkPathSequence.getEntry(int)` | `JkPathSequence.getElement(int)` |
| `JkPathTree.getRelativeFiles()`, `JkZipTree.getRelativeFiles()` | `stream().excludeDirectories().relativizeFromRoot()` |
| `JkUtilsIterable.listOf(T...)` | `List.of(...)` or `Arrays.asList(...)` |
| `JkUtilsNet.sendHttpRequest(...)`, `JkUtilsNet.downloadFile(...)`, `JkUtilsNet.BasicHttpResponse` | `java.net.http.HttpClient` |
| `JkResolutionParameters.JkConflictResolver.LATEST_VERSION` | `JkResolutionParameters.JkConflictResolver.DEFAULT` |
| `IntellijKBean.configureIml(...)` | `IntellijKBean.customizeIml(...)` |

## From JeKa 0.10 to 0.11

### Command Line and Wrapper

The command line has been unified: `jekaw` has been replaced by `jeka`.

The wrapper is now entirely included in the shell scripts.

The `jeka.version` property is now located in the `jeka.properties` file along with other properties.

### Project Structure

The nested `jeka` directory has been removed in favor of a flat structure.

Also, the entire wrapper is contained inside shell scripts, so the `jeka/wrapper` directory is no longer needed.

- `jeka/def` directory -> `jeka-src`
- `jeka/output` -> `jeka-output`
- `jeka/.work` -> `.jeka-work`
- `jeka/local.properties` -> `jeka.properties`
- `jekaw.bat` -> `jeka.ps1`
- `jekaw` -> `jeka`
- `jeka/project-dependencies.txt` -> `jeka.project.deps`
- `jeka/project-libs` directory -> `libs`

### Major API Changes

- KBean classes are now suffixed with `KBean` instead of `JkBean` (e.g., `ProjectKBean`).
- `JkBean.getBean()` -> `KBean.load()`

### Properties

- `jeka.classpath.inject` -> `jeka.classpath`
- KBean field reference has changed from `myKBean#xxx` to `@myKBean.xxx`.

### Command Line

- KBean method invocation has changed from `myKBean#pack` to `myKBean: pack`.
  
  Example: `project#pack project#tests.skip=true`
  
  Is now: `project: pack test.skip=true` 

- Use `jeka --help` as a starting point for command-line help.
