---
description: "How JeKa is made: the launcher scripts that select and download JeKa and the JDK, and the packages of the JeKa jar."
---

# Under the Hood

JeKa is a single zero-dependency jar, started by a launcher script. This page describes both, for readers who
debug a run, embed JeKa, or contribute to it. For the concepts a user needs, see [Core Concepts](concepts/index.md).

## Launcher Scripts

A JeKa distribution holds the `jeka` script (bash, for macOS and Linux), `jeka.ps1` (PowerShell, for Windows, called
by `jeka.bat`), and the jar `dev.jeka.jeka-core.jar`. The same scripts are put at the root of a project by the
scaffolds, so that the project builds on a machine without JeKa installed.

On each run, the script:

1. Reads the properties it needs (`jeka.version`, `jeka.java.version`, `jeka.java.distrib`, `jeka.jdk.X`...) from the
   command line, the environment, the `jeka.properties` files and `global.properties`.
2. Selects the JDK, as [JDK Selection](concepts/properties.md#jdk-selection) explains, and downloads it into
   `~/.jeka/cache/jdks` if needed.
3. Selects the JeKa distribution: the one of `jeka.version`, downloaded into `~/.jeka/cache/distributions` if needed,
   or the installed one when no version is set.
4. With `-r <git-url>`, clones the repository into `~/.jeka/cache/git`, after checking that you trust its URL.
5. With `-p`, runs the program already built in `jeka-output` (native executable or JAR), without starting JeKa. If
   there is none, it builds it first.
6. Otherwise, starts `dev.jeka.core.tool.Main` on the selected JDK, with the JARs of a `jeka-boot` folder, if any, on
   the classpath. The `JEKA_OPTS` environment variable passes options to this JVM, such as `-Xmx1g`.

The versions after 0.12.2 start this JVM with `-XX:TieredStopAtLevel=1`: it compiles bytecode with C1, its fast JIT
compiler, and never with C2, which optimizes more but takes longer. Most commands end before C2 pays off. This applies to
what runs inside the JeKa JVM, such as in-process Java compilation, but not to programs run with `-p` nor to forked test
JVMs. From 0.12.5, `-XX:ReservedCodeCacheSize=240m` gives this JVM as much room for the compiled code as with C2: by default, it
would get 48 MB, too little to compile a big Kotlin project. To use C2 again, see [Speed Up Very Large Builds](how-to/network-ci.md#speed-up-very-large-builds).

## Inside the JeKa Jar

The jar has three groups of packages:

- `dev.jeka.core.tool`: the engine. It parses the command line (`Main`), reads properties, compiles `jeka-src`, and
  creates, initializes and runs KBeans.
- `dev.jeka.core.tool.builtins`: the KBeans bundled with JeKa, such as `ProjectKBean`, `DockerKBean` or `NativeKBean`.
- `dev.jeka.core.api`: the [Build Library](reference/api-intro.md), the `Jk*` classes for building projects. They
  can be used outside JeKa, embedded in another product.

```mermaid
graph TD
    subgraph dev.jeka.core
        subgraph tool 
            engine[dev.jeka.core.tool]
            builtin[dev.jeka.core.tool.builtins]
        end
    
        subgraph api
            project[dev.jeka.core.api.project]
            java[dev.jeka.core.api.java]
            system[dev.jeka.core.api.system]
            dep[dev.jeka.core.api.depmanagement]
            file[dev.jeka.core.api.file]
            misc[...]
        end

        subgraph internal
            utils[dev.jeka.core.internal.utils]
        end
    end

    engine --> java
    engine --> system
    engine --> dep
    builtin --> engine
    builtin --> api
    java --> utils
    dep --> utils
    file --> utils
    system --> utils
```
