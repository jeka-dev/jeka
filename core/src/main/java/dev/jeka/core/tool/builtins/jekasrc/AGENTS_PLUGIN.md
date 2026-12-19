# AGENTS.md

Guidance for coding agents (and humans) developing this JeKa extension.

This extension is built with [JeKa](https://jeka.dev), not with Maven or Gradle: there is no `pom.xml` nor
`build.gradle`. Run JeKa with the `jeka` command, or with the `./jeka` (Linux/macOS) and `.\jeka.ps1` (Windows)
scripts of this directory, which install the JeKa version set in `jeka.properties` if needed.

JeKa extensions encompass Java classes that rely on JeKa code and can include any number of KBeans. They primarily
serve the purpose of integrating external technologies. However, they can also be comprised of Helper classes, or a
specific KBean for a build template.

## Organising the code

Keeping all code in *jeka-src* simplifies both setup and testing due to shared classpaths. Here's how to structure
the packages:

- `_dev` package: This houses all elements that are not required in the plugin package (such as build, tests classes
  and resources).
- `org.example` package: Rename this to fit your needs. It will contain the extension's production code.
- `_dev.samples` package: This can store test code for the extension development.

Declare each KBean of the extension in `jeka-src/META-INF/jeka-kbeans`, one fully qualified class name per line:
JeKa doesn't scan the jars of its classpath, so a KBean not declared there is not found once the extension is used as
a jar. A KBean can't have the name of a KBean of JeKa core (as `project` or `jekasrc`).

For adding dependencies, utilize the `@JkDep` annotation. Any annotations declared under the `_dev` package will not
be included in the transitive dependencies of the final extension.

`jeka-output/` contains generated files (classes, JARs, reports). Don't edit it; it is ignored by Git.

## Build commands

Execute tests
```shell
jeka jekasrc: test
```

Run tests then create jar. Run it to check a change.
```shell
jeka jekasrc: build
```

Synchronize IntelliJ, after changing `@JkDep` annotations
```shell
jeka intellij: sync
```

## Versioning the extension

### Setting a compatible version range
You can define a version range the extension is compatible with JeKa. While you might know the minimum JeKa version
at the time of the extension's creation, predicting future JeKa versions that could break compatibility is
impossible. Store this information in a specific external location mentioned in the build class.

### Version numbering
We strongly suggest using the versioning scheme xx.xx.xx-y for the extension. In this scheme, xx.xx.xx represents
the minimum required JeKa version, while y indicates the iteration of the extension.

## Help

- `jeka jekasrc: --doc`: the methods and settings of the `jekasrc` KBean.
- Writing KBeans: https://jeka-dev.github.io/jeka/
- A plugin for integrating *OpenAPI* tech: https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.openapi
- An extension offering templates for building Springboot-ReactJS with quality metrics:
  https://github.com/jeka-dev/demo-build-templates
