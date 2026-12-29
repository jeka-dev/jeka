---
description: "Learn to build a Java project with the project KBean: scaffold it, build, run, add dependencies and tests, and set its identity."
---

# Build a Java Project

In this tutorial, you build a Java application with the `project` KBean, as you would with Maven or Gradle: same
layout, same steps. You create it, build and run it, add a dependency, a class and its tests. It takes about 20 minutes.

You need the `jeka` command: see [Installation](../installation.md). If you come from Maven or Gradle, keep
[Coming from Maven or Gradle](../comparison.md) open on the side.

## Create the Project

In an empty directory:

```bash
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
├── jeka, jeka.ps1           <- Launcher scripts, to build without JeKa installed
├── AGENTS.md                <- Build commands and conventions, for coding agents and humans
├── README.md                <- Points to AGENTS.md
├── .gitignore
└── .jeka-work/              <- JeKa working files, git-ignored
```

Resources go in `src/main/resources` and `src/test/resources`. The build writes in `jeka-output`.

The build settings are in `jeka.properties`:

```properties title="jeka.properties"
jeka.version=0.12.4
jeka.java.version=25

jeka.kbean.default=project
@custom=on

@project.pack.jarType=FAT
@project.pack.detectMainClass=true
```

- `jeka.version` and `jeka.java.version` pin the JeKa and JDK versions: the first build downloads them. Any `jeka`
  you call runs the pinned version; to run the installed one instead, use `jeka -Djeka.version=. <command>`.
- `jeka.kbean.default=project` makes `project` the default KBean: `jeka build` means `jeka project: build`. This
  tutorial still writes `project:`, so that commands work everywhere.
- `@custom=on` initializes the KBean of `jeka-src/Custom.java`, the build code, on every run. It does nothing yet: delete the class and this line
  if you don't need it.
- `@project.pack.*` makes a fat JAR, including the dependencies, with the main class found in the code.

## Build It

```bash
jeka project: build
```

This is the full build, as `mvn verify` or `gradle build`. It runs these steps, and stops at the first failure:

1. `clean`: deletes `jeka-output`.
2. `test`: compiles the code and the tests, then runs the tests.
3. `pack`: creates the JAR.
4. `checkQuality`: runs the quality checkers, such as a SonarQube analysis. There is none yet.
5. `e2eTest`: runs the end-to-end tests. There is none yet.

```text
Task: execute-tests
      ALL TESTS PASSED: Test Found: 1, Run: 1, Fail: 0, Success: 1, Skipped: 0, Aborted: 0
Task: create-jar
      Fat Jar created at: jeka-output/myapp.jar
Task: check-quality
      No check-quality processor registered.
Task: test-end-to-end
      No test-end-to-end processor registered.
```

Run the JAR:

```bash
jeka project: runJar
```

```text
...
Hello World!
```

While coding, run only the steps you need: `jeka project: test` compiles and runs the tests, `jeka project: pack`
creates the JAR without running the tests, and `jeka project: test pack` does both, as `mvn package`.

## Add a Dependency

Dependencies are declared in `jeka.project.deps`, one section per classpath. Add Guava to `[compile]`:

```ini title="jeka.project.deps"
[version]
org.junit:junit-bom:6.1.3@pom

[compile]
com.google.guava:guava:33.4.0-jre

[compile-only]

[runtime]

[test]
org.junit.jupiter:junit-jupiter

[processor]
```

| Section | Classpaths | Maven or Gradle equivalent |
| :--- | :--- | :--- |
| `[version]` | None: versions and BOMs (`@pom`) for the other sections | `dependencyManagement`, `platform()` |
| `[compile]` | Compile, runtime and test | `compile` scope, `implementation` |
| `[compile-only]` | Compile and test | `provided` scope, `compileOnly` |
| `[runtime]` | Runtime and test | `runtime` scope, `runtimeOnly` |
| `[test]` | Test | `test` scope, `testImplementation` |
| `[processor]` | None: annotation processors | `annotationProcessorPaths`, `annotationProcessor` |

`junit-jupiter` has no version: the JUnit BOM of `[version]` gives it.

Use Guava in a new class:

```java title="src/main/java/app/Greeter.java"
package app;

import com.google.common.base.Strings;

public class Greeter {

    public static String greet(String name) {
        return "Hello " + (Strings.isNullOrEmpty(name) ? "World" : name) + "!";
    }
}
```

