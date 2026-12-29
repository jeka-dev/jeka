---
description: "A 10-minute tour: run a Java script, use a library, build and test a Java project, and run an application from Git."
---

# Quick Start

In 10 minutes, you run a Java script, add a library to it, build a Java project with its tests, and run an
application from its Git repository. Each step links to the page that goes further.

You need the `jeka` command: see [Installation](installation.md). You don't need a JDK.

!!! note "The first runs download JeKa and a JDK"
    Each directory created below pins its JeKa and JDK versions in `jeka.properties`. The first command run there
    downloads them (about 200 MB for the JDK) into `~/.jeka/cache` (or `$JEKA_USER_HOME/cache` if that variable is
    set), then reuses them.

## Run a Java Script

Create an empty directory, go into it, and generate a script:

```bash
mkdir hello && cd hello
jeka jekasrc: scaffold
```

This creates `jeka.properties`, `.gitignore`, the `jeka` and `jeka.ps1` launcher scripts, a git-ignored `.jeka-work`
work directory, and a Java class:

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

The `jeka` on your PATH runs the JeKa version pinned in `jeka.properties`. `./jeka` does the same for people who
haven't installed JeKa, e.g. on CI. `jeka --version` gives the installed version; `jeka --inspect` gives the one used
in the current directory.

Run its `hello` method, setting its `name` field:

```bash
jeka hello name=JeKa
```

```text
Hello JeKa !
```

