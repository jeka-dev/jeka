---
description: "Index of the how-to guides, one per task, for readers who know the basics of JeKa."
---

# How-to Guides

Each guide solves one task, for readers who know the basics. To learn JeKa from zero, start with the
[tutorials](../tutorials/basics.md); to understand how it works, read the [concepts](../concepts/index.md).
To create a project: `jeka project: scaffold` (see [Build a Java Project](../tutorials/build-projects.md)).

**Build**

- [Dependencies and Repositories](dependencies.md): BOMs, local JARs, dependencies in properties, other repositories.
- [Project Layout](layout.md): a flat `src`/`test` layout, extra source folders.
- [Tests](tests.md): run tests in parallel, retry flaky tests.
- [Package and Publish](publish.md): JAR types, extra artifacts, publication of a library.
- [Versioning with Git](versioning.md): set the version, or infer it from Git.
- [Code Quality and Coverage](quality.md): JaCoCo and SonarQube.
- [Docker and Native Images](docker-native.md): GraalVM native executables and Docker images.
- [Multi-Module Builds](multi-module.md): several modules built together.

**Extend**

- [Customize a Build in Java](customize-build.md): configure the project from `jeka-src`, add a custom task to the build.
- [Add Commands and Change Defaults in Java](custom-commands.md): commands and settings of your own, calls to other KBeans, compilers.
- [Write a KBean or a Plugin](write-kbean.md): write, debug and package KBeans.
- [Make an Application Source-Runnable](source-runnable.md): let users run your application from its Git repository.

**Integrate**

- [Migrate a Maven Project](migrate-from-maven.md): convert a Maven build to JeKa.
- [Use JeKa with Maven or Gradle](maven-gradle.md): JeKa next to Maven or Gradle, or running them.
- [Corporate Network and CI](network-ci.md): proxies, private repositories, local JDKs, CI cache.
- [IDE Setup](ide.md): IntelliJ IDEA and Eclipse.
- [Troubleshooting](troubleshooting.md): common errors and their fix.
