# Known Bugs

Bugs found but not fixed yet. Last updated on 2026-12-24; `git log -- KNOWN_BUGS.md` gives the history.

- Read this before diagnosing a failure or documenting a feature: the problem may already be known.
- Don't fix an entry as a side effect of another task. Report it instead.
- Remove an entry in the same commit that fixes it. Add new ones with their evidence.
- **Evidence**: *reproduced* = observed by running it; *from source* = read in code, not run; *xxx agent* = observed by that agent only.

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
- **A JavaFX application packaged by `bundle: pack` doesn't start** (`NoClassDefFoundError:
  javafx/application/Application`), although the build passes. Cause: the project's `--module-path` is passed to jpackage,
  but not the modules of `project.jpmsModules.getAddModules()`, so the JavaFX modules are missing from the runtime image;
  the jlink path (`jlinkProjectOptions`) passes them. Where: `BundleKBean.setProjectOptions`
  (`core/src/main/java/dev/jeka/core/tool/builtins/project/BundleKBean.java`). Workaround: `@bundle.customJre=true`, or
  `@bundle.jpackage.options.all.--add-modules=javafx.graphics,javafx.base,javafx.controls,javafx.fxml`. Evidence:
  *plugin-developer agent*, on 0.12.0 and on the 0.12.1 candidate, with `samples/sample-1` of javafx-plugin (Linux, JDK 25,
  `--type=app-image`).
- **`@bundle.jpackage.options.all.--add-modules=JDEPS-COMPUTE` fails** with `Module JDEPS-COMPUTE not found`, though
  `docs/reference/kbeans-bundle.md` documents it. Cause: the computed modules are added, then the literal
  `--add-modules JDEPS-COMPUTE` is passed too, with the user's options. Where: `BundleKBean.setProjectOptions` and
  `JpackageOptions.toOptions()`. Workaround: list the modules, or `@bundle.customJre=true`. Evidence: *plugin-developer
  agent*, on 0.12.0 and on the 0.12.1 candidate, with the same sample; not checked on a project without JavaFX.
- **A Spring Boot application written in `jeka-src` is not compiled with `-parameters`**: `@PathVariable long id` without
  a name gives an HTTP 500 (`Name for argument of type [long] not specified`), while it works in a project. Cause: the
  option is only added to the compilations of the `JkProject`. Where: `JkSpringbootProject.configure`; the `jekasrc` path
  of `SpringbootKBean` has no equivalent. Workaround: name the parameter, `@PathVariable("id")`. Evidence:
  *sample-maintainer agent*, on 0.12.0 and on the 0.12.1 candidate, with `working-examples/springboot-base`.
- **With the kotlin plugin, a Java source using a Kotlin class of the same project doesn't compile** (`cannot find symbol`);
  the reverse, Kotlin using Java, works. Cause: Kotlin sources are compiled first, in the class directory, but this
  directory is not on the classpath of javac. Where: `JkKotlinJvm.configureProject`
  (`plugins/plugins.kotlin/src/dev/jeka/plugins/kotlin/JkKotlinJvm.java`), which adds it for the Kotlin tests only.
  Workaround: `project.compilation.dependencies.add(project.compilation.layout.resolveClassDir().toAbsolutePath())` in a
  `@JkPostInit` method. Evidence: *reproduced* on master (c512ab8), Kotlin 2.5.0, with a class of `src/main/java` calling
  one of `src/main/kotlin`; the workaround was run too.

## Dependency management

- **The in-memory resolution cache ignores the resolution parameters.** With `setUseInMemoryCache(true)` (as the
  resolver of `JkProject`), resolving the same dependencies twice on one resolver with other parameters (conflict
  resolver, `setKotlinPlatforms`, `setPreferredPackagings`) returns the result of the first call. Cause: `cachedResults`
  is keyed on the dependencies only, and changing the parameters doesn't clear it (`setRepos` does). Where:
  `JkDependencyResolver.resolve` and `cachedResult`
  (`core/src/main/java/dev/jeka/core/api/depmanagement/resolution/JkDependencyResolver.java`). Workaround: change the
  parameters before the first resolution, or use another resolver. Evidence: *from source*, found by known-bug-fixer
  while fixing the same defect of the file system cache; no caller in core or the plugins is known to change the
  parameters between two resolutions.

## Not bugs, but to plan

- To plan: with a single test JVM, the XML report is per test engine (`TEST-junit-jupiter.xml`), not per test class
  as with several JVMs (`TEST-<class name>.xml`): the layout of `jeka-output/test-report` depends on the fork mode. With
  forks, `JunitPlatformDoer` runs each class apart and renames its report (`moveUnitReport`); in a single JVM, JUnit's
  `LegacyXmlReportGeneratingListener` writes one file per engine. Splitting it per class there too would give one
  layout, as Maven Surefire does. `docs/how-to/tests.md` describes both layouts: update it with the change.
- Known limitation: the Jupiter 5.9.3 jars of `core/libs/test` stay old on purpose. They must match the JUnit Platform
  1.9.3 of `core/libs/compile-only`, which JeKa's test launcher is compiled against (see `JunitCompatibilityTest`):
  IntelliJ puts it on the test classpath of core, and newer Jupiter engines fail on it (5.14.5: `NoSuchMethodError` on
  `getOutputDirectoryCreator`, 6.1.3: `NoClassDefFoundError` on `DiscoveryIssueReporter`). JeKa itself would run
  core tests with a newer Jupiter, as it adds the matching Platform. Upgrade both together, or not at all.
- Known limitation: core tests fail with `test.fork=false` (`IllegalAccessError` on package-private classes). In-process, `JkTestProcessor.launch` loads tests in a child of the JeKa classloader, so core main classes come from the running JeKa: two runtime packages. Only projects on the JeKa classpath, as core, are affected; `test.fork=true` (the default) avoids it. A fix would need child-first loading, which loads JeKa twice.
- Known limitation: **the packages of core have cyclic dependencies.** Three causes:
  `internal.utils` uses `api.file`, `api.java` and `api.system` (e.g. `ZipUtils` uses `JkProcess` and `JkLog`);
  some `api` packages use a higher one (e.g. `JkVersionProvider` uses `internal.tooling.maven`); `tool` uses the KBeans
  of `tool.builtins` (`JkBeanDescription`, `JkRunbase`). `api` no longer uses `tool`: `ApiLayerTest` keeps it so.
  `PackageCyclicDependencyTest` prevents new cycles, and ignores the dependencies closing these ones. Cycles involving
  `internal.depmanagement.engine` are accepted, not part of this bug. Where: the 21 entries of
  `KNOWN_CYCLIC_DEPENDENCIES`, in
  `core/src/test/java/dev/jeka/core/PackageCyclicDependencyTest.java`; remove those fixed. Workaround: none needed, no
  effect for users. Evidence: *reproduced* (`jdeps` and ArchUnit on d2bbfa210).
