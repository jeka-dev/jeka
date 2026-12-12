# Quick Start

Welcome to JeKa! This guide will help you get up and running in minutes.

## Installation

You can get JeKa in two ways:

- **IntelliJ Plugin (Recommended)**: Install the [JeKa Plugin](https://plugins.jetbrains.com/plugin/24505-jeka). It's the fastest way to start, providing wizards for scripts, apps, and Spring Boot projects.
- **CLI**: [Install JeKa CLI](installation.md) manually or via SDKMAN!: `sdk install jeka`.

## Choose Your Path

This guide covers several use cases:

- [Create scripts in Java](#create-scripts) to automate your tasks.
- [Create a Base Application or Library](#create-a-base-application-or-library) for simple, pure Java projects.
- [Create a Java Project](#create-a-java-project) for more complex, standard layouts.
- [Create a Spring Boot Project](#create-a-spring-boot-project) with a pre-configured setup.

  
!!! tip "IntelliJ IDEA Users"
    After scaffolding or modifying dependencies, synchronize your project by executing:
    ```bash
    jeka intellij: sync
    ```

## Create Scripts

!!! note "First runs need network access"
    The first commands print download messages before their output. `jeka base: scaffold` writes a `jeka.properties` that pins the versions to use:
    `jeka.version` for JeKa, `jeka.java.version` for the JDK. Whether you run the global `jeka` or the project's `./jeka`
    script, JeKa runs with the pinned versions, so the first run in the project (`jeka hello` below) may download that
    JeKa distribution and the JDK (about 200 MB). They are cached in `~/.jeka/cache` for the next runs
    (in `$JEKA_USER_HOME/cache` if you set the `JEKA_USER_HOME` environment variable to move the JeKa user directory).
    See [Properties](reference/properties.md#standard-properties).

    For the same reason, `jeka --version` prints the version used in the current directory: the pinned one inside a
    project, the installed one elsewhere.

Create a directory to host the codebase. Navigate into it and execute:
```bash
jeka base: scaffold
```
This generates a structure as:
```
.                        <- Project root directory
├── jeka-src             <- Source dir for JeKa scripts and configuration code
│   └── Script.java     
├── jeka.properties      <- JeKa configuration (Java and JeKa version, default parameters...)
├── jeka.ps1             <- Optional PowerShell script to run JeKa on Windows
├── jeka                 <- Optional bash script to run JeKa on Linux/macOS
└── .gitignore           <- Ignores jeka-output and .jeka-work
```
JeKa also creates a `.jeka-work` directory for its internal caches: you can ignore it.

This script class looks like:
```java title="jeka-src/Script.java"
import dev.jeka.core.tool.JkDoc;
import dev.jeka.core.tool.KBean;

// Declare script dependencies using @JkDep("groupId:moduleId:version")
// or using JBang '//DEPS groupId:moduleId:version' comment style
@JkDoc("Minimalist script for demo purpose.")
class Script extends KBean {

    @JkDoc("Person to whom the greeting is intended")
    public String name = "World";

    @JkDoc("Print greeting on console")
    public void hello() {
        String greetings = "Hello " + name + " !";
        System.out.println(greetings);
    }
}
```

### Run methods
You can run the method `hello()` and change the parameter, by executing:
```bash
jeka hello name="JeKa"
```
This displays the following text on the console:
```
Hello JeKa !
```
`Script` extends `KBean`: JeKa calls such a class a *KBean*. Its public fields are parameters, set on the command line
as `name=value`, and its public void methods are commands.

### Write Extra Methods
You can add extra methods relying or not on third-party dependencies. Add the `header()` method, the two `@JkDep`
annotations and the new imports to `jeka-src/Script.java`, keeping `hello()`. The whole file becomes:
```java title="jeka-src/Script.java"
import com.github.lalyos.jfiglet.FigletFont;
import com.google.common.base.Strings;
import dev.jeka.core.tool.JkDep;
import dev.jeka.core.tool.JkDoc;
import dev.jeka.core.tool.KBean;

@JkDep("com.github.lalyos:jfiglet:0.0.9")
@JkDep("com.google.guava:guava:33.3.1-jre")
@JkDoc("Minimalist script for demo purpose.")
class Script extends KBean {

    @JkDoc("Person to whom the greeting is intended")
    public String name = "World";

    @JkDoc("Print greeting on console")
    public void hello() {
        String greetings = "Hello " + name + " !";
        System.out.println(greetings);
    }

    @JkDoc("Print an ASCII-art banner")
    public void header() throws Exception {
        System.out.println(Strings.repeat("-", 80));
        System.out.println(FigletFont.convertOneLine("Hello Ascii Art !"));
        System.out.println(Strings.repeat("-", 80));
    }
}
```
Execute:
```bash
jeka header
```
On the first run, JeKa shows `Resolving dependencies...` while it downloads the two libraries, then displays:
```
--------------------------------------------------------------------------------
  _   _      _ _            _             _ _      _         _     _ 
 | | | | ___| | | ___      / \   ___  ___(_|_)    / \   _ __| |_  | |
 | |_| |/ _ \ | |/ _ \    / _ \ / __|/ __| | |   / _ \ | '__| __| | |
 |  _  |  __/ | | (_) |  / ___ \\__ \ (__| | |  / ___ \| |  | |_  |_|
 |_| |_|\___|_|_|\___/  /_/   \_\___/\___|_|_| /_/   \_\_|   \__| (_)
                                                                     

--------------------------------------------------------------------------------
```
!!! note
    - You can define multiple script methods in `Script.java`. These methods must be public, non-static, take no arguments, and return `void`.
    - You can rename `Script.java` to any name and place it in any package.
    - You can also [use classes provided by JeKa](reference/api-intro.md) without explicitly declaring them.

### Write Several Script Classes

Add a second class next to `Script.java`:
```java title="jeka-src/Script2.java"
import dev.jeka.core.tool.KBean;

class Script2 extends KBean {

    public void hi() {
        System.out.println("Hi from Script2");
    }
}
```
Call its methods with the KBean name as prefix. The name is the class name with a lowercase first letter
(a `KBean` suffix is dropped, as in `ProjectKBean` → `project`):
```bash
jeka script2: hi
```
`@JkDoc` is optional: it only adds a description to `jeka --doc`.

Methods called without a prefix (`jeka hello`) go to the *default KBean*: the first class found in `jeka-src`,
root classes before those in packages, then in alphabetical order (here `Script`, before `Script2`).
`jeka --doc` shows it on its first line (`Default KBean script: ...`). To choose another one, set it in `jeka.properties`:
```properties title="jeka.properties"
jeka.kbean.default=script2
```
Then `jeka hi` runs `Script2`, and the methods of `Script` need their prefix: `jeka script: hello`.
Without it, `jeka hello` fails with `Unmatched argument at index 0: 'hello'`.
See [Default KBean](reference/kbeans.md#default-kbean).

Remove the `jeka.kbean.default=script2` line before going on: the next examples call `hello` without a prefix.

### KBeans

Every script class extends `KBean`. KBeans can be provided as source code (in the `jeka-src` directory, as above)
or as compiled classes available in the classpath.

JeKa includes several standard KBeans (such as `base`, used below), which you can list by running:
```bash
jeka --doc
```

### Change Java Version
The scaffold pins a recent JDK in `jeka.properties` (e.g. `jeka.java.version=25`). To use another version, change the value:
```properties title="jeka.properties"
jeka.java.version=21
```
On the next run, JeKa uses that JDK, and downloads it first if it is not installed yet.
To check which JDK is in use, run `jeka --inspect` and look at `Java Version`.
This setting only applies to this directory: the next section starts in a new directory, from a new scaffold with its
own `jeka.properties`, so you don't need to change it back.

### Source-Runnable Applications

Run `hello` from another directory, by passing the directory that holds `jeka-src` and `jeka.properties`
(an absolute or relative path):
```bash
jeka -r /path/to/script/root-dir hello
```
If that directory sets another default KBean, add the prefix: `jeka -r /path/to/script/root-dir script: hello`.

Run a KBean method from a remote Git repository:
```bash
jeka -r https://github.com/jeka-dev/demo-base-application base: info
```
JeKa clones the repository, then `base: info` shows its build info: main class, class files, classpath, manifest...
The clone goes into `~/.jeka/cache/git/` (here `~/.jeka/cache/git/github.com_jeka-dev_demo-base-application`),
not into the current directory. The next runs reuse it without fetching: add `-u` (`jeka -ru <git-url> ...`) to
clone it again with the latest commits.
On the first lines, `Module Id` is `null` and `Version` is `UNSPECIFIED-SNAPSHOT`: that is normal, this demo declares neither.

!!! note "Trusted repositories"
    Repositories under `github.com/jeka-dev/` are trusted by default. For any other URL, JeKa asks you to confirm
    that you trust it before cloning, and fails without a terminal (CI, scripts).
    See [Trust and Security](tutorials/source-runnable-apps.md#trust-and-security).

JeKa acts as an application source manager, allowing you to run or install applications directly from their source code.
For more details, see the [Source-Runnable Applications tutorial](tutorials/source-runnable-apps.md).

### Common Options & Commands

`jeka --help` lists the options, `jeka --doc` the KBeans and their commands. See [Command Line](reference/command-line.md).

### Resources
- [Basics Tutorial](tutorials/basics.md)
- [Write Scripts in Java Video](https://youtu.be/r-PUX6amBrw)

## Create a Base Application or Library

JeKa's *base* mode is the simplest way to build pure Java applications or libraries. It avoids the complexity of traditional Maven/Gradle structures while supporting full-featured builds, testing, native compilation, and Docker packaging.

To create a new code structure, run the following command in a new, empty directory (for example `myapp`):
```bash
jeka base: scaffold scaffold.kind=APP
```
This creates a structure like this:
```
. 
├── jeka-src             <- Source root directory
│   ├── _dev             <- Optional package containing all non-prod (build and test)
│   │   ├── test
│   │   │   └── MyTest.java
│   │   └── Custom.java  
│   └── app              <- Suggested base package for production code/resources
│       └── App.java     
├── jeka.properties      <- Build configuration (Java and JeKa version, KBean configurations, ...)
├── jeka.ps1             <- Optional PowerShell script to run JeKa on Windows
├── jeka                 <- Optional bash script to run JeKa on Linux/macOS
├── .gitignore           <- Ignores jeka-output and .jeka-work
├── AGENTS.md            <- Describes build commands and conventions, for coding agents and humans
└── README.md            <- Points to AGENTS.md
```

Build and run it:
```bash
jeka base: test      # Compiles and runs the tests of jeka-src/_dev/test
jeka base: pack      # Creates a fat JAR in jeka-output/, named after the directory
jeka base: runJar    # Runs the JAR
```
`test` ends with `ALL TESTS PASSED`, and `runJar` prints a "Hello JeKa" ASCII-art banner, made by the JFiglet
library that `App.java` declares with `@JkDep`.

To run the JAR with `java -jar`, use the JDK it was compiled for: see
[UnsupportedClassVersionError](how-to/troubleshooting.md#unsupportedclassversionerror-when-running-the-jar).

The generated `jeka.properties` sets `jeka.kbean.default=base`, so you can leave out `base:` in this project:
`jeka test pack runJar` does the same as the three commands above.
`jeka build` (`base: build`) runs `test` then `pack`: `pack` alone doesn't run the tests.
The generated `AGENTS.md` lists more commands, such as `jeka -p` to run the built JAR without checking whether the
sources changed, and `jeka docker: build` to create a Docker image.

Follow the [tutorial](tutorials/build-base.md) for more details.

## Create a Java Project

For more complex needs, *Project* mode provides a standard layout similar to Maven or Gradle, supporting multi-module builds and advanced dependency management.

To create a new project structure, execute:
```bash
jeka project: scaffold
```
This generates a project structure as:
```
.
├── src                  
│   ├── main
│   │   └── java         <- Java code
│   └── test
│       └── java         <- Java code for tests
├── jeka-src             <- Optional Java (or Kotlin) code for building the project
│   └── Custom.java      
├── jeka.project.deps    <- Dependency lists for compile, runtime and testing
├── jeka.properties      <- Build configuration (Java and JeKa version, KBean configurations, ...)
├── jeka.ps1             <- Optional PowerShell script to boot JeKa on Windows
├── jeka                 <- Optional bash script to boot JeKa on Linux/MacOS
├── AGENTS.md            <- Describes build commands and conventions, for coding agents and humans
└── README.md            <- Points to AGENTS.md
```

Generated artifacts (JARs, reports) are stored in `jeka-output`, created on the first build.

Build it:
```bash
jeka project: build   # Full build: clean, compile, test, pack, then quality checks and end-to-end tests if any
```
`project: build` is the JeKa equivalent of `mvn verify` or `gradle build`. While coding, `jeka project: test` runs
the tests only, and `jeka project: pack` creates the JAR without running the tests.

Follow the [tutorial](tutorials/build-projects.md) for more details.

## Create a Spring Boot Project

Follow [Build a Spring Boot Application](tutorials/spring-boot.md).
