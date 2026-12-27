---
description: "Choose the JAR type, produce extra artifacts, and publish to the local repository, a company repository or Maven Central."
---

# Package and Publish

Recipes for the artifacts of a build and their publication to Maven repositories. `project: pack` creates the
artifacts; the [`maven` KBean](../reference/kbeans-maven.md) publishes them.

## Choose the JAR Type

The scaffolded *jeka.properties* sets a FAT JAR. Without this property, JeKa creates a regular JAR.

```properties title="jeka.properties"
@project.pack.jarType=FAT
```

| Type | Description |
| :--- | :--- |
| `REGULAR` (default) | Contains the project classes and resources only. |
| `FAT` | Includes all runtime dependencies. |
| `SHADE` | Same as `FAT`, with the dependency packages relocated. |

!!! note
    `SHADE` relocates classes and `META-INF/services` files, but not the class names written in other text files.
    For example, `logback.xml` must mention the relocated name: `my.app._shaded.ch.qos.logback.core.ConsoleAppender`,
    where `my.app` is the root package of your application. Prefer `FAT` for applications that don't need relocation.

    Frameworks that list classes in their own resource files, such as Micronaut (`META-INF/micronaut/...`),
    don't start from a shaded jar: use `FAT` for them.

## Produce Extra Artifacts

For a library, produce a regular JAR, plus a shaded JAR with its dependencies, published with the `all` classifier:

```properties title="jeka.properties"
@project.pack.jarType=REGULAR
@project.pack.shadeJarClassifier=all
@maven.pub.extraArtifacts=all
```

