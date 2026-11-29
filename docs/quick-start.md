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
    The first commands print download messages before their output. The very first `jeka` command downloads the Ivy
    library used to resolve dependencies: lines such as `Ivy jar file not found at: ...`, `Trying to download ivy from ...`
    and `Ivy downloaded successfully` are expected, not errors. `jeka base: scaffold` writes a `jeka.properties` that pins the versions to use:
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

```bash
jeka --help          # Displays help message
jeka --doc           # Displays documentation on available KBeans
jeka --doc-plugins   # Lists official plugins (coverage, SonarQube, Spring Boot, Kotlin...)
jeka --inspect       # Displays details about JeKa setup and properties
jeka base: depTree   # Show dependency tree
```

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
└── README.md            <- Describes available build commands
```

Build and run it:
```bash
jeka base: test      # Compiles and runs the tests of jeka-src/_dev/test
jeka base: pack      # Creates a fat JAR in jeka-output/, named after the directory
jeka base: runJar    # Runs the JAR
```
`test` ends with `ALL TESTS PASSED`, and `runJar` prints a "Hello JeKa" ASCII-art banner, made by the JFiglet
library that `App.java` declares with `@JkDep`.

The JAR is compiled for the JDK set in `jeka.java.version` (25 in the scaffold). `runJar` uses that JDK; to run the
JAR yourself with `java -jar jeka-output/<directory-name>.jar`, use that JDK or a newer one, or lower
`jeka.java.version` and run `jeka base: pack` again (see [Change Java Version](#change-java-version)): the JAR
already built stays compiled for the former version. Otherwise `java` fails, here with Java 21 on the `PATH`:
```
Error: LinkageError occurred while loading main class app.App
	java.lang.UnsupportedClassVersionError: app/App has been compiled by a more recent version of the Java Runtime (class file version 69.0), this version of the Java Runtime only recognizes class file versions up to 65.0
```
The cause is on the second line: class file version 69 is Java 25, 65 is Java 21.

`runJar` logs a line like `start-program >java -Dhttp.nonProxyHosts=... -jar .../myapp.jar`. The `java` there is
the `bin/java` of that JDK, not the `java` on your `PATH`: run `jeka -v base: runJar` to see its full path on the
`command path` line. The `-D` options are the proxy settings of the JVM running JeKa, which JeKa passes on to the
program; you didn't set them.

JeKa may have downloaded that JDK itself: `jeka --inspect` shows where it is, on the `Java Home` line.
Run its `bin/java` directly:
```bash
jeka --inspect | grep 'Java Home'    # e.g. Java Home          : /Users/me/.jeka/cache/jdks/temurin-25
/Users/me/.jeka/cache/jdks/temurin-25/bin/java -jar jeka-output/<directory-name>.jar
```
Or in one line, without copying the path:
```bash
"$(jeka --inspect | grep 'Java Home' | sed 's/.*: //')/bin/java" -jar jeka-output/<directory-name>.jar
```
In PowerShell, on Windows:
```powershell
$javaHome = (jeka --inspect | Select-String 'Java Home').Line -replace '^.*?: ', ''
& "$javaHome\bin\java" -jar jeka-output\<directory-name>.jar
```

The generated `jeka.properties` sets `jeka.kbean.default=base`, so you can leave out `base:` in this project:
`jeka test pack runJar` does the same as the three commands above.
`jeka build` (`base: build`) runs `test` then `pack`: `pack` alone doesn't run the tests.
The generated `README.md` lists more commands, such as `jeka -p` to run the built JAR without checking whether the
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
└── README.md            <- Describes available build commands for building the project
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

To create a new Spring Boot project, execute:
```bash
jeka -cp=dev.jeka:springboot-plugin project: scaffold springboot:
```

Without version, JeKa uses the plugin version matching its own version.

This generates the following project structure:
```
.
├── src                  
│   ├── main             
│   │   ├── java
│   │   │   └── app
│   │   │       ├── Application.java      <- Spring Boot app class
│   │   │       └── Controller.java       <- REST controller
│   │   └── resources
│   │       └── application.properties
│   └── test             
│       └── java
│           └── app
│               └── ControllerIT.java     <- Integration Test for REST controller 
├── jeka-src             
│   └── Custom.java      <- Optional build class (if needed)
├── jeka.project.deps    <- Spring Boot and extra dependencies
├── jeka.properties      <- Build configuration 
├── jeka.ps1             
├── jeka                 
└── README.md            <- Describes available build commands for building the project
```
This contains a minimal workable project with production and test code. 

### Modify Layout
You can choose a simpler code layout structure when scaffolding:
```bash
jeka -cp=dev.jeka:springboot-plugin project: scaffold layout.style=SIMPLE layout.mixSourcesAndResources=true springboot:
```
You'll end up with the following code layout:
```
.
├── src       <- Contains both Java code and resources    
├── test      <- Contains both Java code and resources for testing
```
To convert an existing project, see [Simple Layout](tutorials/build-projects.md#simple-layout).

### Modify Dependencies
The dependencies are generated with the latest Spring Boot version:
```ini title="jeka.project.deps"
[version]
org.springframework.boot:spring-boot-dependencies:4.2.0@pom

[compile]
org.springframework.boot:spring-boot-starter-webmvc

[test]
org.springframework.boot:spring-boot-starter-webmvc-test
```
You can start from here for modifying, adding code, tests and dependencies.

### Execute Commands

These are the most useful commands for developing Spring Boot applications.

```text title="Common Commands"
jeka project: test       # Compiles and run tests
jeka project: pack       # Compiles and creates Bootable Jar, without running tests
jeka project: runJar     # Runs the bootable JAR
jeka project: build      # Full build, as 'mvn verify': clean, compile, test, pack, quality checks, e2e tests
jeka project: depTree    # Displays the dependency tree

jeka docker: build       # Creates Docker image containing the Spring Boot application
jeka docker: buildNative # Creates Docker image for the native-compiled application
```

### Customize Docker File

To reduce a Docker native image size, use a distroless base image. The native executable must be statically linked as libc is unavailable in such distributions. Configure it as follows:
```properties title="jeka.properties"
@native.staticLink=MUSL
@docker.nativeBaseImage=gcr.io/distroless/static-debian12:nonroot
```

### What Next?

Explore more advanced topics and real-world examples:

- **[Source-Runnable Applications](tutorials/source-runnable-apps.md)**: Run or install apps directly from Git.
- **[Spring Boot + Angular + SonarQube Example](https://github.com/jeka-dev/demo-project-springboot-angular)**: A complete full-stack example.
- **[Kotlin + Spring Boot + ReactJS Example](https://github.com/jeka-dev/working-examples/tree/master/springboot-kotlin-reactjs)**: Using Kotlin with modern web frameworks.
- **[JeKa + Spring Boot + GraalVM Video](https://youtu.be/yfmaAwAjJ2w)**: Watch JeKa in action.
- **[Basics Tutorial](tutorials/basics.md)**: Deep dive into JeKa core concepts.

