---
description: "The project KBean: builds a project with the Maven and Gradle layout; its methods, fields, layout, packaging and programmatic customization."
---

# Project KBean - The Java Build Engine

<!-- header-autogen-doc -->

[`ProjectKBean`](https://github.com/jeka-dev/jeka/blob/master/core/src/main/java/dev/jeka/core/tool/builtins/project/ProjectKBean.java) 
is the core KBean for building JVM projects in JeKa. It acts as the equivalent of the **Java Plugin** in Maven or Gradle, 
wrapping a [`JkProject`](api-project.md) instance to provide high-level build automation.

## Key Features

- **Standardized Build Lifecycle**: Methods for `compile`, `test`, `pack`, and more out-of-the-box.
- **Dependency Management**: Automated resolution for compile, runtime, and test classpaths.
- **Artifact Creation**: Generates regular, fat (uber), shaded, source, and Javadoc JARs.
- **Project Introspection**: Displays detailed dependency trees and project configurations.
- **Git Integration**: Automatically infers project versions from Git tags/metadata.
- **Extensibility**: Foundation for other KBeans to extend the build process (e.g., Docker, Jacoco, Sonarqube).

## Core Methods

To build a project with its tests and checks, run the full build, the equivalent of `mvn verify` or `gradle build`:

```bash
jeka project: build
```

It runs `clean`, `test` (which compiles first), `pack`, `checkQuality` and `e2eTest`, and stops at the first failure.
`checkQuality` and `e2eTest` only log a line when nothing is registered in them: plugins such as SonarQube register 
quality checkers (see [Quality & Coverage](../how-to/quality.md)).
For a faster loop, run single steps, e.g. `jeka project: test` or `jeka project: pack` (no tests).

`ProjectKBean` exposes several methods to automate your build process from the command line:

| Method | Description |
| :--- | :--- |
| `scaffold` | Creates a new project structure and build script skeleton, and prints the generated `jeka.properties` and `jeka.project.deps`. `scaffold.kind=EMPTY` generates neither sample code nor `jeka-src/Custom.java`, `scaffold.javaVersion=21` sets the Java version, and `moduleId=org.acme:shop` is kept in `jeka.properties`. |
| `clean` | Deletes the `jeka-output` directory. |
| `compile` | Compiles source code and processes resources. |
| `test` | Compiles and executes unit tests (e.g., JUnit 5). |
| `pack` | Creates the project's JAR artifacts. Does not run tests: use `test pack` or `build` for that. |
| `build` | Full build: `clean` -> `compile` -> `test` -> `pack` -> `checkQuality` -> `e2eTest`. |
| `checkQuality` | Runs the registered quality checkers (e.g. SonarQube analysis). |
| `e2eTest` | Runs the registered end-to-end tests. Skipped when tests are skipped. |
| `info` | Displays project metadata (version, module ID, layout, etc.). |
| `depTree` | Prints the resolved dependency tree to the console. |
| `depOutdated` | Lists the dependencies having a newer version, and where their version is declared. |
| `depUpgrade` | Writes the newer versions in the files declaring them (`jeka.project.deps`, `jeka.properties`, `@JkDep`). |
| `sbom` | Writes the CycloneDX SBOM of the runtime dependencies. |
| `runJar` | Executes the generated JAR file. |

## Common Options

These properties can be set via command line (e.g., `project: javaVersion=21`) or in `jeka.properties` (e.g., `@project.javaVersion=21`).

| Property | Description                                | Default |
| :--- |:-------------------------------------------| :--- |
| `javaVersion` | Target JVM version (e.g., `21`, `25`).     | Same as JeKa runtime |
| `test.skip` | If `true`, tests are not executed.         | `false` |
| `test.fork` | If `true`, tests run in a forked process, on a JDK of the target version (on the JDK running JeKa for a target below 21). | `true` |
| `test.includePatterns` | Space-separated regular expressions selecting the test classes to run. | All classes |
| `test.forkCount` | Number of forked JVMs running tests in parallel: an integer, a number per CPU core (`0.5C`), or `auto` (see [Run Tests in Parallel](../how-to/tests.md#run-tests-in-several-jvms)). | `1` |
| `test.forkEvery` | Number of test classes a forked JVM runs before being replaced by a new one, when `test.forkCount` is more than 1. `0` means no limit. | `0` |
| `test.skipIfUpToDate` | If `true`, the tests are not run again when their classes, classpath, selection and JVM options are unchanged since their last successful run. Set it to `false` for tests reading files outside their classpath. | `true` |
| `test.retryCount` | Number of times a failed test is run again. A test passing on a retry counts as passed and is reported as flaky; one failing on every retry fails the build. `0` means no retry. | `0` |
| `pack.jarType` | Type of JAR to produce (`REGULAR`, `FAT`, `SHADE`). | `REGULAR` (scaffolded projects set `FAT`) |
| `pack.skipJarIfUpToDate` | If `true`, the main JAR is not created again when nothing changed since the previous one. | `true` |
| `version` | Hardcode the project version.              | Not set. Inferred from Git if `gitVersioning.enable=true` |
| `moduleId` | Maven coordinates (`group:name`).          | `null` |
| `layout.extraSources` | Extra source folders, comma-separated (see [Extra Source Folders](../how-to/layout.md#add-source-folders)). Also `extraResources`, `extraTestSources` and `extraTestResources`. | Not set |
| `compilation.fork` | If `true`, javac always runs in a separate process. If `false`, it runs in the JeKa process when the target Java version is the one running JeKa, and the compiler options allow it: JVM options (`-J...`) and compiler plugins (`-Xplugin:...`, as ErrorProne) need a separate process, started automatically. A JVM start per module slows down multi-module builds. | `false` |
| `compilation.skipIfUpToDate` | If `true`, Java compilation is skipped when nothing changed since the previous one. | `true` |
| `compilation.incremental` | If `true`, a change compiles only the sources it affects (see [Incremental Compilation](#incremental-compilation)). Experimental. | `false` |
| `compilation.modulePathIfModular` | If `true`, dependencies go on the module path when the sources hold a `module-info.java` (see [Modular Sources](#modular-sources)). | `true` |
| `compilation.debugInfo` | If `true`, `-g` is passed to javac, so classes hold local variable names, as with Maven and Gradle. Not passed when `compilation.compilerOptions` holds a `-g` variant (`-g:none`, `-g:lines`...). If `false`, javac uses its default, `-g:source,lines`. | `true` |

!!! note
    The forked process needs Java 21 or higher. For a lower `javaVersion`, forked tests run on the JDK running JeKa.

`compile` and `test` skip Java compilation when sources, resources, classpath, compiler options, Java version and
compiled classes are unchanged since the previous run. When one of them changed, all sources are compiled again.
A change that the tests can't see, as in the body of a method, compiles the main sources but not the test ones, nor the
modules depending on this one, except when
an annotation processor or a compiler plugin is used, or found in the test classpath.
Actions added to `preCompileActions` by the build or a plugin run on each build. Then, the compilation is skipped if they
changed neither these inputs nor the files they write in the class directory. The check is not applied when the build or a
plugin adds a compile or post-compile action, as it may change the classes.
Use `--clean` or `compilation.skipIfUpToDate=false` to force a full compilation.

In the same way, `test` does not run the tests again when they passed last time and their classes and classpath
(class folders by content, jars by size and date), selection, and test JVM are unchanged: a change that leaves the
classes the same, as of a comment, doesn't run them again either. A failed run, `--clean`, or
`test.skipIfUpToDate=false` runs them.

In the same way, `pack` does not create the main JAR again when its type, classes, resources, manifest (except
`Build-Time`) and, for `FAT` and `SHADE` JARs, runtime dependencies are unchanged, and the JAR was not modified since.
The check is not applied when the build sets its own JAR maker (`project.pack.setJarMaker(...)`). To modify the main
JAR without losing the check (e.g. the `osgi` plugin adding bundle headers), add a `JarPostProcessor` with
`project.pack.addJarPostProcessor(...)`: it runs right after the JAR creation, and its `fingerprint()` is part of the
check. Other pack actions
run on each `pack`: to skip their work when their inputs are unchanged, see [Skip work when inputs are unchanged](api-files.md#skip-work-when-inputs-are-unchanged).
Use `--clean` or `pack.skipJarIfUpToDate=false` to force the JAR creation.

See [Run Tests](../tutorials/build-projects.md#add-tests) to run a single test class, and
[Run Tests in Parallel](../how-to/tests.md#run-tests-in-several-jvms) to speed up large test suites.

### Incremental Compilation

With `@project.compilation.incremental=true`, a change in some sources compiles only these sources and the ones depending
on them, directly or not. It runs in the JVM of JeKa, without any daemon. It is experimental, and off by default.

The test sources are compiled when they can see a change of the main ones: those using a class whose signatures changed,
directly or through another class. So it is for the sources of a module depending on [another one](../how-to/multi-module.md).

Everything is compiled, as without it:

- after `--clean`, or a failed compilation;
- when a source is added or deleted, a top-level class is added or removed, or something else than the sources changed:
  resources, dependencies, options;
- when more than half of the sources are affected;
- for the test sources, when a main top-level class is added or removed;
- with annotation processors (given, or found in the classpath), compiler plugins, a compiler set by the build, a
  `module-info.java`, or actions added before, in or after the compilation, as by the `kotlin` plugin;
- with a compiler option that JeKa doesn't know to be compatible.

`--verbose` tells how many sources are compiled, or why all of them are. The compiler shows the warnings of the compiled
sources only.

A jar whose API refers to a class of the project is not followed: after a change of this class, use `--clean` if a test
only reaches it through the jar.

### Modular Sources

When a source folder holds a `module-info.java` at its root, javac gets the compile dependencies with `--module-path`
instead of `--class-path`, as Maven and Gradle do, so that it finds the modules required by `module-info.java`:

```java
module com.acme.lib {
    requires org.slf4j;            // found on the module path
    requires static org.javassist; // compile-only dependency
}
```

A dependency without module descriptor is an automatic module, named after its `Automatic-Module-Name` manifest entry
or its file name. As javac no longer looks for annotation processors in the classpath, the dependencies are also the
processor path, unless one is declared.

Main and test sources are handled separately: tests without `module-info.java` are compiled on the classpath, against
the main classes. Set `compilation.modulePathIfModular=false` to keep the classpath.

## Programmatic Customization

Access the underlying `JkProject` for deep customization, typically within `@JkPostInit`.

```java
import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.tool.JkPostInit;
import dev.jeka.core.tool.KBean;
import dev.jeka.core.tool.builtins.project.ProjectKBean;

class MyBuild extends KBean {

    @JkPostInit(required = true)
    private void postInit(ProjectKBean projectKBean) {
        JkProject project = projectKBean.project;
        
        // Example: Add a custom compiler option
        project.compilation.addJavaCompilerOptions("-Xlint:unchecked");
        
        // Example: Customize the JAR manifest
        project.pack.manifestCustomizer.append(manifest ->
                manifest.addMainAttribute("Author", "JeKa Team"));
    }
}
```

## Annotation Processors

Annotation processors (e.g. **Lombok**, **MapStruct**) should be declared in the dedicated `[processor]` section of `jeka.project.deps`:

```ini title="jeka.project.deps"
[compile]
org.mapstruct:mapstruct:1.6.3

[compile-only]
org.projectlombok:lombok:1.18.38

[processor]
org.mapstruct:mapstruct-processor:1.6.3
org.projectlombok:lombok:1.18.38
```

Dependencies in `[processor]` are passed to the compiler via `-processorpath`, keeping them off the compile and runtime classpaths.
The annotations used in your code must therefore also be declared in `[compile]` or `[compile-only]`.
Generated sources are written to: `jeka-output/generated-sources/java/annotation-processors`.

## Outdated Dependencies

`jeka project: depOutdated` lists the dependencies having a newer version, as `mvn versions:display-dependency-updates`
or Gradle's versions plugin:

```text
Dependency                        Current     Patch   Minor   Major       Declared in
org.junit:junit-bom               5.10.0      5.10.5  5.14.5  6.1.3       jeka.project.deps:2 (bom)
com.google.guava:guava            32.1.3-jre  -       -       33.8.0-jre  jeka.project.deps:5
org.slf4j:slf4j-api               2.0.9       2.0.20  -       -           jeka.properties:4
dev.jeka:jeka-core                0.11.80     0.11.83 0.12.0  -           jeka.properties:1 (build)
```

- It covers the compile, runtime and test dependencies, the BOMs (a dependency whose version comes from a BOM is
  not listed: its BOM is), `jeka.version`, the versioned entries of `jeka.classpath` and the `@JkDep` of `jeka-src`.
- It reads the versions from the repositories of the project: a company Nexus or Artifactory works as for resolution,
  with its credentials.
- *Declared in* is the line that holds the version, in `jeka.project.deps`, `jeka.properties` (also for a
  `${property}` used in `jeka.project.deps`) or a `jeka-src` file. `code` means that the version is set by code.
- Unstable versions (alpha, beta, RC, milestone, snapshot...) are not proposed, unless `depUpdates.includeUnstable=true`.
  When the current version has a qualifier, as `-jre`, only versions with the same qualifier are proposed.
- It writes `jeka-output/outdated-dependencies.json`, for CI. With `depUpdates.failOn=MINOR` (or `PATCH`, `MAJOR`), it
  fails when a dependency has an update of this level or higher.

### Upgrade

`jeka project: depUpgrade` writes the newer versions found by `depOutdated`, up to `depUpdates.level` (`MINOR` by default), in
the files declaring them: `jeka.project.deps`, `jeka.properties` and the `@JkDep` of `jeka-src`. It changes the
version only: comments, order and formatting are kept. The versions set by code are listed, to upgrade by hand. The
changes are also written in `jeka-output/dependency-upgrades.md`, ready for a merge request description.

```bash
jeka project: depUpgrade                           # latest minor or patch versions
jeka project: depUpgrade depUpdates.level=PATCH    # latest patch versions only
```

Rules restrict the updates of both `depOutdated` and `depUpgrade`. Set them in `jeka.properties`, or for all the projects of
a company in a shared `global.properties` or a convention plugin:

```properties
@project.depUpdates.ignore=com.acme:*, org.springframework.boot:*   # never updated
@project.depUpdates.patchOnly=org.hibernate.orm:*                # patch updates only
@project.depUpdates.minorOnly=io.netty:*                         # minor updates at most
@project.depUpdates.excludeVersions=.*-jre8.*                    # versions never proposed
```

A scheduled CI job can run `jeka project: depUpgrade` then open a merge request with the changed files, and
`jeka-output/dependency-upgrades.md` as description.

## SBOM

`jeka project: sbom` writes the [CycloneDX](https://cyclonedx.org/) SBOM (Software Bill of Materials, specification
1.6, JSON) of the runtime dependencies in `jeka-output/<name>-cyclonedx.json`, as the CycloneDX Maven and Gradle
plugins do:

- the project as main component (`@project.moduleId` and version), JeKa as the tool;
- one component per resolved module, with its [purl](https://github.com/package-url/purl-spec), the SHA-256 and SHA-1
  of its file, and its licenses, read from its POM or a parent POM in the JeKa cache (as SPDX ids when known);
- the dependency graph, telling direct from transitive dependencies.

With `sbom.reproducible=true`, it has no timestamp and a serial number computed from its content: the same
dependencies give the same file.

### Embedded in the jar

With `@project.sbom.embed=true`, the compilation also writes the SBOM in the classes, at
`META-INF/sbom/application.cdx.json`. The jar holds it, and so do the Docker and Jib images built from it: the SBOM
travels with the application. This SBOM is always reproducible, so that it doesn't make the jar change at each build.

This is the location that Spring Boot Actuator reads: with `management.endpoints.web.exposure.include=sbom`, a Spring
Boot application built by JeKa serves its SBOM at `/actuator/sbom/application`.

### Publish

To publish it next to the jar, with classifier `cyclonedx`:

```bash
jeka project: pack sbom maven: publish -D@maven.pub.extraArtifacts=cyclonedx.json
```

To send it to [Dependency-Track](https://dependencytrack.org/), which follows the vulnerabilities of the published
versions:

```bash
curl -X POST "$DT_URL/api/v1/bom" -H "X-Api-Key: $DT_API_KEY" \
     -F "autoCreate=true" -F "projectName=my-app" -F "projectVersion=1.0.0" \
     -F "bom=@jeka-output/com.acme.my-app-cyclonedx.json"
```

## Extending with Plugins

`ProjectKBean` is designed to be extensible. Many JeKa plugins interact with it to add specific capabilities:

- **[Jacoco](https://github.com/jeka-dev/jeka/blob/master/plugins/plugins.jacoco/src/dev/jeka/plugins/jacoco/JacocoKBean.java)**: Collects code coverage during the `test` phase.
- **[Sonarqube](https://github.com/jeka-dev/jeka/blob/master/plugins/plugins.sonarqube/src/dev/jeka/plugins/sonarqube/SonarqubeKBean.java)**: Exports project data for static analysis.
- **[Protobuf](https://github.com/jeka-dev/jeka/blob/master/plugins/plugins.protobuf/src/dev/jeka/plugins/protobuf/ProtobufKBean.java)**: Integrates Protocol Buffers compilation.
- **[Docker](kbeans-docker.md)**: Packages your project as a Docker image.

Others build Kotlin sources (`kotlin`), a Node.js front end (`nodejs`) or Spring Boot applications (`springboot`),
or make the JAR an OSGi bundle (`osgi`).
See [Official Plugins](plugins.md#official-plugins) for the full list, or run `jeka --doc-plugins`.

## Summary

<!-- body-autogen-doc -->
