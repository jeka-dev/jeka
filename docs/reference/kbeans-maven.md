---
description: "The maven KBean: publishes to Maven repositories, runs Maven builds, and migrates Maven dependencies."
---

# Maven KBean

<!-- header-autogen-doc -->

[`MavenKBean`](https://github.com/jeka-dev/jeka/blob/master/core/src/main/java/dev/jeka/core/tool/builtins/tooling/maven/MavenKBean.java) provides the ability to publish artifacts to a 
Maven repository. The artifacts are those produced by the [`project`](kbeans-project.md) or [`jekasrc` KBeans](kbeans-jekasrc.md). 
It also provides convenient means to migrate from Maven projects.

**Key Features:**

- Publish artifacts produced by projects to local or remote repositories.
- Display information about publication, especially transitive dependencies published along with the artifacts.
- Property or programmatic configuration for published POM metadata and dependencies.
- Property or programmatic configuration for the publication repository.

## Publish

The `maven` KBean publishes the artifacts of the `project` or `jekasrc` KBean: `publish`, `publishLocal` and
`publishLocalM2` (as `mvn install`). [Package and Publish](../how-to/publish.md) shows how to set the module id and
version, publish locally, to a repository or to Maven Central, publish a BOM, and customize the published POM.

Keep the credentials of the publish repository out of the committed *jeka.properties*: set them in an environment
variable, or in the [*jeka.local.properties*](../concepts/properties.md#local-values-jekalocalproperties) of the build.

## Run Maven

Run any Maven command in the current directory, using the Maven wrapper (`mvnw`) if present, and the JDK running JeKa:
```shell
jeka maven: wrap args="clean verify -Pmy-profile"
```

Build with Maven and copy the content of the *target* directory to *jeka-output*, so the application can be run or installed by JeKa:
```shell
jeka maven: wrapPackage
jeka maven: wrapPackage appModule=app args="-Pnative"
jeka maven: wrapPackage native: compile   # compiles the produced fat JAR to a native executable
```
`wrapPackage` runs `clean package` without tests. In multi-module Maven projects, `appModule` is the module containing the application.
See [Source-Runnable Applications](../how-to/source-runnable.md#make-a-maven-project-runnable).

## Migrate from Maven

From a directory containing a *pom.xml* file, display its dependencies as Java code and as *jeka.project.deps* content:
```shell
jeka maven: migrateDeps
```
See [Migrate a Maven Project](../how-to/migrate-from-maven.md) for all the steps.

## Summary

<!-- body-autogen-doc -->
