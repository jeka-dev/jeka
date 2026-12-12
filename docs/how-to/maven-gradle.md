---
description: "Use JeKa in a Maven or Gradle project, and run Maven or Gradle builds from JeKa."
---

# Use JeKa with Maven or Gradle

To replace Maven by JeKa, see [Migrate a Maven Project](migrate-from-maven.md). For the command equivalents, see
[Coming from Maven or Gradle](../comparison.md#common-commands).

## Use JeKa Alongside Maven or Gradle

Nothing prevents using JeKa alongside Maven or Gradle in the same project, except that in an IDE, synchronization may interfere between the two systems.

To avoid this, the `jeka-src` folder should exist in its own IntelliJ module. JeKa provides a simple way to achieve this.

From an existing *Maven*/*Gradle* project, execute:
```bash
jeka base: scaffold
```
This will generate a `jeka-src` folder,along with a `jeka.properties` file.

Edit the `jeka.properties` file, and add:
```properties
@intellij.splitModule=true
```
Generate the `.iml` file by synchronizing within the IDE, or by running:
```bash
jeka intellij: sync
```
In IntelliJ, go to `Project Settings` -> `Modules` -> `Import Module` -> choose `[project dir]/.idea/xxxx-jeka.iml`.

## Run a Maven or Gradle Build from JeKa

The `maven` KBean, built in, runs Maven with the JDK selected by JeKa, using the Maven wrapper (`mvnw`) when present:
```bash
jeka maven: wrap args="clean install"
```

For Gradle, add the [Gradle plugin](https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.gradle). It runs the
Gradle wrapper (`gradlew`) when present:
```bash
jeka -cp=dev.jeka:gradle-plugin gradle: wrap args="clean build"
```

Both offer `wrapPackage`, which builds the application and copies it to `jeka-output`, so that `jeka -p` can run a
Maven or Gradle project from its sources. See [Maven Projects](../how-to/source-runnable.md#maven-projects) and
[Gradle Projects](../how-to/source-runnable.md#gradle-projects).
