---
description: "Choose the JAR type (regular, fat, shaded), produce extra artifacts, and publish to a Maven repository."
---

# Package and Publish

Recipes for the artifacts of a build. To publish to a Maven repository, see the
[Maven KBean](../reference/kbeans-maven.md); for Maven Central, the
[Central Portal plugin](https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.centralportal).

## JAR Packaging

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

### Multiple Artifacts

For libraries, you might want to produce both a regular JAR and an extra shaded JAR:

```properties title="jeka.properties"
# Main JAR without dependencies
@project.pack.jarType=REGULAR

# Produce an extra shaded jar suffixed with '-all'
@project.pack.shadeJarClassifier=all

# Ensure the extra artifact is published to Maven
@maven.pub.extraArtifacts=all
```

## Publish a Library Built in Base Mode

While `base` mode is often used for applications, it can also be used to build and publish libraries. To do so, you must define a `moduleId` and a `version`.

Add these to your `jeka.properties`:

```properties title="jeka.properties"
@base.moduleId=org.example:my-lib
@maven.pub.version=1.0.0-SNAPSHOT
```

Create the JAR and publish it to a Maven repository. The JAR must exist, so run `pack` in the same command:

```bash
jeka base: pack maven: publish
```

Without a configured repository, the library is published in the JeKa local repository (*~/.jeka/maven-publish-dir*). 
See the [Maven KBean](../reference/kbeans-maven.md#publish) to configure a remote repository.
