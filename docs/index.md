---
description: "What JeKa is, what it looks like, and which page to read first depending on what you want to do."
---

# JeKa

JeKa is a build tool for Java. You configure it with properties, and write build logic in plain Java: no XML, no DSL.
It builds projects as Maven or Gradle do, runs Java code as scripts, and runs applications straight from their Git
repository.

New to JeKa? See the demos and an overview on [jeka.dev](https://jeka.dev/).

- **One small jar.** JeKa is a single zero-dependency jar of about 2 MB, plus a `jeka` launcher script.
- **No setup.** Each project pins its JeKa and JDK versions; JeKa downloads them on first run.
- **Plain Java when needed.** Build logic is Java code in `jeka-src`, with full IDE support.
- **Gradual.** Start with a script, grow into a project with tests, Docker images and native executables.
- **Shared conventions and pipelines.** Package your
  [build conventions](https://github.com/jeka-dev/demo-build-conventions) and pipeline steps in a jar, publish it,
  and reuse it in any project.

## What It Looks Like

A Java project with its tests and a fat JAR is configured by two files:

```properties title="jeka.properties"
jeka.version=0.12.5
jeka.java.version=25

@project.pack.jarType=FAT
```

```ini title="jeka.project.deps"
[version]
org.junit:junit-bom:6.1.3@pom

[compile]
com.google.guava:guava:33.4.0-jre

[test]
org.junit.jupiter:junit-jupiter
```

And built with one command, the equivalent of `mvn verify`:

```bash
jeka project: build
```

## Where to Start

| You want to… | Read |
|---|---|
| Try JeKa in 10 minutes | [Installation](installation.md), then [Quick Start](quick-start.md) |
| Build a Java project, as with Maven or Gradle | [Build a Java Project](tutorials/build-projects.md) |
| Write Java scripts to automate tasks | [Write and Run Java Scripts](tutorials/basics.md) |
| Build a Spring Boot application | [Build a Spring Boot Application](tutorials/spring-boot.md) |
| Move from Maven or Gradle | [Coming from Maven or Gradle](comparison.md), [Migrate a Maven Project](how-to/migrate-from-maven.md) |
| Run or install an application from its Git repository | [Run Applications from Git](tutorials/source-runnable-apps.md) |
| Do a specific task (tests, Docker, publish, proxy…) | [How-to Guides](how-to/index.md) |
| Understand how JeKa works | [Core Concepts](concepts/index.md) |
| Look up a command, option or property | [Reference](reference/command-line.md) |

In IntelliJ IDEA, the [JeKa plugin](https://plugins.jetbrains.com/plugin/24505-jeka) creates projects from templates
and runs KBean methods from the editor, without installing the CLI.

Working examples: [Examples](examples.md).
