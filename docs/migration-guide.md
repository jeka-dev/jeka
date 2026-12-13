---
description: "Changes needed to upgrade JeKa: removed deprecated elements, and the move from 0.10 to 0.11."
---

# Migration Guide

This page helps you upgrade JeKa. To migrate from Maven, see [Migrate a Maven Project](how-to/migrate-from-maven.md).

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
| `JkUtilsNet.sendHttpRequest(...)`, `JkUtilsNet.downloadFile(...)`, `JkUtilsNet.BasicHttpResponse` | `JkHttpRequest`, `JkHttpResponse` |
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
