# AGENTS.md

Guidance for coding agents (and humans) working on this project.

This project is built with [JeKa](https://jeka.dev), not with Maven or Gradle: there is no `pom.xml` nor
`build.gradle`. Run JeKa with the `jeka` command, or with the `./jeka` (Linux/macOS) and `.\jeka.ps1` (Windows)
scripts of this directory, which install the JeKa version set in `jeka.properties` if needed.

## Project layout

- `jeka.properties`: build configuration (JeKa and Java versions, `@project.xxx` settings, plugins).
- `jeka.project.deps`: dependencies, by scope (`[compile]`, `[runtime]`, `[test]`...).
  Syntax: https://jeka-dev.github.io/jeka/reference/api-project/#jekaprojectdeps
- `src/main/java`, `src/main/resources`, `src/test/java`, `src/test/resources`: production and test code
  (`src` and `test` if `jeka.properties` sets `@project.layout.style=SIMPLE`).
- `jeka-src/`: optional Java code customizing the build (KBeans).
- `jeka-output/`: generated files (classes, JARs, reports). Don't edit it; it is ignored by Git.

## Build commands

Run the tests:
```shell
jeka project: test
```

Create jar. `pack` does not run the tests:
```shell
jeka project: pack
```

Run the tests then create jar:
```shell
jeka project: test pack
```

Clean and create a jar (without running the tests):
```shell
jeka project: pack --clean
```

Run the JAR (build it first if it doesn’t exist). Pass JVM properties as program arguments using `-Dxxx=xx`.
```shell
jeka -p <PROGRAM ARGS...>
```

Clean the output dir, create a jar and run it.
```shell
jeka -c -p <PROGRAM ARGS...>
```

Full build, including static analysis and end-to-end tests if present. Run it to check a change.
```shell
jeka project: build
```

Show the dependency tree:
```shell
jeka project: depTree
```

Synchronize IntelliJ, after changing dependencies:
```shell
jeka intellij: sync
```

### Docker

Create image:
```shell
jeka docker: build
```

Show info about the Docker image:
```shell
jeka docker: info
```

Create a native image:
```shell
jeka docker: buildNative
```

Show info about native image:
```shell
jeka docker: infoNative
```

Create a minimalist Docker image:
```shell
jeka docker: buildNative nativeImage.base=gcr.io/distroless/static-debian12:nonroot native: staticLink=MUSL
```

## Help

- `jeka --help`: command-line options.
- `jeka project: --doc`: the methods and settings of the `project` KBean (same for `jekasrc:`, `docker:`...).
- `jeka --doc`: the KBeans available in this project.
- Documentation: https://jeka-dev.github.io/jeka/
