---
description: "Run some test classes only, skip tests, run them in parallel in several JVMs or with JUnit Jupiter, and retry flaky tests."
---

# Tests

Recipes for the tests of a project built with the `project` KBean: select, skip, parallelize and retry them. The test
fields are listed in the [Project KBean reference](../reference/kbeans-project.md).

## Run Some Test Classes Only

```bash
jeka project: test test.includePatterns='.*OrderTest'        # one class
jeka project: test test.includePatterns='com.acme.order.*'   # a package
```

The value is a space-separated list of regular expressions, matching fully qualified class names. Quote it, as some
shells expand `*`. To set a default selection, use `@project.test.includePatterns=` in `jeka.properties`.

## Skip the Tests

```bash
jeka project: build -Djeka.test.skip=true
```

End-to-end tests are skipped too. `jeka project: pack` alone never runs the tests.

## Run Tests in Several JVMs

By default, JeKa runs the tests in a single forked JVM.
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
  warning) is displayed once, above. Outside a terminal (CI, piped output), the default style is `STEP`, which prints
  dots only. Set `test.progress=FULL` to see each test class and what its tests print.
- **Reports**: the XML reports go to *jeka-output/test-report*. With several JVMs, there is one per test class,
  *TEST-&lt;class name&gt;.xml*; with a single JVM, one per test engine, such as *TEST-junit-jupiter.xml*. Each run first
  deletes the reports of the previous one. The end-to-end tests write theirs in
  *jeka-output/e2e-test-report*.
- **`auto`**: a single JVM for fewer than 50 test classes, until durations are recorded; then, the number of JVMs, up
  to half the cores, giving the shortest run according to those durations.
- **Memory**: `test.forkEvery=200` replaces a JVM by a new one after 200 test classes, for test suites that leak memory.

JeKa never starts more JVMs than there are test classes. A JVM that crashes fails the build, naming the test class it
was running; the remaining classes run in a new JVM.

!!! note
    With several JVMs, each test class runs in its own JUnit test plan: JUnit Jupiter's parallel execution then runs
    the methods of a class in parallel, not the classes. `test.forkCount` applies when `test.fork=true`, the default.

## Run Tests in Parallel in One JVM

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

## Retry Failed Tests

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