```java title="src/main/java/app/Main.java"
package app;

public class Main {

    public static void main(String[] args) {
        System.out.println(Greeter.greet(args.length > 0 ? args[0] : null));
    }
}
```

Check the dependencies JeKa resolved:

```bash
jeka project: depTree
```

```text
Dependency tree for compile :
------------------------------------------------------------
com.google.guava:guava:33.4.0-jre
    com.google.guava:failureaccess:1.0.2
    ...
```

## Add Tests

```java title="src/test/java/app/GreeterTest.java"
package app;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GreeterTest {

    @Test
    void greetsByName() {
        assertEquals("Hello Ana!", Greeter.greet("Ana"));
    }

    @Test
    void greetsTheWorldByDefault() {
        assertEquals("Hello World!", Greeter.greet(""));
    }
}
```

```bash
jeka project: test
```

```text
      ALL TESTS PASSED: Test Found: 3, Run: 3, Fail: 0, Success: 3, Skipped: 0, Aborted: 0
```

Run only some test classes with `test.includePatterns`, regular expressions on the fully qualified class name.
Quote them, as some shells expand `*`:

```bash
jeka project: test test.includePatterns='.*GreeterTest'
```

```text
      ALL TESTS PASSED: Test Found: 2, Run: 2, Fail: 0, Success: 2, Skipped: 0, Aborted: 0
```

To skip the tests of a full build: `jeka project: build -Djeka.test.skip=true`. To run them in parallel, or retry flaky
ones, see [Tests](../how-to/tests.md).

## Run the Application

Pass arguments to the program with the `run.programArgs` field:

```bash
jeka project: pack runJar run.programArgs=Ana
```

```text
Hello Ana!
```

Or run the built program directly with `-p`, which passes the arguments that follow it. The launcher runs the JAR of
`jeka-output` without starting JeKa, and builds it first, without running the tests, if it is missing:

```bash
jeka -p Bob
```

```text
Hello Bob!
```

`-p` doesn't rebuild a JAR that exists: after changing the code, add `-c` to clean and repack it (without running the
tests), as `jeka -c -p Bob`.

## Work in the IDE

Generate the IntelliJ IDEA metadata from the build, with the JDK and the dependencies:

```bash
jeka intellij: sync
```

Run it again after changing dependencies. If IntelliJ doesn't see the project as a module, run
`jeka intellij: initProject`. For Eclipse: `jeka eclipse: sync`. The
[JeKa plugin for IntelliJ](https://plugins.jetbrains.com/plugin/24505-jeka) does the sync for you. See
[IDE Setup](../how-to/ide.md).

## Java Version

The project compiles for the JDK running JeKa, set by `jeka.java.version`. To target another version, set:

```properties title="jeka.properties"
@project.javaVersion=21
```

JeKa compiles with a JDK of that version: one declared with `jeka.jdk.21=<path>`, or downloaded as for
`jeka.java.version`. JeKa itself needs Java 21 or higher. Tests run on a JDK of the target version; for a target
lower than 21, they run on the JDK running JeKa.

## Set the Project Identity

To publish the project, or to name its JAR, give it a module id and a version:

```properties title="jeka.properties"
@project.moduleId=org.example:myapp
@project.version=1.0.0
```

```bash
jeka project: info
```

```text
ModuleId                      : org.example:myapp
Version                       : 1.0.0
Java Version                  : 21
...
Main Class Name               : app.Main
...
```

`Java Version` shows `UNSPECIFIED (inherit from JeKa: 25)` if you skipped `@project.javaVersion=21` above.

`jeka project: pack` now creates `jeka-output/org.example.myapp.jar`. The old `myapp.jar` remains until the next
`jeka project: build`, which starts with `clean`; `runJar` and `-p` use the new name. To take the version from Git tags, see
[Versioning with Git](../how-to/versioning.md).

## Next Steps

You now know the daily commands. The `project` KBean has many more: `jeka project: --doc` lists them, and the
[Project KBean reference](../reference/kbeans-project.md) explains them. Then, depending on what you need:

- [Package and Publish](../how-to/publish.md): JAR types, extra artifacts, publishing to a Maven repository.
- [Code Quality and Coverage](../how-to/quality.md): JaCoCo and SonarQube.
- [Docker and Native Images](../how-to/docker-native.md).
- [Project Layout](../how-to/layout.md): a flat layout, extra source folders.
- [Multi-Module Builds](../how-to/multi-module.md).
- [Customize a Build in Java](../how-to/customize-build.md): when properties are not enough.
