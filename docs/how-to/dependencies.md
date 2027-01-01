---
description: "Import BOMs, exclude transitive dependencies, use local JARs, declare optional dependencies and annotation processors, and use other repositories."
---

# Dependencies and Repositories

Recipes for dependencies beyond the basic case. Projects declare them in `jeka.project.deps` (see
[Build a Java Project](../tutorials/build-projects.md#add-a-dependency)), `jeka-src` code with `@JkDep`. The complete
syntax is in the [jeka.project.deps reference](../reference/api-project.md#jekaprojectdeps).

## Import a BOM

In a project, add the BOM to `[version]` with `@pom`; the other sections then omit the versions it gives:

```ini title="jeka.project.deps"
[version]
org.springframework.boot:spring-boot-dependencies:4.2.0@pom

[compile]
org.springframework.boot:spring-boot-starter-webmvc
```

In `jeka-src`, declare it with `@JkDep`, next to the dependencies it manages:

```java title="jeka-src/Script.java"
@JkDep("com.google.cloud:libraries-bom:26.50.0@pom")
@JkDep("com.google.cloud:google-cloud-storage")
class Script extends KBean {
}
```

## Exclude a Transitive Dependency

In `jeka.project.deps`, a line starting with `!` excludes a module from the dependencies of the line above it; `!!`
excludes it from all the dependencies of the section:

```ini title="jeka.project.deps"
[compile]
org.apache.commons:commons-text:1.10.0
    !org.apache.commons:commons-lang3
!!commons-logging:commons-logging
```

Here `commons-lang3`, which `commons-text` brings, is left out. Check the result with `jeka project: depTree`.

`!` exclusions are written to the published POM, as `<exclusions>`; `!!` exclusions only apply to this build.

## Mark a Dependency as Optional

Follow the coordinate with `optional`, in any section. The project uses it as any other dependency, but projects
depending on it don't get it, as Maven's `<optional>true</optional>`:

```ini title="jeka.project.deps"
[compile]
io.micrometer:micrometer-core:1.12.0 optional
```

## Use an Annotation Processor

Declare processors, such as Lombok or MapStruct, in `[processor]`, and the annotations they handle in `[compile]` or
`[compile-only]`:

```ini title="jeka.project.deps"
[compile-only]
org.projectlombok:lombok:1.18.38

[processor]
org.projectlombok:lombok:1.18.38
```

Processors that generate sources, as MapStruct, write them to
`jeka-output/generated-sources/java/annotation-processors`. Lombok writes nothing there: it changes the compiled classes
instead. See
[Annotation Processors](../reference/kbeans-project.md#annotation-processors).

## Use Local JARs

**In a project**, put the JARs in a `libs` subfolder named after the classpath they go to:

```text
libs
├── compile          <- compile, runtime and test classpaths
├── compile-only     <- compile and test classpaths
├── runtime          <- runtime and test classpaths
└── test             <- test classpath
```

Or list a path in `jeka.project.deps`, relative to the base directory, such as `libs/my-lib.jar`. A path to the
directory of another JeKa project, such as `../module-utils`, adds that project.

**In `jeka-src`**, put the JARs in a `jeka-boot` folder of the base directory, or give paths to `@JkDep`, relative to the
base directory:

```java title="jeka-src/Script.java"
@JkDep("../other-project/mylib.jar")
@JkDep("../other-project/my-classes")
class Script extends KBean {
}
```

In jeka-src mode, the JARs of `jeka-boot` are production dependencies: they go into the application.

Local JARs are not written as dependencies in the published POM: consumers of a library don't get them.

## Declare jeka-src Dependencies in Properties

Instead of `@JkDep`, list them in the `jeka.classpath` property, separated by spaces. This is how plugins are added:

```properties title="jeka.properties"
jeka.classpath=dev.jeka:jacoco-plugin \
  com.google.guava:guava:33.4.0-jre
```

`jeka-src` also reads the comments of JBang, `//DEPS com.github.lalyos:jfiglet:0.0.9`, as `@JkDep`.

## Show the Dependency Tree

```bash
jeka project: depTree    # or 'jekasrc: depTree' in jeka-src mode
```

To find why a module is there, look for it in the tree: each dependency is listed under the one that brings it.

`[JVM variant: okio-jvm]`, or `[Android variant: okhttp-android]`, follows a Kotlin Multiplatform library: this module is used
instead. See [Kotlin Multiplatform Libraries](../concepts/dependency-resolution.md#kotlin-multiplatform-libraries).

## Use Another Repository than Maven Central

Set the repositories to download from in `jeka.properties`, or in `~/.jeka/global.properties` for all projects:

```properties title="global.properties"
jeka.repos.download=https://my.company/repo, mavenCentral
jeka.repos.download.username=myName
jeka.repos.download.password=${MY_REPO_PASSWORD}
```

`mavenCentral` is an alias of Maven Central. See [Repositories](../reference/properties.md#repositories) for headers,
aliases and several repositories, and [Corporate Network and CI](network-ci.md) for a network without access to Maven
Central.

## Resolve Without Network

```bash
jeka project: pack -Djeka.dep.offline=true
```

Dependencies then come from the cache only. To force a check of snapshots and dynamic versions instead, as `mvn -U`:

```bash
jeka project: pack -Djeka.dep.updatePolicy=always
```

See [Dependency Resolution](../concepts/dependency-resolution.md#offline-mode).