`Script` extends `KBean`: its public void methods are commands, and its public fields are settings you set on the
command line. `jeka --doc` lists them. See [Core Concepts](concepts/index.md#kbeans).

`Script` is the default KBean here, so its methods and fields need no prefix. For other KBeans, prefix them with the
KBean name, as in `jeka intellij: sync` below.

## Use a Library

Declare a Maven dependency with `@JkDep`. Replace the content of `Script.java` with:

```java title="jeka-src/Script.java"
import com.github.lalyos.jfiglet.FigletFont;
import dev.jeka.core.tool.JkDep;
import dev.jeka.core.tool.JkDoc;
import dev.jeka.core.tool.KBean;

@JkDep("com.github.lalyos:jfiglet:0.0.9")
@JkDoc("Minimalist script for demo purpose.")
class Script extends KBean {

    @JkDoc("Person to whom the greeting is intended")
    public String name = "World";

    @JkDoc("Print greeting on console")
    public void hello() {
        System.out.println("Hello " + name + " !");
    }

    @JkDoc("Print the greeting as an ASCII-art banner")
    public void banner() throws Exception {
        System.out.println(FigletFont.convertOneLine("Hello " + name));
    }
}
```

```bash
jeka banner name=JeKa
```

JeKa resolves the dependency, compiles the script, and runs it:

```text
  _   _      _ _             _      _  __
 | | | | ___| | | ___       | | ___| |/ /__ _
 | |_| |/ _ \ | |/ _ \   _  | |/ _ \ ' // _` |
 |  _  |  __/ | | (_) | | |_| |  __/ . \ (_| |
 |_| |_|\___|_|_|\___/   \___/ \___|_|\_\__,_|
```

To get completion for `FigletFont` in IntelliJ, run `jeka intellij: sync` (see [IDE Setup](how-to/ide.md)).

To go further with scripts (several classes, JDK version, KBeans calling each other), follow
[Write and Run Java Scripts](tutorials/basics.md).

## Build a Java Project

In another empty directory, generate a project with the layout of Maven and Gradle:

```bash
cd ..
mkdir myapp && cd myapp
jeka project: scaffold
```

```text
.
├── src
│   ├── main/java/app/Main.java
│   └── test/java/app/MainTest.java
├── jeka-src/Custom.java     <- Optional build code
├── jeka.project.deps        <- Dependencies
├── jeka.properties          <- JeKa and JDK versions, build settings
├── jeka, jeka.ps1           <- Launcher scripts
├── AGENTS.md                <- Build commands, for coding agents and humans
├── README.md
├── .gitignore
└── .jeka-work/              <- JeKa working files, git-ignored
```

`@custom=on` in `jeka.properties` initializes the KBean of `jeka-src/Custom.java`: delete both if you don't need build code.

The dependencies start with JUnit:

```ini title="jeka.project.deps"
[version]
org.junit:junit-bom:6.1.3@pom

[test]
org.junit.jupiter:junit-jupiter
```

`[version]` imports the JUnit BOM, so `junit-jupiter` needs no version. The generated file also has empty
`[compile]`, `[compile-only]`, `[runtime]` and `[processor]` sections.

Build it: this compiles, runs the tests and creates a JAR, as `mvn verify` does:

```bash
jeka project: build
```

```text
...
      ALL TESTS PASSED: Test Found: 1, Run: 1, Fail: 0, Success: 1, Skipped: 0, Aborted: 0
Task: create-jar
      Fat Jar created at: jeka-output/myapp.jar
...
```

Run the JAR:

```bash
jeka project: runJar
```

```text
...
Hello World!
```

Dependencies go in `jeka.project.deps`, settings in `jeka.properties`. Follow
[Build a Java Project](tutorials/build-projects.md) to learn them, or [Build in jeka-src Mode](tutorials/build-jekasrc.md)
for a lighter layout, with all the code in `jeka-src`.

## Add a Plugin

Plugins add KBeans. The `jacoco` one measures the test coverage. Add to `jeka.properties`:

```properties title="jeka.properties"
# Make the 'jacoco' KBean available
jeka.classpath=dev.jeka:jacoco-plugin
# Initialize it on every run: it plugs itself into the build
@jacoco=on
# Set one of its fields
@jacoco.htmlReport=true
```

`@` refers to a KBean. `jeka project: build` now also writes the coverage report, in `jeka-output/jacoco`.

A KBean plugs itself into the build when it is initialized, which happens in two ways:

- **On every run**, with `@jacoco=on` in `jeka.properties`.
- **For this run only**, when the command line names it: `jeka project: build jacoco:`, or `jacoco:` followed by one of its
  methods.

`jeka jacoco: --doc` tells what its initialization does, under *On initialization*. [Plugins](reference/plugins.md) lists the
official plugins, and which ones need `@<kbean>=on`.

## Run an Application from Git

JeKa runs an application from its Git repository: it clones it, builds it with the JeKa and JDK versions the
repository pins, and runs it.

```bash
jeka -r https://github.com/jeka-dev/demo-cowsay -p "Hello JeKa!"
```

`-r` gives the repository; `-p` runs the application, and passes it the arguments that follow.

The first run clones the repository, downloads the JeKa version it pins, builds the application, then prints:

```text
...
 _____________
< Hello JeKa! >
 -------------
        \   ^__^
         \  (oo)\_______
            (__)\       )\/\
                ||----w |
                ||     ||
```

The next runs skip the build and start at once.

The clone is cached in `~/.jeka/cache/git/`, and the next runs reuse it: add `-u` to delete it and clone the repository again, with its latest commits.
Repositories under `github.com/jeka-dev/` are trusted; for other URLs, JeKa asks you to confirm first.
See [Run Applications from Git](tutorials/source-runnable-apps.md).

## Useful Commands

```bash
jeka --help          # Options of the command line
jeka --doc           # KBeans available here, with their methods and fields
jeka project: --doc  # Methods and fields of the project KBean
jeka --inspect       # JeKa and JDK versions, properties, classpath
jeka --doc-plugins   # Official plugins: coverage, SonarQube, Spring Boot, Kotlin...
```

## Next Steps

- [Build a Spring Boot Application](tutorials/spring-boot.md)
- [Coming from Maven or Gradle](comparison.md): the commands and files you know, in JeKa
- [How-to Guides](how-to/index.md): tests in parallel, Docker images, publishing, proxies...
- [Core Concepts](concepts/index.md): how JeKa works, in one page
