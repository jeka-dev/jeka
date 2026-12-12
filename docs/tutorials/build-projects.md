# Building Java Projects

In this tutorial, we'll use the `project` KBean to build a Java application or library. 
This KBean provides build methods and a project layout similar to those of *Maven* and *Gradle*.

If you prefer a lighter structure without the standard `src/main/java` layout, see the [Build Base](build-base.md) tutorial.

!!! tip
    Run `jeka project: --doc` to see all available options and methods.

## Scaffold a New Project

Run the following command to create a standard project structure, ready for coding:

```bash
jeka project: scaffold
```

You'll get the following project structure:
```text
.
├── src                  
│   ├── main
│   │   └── java         <- Java code
│   └── test
│       └── java         <- Unit tests
├── jeka-src             <- Java (or Kotlin) code for build customization
│   └── Custom.java      
├── jeka.project.deps    <- Project dependencies
├── jeka.properties      <- Build configuration and properties
├── jeka.ps1             <- PowerShell wrapper (optional)
├── jeka                 <- Bash wrapper (optional)
├── AGENTS.md            <- Build commands and conventions, for coding agents and humans
└── README.md            <- Points to AGENTS.md
```

JARs, classes and reports are generated in the `jeka-output` directory, created on the first build.

Put resources in `src/main/resources` and `src/test/resources`.

The generated *jeka.properties* sets the JeKa and Java versions, makes `project` the default KBean, and packages the application as a FAT JAR:
```properties title="jeka.properties"
jeka.version=0.11.68
jeka.java.version=25

jeka.kbean.default=project
@custom=on

@project.pack.jarType=FAT
@project.pack.detectMainClass=true
```

The `jeka` and `jeka.ps1` scripts allow building the project on machines where JeKa is not globally installed.  
You can delete `jeka-src/Custom.java` if you don't need programmatic customization. In this case, also delete the `@custom=on` line.

!!! tip
    In a directory already containing sources, use `jeka project: scaffold scaffold.kind=EMPTY`. 
    It generates the same files, without sample classes. 
    Existing files are kept. If *jeka.properties* or *jeka.project.deps* already exist, JeKa displays the lines to add.

### Simple Layout

If you prefer a flatter structure, scaffold the project with the `SIMPLE` style:

```bash
jeka project: scaffold layout.style=SIMPLE layout.mixSourcesAndResources=true
```

This results in a simpler layout:
```text
.
├── src       <- Java code and resources mixed
├── test      <- Test code and resources mixed
```

and adds these properties:
```properties title="jeka.properties"
@project.layout.style=SIMPLE
@project.layout.mixSourcesAndResources=true
```

To convert an existing project, add these properties and move the files: *src/main/java* and *src/main/resources* to *src*, 
*src/test/java* and *src/test/resources* to *test*. Otherwise, the whole *src* directory, tests included, is compiled as production code.

### Extra Source Folders

To add folders to those of the layout, as Gradle's `srcDirs +=` or Maven's `build-helper-maven-plugin` do, list
them, comma-separated and relative to the base directory:

```properties title="jeka.properties"
@project.layout.extraSources=src/main/module, src/main/generated
@project.layout.extraResources=src/main/config
@project.layout.extraTestSources=src/it/java
@project.layout.extraTestResources=src/it/resources
```

With `layout.mixSourcesAndResources=true`, the non-Java files of the extra source folders are resources too.

