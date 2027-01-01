# 0.12.5

Builds are faster after a change, without any daemon: Kotlin compiles only the files affected, the tests are not compiled again
for nothing, and JeKa itself starts faster. Maven and Gradle applications compile to native executables without any native
configuration in their build. On Windows, they run from their Git repository, and JeKa works from PowerShell 7.

## Upgrade notes

- **Some options of the KBeans are renamed**, for the same rules everywhere before 1.0: `docker` (`jvmImage.*`, `nativeImage.*`),
  `native` (`metadataRepo.*`), `jib` (`registry.*`), `kotlin` (`plugins`, `pluginOptions`, `presets`) and `owasp`
  (`owaspVersion`). A former name shows a warning in `jeka.properties`, then is ignored; on the command line, it is an error.
  See [the migration guide](docs/migration-guide.md#properties-renamed-in-0125) for the table.
- **nodejs plugin**: with `@nodejs=on`, the JS application is now built with the project as soon as `buildCmd` or `testCmd` is
  set. To keep the project unchanged, set `@nodejs.configureProject=false`.
- **Update the wrappers** (`jeka` and `jeka.ps1`) of your projects: the faster start and the Kotlin incremental compilation
  need them.

## Breaking Changes

- The options of several KBeans are renamed, for the same rules everywhere before 1.0: `docker` (`jvmImage.*`, `nativeImage.*`),
  `native` (`metadataRepo.*`), `jib` (`registry.*`), `kotlin` (`plugins`, `pluginOptions`, `presets`) and `owasp`
  (`owaspVersion`). A former name in `jeka.properties` shows a warning, then is ignored. See
  [the migration guide](docs/migration-guide.md#properties-renamed-in-0125) for the table.

## Breaking Changes

- The options of several KBeans are renamed, for the same rules everywhere before 1.0: `docker` (`jvmImage.*`, `nativeImage.*`),
  `native` (`metadataRepo.*`), `jib` (`registry.*`), `kotlin` (`plugins`, `pluginOptions`, `presets`) and `owasp`
  (`owaspVersion`). A former name in `jeka.properties` shows a warning, then is ignored. See
  [the migration guide](docs/migration-guide.md#properties-renamed-in-0125) for the table.

## Improvements

- **nodejs plugin**: `@nodejs=on` is enough to build and test the JS application with the project: `configureProject` is now `true`
  by default, as in the other plugins. A project with only `testCmd` no longer fails on `pack`.
- JeKa warns when *src/main/kotlin* or *src/test/kotlin* holds sources that nothing compiles, as the `kotlin` plugin is not
  initialized. They were ignored silently.
- The README of each plugin has the same plan, and says whether the plugin must be initialized, with its commands with and
  without it.
- `jeka <kbean>: --doc` gathers in one section, "On initialization", what `@<kbean>=on` does: the `@JkDoc` texts of the `init()`,
  `@JkPreInit` and `@JkPostInit` methods, by KBean they act on. The texts of the plugins are completed.
- The `gradle` KBean always runs Gradle with `--no-daemon`: its builds are one-off, on the JDK selected by JeKa, and they no
  longer leave a daemon in memory. `args=--daemon` brings it back.
- `jeka -r <url>#<commit>` and `app: install repo=<url>#<commit>` run and install a given commit, with its full hash. Unlike a
  tag, it can't be moved to other code.
- The `openapi` plugin launches a generator only when its spec, its options or its version changed. Otherwise, it restores the
  last generated sources, even after `--clean`: on a small project, a build with nothing changed takes 0.4 s instead of 1.3 s,
  without any daemon. A spec at a URL or split in several files is still generated at each build. `@openapi.useCache=false`
  turns this off.
- `maven: wrapPackage native: compile` and `gradle: wrapPackage native: compile` compile the fat JAR of a Maven or Gradle build
  to a native executable: the build needs no GraalVM plugin. `app: install runtime=NATIVE` does the same. Spring Boot
  applications still need the GraalVM plugin of their build.
- `centralportal: publishAll` publishes all the modules of a multi-module build to Maven Central in a single deployment: all of
  them, or none. It counts once in the monthly limits of Maven Central, instead of once per module.
- An error in the Kotlin sources shows the messages of the compiler only. They came after the whole command of the compiler, with
  one line per jar of the classpath. `--verbose` still shows it.
- `Resolving dependencies...` is no longer printed when the output isn't a terminal, as in a file or for an AI agent: this line
  is erased once done, which only a terminal does. `--verbose` still shows it.
- `${my.prop:default}` in a property gives a default value to a reference, which can be empty: `${release.password:}`. The
  builds that don't need the password no longer fail when its environment variable is not set.
- Kotlin sources are no longer compiled again when nothing changed since the last build: sources, classpath, options and version
  of the compiler.
- A change in the Kotlin sources compiles only the files it affects, from Kotlin 2.4.0, without any daemon: with 400 files, a
  change in one of them compiles in 4 s instead of 30 s. It uses the Build Tools API of Kotlin, still experimental: if it fails,
  JeKa compiles everything. So it does with a compiler plugin that Kotlin doesn't publish itself, with JVM options and with
  `--verbose`. `jeka.kotlin.compiler.incremental=false` turns it off.
- The Kotlin compiler is loaded once in the JVM of JeKa, instead of starting a JVM for the main sources, then for the test ones:
  the builds of a small Android application take half the time after a change. It still has its own JVM with JVM options, with
  `--verbose`, or with `-Djeka.kotlin.compiler.inProcess=false`. The wrappers of JeKa 0.12.3 and 0.12.4 (`jeka` and `jeka.ps1`)
  don't leave enough room for it: with them, it keeps its own JVM, and compiles everything. Update them to get faster builds.
- A change that the tests can't see, as in the body of a method, no longer compiles the test sources again: only the main
  ones ([#758](https://github.com/jeka-dev/jeka/issues/758)). Tests still run again. With an annotation processor, a
  compiler plugin or a compiler set by the build, they are compiled as before.
- **Faster multi-module builds**: the libraries stay opened between the compilations of the modules
  ([#778](https://github.com/jeka-dev/jeka/issues/778)). A `--clean` build of 4 Spring Boot modules is 8% faster.
- **Incremental Java compilation**, experimental and off by default: with `@project.compilation.incremental=true`, a change
  compiles only the sources it affects, without any daemon ([#759](https://github.com/jeka-dev/jeka/issues/759)), and only
  the tests which can see it ([#766](https://github.com/jeka-dev/jeka/issues/766)). JeKa compiles everything when it can't tell, as with annotation processors.
- Commands start faster: JeKa starts from an archive of its classes (CDS), without any daemon. On a small project, `project: info`
  and an up-to-date `project: compile` take about 30 % less time, and compiling 50 classes 20 % less. JeKa creates the archive
  at the end of the first build compiling Java, which takes about half a second longer, but not in the run that downloads JeKa:
  a machine without cache would throw it away. `JEKA_CDS=on` creates it anyway, `JEKA_CDS=off` turns it off.
  Update the wrappers (`jeka` and `jeka.ps1`) of a project to benefit from it ([#762](https://github.com/jeka-dev/jeka/issues/762)).
- `JkProject.setOutputDir` also applies to the sources generated by annotation processors.

## Bug Fixes

- **In a multi-module build, `project: test` and `project: compile` used the previous jar of a changed module**, so that
  a build could pass when it should fail ([#768](https://github.com/jeka-dev/jeka/issues/768)). The jar is now updated when
  the sources of the module changed. A change in the body of a method doesn't compile the modules depending on it.
- **`--parallel` often failed on a first build** when several modules import the same BOM, as the Spring Boot one
  ([#771](https://github.com/jeka-dev/jeka/issues/771)).
- **`customizeFatJarContent` had no effect on a fat jar** ([#773](https://github.com/jeka-dev/jeka/issues/773)).
- **The test reports of a module run from the root of a multi-module build are in the *jeka-output/test-report* of this module.**
  They were in the one of the root, where each module overwrote those of the previous one. The report folder set with
  `JkProjectTesting#setReportDir` is also used.
- **A repository that asks to wait for a long time no longer freezes the build:** on HTTP 429 (too many requests), JeKa waited for as
  long as the `Retry-After` header said, without a message. Above 2 minutes, the build now fails at once with the reason, and
  a wait of more than 5 seconds is displayed.
- **`depTree` tells which module of a Kotlin Multiplatform library is used**, as `okhttp:5.4.0 [Android variant: okhttp-android]`. The
  tree showed `okhttp-jvm` as used in an Android project, though it is replaced. In the classpath, the jars of Android libraries, all
  named `classes.jar`, are displayed with their library. How the module is chosen is now documented.
- **A download that stops in the middle of a file no longer blocks the build forever:** when a repository sends nothing for 60
  seconds, JeKa tries again. Only the start of the response had a timeout.
- **A module built from another directory is no longer compiled again:** `jeka project: test` at the root of a multi-module build,
  then `jeka project: pack` in one of its modules, compiled this module and the ones it depends on again, with nothing changed.
- **nexus plugin**: `jeka nexus: closeAndRelease` works on its own. It did nothing unless the command line also named `maven:`.
- On Windows, Maven and Gradle applications run from their Git repository (`jeka -r <url> -p`) or installed with
  `app: install` now build: JeKa didn't find their wrapper (`mvnw.cmd`, `gradlew.bat`) when launched from another directory.
- On Windows with PowerShell 7, `jeka.ps1` installs a JDK (it failed with `Cannot move item`), and `jeka -p` runs JAR files
  (it failed with `Unable to access jarfile`).
- On Windows, accents and symbols (`⏱`, `✓`…) no longer show as odd characters: `jeka.ps1` sets the console to UTF-8 while JeKa
  runs. The consoles that can't show the symbols get plain text instead.
- On Windows, `jeka.version=master-SNAPSHOT` downloads the snapshot of JeKa: it failed with `(403) Forbidden`.
- On Windows, `native: compile` works with `@native.includeAllResources=true`: `native-image` failed with error code 255.
- On Windows, `app: install` deletes the former clone of an application more reliably: it waits for the files briefly used by
  another program, and names the one that stays locked. A directory that can't be deleted, as the current one of a terminal,
  is no longer an error once empty: `app: install` and `jeka -ru` clone into it. `JkPathTree.deleteRoot()` and
  `deleteContent()` delete read-only files.
- `intellij: sync` writes the same files on every machine: `modules.xml` no longer gets paths with `\` on Windows, which also
  listed a module twice, and `.iml` files no longer contain absolute paths to the jars of other modules or of the user home.
- An Android application no longer gets both the Android module and the JVM one of a Kotlin Multiplatform library, as with
  `androidx.datastore:datastore-preferences` 1.1.7 and 1.2.1: D8 failed with `Type ... is defined multiple times`.
- Two JeKa commands run at the same time can download the same JDK: each one now appears complete in the cache, or not at all.
  One of them failed when it used the JDK that the other was still copying.
- Two JeKa commands run at the same time can download the Kotlin compiler: on its first use, one of them failed with
  `FileAlreadyExistsException`.

# 0.12.4

Mostly a bug-fix release: JavaFX applications packaged with `bundle: pack` start, Java sources can use the Kotlin classes of
the same project, and multi-module builds run from another directory. Builds that generate sources or resources also
compile less.

## Improvements

- The page [Customize a Build in Java](docs/how-to/customize-build.md) shows how to generate Java sources, and how to run code
  once the jar is created. It also shows how to use a library in a custom task, and tells when each hook runs.
- `jeka --llms` shows the hook points of the build in a short class to copy.
- `scaffold.javaVersion=21` sets the Java version of the generated project. `jeka --llms` starts with a single command using
  it, which leaves only dependencies and code to write.
- `project: scaffold` writes the `moduleId` given in the command line to `jeka.properties`: it was ignored.
- `jeka --version` tells AI agents, on the standard error, to run `jeka --llms`.
- Builds adding an action to `project.compilation.preCompileActions`, e.g. to generate resources, no longer compile the Java
  sources each time: the actions still run on each build, then the compilation is skipped if they changed nothing for the
  compiler. This also applies to `@project.sbom.embed=true` and to the `kotlin` plugin, for the Java sources: Kotlin sources
  are still compiled each time. Compile actions added by the build and post-compile actions still turn the check off
  ([#709](https://github.com/jeka-dev/jeka/issues/709)).
- The online `llms.txt` and `llms-full.txt` first tell AI agents to run `jeka --llms` when JeKa is installed, as this guide
  is the one of the version in use.

## Fixes

- Java sources are compiled again once `project.compilation.setSkipJavaCompilation(true)` is removed from a build: with
  resources in the project, the compilation could be skipped as up to date, leaving no class.
- With the `kotlin` plugin, Java sources can use the Kotlin classes of the same project: the compilation failed with
  `cannot find symbol`. More generally, Java sources can use the classes that a pre-compile action writes in the class
  directory.
- `jeka -r ./my-project project: pack`, run from the directory above a multi-module project, no longer fails with
  `No runbase ... found` when a module depends on another one. `JkRunbase.findRunbase` also finds the runbases in this case
  ([#715](https://github.com/jeka-dev/jeka/issues/715)).
- `bundle: pack` includes the modules of the project in the bundled application: a JavaFX application no longer needs
  `@bundle.customJre=true` to start (it failed with `NoClassDefFoundError: javafx/application/Application`).
- `@bundle.jpackage.options.all.--add-modules=JDEPS-COMPUTE` works again: it failed with
  `Module JDEPS-COMPUTE not found`. It accepts other modules too, as `JDEPS-COMPUTE,java.sql`.
- `bundle: pack` with `@bundle.customJre=true` no longer fails when a dependency is a Java module requiring another
  dependency (`FindException: Module ... not found`).
- A dependency resolver caching its results in memory, as the one of a project, resolves again when the resolution
  parameters or the module holder change: it returned the first result. So a missing dependency, tolerated when generating
  the IDE files, could go unnoticed in the rest of the same command.
- A Spring Boot application written in `jeka-src` no longer fails on `@PathVariable long id` (`Name for argument of type
  [long] not specified`): the Java code of `jeka-src` is compiled with `-parameters`.

# 0.12.3

Less to read before creating a project, for people and AI agents: `scaffold` shows what it generated, and `jeka --llms` is
shorter. Commands start faster, snapshots of JeKa are published again, and files can be copied out of a zip.

## Upgrade notes

- JeKa now runs with the fast JIT compiler of the JVM only (see below). If a very large build gets slower, set
  `JEKA_OPTS="-XX:TieredStopAtLevel=4"` to restore the former behaviour.

## Improvements

- Commands start faster: the JVM running JeKa uses its fast JIT compiler only (`-XX:TieredStopAtLevel=1`). On a small
  project, `project: info` and an up-to-date `project: pack` take about 15 % less time. Programs run with `-p` and forked
  tests are not concerned ([#699](https://github.com/jeka-dev/jeka/issues/699)).
- `jeka --llms` starts with the commands creating a project, and what to change in the generated files, so that an AI agent
  can start without reading the documentation. The build of JeKa fails if this section is missing or not the first one.
- `project: scaffold` and `jekasrc: scaffold` list the files they created; `project: scaffold` also displays the generated
  `jeka.properties` and `jeka.project.deps`, and gives the next command.
- `scaffold.kind=EMPTY` also applies to Spring Boot projects: no sample code is generated.
- `jeka --llms` is shorter: it has a complete Spring Boot example, and only the names of the topics. `jeka --llms topics`
  describes them. `jeka --help` mentions `jeka --llms` in its first lines.
- `jeka --llms` tells that custom build steps are plain Java, and where to find examples to copy. The page
  [Customize a Build in Java](docs/how-to/customize-build.md) shows how to extract files from a zip, and downloads a file
  under a temporary name until its checksum is verified.
- Snapshots are published again: each push to `master` publishes `master-SNAPSHOT`, JeKa and its plugins, in the
  [snapshot repository of Maven Central](https://central.sonatype.com/repository/maven-snapshots/). The launchers find a
  `-SNAPSHOT` version there, also in a repository storing timestamped file names
  ([how to use it](docs/how-to/network-ci.md#use-a-snapshot-of-jeka)).

## Fixes

- A repository given by its URL with a username and a password (`jeka.repos.publish=https://…`) receives the `Authorization`
  header once: it was sent twice, which some servers refuse with HTTP 400, such as the snapshot repository of Maven Central.
- `JkPathFile.copyToDir` and `JkPathTree.importFiles` copy files taken from a zip (`JkZipTree`): they failed with a
  `ProviderMismatchException`.
- `JkPathFile.fetchContentFrom` no longer creates an empty file, nor empties an existing one, when the URL cannot be opened.
- `project: depOutdated` and `depUpgrade` no longer fail with a `StackOverflowError` on an extremely long version.

# 0.12.2

A bug-fix release: `jeka-update` works on Windows and when Maven Central throttles, `jeka` runs from PowerShell 7, and
forked tests get the right context class loader. JeKa also no longer downloads Gson.

## Upgrade notes

- On Windows, `jeka-update` of JeKa 0.12.1 and before doesn't replace the installed version (see below). To upgrade, run
  the installation command again: `iex "& { $(iwr -useb https://jeka.dev/install.ps1) } install"`.

## Improvements

- New external plugin: [`pmd`](https://github.com/jeka-dev/pmd-plugin) finds common programming flaws in Java sources with
  PMD, and can import its rules from the quality profile of a SonarQube project.
- JeKa no longer downloads Gson: a small internal reader and writer handles the JSON it needs, for the SBOM, the reports of
  `depOutdated`, the GraalVM metadata and the `centralportal` plugin. In JSON files, characters such as `=`, `&` or `<` are
  now written as they are, no longer as `\u003d`: the serial number of a reproducible SBOM may differ from the one written
  by 0.12.1.

## Fixes

- Tests: in a forked JVM (the default), the context class loader is now the one that loads the tests, as with Maven and
  Gradle. Proxies of non-public interfaces failed with `non-public interface is not defined by the given loader`, e.g. for
  a package-private Spring Data repository ([#694](https://github.com/jeka-dev/jeka/issues/694)).
- `jeka-update` retries when Maven Central throttles (HTTP 429), and fails with a clear message when it can't find the
  last version. It installs the guide for AI agents where `jeka --llms` reads it.
- `jeka-update` on Windows replaces the installed version: it put the new one in `bin\bin`, and left the former one in
  use. It also works with PowerShell 7.
- `jeka` launched from PowerShell 7 no longer fails with `Get-FileHash is not recognized` when it downloads a JDK or a
  distribution.

# 0.12.1

JeKa now ships its whole documentation for AI agents, readable offline with `jeka --llms`, and takes care of your
dependencies: list and upgrade the outdated ones, write an SBOM, find the known vulnerabilities. Two new plugins,
`spotless` and `owasp`, and Spring Boot projects are compiled with `-parameters`.

## Upgrade notes

- **Spring Boot projects are compiled with `-parameters`**, as with Maven and Gradle. Jackson can then read the names of
  constructor parameters, and use a constructor with arguments where it used the no-arg one. If a JSON deserialization
  fails after upgrading, annotate that constructor with `@JsonCreator(mode = JsonCreator.Mode.DISABLED)`.
- Nothing else to change from 0.12.0. From an older version, read the upgrade notes of 0.12.0 first.

## Improvements

- `jeka --llms` prints a guide for AI agents shipped with the distribution: the whole documentation of the installed
  version, readable offline. `jeka --llms` gives the summary and topics, `jeka --llms <topic>` one page,
  `jeka --llms-full` everything; links between pages become `jeka --llms <topic>`, and the KBean reference points to
  `jeka <kbean>: --doc`. `jeka --help` mentions it ([#677](https://github.com/jeka-dev/jeka/issues/677)).
- `jeka project: sbom` writes the CycloneDX 1.6 SBOM of the runtime dependencies (purl, hashes, licenses from the
  POMs, dependency graph), optionally reproducible; publish it with `@maven.pub.extraArtifacts=cyclonedx.json`
  ([#672](https://github.com/jeka-dev/jeka/issues/672)).
- `@project.sbom.embed=true` writes the SBOM in the jar, at `META-INF/sbom/application.cdx.json`, so that the jar and
  the Docker and Jib images hold it. Spring Boot Actuator serves it at `/actuator/sbom/application`.
- `jeka project: depOutdated` lists the dependencies having a newer version (latest patch, minor and major), and the
  line where each version is declared: dependencies, BOMs, `jeka.version`, `jeka.classpath` and `@JkDep`. It reads
  the repositories of the project, skips unstable versions, writes a JSON report, and can fail the build
  (`depUpdates.failOn`) ([#669](https://github.com/jeka-dev/jeka/issues/669)).
- `jeka project: depUpgrade` writes the newer versions, up to `depUpdates.level`, in `jeka.project.deps`, `jeka.properties`
  and `@JkDep`, keeping comments and formatting, and lists the versions set by code. Rules shared by `depOutdated` and
  `depUpgrade`: `depUpdates.ignore`, `depUpdates.patchOnly`, `depUpdates.minorOnly`, `depUpdates.excludeVersions`
  ([#670](https://github.com/jeka-dev/jeka/issues/670)).
- New plugin [spotless](plugins/plugins.spotless/README.md): checks and fixes the formatting of the Java sources with
  Spotless (google-java-format or palantir-java-format, unused imports, import order, license header):
  `jeka.classpath=dev.jeka:spotless-plugin`, `@spotless=on`, then `spotless: check` or `spotless: apply`. The check
  also runs with `project: checkQuality` and `project: build`.
- New plugin [owasp](plugins/plugins.owasp/README.md): finds the known vulnerabilities (CVE) of the dependencies with
  OWASP Dependency-Check, writes the reports (HTML, JSON, SARIF...) and fails above a CVSS score:
  `jeka.classpath=dev.jeka:owasp-plugin`, `@owasp=on`, `@owasp.failOnCvss=7`, then `owasp: check`. The check also runs
  with `project: checkQuality` and `project: build`. An NVD API key (`NVD_API_KEY`) makes the first download of the
  vulnerability data much faster.
- `openapi` plugin: builds are faster when the spec is unchanged. The generation date is no longer written in the
  generated sources, so they are not compiled again on each build; set the additional property
  `hideGenerationTimestamp=false` to have it. The generator also starts faster
  ([#662](https://github.com/jeka-dev/jeka/issues/662)).

## Fixes

- `springboot` plugin: the project is compiled with `-parameters`, as with the Spring Boot plugins of Maven and Gradle.
  Without it, Spring failed on parameters bound by name, as `@PathVariable long id` (`Name for argument of type [long]
  not specified`). `@project.compilation.compilerOptions=-parameters` is no longer needed.
- Tests run in a forked JVM: what shutdown hooks write once the tests are done (e.g. a Spring context closing its data
  source and Tomcat) is no longer shown, unless the progress style shows the test output (`FULL`, as with `--debug`)
  ([#657](https://github.com/jeka-dev/jeka/issues/657)).
- The `nodejs` plugin no longer logs the `tar` command unpacking Node.js, except with `--verbose`
  ([#656](https://github.com/jeka-dev/jeka/issues/656)).
- `openapi` plugin: the type mappings of a `JkOpenApiSourceGenerator` (`addTypeMapping`) are no longer passed twice to the
  generator, which mapped the type to a wrong class name.
- `openapi` plugin: the option suggested for the configuration file of the generator is `config`. `configuration` was
  rejected by the generator.

# 0.12.0

The last 0.x release before JeKa 1.0: the public API is cleaned up. Classes and methods are renamed, removed or moved
to internal packages, lookups that may find nothing return an `Optional`, and the `base` and `nodeJs` KBeans are renamed
`jekasrc` and `nodejs`, their former names still working. Builds using only `jeka.properties` and the command line
mostly keep working; builds with Java code in `jeka-src`, and plugins, may need changes: see the
[migration guide](https://jeka-dev.github.io/jeka/migration-guide/).

## Upgrade notes

- **Upgrade from 0.11.83**, the last 0.11 release, and fix what it reports first. From a version older than 0.11.75,
  first replace the elements removed in 0.11.75 (see the migration guide).
- **The `base` KBean is renamed `jekasrc`**, and "base mode" is now "jeka-src mode" (`BaseKBean` → `JekasrcKBean`, in
  `dev.jeka.core.tool.builtins.jekasrc`). `base:`, `@base=on`, `@base.…` and `jeka.kbean.default=base` still work, with
  a warning: replace them ([#644](https://github.com/jeka-dev/jeka/issues/644)).
- **The `nodeJs` KBean is renamed `nodejs`** (`NodeJsKBean` → `NodejsKBean`), and `@nodeJs.version` is now
  `@nodejs.nodeVersion`. `nodeJs` still works, with a warning ([#643](https://github.com/jeka-dev/jeka/issues/643)).
- **Other renamed KBean members and options** ([#635](https://github.com/jeka-dev/jeka/pull/635),
  [#638](https://github.com/jeka-dev/jeka/pull/638)): `eclipse: all` → `eclipse: syncAll`; `@openapi.helpGenerator` →
  `@openapi.generatorName`; `--duration`, `--animations`, `--stderr` → `--log-duration`, `--log-animations`,
  `--log-stderr` (the former names still work). A property that no longer matches a field is reported with a warning,
  then ignored: read the warnings after upgrading.
- **The exploded WAR goes to `jeka-output/exploded-war`** (was `j2e-war`).
- **The OSSRH repository is removed** (`@maven.pub.predefinedRepo=OSSRH`, `JkRepo.ofMavenOssrh…`): Sonatype shut it
  down in 2025. Publish to Maven Central with the `centralportal` plugin
  ([#621](https://github.com/jeka-dev/jeka/pull/621)).
- **Build code in `jeka-src` and plugins**: the `JkUtils*` classes and the classes never meant as API move to
  `dev.jeka.core.internal`, annotated `@ApiStatus.Internal` so that IntelliJ flags their use; lookups that may find
  nothing are named `find…` and return an `Optional` (a `find…(…) != null` still compiles but is always true);
  `JkException` moves to `dev.jeka.core.api.system`; `JkInit` becomes `JkLauncher`; `Main.exec` and `Main.release` are
  removed; `find(SomeKBean.class)` called from `init()` returns only the KBeans already loaded (use `@JkPostInit`). The
  migration guide lists every change with its replacement.
- **External plugins** (`javafx`, `spotbugs`, `checkstyle`, `pitest`, `android`) need a release built for 0.12, published
  right after this one: a version built for 0.11 can fail to load. Plugins released with JeKa (`springboot`, `jacoco`,
  `nodejs`…) follow the JeKa version.

## Improvements

- **`@JkFormerNames`**: a renamed KBean keeps accepting its former names, on the command line, in properties and in
  `jeka.kbean.default`, with a warning. Plugin authors can use it too
  ([#645](https://github.com/jeka-dev/jeka/pull/645)).
- **`jeka.root=true`** in a `jeka.properties` file: the directory inherits nothing from the `jeka.properties` of its
  parent directories, as a sample project inside a module ([#652](https://github.com/jeka-dev/jeka/pull/652)).
- The API follows one rule for mutability: build-structure objects are mutable (`set…`/`add…`), value objects are
  immutable (`with…`/`and…`/`minus…`); and it no longer depends on the KBean engine
  ([#640](https://github.com/jeka-dev/jeka/pull/640), [#639](https://github.com/jeka-dev/jeka/pull/639)).
- `--help`, `--doc` and `<kbean>: --doc` align all the names of an option in one column.
- `jeka app: catalog` prints a compact list ([#607](https://github.com/jeka-dev/jeka/pull/607)).

## Fixes

- A plugin built for an incompatible JeKa shows the warning of its `breaking_versions.txt` also when it fails while
  JeKa reads its KBean members (properties check, command-line parsing, `--doc`), instead of only a
  `NoClassDefFoundError` ([#654](https://github.com/jeka-dev/jeka/pull/654)).
- Builds running at the same time on one JeKa cache could turn off the cache lock, with the warning
  `Cannot lock .../.jeka-resolver.lock (Resource deadlock avoided)`, and then download the same files without
  coordination. The system (macOS, Linux) reported a deadlock between processes that did not exist. JeKa now waits for
  the lock instead ([#610](https://github.com/jeka-dev/jeka/pull/610)).

# 0.11.83

Fixes the 0.11.82 regression on Kotlin Multiplatform libraries that broke Android builds using Room 2.8, and the fix
reaches projects already built, as their cached classpath is now resolved again after a JeKa upgrade. The openapi
plugin is released with JeKa, the findbugs plugin is renamed spotbugs, and long log lines wrap at word boundaries.

## Upgrade notes

- **The external plugin `findbugs` is renamed `spotbugs`**, as it runs SpotBugs: use `dev.jeka:spotbugs-plugin` and
  `@spotbugs` instead of `dev.jeka:findbugs-plugin` and `@findbugs`. `jeka --doc-plugins` lists it under its new name.
  The releases of `findbugs-plugin` stay on Maven Central, and its repository moves to
  [jeka-dev/spotbugs-plugin](https://github.com/jeka-dev/spotbugs-plugin).
- **The openapi plugin is released with JeKa**: its sources move from
  [jeka-dev/openapi-plugin](https://github.com/jeka-dev/openapi-plugin) to `plugins/plugins.openapi`, and
  `dev.jeka:openapi-plugin` takes the version of JeKa. Drop its version from `jeka.classpath` and `@JkDep`
  (`dev.jeka:openapi-plugin` instead of `dev.jeka:openapi-plugin:0.11.80-0`). Its KBean, properties and API are
  unchanged.

## Improvements

- Log lines wider than the terminal wrap at spaces instead of in the middle of a word, and their continuation lines
  are aligned on the indentation of the message, or on the text of a `- ` or `* ` bullet.

## Fixes

- Regression of 0.11.82: an older root module of a Kotlin Multiplatform library, as
  `androidx.annotation:annotation:1.1.0`, is raised to the version of its platform module (`annotation-jvm:1.9.1`), as
  in Gradle, instead of staying on the classpath beside it. It made d8 fail with `Type ... is defined multiple times`
  for Android apps using Room 2.8 ([#584](https://github.com/jeka-dev/jeka/pull/584)).
- The classpath a project keeps in `.jeka-work` is resolved again when JeKa or the resolution parameters (conflict
  resolver, Kotlin platforms, preferred packagings) change, so a fix of dependency resolution, as #584, reaches
  projects built with an earlier JeKa: they no longer need `--clean-work` after an upgrade
  ([#587](https://github.com/jeka-dev/jeka/pull/587)).

# 0.11.80

Faster builds: child bases run in parallel with `--parallel`, tests in several forked JVMs with `test.forkCount`,
compilation runs in the JeKa process by default, and an unchanged jar is no longer rebuilt. Adds modular sources on the
module path, optional dependencies, test retries, the osgi plugin, and the resolution of Android (AAR) and Kotlin
Multiplatform libraries. Fixes the file modes of the distribution, and the documentation is rewritten.

## Upgrade notes

- (SEC-004) Up to 0.11.79, the distribution stored the `jeka` and `jeka-update` scripts writable by all users, and
  installs and updates kept that mode. Remove the write permission of group and others on the installed files:
  `chmod -R go-w ~/.jeka`, and `chmod go-w jeka` in the projects with a `jeka` wrapper script.
- **Compilation runs in the JeKa process by default**: `@project.compilation.fork` defaults to `false`. JeKa still
  forks javac for another target JDK, and for `-J...` and `-Xplugin:...` options. Annotation processors now run in the
  JeKa JVM: set `@project.compilation.fork=true` for one that needs its own JVM
  ([#558](https://github.com/jeka-dev/jeka/pull/558)).
- **`project` compiles with `-g` by default** (`@project.compilation.debugInfo=true`): classes hold the local variable
  tables. Set it to `false` to keep javac's default ([#538](https://github.com/jeka-dev/jeka/pull/538)).
- **Modular sources**: a source folder with a `module-info.java` is compiled with its dependencies on the module path.
  Set `@project.compilation.modulePathIfModular=false` to keep the class path
  ([#521](https://github.com/jeka-dev/jeka/pull/521)).
- **The dependencies of a local project are transitive ones** for its consumers: the greatest version wins, as with
  Gradle, instead of the version pinned by the module. To keep the lower version, declare it in the consumer
  ([#560](https://github.com/jeka-dev/jeka/pull/560)).
- **Forked tests get only their classpath**, no longer the one running JeKa (`jeka-src` classes, `@JkDep` and
  `jeka.classpath` jars): a test using a class found only there now fails. Declare it as a test dependency
  ([#529](https://github.com/jeka-dev/jeka/pull/529)).
- **Forked tests run in the base folder of their project**, not in the working folder of the JeKa process, as with
  Maven and Gradle: relative paths of tests resolve from their module in a multi-module build
  ([#569](https://github.com/jeka-dev/jeka/pull/569)).
- **`JEKA_OPTS` is split into arguments**: a single option containing spaces must be quoted, as
  `JEKA_OPTS='-Xmx1g "-Dfoo=a b"'` ([#544](https://github.com/jeka-dev/jeka/pull/544)).
- **`jeka.project.deps`**: a word other than `optional` after a coordinate fails, instead of being read as a file path
  ([#523](https://github.com/jeka-dev/jeka/pull/523)).
- **`project: pack` skips the jar creation** when nothing changed; the manifest `Build-Time` is then that of the last
  creation. `@project.pack.skipJarIfUpToDate=false` forces it ([#513](https://github.com/jeka-dev/jeka/pull/513)).
- **`@<kbean>=off` and a KBean named on the command line**: the command line wins, the KBean runs and JeKa logs a
  warning.

## Performance

- **Child bases run in parallel** with `--parallel`, or `jeka.parallel` (`true`, or a number of threads): each base
  starts once those it depends on are done, its logs are written as one block, and a progress line shows the bases
  running. Initialization stays sequential, and in-process tests run one base at a time
  ([#567](https://github.com/jeka-dev/jeka/pull/567), [#568](https://github.com/jeka-dev/jeka/pull/568),
  [#570](https://github.com/jeka-dev/jeka/pull/570), [#571](https://github.com/jeka-dev/jeka/pull/571)).
- **Tests run in several forked JVMs** with `@project.test.forkCount` (a number, `0.5C` or `auto`; default `1`). The
  longest test classes go first, from the durations of the previous run; `test.forkEvery` replaces a fork after N
  classes. On a terminal, the progress of each fork is shown, indented
  ([#526](https://github.com/jeka-dev/jeka/pull/526), [#535](https://github.com/jeka-dev/jeka/pull/535)).
- **In-process compilation** by default (see the upgrade notes): on a 36-module build, 145 s forked against 59 s
  ([#558](https://github.com/jeka-dev/jeka/pull/558)).
- **An unchanged jar is not rebuilt** by `project: pack` ([#513](https://github.com/jeka-dev/jeka/pull/513)).
- **The `jeka` script starts no process** to read its properties and the environment: it no longer takes longer than
  the JVM to start ([#546](https://github.com/jeka-dev/jeka/pull/546)).

## Changes

- New plugin [osgi](plugins/plugins.osgi/README.md): computes the OSGi bundle headers of the jar with bnd
  (`jeka.classpath=dev.jeka:osgi-plugin`, `@osgi=on`, `@osgi.instructions.<header>=...`). New
  `JkProjectPackaging.addJarPostProcessor(...)` ([#520](https://github.com/jeka-dev/jeka/pull/520)).
- **Optional dependencies**: `optional` after a coordinate in `jeka.project.deps`, published as
  `<optional>true</optional>`. `maven: migrateDeps` keeps them ([#523](https://github.com/jeka-dev/jeka/pull/523)).
- **Extra source and resource folders** in `jeka.properties`: `@project.layout.extraSources`, `extraResources`,
  `extraTestSources` and `extraTestResources` ([#522](https://github.com/jeka-dev/jeka/pull/522)).
- **Test retries**: `@project.test.retryCount` runs the failed tests again; a test passing on a retry is listed as flaky
  ([#534](https://github.com/jeka-dev/jeka/pull/534)).
- **Android and Kotlin Multiplatform libraries** resolve: modules with the `aar` packaging, declared with or without
  type, the platform module of Kotlin Multiplatform libraries, the dependency constraints of the POMs published by
  Gradle, and the versions managed for the jar of an `aar` dependency. `JkResolutionParameters#setPreferredPackagings`
  prefers the packaging's artifact over the jar, and `setCustomizedFilesCacheable` caches customized resolutions
  ([#524](https://github.com/jeka-dev/jeka/pull/524), [#531](https://github.com/jeka-dev/jeka/pull/531),
  [#533](https://github.com/jeka-dev/jeka/pull/533), [#536](https://github.com/jeka-dev/jeka/pull/536),
  [#537](https://github.com/jeka-dev/jeka/pull/537), [#552](https://github.com/jeka-dev/jeka/pull/552),
  [#563](https://github.com/jeka-dev/jeka/pull/563), [#573](https://github.com/jeka-dev/jeka/pull/573)).
- **Main artifact other than a jar**: `project.pack.setMainArtifactExt("aar")`, used for the published POM packaging,
  and for the dependencies on that project ([#524](https://github.com/jeka-dev/jeka/pull/524),
  [#541](https://github.com/jeka-dev/jeka/pull/541)).
- **Kotlin plugin**: Kotlin code compiles with the generated sources, and the generated Java sources are compiled in a
  project without Java sources ([#525](https://github.com/jeka-dev/jeka/pull/525),
  [#532](https://github.com/jeka-dev/jeka/pull/532)).
- `eclipse: sync` adds the generated source folders to `.classpath` ([#549](https://github.com/jeka-dev/jeka/pull/549)).
- `project: scaffold` in an existing Maven or Gradle project, or with existing sources, adds no sample classes, nor FAT
  jar settings, and its `AGENTS.md` names the build files kept ([#542](https://github.com/jeka-dev/jeka/pull/542)).
- `jeka myPlugin: ...` without a KBean `myPlugin` on the classpath fails with `No KBean named 'myPlugin' found in
  classpath` and a hint, and an `ivy:` repository says that Ivy is no longer supported.
- The `jeka` script downloads with Java when only BusyBox `wget` is there and the repository has credentials, following
  `http_proxy`, `https_proxy` and `no_proxy` ([#547](https://github.com/jeka-dev/jeka/pull/547),
  [#548](https://github.com/jeka-dev/jeka/pull/548)).

## Security

- The distribution zip stores explicit file modes (`0755` for scripts and folders, `0644` for the others), and the
  `jeka` and `jeka-update` scripts remove the write permission of group and others from what they unpack, for the
  distributions already published too. Scaffolds give the `jeka` script mode `rwxr-xr-x` (see the upgrade notes).

## Fixes

- `@project.test.jvmOptions` with several options, as `-Xms2G -Xmx2G`, failed to start the test JVM
  ([#507](https://github.com/jeka-dev/jeka/pull/507)).
- A global option value after a space, as `jeka -ls DEBUG`, failed with `Missing required parameter`
  ([#518](https://github.com/jeka-dev/jeka/pull/518)).
- The field values given on the command line, as `jeka project: info version=9.9.9`, didn't reach the KBeans of the
  child bases ([#543](https://github.com/jeka-dev/jeka/pull/543)).
- `project: test` of a project targeting Java 17 or lower failed with `UnsupportedClassVersionError` when a JDK of that
  version was declared ([#540](https://github.com/jeka-dev/jeka/pull/540)).
- `FULL` and `PLAIN` test progress gave wrong counts and times for classes holding `@Nested` classes
  ([#528](https://github.com/jeka-dev/jeka/pull/528)).
- Several options in `JEKA_OPTS` were passed to `java` as one argument ([#544](https://github.com/jeka-dev/jeka/pull/544)).
- `jeka-update <version>` unpacked into the path of the `jeka` file: nothing was updated.
- No more JDK 26 warnings on final fields mutated by reflection, at startup and in forked tests
  ([#515](https://github.com/jeka-dev/jeka/pull/515), [#530](https://github.com/jeka-dev/jeka/pull/530)).
- `jeka.bat` is packaged with CRLF line endings ([#566](https://github.com/jeka-dev/jeka/pull/566)).

## Documentation

- The documentation is rewritten along Diátaxis (get started, tutorials, how-to guides, concepts, reference), and
  built with Zensical. `llms.txt` and `llms-full.txt` are published with the site
  ([#553](https://github.com/jeka-dev/jeka/pull/553), [#554](https://github.com/jeka-dev/jeka/issues/554)).

# 0.11.79

Fixes of the `jeka` scripts and of the JDK selection: JeKa runs in the Docker images that export `JAVA_VERSION`,
`jeka.ps1` accepts unquoted `-Dx.y=z` options, and `JkProject.of()` uses the JDKs set with `jeka.jdk.<version>`.

## Upgrade notes

- The `JAVA_VERSION` environment variable no longer sets `jeka.java.version`. If you relied on it, use
  `-Djeka.java.version=...` or `jeka.properties`.

## Fixes

- The `jeka` script no longer takes the `JAVA_VERSION` environment variable for `jeka.java.version`. In the Docker images
  that export it, as `eclipse-temurin`, every command failed with `jeka.java.version='jdk-...' must start with a digit`,
  and a numeric value replaced the version set in `jeka.properties`
  ([#499](https://github.com/jeka-dev/jeka/pull/499)).
- `JkProject.of()` and `JkJavaCompilerToolChain.of()` compile with the JDK set by `jeka.jdk.<version>` (command line,
  environment variable or `global.properties`), as the `project` KBean does, instead of downloading one
  ([#502](https://github.com/jeka-dev/jeka/pull/502)).
- From a PowerShell console, `jeka.ps1` accepts unquoted options containing a dot or a colon, as
  `-Djeka.java.version=25` or `-cp=lib.jar`. PowerShell splits them, and JeKa failed with `Unmatched argument`
  ([#503](https://github.com/jeka-dev/jeka/pull/503)).

# 0.11.78

**Ivy support is removed**: JeKa resolves and publishes dependencies with its own engine only, the default since
0.11.74. `native: compile` now applies the GraalVM reachability metadata as the GraalVM Maven and Gradle plugins do,
and the nodejs plugin keeps the front-end in native executables and images.

## Upgrade notes

- **Ivy is no longer supported** ([#481](https://github.com/jeka-dev/jeka/pull/481)):
  - `jeka.dep.engine` is ignored: a value other than `native` (e.g. `ivy`) logs a warning. Remove the property.
  - Ivy repositories (`ivy:` URLs in `jeka.repos.*` or `JkRepo.of`) fail. Use a Maven repository.
  - `JkIvyPublication`, `JkProjectPublications`, `JkRepo.ofLocalIvy()`, `JkRepo.JkRepoIvyConfig` and the other Ivy
    methods of `JkRepo` are removed: publish with `JkMavenPublication`.
  - The `--ivy-verbose` option is removed: remove it from scripts.
  - `JkCoordinate.cachePath()` and `JkLocator.getJekaRepositoryCache()` point to the engine cache
    (`[JEKA CACHE]/maven-repo`). The old Ivy cache, `[JEKA CACHE]/repo`, is no longer used and can be deleted.
- **Native compilation** ([#497](https://github.com/jeka-dev/jeka/pull/497)):
  - The springdoc metadata is no longer excluded by JeKa. A Spring Boot native executable using springdoc 3.x stops at
    startup on macOS, as with Maven and Gradle (upstream bug): set
    `@native.metadataRepoExcludedModules=org.springdoc:springdoc-openapi-starter-webmvc-ui`.
  - With the springboot plugin, and `native.metadataRepoVersion` unset, the reachability metadata repository version
    is the one of the app's Spring Boot BOM (`1.1.18` for Spring Boot 4.2.0). Set `native.metadataRepoVersion` to
    keep another one.
  - The metadata folder of a library is selected from the repository's `index.json` only, as the GraalVM tools do: a
    library may get another folder than before.
- **nodejs plugin**: with `@nodeJs.configureProject=true`, the Java compilation is no longer skipped as up to date
  ([#489](https://github.com/jeka-dev/jeka/pull/489)).

## Changes

- `native: compile` selects the metadata folders, follows `requires`, and honours `override` as the GraalVM Native
  Build Tools 1.1.18 do. New `native: info`, to show the repository version and the folders it provides, and new
  `native.metadataRepoModuleVersions=group:artifact:metadataVersion,...` to force the folder of a module
  ([#497](https://github.com/jeka-dev/jeka/pull/497)).
- `JkDockerAppTester`: a container failing at start is reported as `Container <name> of image <image> exited with
  error code N` ([#486](https://github.com/jeka-dev/jeka/pull/486)).

## Fixes

- nodejs plugin: a native executable or image built after a new compilation (`native: compile`,
  `docker: buildNative`) contains the front-end, instead of answering 404 on `/`. `pack` no longer keeps the files of
  the previous JS build ([#489](https://github.com/jeka-dev/jeka/pull/489)).
- `JkDockerAppTester` no longer logs `Process exited with error code 137` when it removes its container after the
  tests, and removes the container and the image when the application fails to start
  ([#486](https://github.com/jeka-dev/jeka/pull/486), [#490](https://github.com/jeka-dev/jeka/pull/490)).

# 0.11.77

JeKa no longer scans the jars of its classpath to find KBeans: **plugins now declare their KBeans in
`META-INF/jeka-kbeans`**, which breaks the current releases of external plugins until they ship this file. JeKa no
longer uses ClassGraph, detects the Java 25 main methods, loads Jansi on Windows only, and fixes many bugs found by the
known-bug backlog and the SonarCloud analysis.

## Upgrade notes

- **Plugins must declare their KBeans** in `META-INF/jeka-kbeans`: one fully qualified class name per line, `#`
  comments allowed. A jar without this file provides no KBean. The plugin scaffolds (`scaffold.kind=PLUGIN`) generate
  it. A jar declaring a KBean with the name of a core KBean (e.g. `project`) makes JeKa fail ([#473](https://github.com/jeka-dev/jeka/pull/473)).
- **External plugins** openapi, javafx, findbugs, checkstyle and pitest: their releases before `0.11.77-0` declare no
  KBean, so JeKa 0.11.77 doesn't find them. `jeka <plugin>: ...` fails with `No KBean found`, and a plugin activated
  in `jeka.properties` (e.g. `@checkstyle=on`) is ignored with only a `WARN`: the check no longer runs. Upgrade them
  to `0.11.77-0` or later. The same goes for any jar of KBeans built for an older JeKa, such as
  `dev.jeka:convention-examples` of the build convention demos, until its next release.
- **`JkAnsi`** is a class instead of an interface, and `render(String)` is removed. `JkAnsiConsole` keeps only
  `systemInstall()` and `systemUninstall()`: use `JkAnsi.setEnabled(false)` instead of `noAnsi()`,
  `JkAnsi.isEnabled()` instead of `isEnabled()` and `JkAnsi.of()` instead of `ansi()` ([#442](https://github.com/jeka-dev/jeka/pull/442)).
- **`JkInternalClasspathScanner` is removed**: use `JkClassLoader.findClassesHavingMainMethod()`,
  `findClassesMatchingAnnotations(...)` or `getClasspath()` ([#476](https://github.com/jeka-dev/jeka/pull/476)).
- **`Main.exec` and `Main.release` are deprecated**: use `JkInit`, and the new `JkInit.release()` ([#469](https://github.com/jeka-dev/jeka/pull/469)).
- **SonarQube plugin**: a `sonar.*` property set in `jeka.properties` or with `setProperty` (e.g. `sonar.projectKey`)
  now prevails over the value computed from the project, instead of being replaced ([#454](https://github.com/jeka-dev/jeka/pull/454)).
- **Jib plugin**: images put the project's resources and classes before the dependencies on the classpath
  (`/app/resources:/app/classes:/app/libs/*`), as the Jib Maven and Gradle plugins do ([#461](https://github.com/jeka-dev/jeka/pull/461)).
- **Main class detection** only counts `void` main methods: `public static int main(String[])` is no longer detected,
  as the `java` launcher rejects it ([#476](https://github.com/jeka-dev/jeka/pull/476)).
- **An unknown repository name** in `jeka.repos.download` or `jeka.repos.publish` now fails with an explicit message ([#446](https://github.com/jeka-dev/jeka/pull/446)).
- **New scaffolds** create `libs/runtime` instead of `libs/runtime-only`, whose jars were ignored ([#447](https://github.com/jeka-dev/jeka/pull/447)).
- **The resolved classpath cache** of `.jeka-work` is keyed differently: the first run after the upgrade resolves the
  dependencies again ([#452](https://github.com/jeka-dev/jeka/pull/452)).

## Performance

- **ClassGraph is no longer used**: KBeans, main classes and annotated classes are found by reading class files
  directly, and the ClassGraph jar is no longer downloaded nor loaded ([#473](https://github.com/jeka-dev/jeka/pull/473), [#474](https://github.com/jeka-dev/jeka/pull/474), [#476](https://github.com/jeka-dev/jeka/pull/476)).
- **Jansi is resolved and loaded on Windows only**: `JkAnsi` writes the ANSI escape sequences itself, and the
  `org.jline:jansi` jar is needed only to set up the Windows console. On Linux and macOS, it is no longer resolved
  nor downloaded on the first run, and no class loader is created for it ([#442](https://github.com/jeka-dev/jeka/pull/442)).
- The output of a process is read by a thread only when it is displayed or collected; otherwise the OS discards it ([#471](https://github.com/jeka-dev/jeka/pull/471)).

## Changes

- `--no-ansi` now also turns off the colours of picocli's help (`--help`, `--doc`) ([#442](https://github.com/jeka-dev/jeka/pull/442)).
- **Java 25 main methods** (JEP 512): an instance `main`, a non-public one or a compact source file is detected as the
  main class, when no classic `public static void main(String[])` exists and the code is compiled for Java 25 or
  later. The Spring Boot plugin fails at pack time when the main method is not static, as Spring Boot's launcher can't
  invoke it ([#478](https://github.com/jeka-dev/jeka/pull/478)).
- `maven: publishLocalM2` finds the Maven local repository as Maven does: `maven.repo.local`, then
  `<localRepository>` of `~/.m2/settings.xml`, then `~/.m2/repository` ([#465](https://github.com/jeka-dev/jeka/pull/465)).
- The dependencies of bases declared with `@JkDep` are in the full dependencies, so `intellij: sync` downloads their
  sources and `base: depTreeAsXml` shows them ([#468](https://github.com/jeka-dev/jeka/pull/468)).
- New `Main.release()` and `JkInit.release()`, to free the build kept in memory and close its class loader ([#448](https://github.com/jeka-dev/jeka/pull/448), [#469](https://github.com/jeka-dev/jeka/pull/469)).
- Jacoco plugin: the HTML report shows the sources ([#449](https://github.com/jeka-dev/jeka/pull/449)).

## Fixes

- A `jeka-src` KBean extending a KBean of a jar (e.g. `class MyJacoco extends JacocoKBean`) is found ([#474](https://github.com/jeka-dev/jeka/pull/474)).
- The resolved classpath cache no longer mixes up dependency sets whose hash codes collide (e.g. `com.example:Aa:1.0`
  and `com.example:BB:1.0`), which kept a stale classpath until `--clean-work` ([#452](https://github.com/jeka-dev/jeka/pull/452)).
- Build and packaging: `--release` is passed to javac instead of `-release`; WAR libraries go to `WEB-INF/lib/`;
  SNAPSHOT jars are on the classpath of JVM Docker images; forked compilation no longer accumulates options;
  `JkManifest.merge` creates missing sections; Kotlin compiler options are no longer passed twice; native reachability
  metadata versions are read correctly ([#447](https://github.com/jeka-dev/jeka/pull/447)).
- Engine and KBeans: `@JkPropValue` injects the value of a property instead of an environment variable; `--doc-md` on
  an unknown KBean exits with 1; a second `Main.exec` on the same base with other arguments runs them;
  `intellij: excludeJekaLib` applies to every generator; `base: runMain` deletes its temp dir; `maven:` accepts a
  `developers` entry without `:`; a `BaseKBean` loaded through `@JkInject` no longer makes `docker:` build with
  `ProjectKBean` ([#448](https://github.com/jeka-dev/jeka/pull/448), [#466](https://github.com/jeka-dev/jeka/pull/466)).
- Public API: `JkUnaryOperator.andThen`, `JkCoordinate.resolveConflict` with `TAKE_LOWEST`, `JkDependencySet` hints
  and exclusions, `JkPopularLibs` coordinates, `JkRepo.copy()` headers, `jeka.repos.<name>.headers.*`,
  `JkMavenMetadata` version order, `JkDockerBuild.addCopy(..., optional)`, multipart `JkHttpRequest` and more ([#446](https://github.com/jeka-dev/jeka/pull/446)).
- Repositories are compared by URL text, without resolving their host name ([#460](https://github.com/jeka-dev/jeka/pull/460)).
- Plugins: nexus sends no `Authorization` header without credentials, keeps a non-default port and applies its
  timeouts to `closeAndRelease()`; sonarqube honours `logOutput=false`; nodejs and kotlin fail clearly instead of an
  NPE ([#449](https://github.com/jeka-dev/jeka/pull/449)).
- Files left open: the `jeka-src` source parser and `makeFatJar` (which made the temp jar deletion fail on Windows) ([#467](https://github.com/jeka-dev/jeka/pull/467)).

# 0.11.76

Fixes a security flaw in the trust check of remote Git URLs: **upgrading is recommended for everyone using `jeka -r` or
`app: install`**. Also makes every command start about 380 ms faster (a regression of 0.11.75), speeds up Git
versioning and fat and shade jars, adds the jib plugin, and runs the official `protoc` in the protobuf plugin.

## Upgrade notes

- **Protobuf plugin**: the default `protobuf-java` goes from 3.25.9 to 4.36.2, and protoc follows it. To stay on 3.x,
  set `@protobuf.protobufVersion=3.25.9`. A protoc failure now fails the build.
- **BouncyCastle**: JeKa embeds `bcprov`/`bcpg-jdk18on` 1.87 instead of `jdk15on` 1.70, and
  `JkPopularLibs.BOUNCY_CASTLE_PROVIDER` points to `bcprov-jdk18on`.
- **`SHADE` jars**: when several jars hold the same file, the application's one is kept, then the one of the first
  dependency.
- **`FAT` and `SHADE` jars** get `Multi-Release: true` when a dependency declares it. Set `Multi-Release: false` in
  the project's manifest to keep the former behaviour.
- **Native apps** (`app: install`) are each installed in their own directory, with their shared libraries.
- **Downloaded JDKs are verified** against the checksum published by their vendor (foojay; the vendor `.sha256` for
  GraalVM and Oracle): a mismatch fails the download.
- **A repository declared with a plain `http://` URL** now raises a warning.

## Security

- The trust check of remote Git URLs (`jeka -r <url>`, `app: install`) parses scp-like URLs as Git does. Before, a
  crafted URL could be judged trusted while Git connected to another host ([#440](https://github.com/jeka-dev/jeka/pull/440)).
- XML parsers no longer read external DTDs, external entities nor XInclude.
- JDK downloads are verified against their published checksum; new opt-in property `jeka.distrib.sha256` to verify
  the JeKa distribution; downloads are unpacked atomically by the `jeka` and `jeka.ps1` scripts ([#439](https://github.com/jeka-dev/jeka/pull/439)).
- The JeKa Docker image is built on a base image pinned by digest, in a single slimmer layer ([#439](https://github.com/jeka-dev/jeka/pull/439)).

## Performance

- **Faster startup**: the HTTP client of the native dependency engine is created only when a file must be downloaded,
  and shut down when the JVM exits. Every command gains about 380 ms (`jeka --version`: about 510 ms to 135 ms on
  macOS). Regression of 0.11.75 ([#436](https://github.com/jeka-dev/jeka/pull/436)).
- **Git versioning** reads the Git state (commit, branch, dirtiness, tags) once per repository and per build, instead
  of starting 9 `git` processes per base: on an 11-module build, `project: info` goes from 99 `git` processes to 4.
  New `JkVersionFromGit.ofShared(...)` and `JkVersionFromGit.clearSharedState()`. `JkGit.isWorkspaceDirty()` uses
  `git diff --quiet HEAD`, with the same result ([#437](https://github.com/jeka-dev/jeka/pull/437)).
- **`FAT` and `SHADE` jars** are written through a buffered stream: packing a 9 MB fat jar takes about 40 % less time,
  a shade jar about 35 % less. Jar content is unchanged ([#435](https://github.com/jeka-dev/jeka/pull/435)).
- The in-memory resolution cache is hit for dependency sets with a BOM ([#423](https://github.com/jeka-dev/jeka/pull/423)).
- A host that throttled a whole retry cycle is not retried for the next downloads ([#420](https://github.com/jeka-dev/jeka/pull/420)).

## Changes

- New plugin [jib](plugins/plugins.jib/README.md): builds container images of a project with Jib, without a Docker
  daemon nor a Dockerfile, and pushes them to a registry, loads them in Docker or writes them to a tar file
  (`jeka.classpath=dev.jeka:jib-plugin`, then `jeka jib: buildToRegistry`). Jib and its dependencies are relocated in
  the plugin jar.
- New external plugin [findbugs](https://github.com/jeka-dev/findbugs-plugin): runs SpotBugs static analysis on
  compiled bytecode (`dev.jeka:findbugs-plugin:0.11.75-0`).
- **Protobuf plugin runs the official `protoc`**, downloaded from Maven Central for the running platform
  (`com.google.protobuf:protoc`), instead of the unmaintained `com.github.os72:protoc-jar`. A protoc failure, or a
  platform with no protoc, now fails the build; protoc-jar could exit with 0 without generating anything.
  Default versions: `protobuf-java` 3.25.9 → 4.36.2, protoc 3.11.4 → the `protobufVersion` (4.36.2 by default), so that
  generated code and runtime match. To stay on 3.x, set `@protobuf.protobufVersion=3.25.9`. `-v<version>` in
  `@protobuf.extraProtocOptions` and `setProtocJarVersion(...)` are deprecated: use `@protobuf.protocVersion` and
  `setProtocVersion(...)`. See the [plugin README](plugins/plugins.protobuf/README.md#changes).
- **`SHADE` jars are built with ASM alone**, instead of `maven-shade-plugin`: shading no longer downloads
  maven-shade-plugin, Maven, Plexus, JDOM, commons-io nor SLF4J, only `org.ow2.asm:asm-commons` (about 250 KB).
  What gets relocated is unchanged. When several jars hold the same file, the application's one is now always kept,
  then the one of the first dependency. Also, `JkJarPacker.makeShadeJar(...)` now uses the repositories passed at each call,
  and no longer sets the `org.slf4j.simpleLogger.defaultLogLevel` system property.
- **`jeka <kbean>: --doc` no longer shows `Default: _NULL_`** for fields without a default value: the line is left out.
  For a field read from an environment variable, it shows `Default: {ENV_VAR}` instead of `{ENV_VAR:-_NULL_}`.
- **`FAT` and `SHADE` jars get `Multi-Release: true`** when one of their dependencies declares it: the JVM now runs the
  classes these libraries provide for recent Java versions (`META-INF/versions/<n>/`), as when they are on the
  classpath unpacked. Before, it ignored them and ran the base classes. A `Multi-Release` attribute set in the
  project's manifest prevails: set `Multi-Release: false` to keep the former behaviour.
- New external plugins listed in the docs: checkstyle and pitest.
- New property `native.metadataRepoExcludedModules`, to exclude libraries from the GraalVM reachability metadata
  repository ([#412](https://github.com/jeka-dev/jeka/pull/412)); the springdoc metadata that breaks native executables on macOS is skipped ([#411](https://github.com/jeka-dev/jeka/pull/411)).
- `jeka <kbean>: --doc` masks the values of sensitive KBean fields ([#424](https://github.com/jeka-dev/jeka/pull/424)).
- `--version` and `--help` are honoured after other JeKa options ([#396](https://github.com/jeka-dev/jeka/pull/396)).
- External plugins are versioned after the JeKa they are built with ([#392](https://github.com/jeka-dev/jeka/pull/392)).

## Fixes

- `SHADE` jars: multi-release entries are relocated and the application manifest is kept ([#425](https://github.com/jeka-dev/jeka/pull/425)).
- `JkPathTree.streamBreathFirst()` no longer leaves a directory open for each directory traversed, which could end in
  `Too many open files` in a JVM running many builds ([#433](https://github.com/jeka-dev/jeka/pull/433)).
- A process started with `setDestroyAtJvmShutdown(true)` (forked tests, `project: run`, `base: run`) no longer leaves
  a JVM shutdown hook behind once it has ended ([#434](https://github.com/jeka-dev/jeka/pull/434)).
- Running several builds in the same JVM through `Main.exec` no longer keeps every build in memory: a build is
  released when the next one, on another base directory, starts ([#438](https://github.com/jeka-dev/jeka/pull/438)).
- The classes of deleted `jeka-src` sources are removed before compiling ([#395](https://github.com/jeka-dev/jeka/pull/395)).
- Native engine: its factories are loaded from jeka-core's class loader ([#419](https://github.com/jeka-dev/jeka/pull/419)); `JkRepo.findVersionsOf` sends the
  credentials and warns on errors ([#421](https://github.com/jeka-dev/jeka/pull/421)).
- Native executables: the native-image argument file is quoted, so paths with `#` or spaces work ([#390](https://github.com/jeka-dev/jeka/pull/390)); shared
  libraries are skipped when running or installing a native app ([#391](https://github.com/jeka-dev/jeka/pull/391)), and a warning is shown when an app is
  installed without them ([#398](https://github.com/jeka-dev/jeka/pull/398), [#399](https://github.com/jeka-dev/jeka/pull/399)).
- Hidden files of the apps directory are no longer listed as apps ([#402](https://github.com/jeka-dev/jeka/pull/402)).
- `intellij: sync` generates an iml outside an IntelliJ project ([#417](https://github.com/jeka-dev/jeka/pull/417)).
- `jeka` script: throttled downloads are retried, with curl or wget only ([#393](https://github.com/jeka-dev/jeka/pull/393), [#397](https://github.com/jeka-dev/jeka/pull/397)); the repository
  credentials are sent with wget, redirections included ([#400](https://github.com/jeka-dev/jeka/pull/400), [#407](https://github.com/jeka-dev/jeka/pull/407)); long credentials are no longer
  wrapped ([#403](https://github.com/jeka-dev/jeka/pull/403)).
- `jeka.ps1`: throttled downloads are retried ([#401](https://github.com/jeka-dev/jeka/pull/401)); a git warning or a path with spaces no longer fails a git
  clone ([#416](https://github.com/jeka-dev/jeka/pull/416)); a debug message is removed from the download ([#404](https://github.com/jeka-dev/jeka/pull/404)).
- Windows: paths on another drive than the working directory no longer fail ([#415](https://github.com/jeka-dev/jeka/pull/415)).

# 0.11.75

Removes the API, properties, commands and annotations deprecated in previous versions, and makes the native dependency
engine the default (`jeka.dep.engine=ivy` reverts to Ivy). Also fixes the Javadoc jar of `jeka-src` code, native
executables built with all resources and `sonarqube: check`, makes downloads and uploads retry longer when a repository
throttles, and updates the default versions of several tools.

## Upgrade notes

Builds still using a deprecated element no longer compile or run. Replace it as follows: all replacements already exist
in 0.11.74, so a build can switch before upgrading.

- **`jeka.properties` and files**: the old names now fail with a message naming the replacement.
    - `jeka.inject.classpath` → `jeka.classpath`
    - `jeka.default.kbean` → `jeka.kbean.default`
    - `dependencies.txt` file → `jeka.project.deps`
- **Commands and KBean properties**:
    - `intellij: iml` → `intellij: sync`, `intellij: allIml` → `intellij: syncAll`
    - `eclipse: files` → `eclipse: sync`
    - `gradle: wrapBuild` → `gradle: wrapPackage`
    - `@project.compilation.javaVersion` → `@project.javaVersion`
    - `@intellij.suggestedJdkName`: removed, it had no effect.
- **Annotations in `jeka-src`**:
    - `@JkInjectClasspath` → `@JkDep`
    - `@JkInjectCompileOption` → `@JkCompileOption`
    - `@JkInjectProperty` → `@JkPropValue`
    - `@JkInjectRunbase` → `@JkInject`
- **Native dependency engine is now the default.** Builds that relied on Ivy-specific behaviour may resolve
  slightly different transitive dependencies. To revert: set `jeka.dep.engine=ivy`.
  Notable differences from the Ivy engine:
    - Resolved versions may change. The native engine reads POMs as Maven does, where Ivy differs. For example, 
      Ivy applies the `dependencyManagement` of an intermediate parent POM to all transitive dependencies;
      the native engine applies it only to the dependencies declared in that POM, as Maven does.
    - Ivy repositories are ignored, with a warning.
    - Dependency search (`searchGroups`, `searchModules`) returns nothing; only versions of a module can be listed.
    - Snapshots are checked once a day (`jeka.dep.updatePolicy`, default `daily`). Ivy checked them at every build.
    - A new cache (`[JEKA CACHE]/maven-repo`), not shared with the Ivy cache: the first build after upgrading
      re-downloads all dependencies.
    - A checksum mismatch fails the resolution; Ivy only warned.
- **Java API**:
    - `JkProject`: `testing` → `test`, `packaging` → `pack`, `packActions` → `pack.actions`, `pack()` → `pack.run()`,
      `setJarMaker(...)` → `pack.setJarMaker(...)`, `CREATE_JAR_ACTION` → `JkProjectPackaging.CREATE_JAR_ACTION`,
      `DEPENDENCIES_TXT_FILE` → `PROJECT_DEPENDENCIES_FILE`
    - `JkProjectTesting`: `testProcessor` → `processor`, `testSelection` → `selection`
    - `JkTestProcessor.launch()` → `run()`
    - `JkPathSequence`: `getEntries()` → `toList()`, `getEntry(int)` → `getElement(int)`
    - `JkAbstractPathTree.getRelativeFiles()` (so `JkPathTree` and `JkZipTree`) →
      `stream().excludeDirectories().relativizeFromRoot()`, or `getFiles()` relativized with `getRoot()`
    - `JkUtilsIterable.listOf(T...)` → `List.of(...)` or `Arrays.asList(...)`
    - `JkUtilsNet.sendHttpRequest(...)`, `downloadFile(...)` and `BasicHttpResponse` → `JkHttpRequest` and
      `JkHttpResponse`
    - `JkResolutionParameters.JkConflictResolver.LATEST_VERSION` → `DEFAULT`
    - `IntellijKBean`: `configureIml(...)` → `customizeIml(...)`
- **Default versions changed** (see Changes): Kotlin, Node.js, JaCoCo, SonarQube scanner, protobuf-java, GraalVM
  reachability metadata, and the Spring Boot and JUnit versions written by scaffolds. To keep an old version, set it
  explicitly, e.g. `@kotlin.kotlinVersion=...`, `@sonarqube.scannerVersion=...`, `@protobuf.protobufVersion=...`.
- **SonarQube scanner 8.5**: against SonarQube servers 10.6 or newer, the scanner downloads a JRE (about 200 MB) and
  its engine into `SONAR_USER_HOME` on its first run. Set `sonar.scanner.skipJreProvisioning=true` to skip the JRE
  download.
- **`native: compile` no longer writes GraalVM's HTML build report.** To keep it, set
  `@native.args=--emit build-report`.

## Changes

- New properties `jeka.repos.publish.unique-snapshot` and `jeka.repos.publish.checksums` (also on named repos):
  publish snapshots with timestamped file names and upload checksum files, without code.
- Native engine: an HTTP 409 on upload now explains that the file may already exist and how to publish snapshots
  without overwriting.
- **The native dependency engine is now the default.** Set `jeka.dep.engine=ivy` to revert to the Ivy engine.
- Native engine: downloads and uploads throttled by the repository (HTTP 429) are retried for about a minute (8
  attempts) instead of 3 attempts, downloads honouring the `Retry-After` header, and the final error says the
  repository is rate-limiting. Other transient download failures are retried 5 times instead of 3
  ([#369](https://github.com/jeka-dev/jeka/pull/369), [#381](https://github.com/jeka-dev/jeka/pull/381)).
- Ivy engine: no more `NoClassDefFoundError: org/apache/ivy/...` when it runs in a JVM without Ivy on its classpath,
  e.g. the JVM forked by `base: test` ([#371](https://github.com/jeka-dev/jeka/pull/371)).
- `base` KBean: the Javadoc jar of `jeka-src` code using the JeKa API (e.g. external plugins) builds again; since
  0.11.73 the Javadoc run failed as the JeKa jar was missing from its classpath
  ([#373](https://github.com/jeka-dev/jeka/pull/373)).
- `native: compile` with `includeAllResources=true` includes the resources of the application classpath only, no
  longer those of the JDK (a hello world went from 227 MB to 13 MB), and no longer crashes on Oracle GraalVM when a
  dependency jar has resources ([#384](https://github.com/jeka-dev/jeka/pull/384)).
- `sonarqube: check` finds the report of a project analysis, instead of failing with
  "No sonarqube report file ... found" ([#383](https://github.com/jeka-dev/jeka/pull/383)).
- Default versions:
    - Kotlin 2.1.21 → 2.5.0 ([#363](https://github.com/jeka-dev/jeka/pull/363))
    - Node.js 22.11.0 → 26.14.0 LTS ([#362](https://github.com/jeka-dev/jeka/pull/362))
    - JaCoCo 0.8.14 → 0.8.16 ([#360](https://github.com/jeka-dev/jeka/pull/360))
    - SonarQube scanner 5.0.1.3006 → 8.5.0.16571 ([#374](https://github.com/jeka-dev/jeka/pull/374))
    - protobuf-java 3.21.12 → 3.25.9 ([#375](https://github.com/jeka-dev/jeka/pull/375))
    - GraalVM reachability metadata 1.0.0 → 1.1.20 ([#377](https://github.com/jeka-dev/jeka/pull/377))
    - Spring Boot written by scaffolds 4.0.1 → 4.2.0 ([#364](https://github.com/jeka-dev/jeka/pull/364))
    - JUnit written by scaffolds 6.0.3 → 6.1.3 ([#376](https://github.com/jeka-dev/jeka/pull/376))

# 0.11.74

Skips Java compilation when sources and classpath are unchanged, makes `JkPathTree.checksum()` stable across runs, and
stops the native dependency engine from downloading Ivy at startup.

## Upgrade notes

Some changes may need action when upgrading from 0.11.73:

- **`JkPathTree.checksum()` and `JkPathTreeSet.checksum()` return different values than in 0.11.73.** If you store
  them to skip work, that work runs once more after upgrading; `jeka-src` is also compiled once more.

## Changes

- **Java compilation is skipped when up to date** ([#349](https://github.com/jeka-dev/jeka/issues/349)): `jeka project: test`, `compile`, `pack`... no longer recompile main and test sources when sources, resources, classpath, compiler options, Java version and compiled classes did not change since the previous run (`Nothing to compile: classes are up to date.`). When one of them changed, all sources are compiled again, as Maven does. The check is not applied when the build or a plugin adds its own compilation actions (e.g. Kotlin). Disable it with `@project.compilation.skipIfUpToDate=false` or `JkProjectCompilation.setSkipIfUpToDate(false)`; `--clean` also forces a full compilation.
- **`JkPathTree.checksum()` and `JkPathTreeSet.checksum()` give the same result on every run for the same files**: files are now digested in path order, as the file system lists them in no guaranteed order, with separators between paths and contents. Values differ from those of previous versions, so `jeka-src` is compiled once more after upgrading. Their Javadoc and the [Files API](https://jeka-dev.github.io/jeka/reference/api-files/#skip-work-when-inputs-are-unchanged) page show how to use them to skip work, e.g. a code generation, when its inputs are unchanged.
- **The native dependency engine no longer downloads Ivy** ([#347](https://github.com/jeka-dev/jeka/issues/347)): with `jeka.dep.engine=native`, JeKa still fetched Ivy on a cold start, as the console resolved Jansi before the engine setting was read. The `jeka.dep.engine`, `jeka.dep.offline` and `jeka.dep.updatePolicy` settings now apply from the start of the run, whether set in *jeka.properties* or with `-D` on the command line (`-Dname=value` or `-D name=value`), the command line winning.

# 0.11.73

Adds an experimental native dependency engine that resolves and publishes without Ivy, makes `JkProject.fullBuild()` do
the same as `jeka project: build`, fails publication on javadoc errors, and fixes Javadoc, snapshot metadata, credentials
and Docker bugs.

## Upgrade notes

Some changes may need action when upgrading from 0.11.72:

- **`JkProject.fullBuild()` now runs the quality checkers** (`project.qualityCheck`, e.g. the SonarQube analysis when `@sonarqube=on`), and no longer runs the end-to-end tests when tests are skipped, as `jeka project: build` does. If your build code calls `fullBuild()` and must not run the analysis, call `clean()`, `test.run()`, `pack.run()` and `e2eTest.run()` instead.
- **A javadoc error now fails the Javadoc jar, so the publication**, instead of only warning: Maven Central needs a correct Javadoc jar. A module without public or protected class still only warns. To publish anyway, call `project.pack.javadocProcessor.setFailOnError(false)`. The error lines are now shown.
- **`JkResolutionParameters.JkConflictResolver.LATEST_VERSION` is deprecated:** it behaves the same as `DEFAULT`, as it already did with Ivy. Replace it with `DEFAULT`; it will be removed in a future release.

## Changes

- **Native dependency engine (experimental, opt-in):** with `jeka.dep.engine=native`, in *jeka.properties* or on the command line, dependencies are resolved without Ivy, as Maven does: scopes, optional dependencies, exclusions, parent POMs, `dependencyManagement`, BOM imports, profiles, relocations and version ranges. Version conflicts still follow JeKa's conflict resolvers (`DEFAULT`, `STRICT`, `LATEST_COMPATIBLE`). On 25 real dependency sets, it resolves the same trees as `mvn dependency:tree`, and in our benchmark, a cold build of a Spring Boot app took 18 s instead of 67 s with Ivy. Ivy stays the default engine. See [Native Dependency Engine](https://jeka-dev.github.io/jeka/reference/api-dependency-management/#native-dependency-engine-experimental).
    - Its files are cached in *[JEKA CACHE]/maven-repo*, with the Maven repository layout. Downloads are verified against the published SHA-1 or MD5 checksums, retried on transient failures, and shared safely by builds running at the same time.
    - **`jeka.dep.offline=true`** resolves from the cache only, without contacting remote repositories.
    - **`jeka.dep.updatePolicy`** sets how often snapshots, and the version lists of dynamic versions, are checked against remote repositories: `always`, `daily` (default, as Maven), `never` or `interval:N` minutes. `-Djeka.dep.updatePolicy=always` forces a check, as `mvn -U`.
    - **Maven publication without Ivy**, to file and HTTP repositories, with the same files as Ivy publishes. As Maven does, releases are also listed in the module's `maven-metadata.xml`. Publication to Ivy repositories still uses Ivy.
    - Ivy repositories are ignored, and dependency search (`searchGroups`, `searchModules`) is not supported yet.
- **`JkProject.fullBuild()` does the same as `jeka project: build`:** clean, test, pack, quality checks, then end-to-end tests unless tests are skipped. `project: build` now calls it.
- **`base: depTreeAsXml`**, as `project: depTreeAsXml`: writes the resolved dependency trees of a base as xml, on the console or in `outputFile`. Purposes are `exported` (the dependencies of the application, as shown by `base: depTree`) and `full` (the `jeka-src` classpath, including the private dependencies declared in packages starting with `_`). The IntelliJ plugin uses it to show the dependencies of base modules.

## Fixes

- **The Javadoc of `jeka-core` was incomplete:** a broken `@see` link in `JkResourceProcessor` made the javadoc tool fail, and the published `-javadoc.jar` was built from that failed run. When javadoc fails, JeKa now shows its error lines, instead of a warning suggesting there is no public class to document.
- **Maven could not read the POM of a unique snapshot published by JeKa:** its `maven-metadata.xml` named each file's extension `<getExtension>` instead of `<extension>`, so Maven found the jar but not the POM, and consumers got none of its dependencies. JeKa now writes `<extension>`, and still reads metadata written by earlier versions.
- **The Javadoc of a `base:` module documented its private `_` packages**, such as tests in `jeka-src/_dev`, which usually made javadoc fail: `JkJavadocProcessor` replaced the filters of the source trees instead of adding to them. It now keeps them.
- **Repository credentials were sent unencoded** when JeKa downloads the Ivy jar on its first run from a repository with credentials: `JkRepoCredentials.toAuthorizationHeader()` returned `Basic user:password` instead of its Base64 encoding, so the repository rejected it. The native dependency engine sends the same header.
- **`docker: build` fetched the JVM agents from Maven Central**, ignoring `jeka.repos.download`, so on a network reaching only a company repository the agent jars could not be downloaded. Agents now come from the repositories of the project or base, as its dependencies. `JkDockerJvmBuild.adaptTo()` sets them; `getDownloadMavenRepos()` returns them.

## Documentation

- **`jeka --doc`:** `project: pack` and `base: pack` say that they don't run the tests, and point to `test pack` or `build`.
- **`jeka project: build` is put forward as the full-build command**, the equivalent of `mvn verify` or `gradle build`: quick start, *Building Java Projects* (new *Build the Project* section), Project KBean reference, comparison, FAQ, cheat sheet, Maven migration tutorial, and the SonarQube and JaCoCo plugin READMEs, which now show `@sonarqube=on` to run the analysis in its `checkQuality` step.

## API

All additions:
- `JkJavadocProcessor.setFailOnError(boolean)`.
- `JkDockerJvmBuild.getDownloadMavenRepos()`.

One deprecation: `JkResolutionParameters.JkConflictResolver.LATEST_VERSION`, now an alias of `DEFAULT`.

# 0.11.72

Adds `jeka --doc-plugins` and `gradle: wrapPackage`, checks plugin compatibility with the running JeKa again, and fixes
`jeka -p`, native, Docker, FAT jar, Windows, scaffold and IntelliJ bugs.

## Upgrade notes

Some changes may need action when upgrading from 0.11.71:

- **Docker image name of a module ID without group:** with `@project.moduleId=demo-consumer` (or `@base.moduleId`), the image is now `demo-consumer:<tag>` instead of `demo-consumer-demo-consumer:<tag>`. If you push this image, set `@docker.jvmImageName` (and `@docker.nativeImageName`) to keep the old name.
- **`maven: wrapPackage` and `gradle: wrapPackage` empty `jeka-output/`** before copying the built files, so that `jeka -p` doesn't run the jar of a previous version. Don't keep files of your own in `jeka-output/` of a project built this way. When the build produces nothing, `jeka-output/` is left as it was.
- **`jeka -p` never runs `original-*.jar` nor `*-plain.jar`**, even when no other jar is there: they are the jars that `maven-shade-plugin` and the Spring Boot Gradle plugin leave beside the runnable one. Rename a runnable jar named that way. A `jar { enabled = false }` added to a Spring Boot Gradle build for `jeka -p` is no longer needed.
- **`gradle: wrapBuild` is deprecated:** replace it with `gradle: wrapPackage`, e.g. in `jeka.program.build=gradle: wrapPackage`. With JeKa 0.11.71 or older, keep `wrapBuild`: `wrapPackage` doesn't exist there.
- **`@JkCompileOption({"...", "..."})` and `@dev.jeka.core.tool.JkCompileOption("...")` in `jeka-src` now take effect.** They were ignored, so options written this way may now change how `jeka-src` compiles, or make it fail if they are wrong.
- **Plugins may now log compatibility warnings:** when a plugin declares a lowest JeKa version above the running one, or lists the running JeKa in its `breaking_versions.txt`. A warning means upgrading JeKa or the plugin; it doesn't fail the build.
- **Forked tests of a Java target below 21 now run**, on the JDK running JeKa. If you set `@project.test.fork=false` only to get around the previous failure, you can remove it.

## Changes

- **`jeka --doc-plugins`** lists the official plugins, with their KBean name, Maven coordinate, a one-line description and their documentation URL. Plugins already on the classpath are marked. `jeka --doc` only shows the KBeans on the classpath, so plugins such as jacoco or sonarqube didn't appear: its footer now points to `--doc-plugins`. The list lives in `core/src/main/java/dev/jeka/core/tool/official-plugins.properties`.
- **`jeka --doc`:** the "Other KBeans" heading is magenta, as the other headings.
- **Gradle plugin: `gradle: wrapPackage`**, as `maven: wrapPackage`: runs `clean build -x test`, empties `jeka-output/` and copies the files of `build/libs/` (or `<appModule>/build/libs/`) there, for `jeka.program.build=gradle: wrapPackage`. It replaces `wrapBuild`, which does the same, still works, and is deprecated.
- **Forked tests of a Java target below 21 run on the JDK running JeKa**, instead of failing with a message asking for `@project.test.fork=false`: the forked test launcher needs Java 21 or higher. Classes are still compiled for the target version.
- **`JkSpringModules.Boot.STARTER_WEBMVC` and `STARTER_WEBMVC_TEST`:** constants for the Spring Boot 4 starters `spring-boot-starter-webmvc` and `spring-boot-starter-webmvc-test`.
- **`JkDockerAppTester` removes the image it built** for the test once the application is stopped. E2e tests run with it, as those created by `DockerKBean.createJvmAppTester`, used to leave a `<image>-e2e-test` image after each run. Use `setRemoveImage(false)` to keep it.
- **Docker image name of a module ID without group:** `@project.moduleId=demo-consumer` (or `@base.moduleId`) names the image `demo-consumer:<tag>`, instead of `demo-consumer-demo-consumer:<tag>`. Projects that push this image get a new name: set `@docker.jvmImageName` (and `@docker.nativeImageName`) to keep the old one.

## Fixes

- **`jeka -p` ran the jar of a previous version** after a version change and a `maven: wrapPackage` or `gradle: wrapPackage`: both copied the new jar next to the old one in `jeka-output/`, and the first one found was run. `wrapPackage` now empties `jeka-output/` before copying, as `clean` empties `target/` or `build/`. When the build produces nothing, it fails and keeps `jeka-output/` as it was. `gradle: wrapNative` doesn't empty it.
- **Plugin compatibility with the running JeKa is checked again.** The check had not been called since 2021. When a KBean of a plugin jar is loaded, JeKa warns if the running JeKa is lower than the plugin's `Jeka-Lowest-Compatible-Version`, or if the plugin's `breaking_versions.txt` (`Jeka-Breaking-Change-Url`) says that this JeKa breaks this plugin version. The breaking file is read with a 3-second timeout and its answer cached one day, in the JeKa cache instead of the JeKa install folder. Lines starting with `#` are comments: the commented example written by the plugin scaffold was read as a version. A SNAPSHOT JeKa or plugin is not checked, a failure to read the file is cached too (one attempt a day), and a failure to check never fails the build. `JkJekaVersionRanges.setCompatibilityRange(manifest, lowest, null)` no longer writes `Jeka-Breaking-Change-Url: null`, and that value, found in published plugins, is ignored. The base plugin scaffold no longer points to the breaking file of openapi-plugin, but to a placeholder to replace, as the project one.
- **Samples of the JeKa repository updated:** `samples.baseapp` and `samples.project-api` run on Java 21 (17 failed with `UnsupportedClassVersionError`); `samples.project-flat-facade-api` runs its tests in `cleanPack` and uses current dependencies; `samples.springboot/README.md` shows `jeka native: compile` instead of the nonexistent `native: make`. The root `base: test` now builds `samples.project-api` and `samples.project-flat-facade-api`.
- **`docker: buildNative` with files of the same name:** files and folders copied in the build context with the same name, as the metadata folders `kotlin-stdlib/1.7.10` and `kotlin-reflect/1.7.10`, went to the same `imported-files/<name>`, so one library got the reachability metadata of another (`KotlinReflectionNotSupportedError` at startup). Each copy now gets its own path.
- **Native: metadata of a previous `@native.metadataRepoVersion` still used:** the metadata repository was extracted over the folder of the previous version, so its folders (e.g. `hibernate-core/8.0.0.Beta1`) could still be picked until a clean. The extraction folder is now emptied first.
- **Native: wrong reachability metadata version for a library version not in the repository:** JeKa took the highest folder, pre-releases included, so a native Spring/Hibernate app failed at startup (Hibernate 7.4.15 got `8.0.0.Beta1` instead of `7.3.0.Final`). It now follows the `index.json` of the metadata repository, as the GraalVM build tools do: the entry testing that version, then the one whose `default-for` matches it, then the `latest` one. A pre-release is only picked for a pre-release library version.
- **FAT jar of a Spring Boot 4 app started without its web server:** only one copy of each `META-INF/spring/*.imports` file of the dependencies was kept. The FAT jar now merges the copies of `META-INF/services/*` and `META-INF/spring/*.imports` (lines, without duplicates), `META-INF/spring.factories` (values merged key by key), `META-INF/spring.handlers` and `META-INF/spring.schemas` (appended). Other duplicate entries still keep the first copy.
- **Scaffolded README title:** `base: scaffold scaffold.kind=APP` and `project: scaffold` write a `README.md` titled with the name of the base dir, instead of a bare `#` line.
- **Scaffolded files end with a newline:** `.gitignore`, the Java sources and the other files written by `base: scaffold` and `project: scaffold` lacked a final newline, so a line appended to `.gitignore` joined the last one.
- **`docker:` on a `base` project without `jeka-src`:** `docker: info` and the image builds failed with `NoSuchFileException: .../.jeka-work/jeka-src-classes`.
- **Protobuf plugin on macOS aarch64:** protoc-jar 3.11.4, the default, has no protoc for Apple silicon: it printed `Unsupported platform`, generated nothing, and the plugin reported success. The plugin now runs its x86_64 protoc there, through Rosetta 2, unless a protoc version is requested with `-v<version>`. When protoc generates no Java file, the build fails and shows the protoc-jar output.
- **`intellij: sync` when the JDK of the project can't be downloaded:** with `@project.javaVersion=8` on macOS aarch64, where no Temurin 8 exists, it failed with a `FileNotFoundException` on the foojay URL, leaving the project `.iml` unwritten. It now warns, telling to define the SDK in IntelliJ or to set `jeka.jdk.<version>`, and writes the `.iml`.
- **`app: install repo=<url>#<tag>`** failed with a bare `Process has returned with error code 128`: git rejects the `#` fragment. It now installs that tag, as `repo=<url> tag=<tag>` does.
- **`jeka --doc` footer:** the last line was wrapped inside a colour code, leaving `[m)` at the start of the next line. It is now wrapped between words, and has no colour codes when the output is not a terminal.
- **`intellij: sync` in single-module mode** (the default) ignored the `IntellijKBean` customizers (e.g. `replaceLibByModule`) and the SDK chosen in IntelliJ: it wrote the `.iml` before applying them. `@intellij.splitModule=true` is no longer needed as a workaround.
- **FAT jar on Windows:** entries copied from a class directory were named with the Windows separator (`dev\jeka\Foo.class`), so the JVM could not load them. Jar entry names now always use `/`.
- **`jeka.ps1` writes its error messages to stderr**, as the `jeka` bash script does, so a tool reading the error output of `jeka` gets them. The `Path for JDK ... does not contain java exe file` error printed only `Path for JDK`.
- **Environment variables on Windows** are found whatever their case, as Windows does: `PATH` finds `Path`.
- **Files with Windows line endings:** `JkPathFile.readAsLines` left a `\r` at the end of each line.
- **`bundle:` on Windows:** the last module computed by `jdeps` kept the `\r` of its line ending.
- **Scaffolded plugins keep their JeKa compatibility range:** the jar of a plugin created with `base: scaffold scaffold.kind=PLUGIN` or `project: scaffold scaffold.kind=PLUGIN` had no `Jeka-Lowest-Compatible-Version` nor `Jeka-Breaking-Change-Url` in its manifest: the templates added them to a copy of the manifest. The base plugin scaffold also writes `@custom=on`, so its `Custom` class now runs and sets the module id and version. Plugins already scaffolded: replace `setCompatibilityRange(xxx.getManifest(), ...)` with `baseKBean.manifestCustomizers.append(JkJekaVersionRanges.manifestCustomizer(...))` (or `project.packaging.manifestCustomizer`).
- **`@JkCompileOption({"--release", "17"})` in `jeka-src`** was ignored without warning, as was a fully qualified `@dev.jeka.core.tool.JkCompileOption(...)`: only the single-string form was read. Both forms now work; each array element is one option, not split on spaces. The annotation must still hold on one line.
- **`jeka -p` with `maven-shade-plugin` or a Spring Boot Gradle build:** after `maven: wrapPackage` or `gradle: wrapPackage`, `jeka-output` also holds `original-<name>.jar` (shade) or `<name>-plain.jar` (Spring Boot), and `jeka -p` could run it instead of the application, failing with `has no Main-Class` (e.g. `original-zapp-1.0.jar` sorts before `zapp-1.0.jar`). The `jeka` and `jeka.ps1` scripts now skip them, as they skip `-sources.jar` and `-javadoc.jar`, and `app: install` no longer names its launcher after them. `jar { enabled = false }` is no longer needed for Spring Boot Gradle builds.

## Documentation

- **nodejs plugin:** the README and the `testCmd` doc say that the JS tests run before `buildCmd`, so `testCmd` must install the dependencies itself, e.g. `npm install, npm run test-headless`.

## API

All additions:
- `JkDocker.hasLocalImage`, `JkDocker.removeImage` and `JkDocker.removeImagesStartingWith`.
- `JkDockerAppTester.setRemoveImage`.
- `JkScaffold.interpolateReadme` (protected).
- Gradle plugin: `GradleKBean.wrapPackage`. `GradleKBean.wrapBuild` is deprecated.

## Contributing

- Tests building Docker images name them `jk-test-...` and remove them, even when they fail. They no longer replace an image of the user, such as `samples.baseapp:latest` or the demo-cowsay one.
- `JkTestProcessorNoMatchTest` passes when run alone: it relied on another test to set a `JkLog` decorator, so its captured log was empty.
- `bootstrap.sh` works on Windows, in Git Bash, MSYS2 or Cygwin. `bootstrap.sh` and `bootstrap.ps1` compile into `.jeka-bootstrap/classes`, outside `.jeka-work`, which `--clean-work` empties while JeKa runs from there.

# 0.11.71

Fixes a regression of 0.11.70: some dependency versions did not follow the BOM.

## Upgrade notes

Some changes may need action when upgrading from 0.11.70:

- **BOM precedence follows Maven:** when a BOM and one of the BOMs it imports manage the same module, the version of the BOM itself now wins. Only `pom` dependencies with scope `import` are imported BOMs.
- **A Java target newer than the running JDK fails** when JeKa can't download the requested JDK, instead of producing classes of the running JDK's version.
- **Kotlin 2.1.21 and later:** if you tried such a version, delete `~/.jeka/cache/kotlinc/<version>` and the `.jeka-work` dir of affected projects.

## Fixes

**Build**
- `@project.javaVersion=8` downloads a JDK 8 on Linux and macOS: foojay rejected the download URL for Java 8. When a JDK download fails, the running JDK compiles with `--release <version>`, instead of producing classes of its own version with only a warning.

**Dependencies and Maven**
- When a dependency version is evicted by a newer one met later, the jar of the newer one is no longer missing from the classpath. `kotlin-compiler` 2.1.21 and later compile, instead of failing with `NoClassDefFoundError: org/jetbrains/annotations/NotNull`. If you tried such a version, delete `~/.jeka/cache/kotlinc/<version>`, and the `.jeka-work` dir of affected projects.
- Changing only a BOM version resolves the dependencies again, instead of reusing the classpath cached in `.jeka-work`.
- Versions follow the BOM again (regression of 0.11.70): with `spring-boot-dependencies:3.5.16`, `httpclient5` is 5.5.2 again, not 5.3.1. As in Maven, only `pom` dependencies with scope `import` are imported BOMs, the versions a BOM declares win over the ones it imports, and the first import wins over the next ones.

**`app:` and Git**
- `app: install` proposes `0.11.69`, not `0.11.69^{}`, for an annotated tag. `app: list` and `app: update` no longer take an app installed on an annotated tag for outdated.

## API

One change: for an annotated remote tag, `JkGit.Tag.getCommitHash()` returns the hash of the commit, not of the tag object.

# 0.11.70

## Upgrade notes

Some changes may need action when upgrading from 0.11.69:

**Versions from Git**
- **Released versions:** builds of a tagged, detached commit (as on CI) now remove `tagPrefix` from the version. Tags without the prefix are no longer used.
- **Branch versions** no longer contain `/`: `feat/x` gives `feat-x-SNAPSHOT`.

**Dependencies and publication**
- **Properties of a child POM** override those of its parents in inherited dependency management, as in Maven.
- **A sibling module without a version** now fails with "do not specify version", instead of being dropped from the POM.
- **The parent BOM** lists each child under the module ID it is published with: `@maven.pub.moduleId`, or else `@project.moduleId`.

**Build and packaging**
- **Files put in `jeka-output/classes` before compilation are wiped**, as the class dir is now cleaned before compiling.
- **A `META-INF/MANIFEST.MF` resource is merged** under the generated manifest, in regular and FAT jars: the generated attributes prevail when both set the same one.
- **`pack` no longer runs tests for wars.**
- **`jeka.jdk.N` wins over the JDK cache** for jpackage, jlink, jdeps and running projects.
- **Forked tests on a Java target below 21** fail before starting, with a message suggesting `@project.test.fork=false`, instead of an `UnsupportedClassVersionError`.

**Command line, scripts and `app:`**
- **`-cb=<location>` fails when no declared child base matches**, instead of only warning. Use `--force` to keep the warning. The location may use `/` or `\` on any OS, and a trailing `/` is ignored.
- **`app: update` and `app: uninstall` fail on an unknown name**, instead of exiting with 0. With `force=true`, `uninstall` only warns.
- **App scripts already installed** keep their old launch line until `app: update`.
- **`-p` on a jar without `Main-Class`** fails with a message suggesting `jeka -c -p`.
- **Options after `-p` go to the program:** with the `jeka` and `jeka.ps1` scripts, `-c`, `-v` and `-q` written after `-p` are passed to the program, and no longer clean `jeka-output` or change JeKa's log level. Put them before `-p` to act on JeKa.
- **`setup: name` is removed**: it was never used. `jeka setup: name=...` now fails with `Unmatched argument`.

## New features

- `app: install` has a `tag` option (`tag=@` for the last commit). After `app: trustUrl`, `app: install repo=... tag=... name=...` asks no question, so it works in scripts and CI.
- The `jeka` and `jeka.ps1` scripts download the JeKa distribution from `jeka.distrib.repo` when it is set.

## Fixes

**Packaging**
- Packing no longer keeps the classes and jar entries of deleted files.
- FAT jars write their manifest first.
- `bundle` (jpackage, jlink, jdeps) uses `jeka.jdk.N`, and `jdeps` analyzes the classes of the bundled Java version.

**Dependencies and Maven**
- Sibling modules appear in published POM and Ivy files, with their module ID and version.
- Compile-only dependencies of a sibling module no longer leak into the runtime classpath.
- BOM versions are resolved from all parent POMs.
- Exclusions apply to transitive dependencies only, so `!com.google.guava:*` no longer excludes guava itself.
- A deps file with only `[processor]`, or an empty one, is not taken for the legacy format.

**Properties and command line**
- `-p` skips `*-sources.jar` and `*-javadoc.jar`.
- `jeka -r <dir> -c` cleans `<dir>/jeka-output`, not the working dir's.
- Installed app scripts pass `*` and spaces as is.
- `-cb=<child>` finds the KBeans that only the child declares.
- A field name is accepted as a command-line value, as `version=moduleId`.
- A boolean field written without a value, as `project: test.skip`, is set to `true`.
- Quoted words stay together in `jeka.cmd.*` shorthands run by the scripts with `-p`.

**KBeans and engine**
- A child can inject its parent with `@JkInjectRunbase` when it is built from that parent.
- All annotations on a line of `jeka-src` are read, as several `@JkDep` on one line.
- `docker.jvmBaseImage` is used again.
- `intellij: syncAll` and `eclipse: all` sync each module once from a parent.
- `scaffold.kind=EMPTY` no longer writes `@custom=on`.
- Scaffolded projects have a `public class Main`, so javadoc is no longer empty.
- `Git-branch` is omitted from the manifest on a detached HEAD.
- Forked compilation for Java 8 no longer passes `-J--add-exports`.
- JaCoCo defaults to 0.8.14, which supports Java 25.
- The SonarQube plugin passes the project base dir and source paths without `..` segments, and has tests.
- Trusted URLs are appended without a leading space.

**Messages**
- Clear errors when Maven is missing, Git has no commit or tag, the main jar is missing at publication, a property references itself, an `app:` command runs without a terminal, or a BOM child has no module ID.
- `Failed!` names the exception when it has no message.
- No spinner in redirected output on JDK 22+.
- `--doc` shows `${...}` as is, and "Undocumented." for undocumented init methods.
- `--doc` no longer fails when a KBean's enum initializer would run under two classloaders: KBean classes are loaded once.
- `--help` documents `--program`, the name the scripts handle.

## API

All additions:
- `JkLocalProjectDependency.getCoordinate`, `JkDependencySet.replaceLocalProjectDependenciesByCoordinates`.
- `JkJavaCompilerToolChain.getJdks`, `JkJdeps.setMultiRelease`, `JkNodeJs.setShowOutput`.
- The `app:` fields `tag` and `force`.
- `JkInternalEmbeddedClassloader.embeddedLibs` is now public.

One change: `JkUtilsSystem.CONSOLE` is null when output is redirected on JDK 22+.

## Documentation

- Micronaut and similar frameworks need `FAT` jars, not `SHADE`: the docs now say so.
- The BUNDLE runtime of `app: install` is described as it works.

## Contributing

- CI sets `JEKA_RUN_SLOW_TEST`, so slow tests such as the Docker native one run. CI takes longer.
- Tests relying on Maven Central are skipped, not failed, when it does not answer.
- Sample tests no longer need the repo folder to be named `jeka`, and the Node.js plugin has tests.
- Repacking core no longer fails, and the sdkman zip no longer keeps old entries.
