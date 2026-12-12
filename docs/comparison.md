---
description: "Maven and Gradle concepts, files and commands, and their JeKa equivalents."
---

# Coming from Maven or Gradle

The files, commands and concepts you know from Maven or Gradle, and their JeKa equivalents. To convert a project, follow
[Migrate a Maven Project](how-to/migrate-from-maven.md); to use JeKa next to Maven or Gradle, see
[Use JeKa with Maven or Gradle](how-to/maven-gradle.md).

## Main Differences at a Glance

| Feature            | Maven            | Gradle              | JeKa                                                  |
|:-------------------|:-----------------|:--------------------|:------------------------------------------------------|
| **Configuration**  | XML (`pom.xml`)  | Groovy/Kotlin DSL   | Properties (`jeka.properties`) or Java Code           |
| **Extensibility**  | Plugins          | Plugins / Tasks     | KBeans: Java classes whose methods are commands       |
| **Build Logic**    | Rigid Lifecycle  | Task Graph          | Method Invocations                                    |
| **Dependencies**   | XML Declarations | DSL Declarations    | Text file (`jeka.project.deps`), Java code if needed  |

## Concept Mapping

### Project Structure

| Maven/Gradle               | JeKa                   | Notes                                                        |
|:---------------------------|:-----------------------|:-------------------------------------------------------------|
| `src/main/java`            | `src/main/java`        | Standard Java structure is supported by the `project` KBean. |
| `src/test/java`            | `src/test/java`        | Standard Test structure is supported.                        |
| `build.gradle` / `pom.xml` | `jeka.properties`      | Global project settings and tool versions.                   |
| Dependencies section       | `jeka.project.deps`    | `provided` / `compileOnly` dependencies go to `[compile-only]`. |
| Custom Task/Plugin         | `jeka-src/Custom.java` | Any Java code in `jeka-src` is part of your build logic.     |

### Common Commands

| Maven               | Gradle                       | JeKa                                  |
|:--------------------|:-----------------------------|:--------------------------------------|
| `mvn compile`       | `gradle compileJava`         | `jeka project: compile`               |
| `mvn test`          | `gradle test`                | `jeka project: test`                  |
| `mvn test -Dtest=OrderTest` | `gradle test --tests '*OrderTest'` | `jeka project: test test.includePatterns='.*OrderTest'` |
| `mvn package -DskipTests` | `gradle assemble`      | `jeka project: pack` (does not run tests) |
| `mvn package`       |                              | `jeka project: test pack`             |
| `mvn verify`        | `gradle build`               | `jeka project: build`                 |
| `mvn install`       | `gradle publishToMavenLocal` | `jeka project: pack maven: publishLocalM2` |
| `mvn deploy`        | `gradle publish`             | `jeka project: pack maven: publish`   |
| `mvn dependency:tree` | `gradle dependencies`      | `jeka project: depTree`               |
| `mvn clean`         | `gradle clean`               | `jeka --clean`  or `jeka -c`          |
| `mvn help:describe` | `gradle help`                | `jeka --doc` or `jeka project: --doc` |

`jeka project: build` is the command to build a project before pushing or in CI: it cleans, compiles, tests and packs,
then runs the quality checkers (e.g. SonarQube, when its plugin is activated) and the end-to-end tests, if any.
See [Build the Project](tutorials/build-projects.md#build-the-project).

## Key Differences

### 1. No XML no DSL
Use properties for configuration and Java code for logic.

### 2. Unified Model for Plugins and Build Logic
Whether writing custom build logic or creating a reusable plugin, you use the same Java model: KBeans, classes whose
public methods are commands and public fields are settings. See [Core Concepts](concepts/index.md#kbeans).

### 3. Immediate Feedback
JeKa compiles and runs your build logic on-the-fly. There is no "configuring" phase that takes several seconds before the build starts.

### 4. Highly Portable
Builds run on any machine, even without Java installed: the `jeka` script downloads the JeKa and JDK versions that
the project pins, as the Maven and Gradle wrappers do for the build tool alone.

## Example: Adding a Dependency 

**Maven:**
```xml
<dependency>
  <groupId>com.google.guava</groupId>
  <artifactId>guava</artifactId>
  <version>31.1-jre</version>
</dependency>
<dependency>
  <groupId>org.threeten</groupId>
  <artifactId>threeten-extra</artifactId>
  <version>1.8.0</version>
</dependency>
<dependency>
  <groupId>org.mockito</groupId>
  <artifactId>mockito-core</artifactId>
  <version>5.22.0</version>
  <scope>test</scope>
</dependency>
```

**Gradle:**
```kotlin
implementation("com.google.guava:guava:31.1-jre")
implementation("org.threeten:threeten-extra:1.8.0")
testImplementation("org.mockito:mockito-core:5.22.0")
```

**JeKa (jeka.project.deps):**
```ini
[compile]
com.google.guava:guava:31.1-jre
org.threeten:threeten-extra:1.8.0

[test]
org.mockito:mockito-core:5.22.0
```

## Benchmark

The [Spring Boot Build Benchmark report](https://jeka-dev.github.io/benchmark-jeka-maven-gradle/) compares the build
times of Maven, JeKa and Gradle on the same Spring Boot microservice: on a developer workstation, on GitHub Actions with
and without caches, and in the fresh sandbox an AI coding agent starts from. It also shows the complete build files of
each tool.

Its scripts, workflows and raw results are in the
[benchmark repository](https://github.com/jeka-dev/benchmark-jeka-maven-gradle), so every figure can be reproduced.
