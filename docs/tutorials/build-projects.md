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

### Local JAR Dependencies

You can also include local JARs by placing them in the `libs` directory:

```text
.
├── libs                  
│   ├── compile          <- JARs for compile, runtime, and test classpaths
│   ├── compile-only     <- JARs for compile and test classpaths only
│   ├── runtime          <- JARs for runtime and test classpaths
│   └── test             <- JARs for test classpath only
```

## Build the Project

To build the project with its tests and its checks, run:

```bash
jeka project: build
```

This is the full build, the JeKa equivalent of `mvn verify` or `gradle build`. It runs, in this order:

1. `clean`: deletes the content of `jeka-output`.
2. `test`: compiles the code and the tests, then runs the tests.
3. `pack`: creates the JAR.
4. `checkQuality`: runs the registered quality checkers, such as a SonarQube analysis (see [Quality & Coverage](#quality-coverage-plugins)). 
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

### Run Tests in Parallel

By default, JeKa runs the tests in a single forked JVM. There are two ways to run them in parallel.

#### In Several JVMs

Set the number of forked JVMs, as Gradle's `maxParallelForks` or Maven Surefire's `forkCount`:

```properties title="jeka.properties"
@project.test.forkCount=4
```

Or on the command line: `jeka project: test test.forkCount=4`. The value is a number of JVMs, a number per CPU core
(`0.5C`: half the cores), or `auto`. Each JVM takes the next test class from a queue shared by all, until none is left,
so that they finish at about the same time.

- **Isolation**: test classes running at the same time don't share static fields, system properties or singletons.
  They share the file system and the network: to use distinct ports or directories, read the number of the JVM, from
  1, in the `jeka.test.forkNumber` system property.
- **Order**: JeKa records the duration of each test class in *.jeka-work/test-durations.properties*, kept by `--clean`,
  and starts the longest first on the next runs. New classes start first.
- **Output**: the output of a test class is displayed once the class is done, so that lines of different JVMs don't
  mix. In a terminal, the `BAR` progress style (the default there) shows a progress bar, then a line per JVM with the
  test class it runs and for how long, redrawn in place; what a JVM prints outside of the test classes (e.g. a JVM
  warning) is displayed once, above.
- **Reports**: there is an XML report per test class in *jeka-output/test-report*, *TEST-&lt;class name&gt;.xml*.
- **`auto`**: a single JVM for fewer than 50 test classes, until durations are recorded; then, the number of JVMs, up
  to half the cores, giving the shortest run according to those durations.
- **Memory**: `test.forkEvery=200` replaces a JVM by a new one after 200 test classes, for test suites that leak memory.

JeKa never starts more JVMs than there are test classes. A JVM that crashes fails the build, naming the test class it
was running; the remaining classes run in a new JVM.

!!! note
    With several JVMs, each test class runs in its own JUnit test plan: JUnit Jupiter's parallel execution then runs
    the methods of a class in parallel, not the classes. `test.forkCount` applies when `test.fork=true`, the default.

#### In One JVM, with JUnit Jupiter

Enable the parallel execution of JUnit Jupiter in *src/test/resources/junit-platform.properties*, the standard JUnit
configuration file, also read by IDEs, Maven and Gradle:

```properties title="src/test/resources/junit-platform.properties"
junit.jupiter.execution.parallel.enabled=true
junit.jupiter.execution.parallel.mode.default=concurrent
junit.jupiter.execution.parallel.mode.classes.default=concurrent
```

Tests then share the JVM: those that change a global state (static fields, system properties, singletons) must not run
alongside the others. Annotate their classes with `@Isolated` to run them alone, or use `@ResourceLock` or
`@Execution(ExecutionMode.SAME_THREAD)`. See the
[JUnit parallel execution guide](https://docs.junit.org/current/writing-tests/parallel-execution.html) for
the thread pool settings. This starts no extra JVM, but needs tests written for it: prefer several JVMs for
test suites sharing global state.

### Retry Failed Tests

To tell flaky tests (a timeout under load, a race) from broken ones, run the failed tests again:

```properties title="jeka.properties"
@project.test.retryCount=2
```

Or on the command line: `jeka project: test test.retryCount=2`. Once all tests have run, JeKa runs the failed ones
again, up to 2 times, in a single JVM.

- A test that passes on a retry counts as passed, and is listed as flaky: the summary ends with `Flaky: <n>`.
- A test that fails on every retry fails the build, with the failure of its last run.
- Only failed tests are retried, not failed containers: a test class whose `@BeforeAll` fails, or a forked JVM that
  crashes, still fails the build.
- The XML reports of the retries go to *jeka-output/test-report/retry-&lt;n&gt;*.

Use it as a safety net, not as a fix: a flaky test hides real failures.

!!! note
    These settings apply to JUnit Jupiter tests only, not to those of other engines (TestNG, JUnit 4 with Vintage).

## JAR Packaging

The scaffolded *jeka.properties* sets a FAT JAR. Without this property, JeKa creates a regular JAR.

```properties title="jeka.properties"
@project.pack.jarType=FAT
```

| Type | Description |
| :--- | :--- |
| `REGULAR` (default) | Contains the project classes and resources only. |
| `FAT` | Includes all runtime dependencies. |
| `SHADE` | Same as `FAT`, with the dependency packages relocated. |

!!! note
    `SHADE` relocates classes and `META-INF/services` files, but not the class names written in other text files.
    For example, `logback.xml` must mention the relocated name: `my.app._shaded.ch.qos.logback.core.ConsoleAppender`,
    where `my.app` is the root package of your application. Prefer `FAT` for applications that don't need relocation.

    Frameworks that list classes in their own resource files, such as Micronaut (`META-INF/micronaut/...`),
    don't start from a shaded jar: use `FAT` for them.

### Multiple Artifacts

For libraries, you might want to produce both a regular JAR and an extra shaded JAR:

```properties title="jeka.properties"
# Main JAR without dependencies
@project.pack.jarType=REGULAR

# Produce an extra shaded jar suffixed with '-all'
@project.pack.shadeJarClassifier=all

# Ensure the extra artifact is published to Maven
@maven.pub.extraArtifacts=all
```

## Versioning and Git

You can hardcode the version in `jeka.properties`:

```properties title="jeka.properties"
@project.moduleId=com.example:my-app
@project.version=1.0.0-SNAPSHOT
```

### Automatic Git Versioning

The recommended approach is to let JeKa infer the version from Git:

```properties title="jeka.properties"
@project.gitVersioning.enable=true
```

The project must be in a Git repository having at least one commit. Otherwise, commands fail with a bare Git error (code 128 or 129).

- If you are on a **Tag**: The version is the tag name (e.g., `1.2.3`).
- If you are on a **Branch**: The version is `[branch]-SNAPSHOT` (e.g., `master-SNAPSHOT`), with `/` replaced by `-` (`feat/x` gives `feat-x-SNAPSHOT`).
- **Metadata**: The JAR manifest will automatically include Git commit ID, branch, and "dirty" state.

## Essential Build Commands

### Common Flags
- `-c` or `--clean`: Deletes `jeka-output` before running.
- `-v` or `--verbose`: Shows detailed logs.
- `-p` or `--program`: Runs the generated application.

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

## Quality & Coverage (Plugins)

JeKa plugins like **JaCoCo** and **SonarQube** can be added via `jeka.properties`.

```properties title="jeka.properties"
# Inject plugins into the build classpath
jeka.classpath=dev.jeka:sonarqube-plugin dev.jeka:jacoco-plugin

# Activate JaCoCo for the project
@jacoco=on

# Activate SonarQube: registers its analysis as a quality checker of the project
@sonarqube=on
sonar.host.url=http://localhost:9000

# Optional: also check the quality gate, failing the build if it is not met
@sonarqube.gate=true
```

Then `jeka project: build` runs the tests with the JaCoCo agent, packs, and runs the SonarQube analysis in its `checkQuality` step.
Without `@sonarqube=on`, the plugin is on the classpath but not registered: `checkQuality` does nothing, and 
you run the analysis explicitly, e.g. `jeka project: test pack sonarqube: run`.

See the [SonarQube](https://github.com/jeka-dev/jeka/blob/master/plugins/plugins.sonarqube/README.md) and 
[JaCoCo](https://github.com/jeka-dev/jeka/blob/master/plugins/plugins.jacoco/README.md) plugin pages.

## Programmatic Customization

For complex logic, use `jeka-src/Custom.java`. This allows you to hook into the build lifecycle using `@JkPostInit`.

```java title="jeka-src/Custom.java"
import dev.jeka.core.tool.JkDoc;
import dev.jeka.core.tool.KBean;
import dev.jeka.core.tool.builtins.project.ProjectKBean;
import dev.jeka.core.tool.JkPostInit;

public class Custom extends KBean {

    @JkPostInit(required = true)
    private void postInit(ProjectKBean projectKBean) {
        // Customize compiler options
        projectKBean.project.compilation.addJavaCompilerOptions("-Xlint:unchecked");
        
        // Add a runtime dependency
        projectKBean.project.pack.runtimeDependencies.add("org.postgresql:postgresql:42.7.4");
    }

    @JkDoc("Custom action that can be called from CLI")
    public void myAction() {
        System.out.println("Hello from Custom KBean!");
    }
}
```

Run your custom action with: `jeka custom: myAction`.

!!! note
    The `JkProject` object is the heart of the `project` KBean. It provides a rich API for every aspect of the build. [See API Reference](../reference/api-project.md).
 