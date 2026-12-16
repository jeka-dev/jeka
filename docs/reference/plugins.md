---
description: "The official JeKa plugins, their KBean names and Maven coordinates, and how to add a plugin to the classpath."
---

# Plugins

A plugin is a jar of KBeans. Each plugin is documented in its own README, linked below.

## Add a Plugin

KBeans can be added to the classpath like any third-party dependency.  
This can be done by setting the `jeka.classpath` property in the `jeka.properties` file as follows:
```properties
jeka.classpath=dev.jeka:springboot-plugin   dev.jeka:openapi-plugin:0.11.80-0
```

KBeans can also be included directly in the source code using the `@JkDep` annotation:
```java
import dev.jeka.core.tool.JkDep;
import dev.jeka.core.tool.KBean;

@JkDep("dev.jeka:springboot-plugin")
@JkDep("dev.jeka:openapi-plugin:0.11.80-0")
class Custom extends KBean {
}
```

Additionally, KBeans can be dynamically added from the command line like this:
```bash
jeka --classpath=dev.jeka:openapi-plugin:0.11.80-0 openapi: --doc
```

JeKa doesn't scan the jars of its classpath: each jar declares the KBeans it provides (see
[Declaring the KBeans of a Plugin](../how-to/write-kbean.md#declare-the-kbeans-of-a-plugin)). The KBeans of `jeka-src` are found without
declaration.

!!! tip
    Execute `jeka --doc-plugins` to list the official plugins (coverage, SonarQube, Spring Boot, Kotlin...), with their
    KBean name, Maven coordinate and documentation URL. `jeka --doc` only lists the KBeans already on the classpath.
    The list comes from [official-plugins.properties](https://github.com/jeka-dev/jeka/blob/master/core/src/main/java/dev/jeka/core/tool/official-plugins.properties).

## Official Plugins

Official plugins are KBeans published on Maven Central, under the `dev.jeka` group. Add one to the classpath as shown above,
then activate its KBean in `jeka.properties` (e.g. `@jacoco=on`) or invoke it from the command line (e.g. `jacoco: --doc`).

Plugins released with JeKa take the version of the JeKa running them: no version is needed.

| KBean | Coordinate | Use |
|---|---|---|
| [`jacoco`](https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.jacoco) | `dev.jeka:jacoco-plugin` | Test code coverage with JaCoCo (HTML/XML reports). |
| [`sonarqube`](https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.sonarqube) | `dev.jeka:sonarqube-plugin` | Static analysis and quality gate with SonarQube. |
| [`springboot`](https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.springboot) | `dev.jeka:springboot-plugin` | Build Spring Boot applications (bootable jars, scaffolding). |
| [`kotlin`](https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.kotlin) | `dev.jeka:kotlin-plugin` | Compile Kotlin sources in a project. |
| [`nodeJs`](https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.nodejs) | `dev.jeka:nodejs-plugin` | Build and test a Node.js application inside a project. |
| [`protobuf`](https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.protobuf) | `dev.jeka:protobuf-plugin` | Compile Protocol Buffers (.proto) files. |
| [`nexus`](https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.nexus) | `dev.jeka:nexus-plugin` | Close and release staging repositories on Nexus (OSSRH) after publishing. |
| [`centralportal`](https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.centralportal) | `dev.jeka:centralportal-plugin` | Publish to Maven Central via Central Portal. |
| [`gradle`](https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.gradle) | `dev.jeka:gradle-plugin` | Run Gradle builds from JeKa, as the `maven` KBean does for Maven. |
| [`jib`](https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.jib) | `dev.jeka:jib-plugin` | Build container images without a Docker daemon, with Jib (registry, Docker or tar file). |
| [`osgi`](https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.osgi) | `dev.jeka:osgi-plugin` | Make the jar an OSGi bundle: bundle headers computed with bnd. |

Plugins maintained in their own repository need a version, as `dev.jeka:openapi-plugin:<version>`:

| KBean | Coordinate | Use |
|---|---|---|
| [`openapi`](https://github.com/jeka-dev/openapi-plugin) | `dev.jeka:openapi-plugin` | Generate code from OpenAPI definitions. |
| [`javafx`](https://github.com/jeka-dev/javafx-plugin) | `dev.jeka:javafx-plugin` | Build and run JavaFX applications. |
| [`findbugs`](https://github.com/jeka-dev/findbugs-plugin) | `dev.jeka:findbugs-plugin` | Run SpotBugs static analysis on compiled bytecode. |
| [`checkstyle`](https://github.com/jeka-dev/checkstyle-plugin) | `dev.jeka:checkstyle-plugin` | Check Java code style with Checkstyle (XML/HTML reports, violation threshold). |
| [`pitest`](https://github.com/jeka-dev/pitest-plugin) | `dev.jeka:pitest-plugin` | Mutation testing with PIT (pitest), with mutation score and coverage thresholds. |

`jeka --doc-plugins` prints the same list, and marks the plugins already on the classpath.

The [`android`](https://github.com/jeka-dev/android-plugin) plugin (`dev.jeka:android-plugin`) is experimental: it
builds Android libraries (AAR) and applications (APK, AAB), such as Android Studio projects, without Android Studio
and without installing the Android SDK. It is not released yet, so `jeka --doc-plugins` does not list it.