`jarType=REGULAR` replaces the scaffolded `FAT`. `shadeJarClassifier` works with any `jarType`, but with `FAT` or
`SHADE` the main JAR already holds the dependencies, so the extra one is redundant. To publish a single shaded JAR,
use `jarType=SHADE` alone (see [Choose the JAR Type](#choose-the-jar-type)).

All the classifiers share one POM, which lists the dependencies: a consumer of the `all` JAR still gets them, unless it
excludes them.

To publish other files of `jeka-output` along, list their classifier and extension: `@maven.pub.extraArtifacts=all, doc.zip`.
Files are expected in *jeka-output*, named after the main JAR (e.g. `org.example.my-lib-all.jar`, `org.example.my-lib-doc.zip`).

## Set What Is Published

A publication needs a module ID and a version. Declare them on the [`project`](../reference/kbeans-project.md) or [`jekasrc`](../reference/kbeans-jekasrc.md) KBean:
```properties title="jeka.properties"
@project.moduleId=org.example:my-lib
@project.version=1.0.0
```
Instead of hardcoding the version, you can infer it from Git with `@project.gitVersioning.enable=true`. 
To publish with other values than those of the project, use `@maven.pub.moduleId` and `@maven.pub.version`.

Check what will be published, without publishing:
```shell
jeka maven: info
```

The JAR, sources, javadoc and POM are published. The JAR must exist, so run `pack` in the same command.
A javadoc error fails the publication, so that no incomplete Javadoc jar is published.

## Publish Locally

```shell
jeka project: pack maven: publishLocal      # in the JeKa local repository (~/.jeka/maven-publish-dir, or under JEKA_USER_HOME if set)
jeka project: pack maven: publishLocalM2    # in the Maven local repository, as 'mvn install'
```

A version already present in the target repository is not overwritten: the command fails, unless it is a *SNAPSHOT*.

The Maven local repository is found as Maven does: the `maven.repo.local` system property if set, otherwise
the `localRepository` element of *~/.m2/settings.xml*, otherwise *~/.m2/repository*.

## Publish to a Company Repository

Set the repository in *jeka.properties* or *global.properties*. Values can reference environment variables:
```properties title="jeka.properties"
jeka.repos.publish=https://my.company/repo
jeka.repos.publish.username=${MY_REPO_USER}
jeka.repos.publish.password=${MY_REPO_PASSWORD}
```
```shell
jeka project: pack maven: publish
```
Don't write the password in *jeka.properties*: reference an environment variable, as above, or set it in the
[*jeka.local.properties*](../concepts/properties.md#local-values-jekalocalproperties) of the build, kept out of Git.

Without `jeka.repos.publish`, `publish` publishes to the JeKa local repository. 
See [Repositories](../reference/properties.md#repositories) for HTTP headers, aliases, multiple repositories, checksums, and
snapshots with timestamped file names (`jeka.repos.publish.unique-snapshot=true`).

## Publish to Maven Central

Use the [Central Portal plugin](https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.centralportal), which signs and uploads the artifacts. 
Maven Central requires metadata, provided as follows:
```properties title="jeka.properties"
jeka.classpath=dev.jeka:centralportal-plugin

@maven.pub.metadata.projectName=My Library
@maven.pub.metadata.projectDescription=A library doing something useful
@maven.pub.metadata.projectUrl=https://github.com/my-org/my-lib
@maven.pub.metadata.projectScmUrl=https://github.com/my-org/my-lib.git
@maven.pub.metadata.licenses=Apache License V2.0=https://www.apache.org/licenses/LICENSE-2.0.html
@maven.pub.metadata.developers=jdoe:john.doe@example.org
```
```shell
jeka project: pack centralportal: publish
```
In a multi-module build, `centralportal: publishAll` publishes all the modules in a single deployment. It counts once in the
[monthly limits of Maven Central](https://central.sonatype.org/publish/maven-central-publishing-limits/), instead of once per module.

Credentials and signing key are read from environment variables. See the plugin documentation.

## Publish a BOM of a Multi-Module Build

In a [multi-module project](multi-module.md), the parent can publish a BOM listing the modules that contain a `project` KBean:
```properties title="jeka.properties of the parent directory"
_jeka.child-bases=core, plugins/*
_@project=off

@maven=on
@maven.pub.version=2.0.0

_@maven.pub.moduleId=org.example:bom
_@maven.pub.parentBom=true
```
```shell
jeka project: pack maven: publish
```
Properties prefixed with `_` apply to the parent only. The BOM lists each child with the module ID it is published with: its `@maven.pub.moduleId`, or else its `@project.moduleId`.

## Publish a Library Built in jeka-src Mode

While jeka-src mode is often used for applications, it can also be used to build and publish libraries. To do so, you must define a `moduleId` and a `version`.

Add these to your `jeka.properties`:

```properties title="jeka.properties"
@jekasrc.moduleId=org.example:my-lib
@maven.pub.version=1.0.0-SNAPSHOT
```

Create the JAR and publish it to a Maven repository. The JAR must exist, so run `pack` in the same command:

```bash
jeka jekasrc: pack maven: publish
```

Without a configured repository, the library is published in the JeKa local repository (*~/.jeka/maven-publish-dir*, or under `JEKA_USER_HOME` if set). 
See the [Maven KBean](../reference/kbeans-maven.md#publish) to configure a remote repository.

## Customize the Published POM in Java

```java title="jeka-src/Custom.java"
import dev.jeka.core.api.depmanagement.JkTransitivity;
import dev.jeka.core.tool.JkPostInit;
import dev.jeka.core.tool.KBean;
import dev.jeka.core.tool.builtins.tooling.maven.MavenKBean;

class Custom extends KBean {

    @JkPostInit
    private void postInit(MavenKBean mavenKBean) {
        mavenKBean.getPublication()
                .customizeDependencies(deps -> deps   // published dependencies
                        .withTransitivity("com.google.code.gson:gson", JkTransitivity.COMPILE)
                        .minus("org.postgresql:postgresql"))
                .pomMetadata
                        .setProjectName("My library")
                        .addLicense("Apache License V2.0", "https://www.apache.org/licenses/LICENSE-2.0.html");
    }
}
```
See also the [publication API](../reference/api-dependency-management.md#publication).
