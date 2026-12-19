---
description: "Run Maven or Gradle builds from JeKa, and add JeKa build code next to a Maven or Gradle build."
---

# Use JeKa with Maven or Gradle

JeKa can drive a Maven or Gradle build, or live next to it. To replace Maven by JeKa, see
[Migrate a Maven Project](migrate-from-maven.md); for the command equivalents, see
[Coming from Maven or Gradle](../comparison.md#common-commands).

## Run a Maven Build from JeKa

The bundled `maven` KBean runs Maven on the JDK selected by JeKa, with the Maven wrapper (`mvnw`) when present:

```bash
jeka maven: wrap args="clean install"
```

## Run a Gradle Build from JeKa

The [Gradle plugin](https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.gradle) does the same, with the Gradle
wrapper (`gradlew`) when present:

```bash
jeka -cp=dev.jeka:gradle-plugin gradle: wrap args="clean build"
```

Both offer `wrapPackage`, which builds the application and copies it to `jeka-output`: this is how a Maven or Gradle
project becomes runnable from its Git repository. See
[Make an Application Source-Runnable](source-runnable.md#make-a-maven-project-runnable).

## Add JeKa Build Code to a Maven or Gradle Project

To script tasks in Java next to the Maven or Gradle build, generate `jeka-src` and `jeka.properties` in the project:

```bash
jeka jekasrc: scaffold
```

So that IntelliJ sync of JeKa and of Maven or Gradle don't interfere, give `jeka-src` its own module:

```properties title="jeka.properties"
@intellij.splitModule=true
```

Then run `jeka intellij: sync`, and in IntelliJ, *Project Settings > Modules > Import Module*, choose
`.idea/<name>-jeka.iml`.
