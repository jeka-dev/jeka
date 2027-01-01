---
description: "The commands, files and properties of JeKa you use every day, on one page, with links to the details."
---

# Cheat Sheet

The commands, files and properties you use every day. Each line links to the details.

## Commands

| Command | Does | See |
|---|---|---|
| `jeka --doc` | Lists the KBeans, methods and fields available here | [Command Line](reference/command-line.md) |
| `jeka <kbean>: --doc` | Documents one KBean | [Command Line](reference/command-line.md) |
| `jeka --inspect` | Shows versions, properties and classpath in use | [Command Line](reference/command-line.md) |
| `jeka --doc-plugins` | Lists the official plugins | [Plugins](reference/plugins.md) |
| `jeka --llms` | Guide for AI agents, offline and matching the installed version | [Command Line](reference/command-line.md) |
| `jeka project: scaffold` | Creates a project | [Build a Java Project](tutorials/build-projects.md) |
| `jeka jekasrc: scaffold` | Creates a script or `jeka-src` code | [Write and Run Java Scripts](tutorials/basics.md) |
| `jeka project: build` | Full build, as `mvn verify` | [Build a Java Project](tutorials/build-projects.md#build-it) |
| `jeka project: test` | Compiles and runs the tests | [Tests](how-to/tests.md) |
| `jeka project: pack` | Creates the JARs, without tests | [Package and Publish](how-to/publish.md) |
| `jeka project: depTree` | Shows the dependency tree | [Dependencies](how-to/dependencies.md#show-the-dependency-tree) |
| `jeka -p <args>` | Runs the built program | [Command Line](reference/command-line.md#options) |
| `jeka -c ...` | Deletes `jeka-output` first | [Command Line](reference/command-line.md#options) |
| `jeka -r <git-url> -p` | Runs an application from Git | [Run Applications from Git](tutorials/source-runnable-apps.md) |
| `jeka intellij: sync` | Syncs IntelliJ IDEA | [IDE Setup](how-to/ide.md) |
| `jeka eclipse: sync` | Syncs Eclipse | [IDE Setup](how-to/ide.md) |
| `jeka maven: publishLocal` | Publishes to the JeKa local repository | [Package and Publish](how-to/publish.md#publish-locally) |
| `jeka docker: build` | Builds a Docker image | [Docker and Native Images](how-to/docker-native.md) |
| `jeka native: compile` | Builds a native executable | [Docker and Native Images](how-to/docker-native.md) |

## Files

| File | Holds | See |
|---|---|---|
| `jeka.properties` | JeKa and JDK versions, KBean settings, plugins | [Properties](reference/properties.md) |
| `jeka.project.deps` | Dependencies of a project | [jeka.project.deps](reference/api-project.md#jekaprojectdeps) |
| `jeka-src/` | Build code and scripts, compiled by JeKa | [Core Concepts](concepts/index.md#jeka-src) |
| `jeka-output/` | What the build produces | [Core Concepts](concepts/index.md#runbase) |
| `~/.jeka/global.properties` | Settings of your machine: repositories, credentials, JDKs | [Properties and Their Resolution](concepts/properties.md) |
| `~/.jeka/cache/` | Downloaded JDKs, JeKa versions, dependencies | [Core Concepts](concepts/index.md#runbase) |

## Properties

| Property | Sets | See |
|---|---|---|
| `jeka.version=0.12.5` | The JeKa version | [Properties](reference/properties.md#standard-properties) |
| `jeka.java.version=25` | The JDK | [JDK Selection](concepts/properties.md#jdk-selection) |
| `jeka.kbean.default=project` | The default KBean | [Default KBean](reference/kbeans.md#default-kbean) |
| `jeka.classpath=dev.jeka:jacoco-plugin` | Plugins | [Plugins](reference/plugins.md) |
| `@project=on` | Initializes a KBean on every run | [KBean Properties](concepts/properties.md#properties-that-configure-kbeans) |
| `@project.pack.jarType=FAT` | A KBean field | [KBean Properties](concepts/properties.md#properties-that-configure-kbeans) |
| `jeka.repos.download=...` | Repositories | [Repositories](reference/properties.md#repositories) |
| `jeka.test.skip=true` | Skips the tests | [Tests](how-to/tests.md#skip-the-tests) |
| `_jeka.child-bases=*` | Child bases of a multi-module build | [Multi-Module Builds](how-to/multi-module.md) |
