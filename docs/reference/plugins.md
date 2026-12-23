---
description: "The official JeKa plugins, their KBean names and Maven coordinates, and how to add a plugin to the classpath."
---

# Plugins

A plugin is a jar of KBeans. Each plugin is documented in its own README, linked below.

## Add a Plugin

KBeans can be added to the classpath like any third-party dependency.  
This can be done by setting the `jeka.classpath` property in the `jeka.properties` file as follows:
```properties
jeka.classpath=dev.jeka:springboot-plugin   dev.jeka:openapi-plugin
```

KBeans can also be included directly in the source code using the `@JkDep` annotation:
```java
import dev.jeka.core.tool.JkDep;
import dev.jeka.core.tool.KBean;

@JkDep("dev.jeka:springboot-plugin")
@JkDep("dev.jeka:openapi-plugin")
class Custom extends KBean {
}
```

Additionally, KBeans can be dynamically added from the command line like this:
```bash
jeka --classpath=dev.jeka:openapi-plugin openapi: --doc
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
| [`nodejs`](https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.nodejs) | `dev.jeka:nodejs-plugin` | Build and test a Node.js application inside a project. |
| [`protobuf`](https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.protobuf) | `dev.jeka:protobuf-plugin` | Compile Protocol Buffers (.proto) files. |
| [`nexus`](https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.nexus) | `dev.jeka:nexus-plugin` | Close and release staging repositories on Nexus (OSSRH) after publishing. |
| [`centralportal`](https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.centralportal) | `dev.jeka:centralportal-plugin` | Publish to Maven Central via Central Portal. |
| [`gradle`](https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.gradle) | `dev.jeka:gradle-plugin` | Run Gradle builds from JeKa, as the `maven` KBean does for Maven. |
| [`jib`](https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.jib) | `dev.jeka:jib-plugin` | Build container images without a Docker daemon, with Jib (registry, Docker or tar file). |
| [`osgi`](https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.osgi) | `dev.jeka:osgi-plugin` | Make the jar an OSGi bundle: bundle headers computed with bnd. |
| [`openapi`](https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.openapi) | `dev.jeka:openapi-plugin` | Generate code from OpenAPI definitions. |
| [`spotless`](https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.spotless) | `dev.jeka:spotless-plugin` | Check and fix the formatting of Java sources with Spotless (google-java-format, palantir-java-format, imports, license header). |
| [`owasp`](https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.owasp) | `dev.jeka:owasp-plugin` | Find the known vulnerabilities (CVE) of the dependencies with OWASP Dependency-Check (reports, CVSS threshold). |

Plugins maintained in their own repository need a version, as `dev.jeka:javafx-plugin:<version>`:

| KBean | Coordinate | Use |
|---|---|---|
| [`javafx`](https://github.com/jeka-dev/javafx-plugin) | `dev.jeka:javafx-plugin` | Build and run JavaFX applications. |
| [`spotbugs`](https://github.com/jeka-dev/spotbugs-plugin) | `dev.jeka:spotbugs-plugin` | Run SpotBugs static analysis on compiled bytecode. |
| [`checkstyle`](https://github.com/jeka-dev/checkstyle-plugin) | `dev.jeka:checkstyle-plugin` | Check Java code style with Checkstyle (XML/HTML reports, violation threshold). |
| [`pmd`](https://github.com/jeka-dev/pmd-plugin) | `dev.jeka:pmd-plugin` | Find common programming flaws in Java sources with PMD (XML/HTML reports, violation threshold, import of SonarQube rules). |
| [`pitest`](https://github.com/jeka-dev/pitest-plugin) | `dev.jeka:pitest-plugin` | Mutation testing with PIT (pitest), with mutation score and coverage thresholds. |
| [`android`](https://github.com/jeka-dev/android-plugin) | `dev.jeka:android-plugin` | Experimental, not released yet: build Android libraries (AAR) and apps (APK, AAB) without Android Studio. |

`jeka --doc-plugins` prints the same list, and marks the plugins already on the classpath.