To add local JARs, see [Dependencies and Repositories](../how-to/dependencies.md#local-jar-dependencies).

## Build the Project

To build the project with its tests and its checks, run:

```bash
jeka project: build
```

This is the full build, the JeKa equivalent of `mvn verify` or `gradle build`. It runs, in this order:

1. `clean`: deletes the content of `jeka-output`.
2. `test`: compiles the code and the tests, then runs the tests.
3. `pack`: creates the JAR.
4. `checkQuality`: runs the registered quality checkers, such as a SonarQube analysis (see [Quality & Coverage](../how-to/quality.md)). 
   When none is registered, it logs `No check-quality processor registered.` and goes on.
5. `e2eTest`: runs the registered end-to-end tests. When none is registered, it logs `No test-end-to-end processor registered.`

The build stops at the first failure, such as a failing test. Use it before pushing, and in CI.

While coding, run only the steps you need:

```bash
jeka project: test        # compiles, then runs the tests
jeka project: pack        # creates the JAR, without running the tests
jeka project: test pack   # tests, then JAR: no clean, no quality check (as 'mvn package')
```

!!! note
    `project: pack` alone never runs the tests. To skip them in a full build, use `jeka project: build -Djeka.test.skip=true`: 
    end-to-end tests are skipped too.

## IDE Integration

To synchronize your project with **IntelliJ IDEA**, run:

```bash
jeka intellij: sync
```

If the project is not yet recognized as a JeKa project, use:
```bash
jeka intellij: initProject
```

## Dependency Management

Dependencies are declared in `jeka.project.deps`. JeKa supports Maven coordinates and BOMs.

```ini title="jeka.project.deps"
[version]    # Define versions or import BOMs
org.junit:junit-bom:5.12.2@pom

[compile]    # Main dependencies
com.google.guava:guava:33.4.0-jre
com.google.code.gson:gson:2.13.1

[compile-only] # Only needed for compilation (e.g., Lombok)
org.projectlombok:lombok:1.18.38

[runtime]    # Only needed at runtime
org.postgresql:postgresql:42.7.4

[test]       # Only needed for testing
org.junit.jupiter:junit-jupiter
org.junit.platform:junit-platform-launcher

[processor]  # Annotation processors
org.projectlombok:lombok:1.18.38
```

| Section | Description |
| :--- | :--- |
| `[version]` | Versions and BOM imports (using `@pom`). |
| `[compile]` | Included in compile, runtime, and test classpaths. |
| `[compile-only]` | Included in compile and test, but NOT runtime. |
| `[runtime]` | Included in runtime and test, but NOT compile. |
| `[test]` | Included in the test classpath only. |
| `[processor]` | Annotation processors. Not included in any classpath. See [Annotation Processors](../reference/kbeans-project.md#annotation-processors). |

You can also reference local files: `libs/my-local-lib.jar`.

To publish a dependency as optional, as Maven's `<optional>true</optional>`, follow its coordinate with `optional`, in
any section: `io.micrometer:micrometer-core:1.12.0 optional`. The project uses it as any other, but the projects
depending on it don't get it, unless they declare it.

## Java Version

By default, the project targets the Java version running JeKa, set by `jeka.java.version` in *jeka.properties*. 
JeKa itself needs Java 21 or higher. To target another version, set:

```properties title="jeka.properties"
@project.javaVersion=21
```

!!! note
    By default, tests run in a forked process, on a JDK of the target version. As this process needs Java 21 or higher, 
    tests of a lower target, e.g. `@project.javaVersion=17`, run on the JDK running JeKa: classes are compiled for 
    Java 17, and tested on Java 21 or higher.

## Run Tests

```bash
jeka project: test                                          # all tests
jeka project: test test.includePatterns='.*MainTest'        # a single test class
jeka project: test test.includePatterns='com.acme.Order.*'  # several test classes
jeka project: build -Djeka.test.skip=true                   # full build, without tests
```

`test.includePatterns` is a space-separated list of regular expressions, matching fully qualified class names. 
Quote it, as some shells expand `*`.

To run tests in parallel or retry failed tests, see [Tests](../how-to/tests.md).

## JAR Packaging

The scaffolded *jeka.properties* sets a FAT JAR. For the other JAR types and extra artifacts, see
[Package and Publish](../how-to/publish.md).

## Versioning

To set the version, or infer it from Git, see [Versioning with Git](../how-to/versioning.md).

## Essential Build Commands

For the options, such as `--clean` and `--verbose`, see [Command Line](../reference/command-line.md#options).

### Project Lifecycle
| Command | Description |
| :--- | :--- |
| `jeka project: compile` | Compiles source code. |
| `jeka project: test` | Runs unit tests (e.g., JUnit). |
| `jeka project: pack` | Packages the project into a JAR. Does not run the tests. |
| `jeka project: build` | Full build, as `mvn verify`: clean, compile, test, pack, quality checks, end-to-end tests. See [Build the Project](#build-the-project). |
| `jeka project: runJar` | Executes the generated JAR. |
| `jeka project: info` | Displays project setup and properties. |
| `jeka project: depTree` | Prints the full dependency tree. |

### Extensions (Optional)
- `jeka native: compile`: Compiles to a GraalVM native executable.
- `jeka docker: build`: Creates a Docker image.
- `jeka project: pack maven: publishLocal`: Publishes to the JeKa local repository. See [Maven KBean](../reference/kbeans-maven.md#publish-locally).

## Quality & Coverage

To add JaCoCo coverage or a SonarQube analysis to the build, see [Code Quality and Coverage](../how-to/quality.md).

## Programmatic Customization

For logic that properties can't express, write a KBean in `jeka-src`: see
[Customize a Build in Java](../how-to/customize-build.md).
