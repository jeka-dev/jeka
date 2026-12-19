# AGENTS.md

Guidance for coding agents (and humans) working on this application.

This application is built with [JeKa](https://jeka.dev), not with Maven or Gradle: there is no `pom.xml` nor
`build.gradle`. Run JeKa with the `jeka` command, or with the `./jeka` (Linux/macOS) and `.\jeka.ps1` (Windows)
scripts of this directory, which install the JeKa version set in `jeka.properties` if needed.

## Layout

All the code is in `jeka-src/`:

- `jeka-src/app/`: production code and resources. Declare production dependencies with `@JkDep("group:name:version")`
  annotations on a class of this package (see `App.java`).
- `jeka-src/_dev/`: everything not shipped in the application: build customization (`Custom.java`) and tests
  (`_dev/test`). Declare test and build dependencies with `@JkDep` annotations on a class of this package.
- `jeka.properties`: build configuration (JeKa and Java versions, `@jekasrc.xxx` settings, plugins).
- `jeka-output/`: generated files (classes, JARs, reports). Don't edit it; it is ignored by Git.

`jeka.properties` sets `jeka.kbean.default=jekasrc`, so `jekasrc:` can be left out of the commands below.

## Build commands

Execute tests
```shell
jeka jekasrc: test
```

Create jar. `pack` does not run the tests
```shell
jeka jekasrc: pack
```

Run tests then create jar
```shell
jeka jekasrc: test pack
```

Run tests then create jar, as `test pack`. Run it to check a change.
```shell
jeka jekasrc: build
```

Run jar
```shell
jeka jekasrc: runJar programArgs="" jvmOptions=""
```

Run jar.
This will directly run the built application, without checking if sources have changed since last run
```shell
jeka -p
```

Show the dependency tree
```shell
jeka jekasrc: depTree
```

Synchronize IntelliJ, after changing `@JkDep` annotations
```shell
jeka intellij: sync
```

### Docker

Create image:
```shell
jeka docker: build
```
Show info about image
```shell
jeka docker: info
```

Create native image:
```shell
jeka docker: buildNative
```
Show info about native image:
```shell
jeka docker: infoNative
```

## Help

- `jeka --help`: command-line options.
- `jeka jekasrc: --doc`: the methods and settings of the `jekasrc` KBean (same for `docker:`...).
- `jeka --doc`: the KBeans available in this application.
- Documentation: https://jeka-dev.github.io/jeka/
