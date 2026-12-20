/*
 * Copyright 2014-2024  the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *       https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 *  limitations under the License.
 */

package dev.jeka.core.api.testing;

import dev.jeka.core.api.java.JkClassLoader;
import dev.jeka.core.internal.java.EmbeddedClassloader;
import dev.jeka.core.api.depmanagement.*;
import dev.jeka.core.api.file.JkPathSequence;
import dev.jeka.core.api.function.JkRunnables;
import dev.jeka.core.api.function.JkUnaryOperator;
import dev.jeka.core.api.java.*;
import dev.jeka.core.api.system.JkAnsi;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.system.JkLogBuffer;
import dev.jeka.core.api.system.JkProperties;
import dev.jeka.core.internal.utils.*;
import dev.jeka.core.api.file.JkPathTree;
import org.junit.platform.launcher.core.LauncherConfig;

import java.io.*;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BiFunction;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Executes the tests found in compiled Java classes. <p>
 * It relies on JUnit Platform (JUnit 5+), but the JUnit Platform libraries do not need to be on the classpath:
 * missing ones are downloaded. Most usages need no JUnit Platform API, but this API can be used for
 * fine-tuning.<p>
 * Users can configure: <ul>
 *     <li>runtime: classpath, forked process, JVM</li>
 *     <li>engine behavior: reports, progress display, launcher configuration</li>
 *     <li>the tests to run, through {@link JkTestSelection}: patterns, tags, discovery</li>
 * </ul>
 */
public final class JkTestProcessor {

    /**
     * Style of progress mark to display on console while the tests are running.
     */
    public enum JkProgressStyle implements Serializable {

        /**
         * Maven-like progress, including test outputs.
         */
        FULL,

        /**
         * Maven-like progress, but skips test outputs.
         */
        PLAIN,

        /**
         * Prints a '.' for each test executed. Supports parallel tests.
         */
        STEP,

        /**
         * No output during test execution.
         */
        MUTE,

        /**
         * Shows a progress bar with the current test name.
         */
        BAR;

        private static final long serialVersionUID = 154654647775L;

    }

    // Using the latest platform versions might break compatibility with older JUnit 5 versions.
    @JkDepSuggest(versionOnly = true, hint="org.junit.platform:junit-platform-commons")
    private static String DEFAULT_PLATFORM_VERSION = "1.9.3";

    // Held while tests run in the JeKa JVM: see runInProcess()
    private static final ReentrantLock IN_PROCESS_LOCK = new ReentrantLock();

    private static final String ENGINE_SERVICE = "org.junit.platform.engine.TestEngine";

    private static final String PLATFORM_LAUNCHER_CLASS_NAME = "org.junit.platform.launcher.Launcher";

    private static final String PLATFORM_REPORT_CLASS_NAME =
            "org.junit.platform.reporting.legacy.xml.LegacyXmlReportGeneratingListener";

    private static final String JUNIT_PLATFORM_LAUNCHER_MODULE = "org.junit.platform:junit-platform-launcher";

    private static final String JUNIT_PLATFORM_REPORTING_MODULE = "org.junit.platform:junit-platform-reporting";

    private static final String JUNIT_PLATFORM_TEST_ENGINE_MODULE = "org.junit.platform:junit-platform-engine";

    private static final String JUNIT_PLATFORM_COMMON_MODULE = "org.junit.platform:junit-platform-commons";

    private static final String PLATFORM_COMMONS_JAR_NAME_PREFIX = "junit-platform-commons-";

    private JkJavaProcess forkingProcess = JkJavaProcess
            .ofJava(JkTestProcessor.class.getName())
            .setFailOnError(false)
            .setDestroyAtJvmShutdown(true);  // Tests are forked by default

    /**
     * The behavior of the JUnit Platform engine: reports, progress display, launcher configuration.
     */
    public final JkEngineBehavior engineBehavior;

    private final Supplier<JkPathSequence> testClasspath;

    private final Supplier<Iterable<Path>> testClassRootDirs;

    /**
     * Actions run before the tests are executed.
     */
    public final JkRunnables preActions = JkRunnables.of();

    /**
     * Actions run after the tests are executed, typically to generate reports.
     * <p>
     * To run another test 'suite', use {@link dev.jeka.core.api.project.JkProjectTesting#postActions}
     * instead.
     */
    public final JkRunnables postActions = JkRunnables.of();

    private String platformVersionCache;

    private String forkCount = "1";

    private int forkEvery;

    private int retryCount;

    private Supplier<Path> durationsFile = () -> null;

    private JvmHints jvmHints = JvmHints.ofDefault();

    private Supplier<JkRepoSet> repoSetSupplier = () ->
            JkRepoProperties.of(JkProperties.ofStandardProperties()).getDownloadRepos();

    private JkTestProcessor(Supplier<JkPathSequence> testClasspath, Supplier<Iterable<Path>> testClassRootDirs) {
        this.engineBehavior = new JkEngineBehavior();
        this.testClasspath = testClasspath;
        this.testClassRootDirs = testClassRootDirs;
    }

    /**
     * Creates a test processor.
     *
     * @param testClasspath supplies the classpath to run the tests.
     * @param testClassRootDirs supplies the folders where the test classes are discovered.
     */
    public static JkTestProcessor of(Supplier<JkPathSequence> testClasspath,
                                     Supplier<Iterable<Path>> testClassRootDirs) {
        return new JkTestProcessor(testClasspath, testClassRootDirs);
    }

    /**
     * Creates a test processor.
     *
     * @param testClasspath the classpath to run the tests.
     * @param testClassRootDirs the folders where the test classes are discovered.
     */
    public static JkTestProcessor of(JkPathSequence testClasspath, Iterable<Path> testClassRootDirs) {
        return new JkTestProcessor(() -> testClasspath, () -> testClassRootDirs);
    }

    /**
     * Returns the process running the tests in a forked JVM, or <code>null</code> if tests run in the current JVM.
     */
    public JkJavaProcess getForkingProcess() {
        return forkingProcess;
    }

    /**
     * Sets the process running the tests in a forked JVM. <code>null</code> means tests run in the current JVM.
     */
    public JkTestProcessor setForkingProcess(JkJavaProcess process) {
        this.forkingProcess = process;
        return this;
    }

    /**
     * Sets the JDKs and the Java version used to pick the JVM running forked tests. When the version is 21 or
     * higher, tests run on a JDK of this version, downloaded if needed; otherwise on the JDK running JeKa.
     */
    public JkTestProcessor setToolChain(JkJavaCompilerToolChain.JkJdks jdks, JkJavaVersion javaVersion, String javaDistrib) {
        AssertUtils.argument(jdks != null, "jdks argument cannot be null");
        this.jvmHints = new JvmHints(jdks, javaVersion, javaDistrib);
        return this;
    }

    /**
     * Returns <code>true</code> if tests run in a forked JVM, that is if a forking process is set.
     */
    public boolean isFork() {
        return forkingProcess != null;
    }

    /**
     * Sets whether tests run in a forked JVM. Keeps the current forking process, if any, when <code>true</code>.
     */
    public JkTestProcessor setFork(boolean fork) {
        if (fork) {
            if (forkingProcess != null) {
                return this;
            }
            this.forkingProcess = JkJavaProcess.ofJava(JkTestProcessor.class.getName());
        } else {
            forkingProcess = null;
        }
        return this;
    }

    /**
     * Sets the supplier of the repositories to download missing JUnit Platform libraries from.
     */
    public JkTestProcessor setRepoSetSupplier(Supplier<JkRepoSet> repoSetSupplier) {
        this.repoSetSupplier = repoSetSupplier;
        return this;
    }

    /**
     * Returns the number of forked JVMs running tests in parallel, as set by {@link #setForkCount(String)}.
     */
    public String getForkCount() {
        return forkCount;
    }

    /**
     * Sets the number of forked JVMs running tests in parallel, when tests run in a forked process. Default is
     * <code>1</code>. Accepted values:<ul>
     *     <li>an integer, e.g. <code>4</code>;</li>
     *     <li>a number of forks per CPU core, e.g. <code>0.5C</code>, as Maven Surefire's <code>forkCount</code>;</li>
     *     <li><code>auto</code>: a single fork for fewer than 50 test classes, when no duration is recorded yet;
     *     otherwise, the number of forks, up to half the cores, giving the shortest run according to the
     *     recorded durations.</li>
     * </ul>
     * JeKa never starts more forks than there are test classes. With more than one fork, each fork takes the next
     * test class from a shared queue, the longest first according to the durations recorded in
     * {@link #setDurationsFile(Supplier) the durations file}, and runs it in its own JUnit test plan.
     * Each fork gets its number, from 1, in the <code>jeka.test.forkNumber</code> system property, e.g. to use
     * distinct ports or directories.
     */
    public JkTestProcessor setForkCount(String forkCount) {
        String value = forkCount == null ? "1" : forkCount.trim();
        TestForkPool.effectiveForkCount(value, 1, 1, Collections.emptyList());  // Fails if invalid
        this.forkCount = value;
        return this;
    }

    /**
     * Same as {@link #setForkCount(String)} with an integer.
     */
    public JkTestProcessor setForkCount(int forkCount) {
        return setForkCount(Integer.toString(forkCount));
    }

    /**
     * Returns the number of test classes a fork runs before being replaced by a new one, or <code>0</code> for no
     * limit.
     */
    public int getForkEvery() {
        return forkEvery;
    }

    /**
     * Sets the number of test classes a fork runs before being replaced by a new one, to recover the memory of
     * test suites that leak. <code>0</code>, the default, means no limit. Applies when tests run in more than
     * one fork (see {@link #setForkCount(String)}).
     */
    public JkTestProcessor setForkEvery(int forkEvery) {
        AssertUtils.argument(forkEvery >= 0, "forkEvery must be positive or zero, was %s", forkEvery);
        this.forkEvery = forkEvery;
        return this;
    }

    /**
     * Returns how many times a failed test is run again. See {@link #setRetryCount(int)}.
     */
    public int getRetryCount() {
        return retryCount;
    }

    /**
     * Sets how many times a failed test is run again, to tell flaky tests from broken ones. A test passing on a
     * retry counts as passed, and is reported as flaky. A test failing on every retry fails the run. Only failed
     * tests are retried, not failed containers (e.g. a failing <code>@BeforeAll</code>). Default is 0: no retry.
     */
    public JkTestProcessor setRetryCount(int retryCount) {
        AssertUtils.argument(retryCount >= 0, "retryCount must be positive or zero, was %s", retryCount);
        this.retryCount = retryCount;
        return this;
    }

    /**
     * Sets the file where the duration of each test class is recorded when tests run in several forks, so that
     * the next runs start the longest classes first. <code>null</code> means no recording.
     */
    public JkTestProcessor setDurationsFile(Supplier<Path> durationsFile) {
        this.durationsFile = durationsFile == null ? () -> null : durationsFile;
        return this;
    }

    /**
     * Runs the pre-actions, the tests of the specified selection with JUnit Platform, then the post-actions, and
     * logs a summary. Tests run on the test classpath, completed with the missing JUnit Platform libraries, in
     * a forked JVM or in a class loader of the current one.
     */
    public JkTestResult run(JkTestSelection testSelection) {
        JkTestSelection effectiveSelection = testSelection.withTestClassRoots(testClassRootDirs.get());
        final JkTestResult result;
        preActions.run();
        deleteReportsOfEarlierRun();
        JkLog.startTask("execute-tests");
        JkLog.verbose(effectiveSelection.toString());
        if (!effectiveSelection.hasTestClasses()) {
            JkLog.info("No test class found in %s." , effectiveSelection.getTestClassRoots() );
            JkLog.endTask();
            return JkTestResult.of();
        }
        final JkTestResult firstResult;
        if (forkingProcess == null) {
            if (!"1".equals(forkCount)) {
                JkLog.verbose("Fork count %s ignored: tests do not run in a forked process.", forkCount);
            }
            firstResult = launchInClassloader(effectiveSelection);
        } else {
            firstResult = launchInForkedProcesses(effectiveSelection);
        }
        List<JkTestResult.JkTestIdentifier> flakyTests = new ArrayList<>();
        result = retryFailedTests(effectiveSelection, firstResult, flakyTests);
        postActions.run();
        boolean success = result.getFailures().isEmpty();
        if (!success) {
            printTestFailure(result);
        }

        // Otherwise, a wrong pattern looks like a success
        if (result.getTestCount().getFound() == 0 && !effectiveSelection.getIncludePatterns().isEmpty()) {
            JkLog.warn("No test matches the include patterns %s. Patterns are regex applied on fully qualified " +
                    "class names (e.g. '.*MyTest').", effectiveSelection.getIncludePatterns());
        }

        String greenMsg = JkAnsi.of().fg(JkAnsi.Color.GREEN).a("ALL TESTS PASSED").reset().toString();

        String summaryTitle = success ? greenMsg: "Summary";
        String flakyCount = flakyTests.isEmpty() ? "" : ", Flaky: " + flakyTests.size();
        JkLog.info(summaryTitle + ": " + result.getTestCount().toReportString() + flakyCount);
        JkLog.endTask();

        return result;
    }

    // Runs the failed tests again, up to 'retryCount' times. The tests passing on a retry are added to 'flakyTests',
    // and counted as passed in the returned result.
    private JkTestResult retryFailedTests(JkTestSelection selection, JkTestResult firstResult,
                                          List<JkTestResult.JkTestIdentifier> flakyTests) {
        JkTestResult result = firstResult;
        for (int attempt = 1; attempt <= retryCount; attempt++) {
            JkTestResult next = retryOnce(selection, result, attempt, flakyTests);
            if (next == null) {
                break;
            }
            result = next;
        }
        if (!flakyTests.isEmpty()) {
            JkLog.warn("%s flaky test%s failed, then passed on retry:", flakyTests.size(),
                    flakyTests.size() == 1 ? "" : "s");
            flakyTests.forEach(test -> JkLog.warn("  %s", test.getDisplayName()));
        }
        return result;
    }

    // Returns the result with the failed tests passing on this retry counted as passed, or null when there is
    // nothing more to retry or the retry results can't be trusted
    private JkTestResult retryOnce(JkTestSelection selection, JkTestResult result, int attempt,
                                   List<JkTestResult.JkTestIdentifier> flakyTests) {
        Map<String, JkTestResult.JkFailure> failedTests = new LinkedHashMap<>();
        result.getFailures().stream()
                .filter(failure -> failure.getTestId().getType() == JkTestResult.JkTestIdentifier.JkType.TEST)
                .forEach(failure -> failedTests.putIfAbsent(failure.getTestId().getId(), failure));
        if (failedTests.isEmpty()) {
            return null;
        }
        JkLog.info("Retry %s failed test%s, attempt %s of %s.", failedTests.size(),
                failedTests.size() == 1 ? "" : "s", attempt, retryCount);
        JkTestResult retry = launchRetry(selection.withUniqueIds(failedTests.keySet()), attempt);
        Set<String> stillFailing = retry.getFailures().stream()
                .map(failure -> failure.getTestId().getId())
                .collect(Collectors.toSet());
        List<String> passed = failedTests.keySet().stream()
                .filter(id -> !stillFailing.contains(id))
                .collect(Collectors.toList());

        // A test counts as passed only if it ran and passed: the counts of the retry must match
        if (retry.getTestCount().getFound() != failedTests.size()
                || retry.getTestCount().getSucceeded() != passed.size()) {
            JkLog.warn("The retry ran %s tests, %s passed, instead of the %s failed ones: its results are ignored.",
                    retry.getTestCount().getFound(), retry.getTestCount().getSucceeded(), failedTests.size());
            return null;
        }
        passed.forEach(id -> flakyTests.add(failedTests.get(id).getTestId()));
        return withPassedOnRetry(result, retry, new HashSet<>(passed));
    }

    // Otherwise, the reports of an earlier run (another fork mode, a test class since removed) stay next to the new ones,
    // and tools reading every report of the folder count them. Only the reports are deleted, not the other files.
    private void deleteReportsOfEarlierRun() {
        Path reportDir = engineBehavior.getLegacyReportDir();
        if (reportDir == null || !Files.isDirectory(reportDir)) {
            return;
        }
        JkPathTree.of(reportDir).andMatching("TEST-*.xml", "retry-*", "retry-*/**").deleteContent();
    }

    // Retries run in a single JVM, as they are few: their reports go to a sub-folder, not to overwrite the first ones
    private JkTestResult launchRetry(JkTestSelection selection, int attempt) {
        Path reportDir = engineBehavior.getLegacyReportDir();
        if (reportDir != null) {
            engineBehavior.setLegacyReportDir(reportDir.resolve("retry-" + attempt));
        }
        try {
            if (forkingProcess == null) {
                return launchInClassloader(selection);
            }
            List<Path> classpath = forkClasspath();
            return launchInForkedProcess(forkProcess(classpath), selection, callbackClasspath(classpath));
        } finally {
            engineBehavior.setLegacyReportDir(reportDir);
        }
    }

    // The tests of 'passedIds' failed in 'result' and passed in 'retry': they count as passed. The others keep the
    // failure of the retry.
    private static JkTestResult withPassedOnRetry(JkTestResult result, JkTestResult retry, Set<String> passedIds) {
        Map<String, JkTestResult.JkFailure> retryFailures = new HashMap<>();
        retry.getFailures().forEach(failure -> retryFailures.putIfAbsent(failure.getTestId().getId(), failure));
        List<JkTestResult.JkFailure> failures = new ArrayList<>();
        for (JkTestResult.JkFailure failure : result.getFailures()) {
            String id = failure.getTestId().getId();
            if (passedIds.contains(id)) {
                continue;
            }
            failures.add(retryFailures.getOrDefault(id, failure));
        }
        JkTestResult.JkCount tests = result.getTestCount();
        JkTestResult.JkCount testCount = JkTestResult.JkCount.of(tests.getFound(), tests.getStarted(),
                tests.getSkipped(), tests.getAborted(), tests.getSucceeded() + passedIds.size(),
                tests.getFailed() - passedIds.size());
        return JkTestResult.of(result.getTimeStarted().toEpochMilli(), retry.getTimeFinished().toEpochMilli(), result.getContainerCount(),
                testCount, failures);
    }

    /**
     * Runs the tests whose fully qualified class name matches one of the specified regular expressions.
     *
     * @see #run(JkTestSelection)
     * @see JkTestSelection#IT_PATTERN
     * @see JkTestSelection#E2E_PATTERN
     */
    public JkTestResult runMatchingPatterns(String ... patterns) {
        JkTestSelection testSelection = JkTestSelection.of().addIncludePatterns(patterns);
        return run(testSelection);
    }

    /**
     * Runs all the tests found in the test class root folders.
     */
    public JkTestResult run() {
        return run(JkTestSelection.of());
    }

    // Adds the JUnit Platform modules that the tests lack. In a forked JVM, tests see only their classpath: classes of
    // the classpath running JeKa (e.g. a launcher of a jeka-src @JkDep) don't count.
    private List<Path> computeClasspath(JkPathSequence testClasspath, boolean forked) {
        JkPathSequence result = testClasspath;

        JkClassLoader classloader = forked ? JkClassLoader.of(ClassLoader.getPlatformClassLoader())
                : JkClassLoader.ofCurrent();

        result = addIfNeeded(result, classloader, PLATFORM_LAUNCHER_CLASS_NAME, JUNIT_PLATFORM_LAUNCHER_MODULE);
        result = addIfNeeded(result, classloader, PLATFORM_REPORT_CLASS_NAME, JUNIT_PLATFORM_REPORTING_MODULE);
        result = addIfNeeded(result, classloader, ENGINE_SERVICE, JUNIT_PLATFORM_TEST_ENGINE_MODULE);
        result = addIfNeeded(result, classloader, "org.junit.platform.commons.logging.LoggerFactory",
                JUNIT_PLATFORM_COMMON_MODULE);

        JkClassLoader.of(result, classloader.get()).load(ENGINE_SERVICE);
        return result.toList();
    }

    private void printTestFailure(JkTestResult testResult) {
        List<JkTestResult.JkFailure> failures = testResult.getFailures();
        String templateMsg = failures.size() == 1 ? "%s failure found." : "%s failures found.";
        String msg = String.format(templateMsg, failures.size());

        // For an unknown reason, JkLog.error implies an unexpected right padding when test are
        // run with the BAR progress style (not for the other)
        // The workaround is to fake an error log using the JkLog.info

        String redMsg = JkAnsi.of().fg(JkAnsi.Color.RED).a("ERROR ").reset().toString();
        JkLog.info(redMsg + msg);

        for (JkTestResult.JkFailure failure : failures) {
            String exceptionClass = failure.isAssertionFailure() ? "" : failure.getThrowableClassname() + ":";

            String methodFqn = failure.getTestId().getDisplayName().replace("()", "");
            String shortenMethodName = StringUtils.removePackagePrefix(methodFqn);
            JkLog.info("    %s: %s %s",
                    shortenMethodName,
                    exceptionClass,
                    failure.getThrowableMessage()
                    );
        }
    }

    private JkPathSequence addIfNeeded(JkPathSequence classpath, JkClassLoader classloader,
                                       String className, String moduleName) {
        JkPathSequence result = classpath;
        if (!classloader.isDefined(className) && result.findEntryContainingClass(className).isEmpty()) {
            String platformVersion = guessPlatformVersion(classpath);
            JkLog.verbose("%s from %s not found in classpath: version %s will be appended to the classpath",
                    className, moduleName, platformVersion);
            Path path = resolvePlatformJar(moduleName, platformVersion);
            result = result.and(path);
        }
        return result;
    }

    private JkTestResult launchInClassloader(JkTestSelection testSelection) {
        List<Path> classpath = computeClasspath(testClasspath.get(), false);
        if (JkLog.isDebug()) {
            JkLog.debug("------------ Test Classpath --------------");
            classpath.forEach(path -> JkLog.debug(path.toString()));
            JkLog.debug("------------------------------------------");
        }
        return runInProcess(() -> JkInternalJunitDoer.instance(classpath).launch(engineBehavior, testSelection));
    }

    /*
     * Tests running in the JVM change its global state: System.out and System.err, the global JkLog state, system
     * properties... So when child bases run in parallel (their logs are buffered), only one of them runs tests in the
     * JVM at a time. Tests running in forked processes are not concerned.
     */
    static <T> T runInProcess(Supplier<T> launch) {
        if (!JkLogBuffer.isActiveOnCurrentThread()) {
            return launch.get();
        }
        if (IN_PROCESS_LOCK.isLocked()) {
            JkLog.info("Waiting for the tests running in the JeKa JVM for another base: tests run in this JVM " +
                    "one base at a time. Fork them (default) to run them in parallel.");
        }
        IN_PROCESS_LOCK.lock();
        try {
            return launch.get();
        } finally {
            IN_PROCESS_LOCK.unlock();
        }
    }

    private JkTestResult launchInForkedProcesses(JkTestSelection testSelection) {
        List<Path> classpath = forkClasspath();
        JkJavaProcess process = forkProcess(classpath);
        List<String> callbackClasspath = callbackClasspath(classpath);
        if ("1".equals(forkCount)) {
            return launchInForkedProcess(process, testSelection, callbackClasspath);
        }
        Path durationsPath = durationsFile.get();
        Map<String, Long> previousDurations = TestForkPool.loadDurations(durationsPath);
        int classCount = countTestClasses(testSelection);
        int effectiveForkCount = TestForkPool.effectiveForkCount(forkCount,
                Runtime.getRuntime().availableProcessors(), classCount, previousDurations.values());
        JkLog.verbose("Fork count %s: run tests in %s forked JVMs (%s test classes found).",
                forkCount, effectiveForkCount, classCount);
        if (effectiveForkCount == 1) {
            return launchInForkedProcess(process, testSelection, callbackClasspath);
        }
        if (JkLog.isVerbose()) {
            JkLog.verbose("Forked JVM command: %s", process.copy().getParams());
        }
        TestForkPool pool = new TestForkPool(process, effectiveForkCount, forkEvery, engineBehavior,
                Args.of(engineBehavior, testSelection, callbackClasspath), previousDurations);
        JkTestResult result = pool.run();
        TestForkPool.saveDurations(durationsPath, previousDurations, pool.getDurations());
        return result;
    }

    private JkTestResult launchInForkedProcess(JkJavaProcess process, JkTestSelection testSelection,
                                              List<String> callbackClasspath) {
        Path serializedResultPath = PathUtils.createTempFile("testResult-", ".ser");
        Args args = Args.of(this.engineBehavior, testSelection, callbackClasspath);
        args.resultFile = serializedResultPath.toAbsolutePath().toString();
        Path serializedArgPath = PathUtils.createTempFile("testArgs-", ".ser");
        IOUtils.serialize(args, serializedArgPath);
        String arg = serializedArgPath.toAbsolutePath().toString();
        process.setLogCommand(JkLog.isVerbose())
                .addJavaOptions("-D" + TestForkPool.FORK_NUMBER_PROP + "=1")
                .addParams(arg)
                .exec();

        PathUtils.deleteFile(serializedArgPath);
        JkTestResult result = IOUtils.deserialize(serializedResultPath);
        PathUtils.deleteFile(serializedResultPath);
        return result;
    }

    // The test classpath, plus jeka-core to start JkTestProcessor.main. Not the rest of the classpath running JeKa
    // (jeka-src classes, @JkDep and plugin jars): tests would see build libraries missing from their dependencies.
    private List<Path> forkClasspath() {
        // Absolute: the fork may run in another working folder, as the base folder of the project
        return JkPathSequence.of(computeClasspath(testClasspath.get(), true))
                .and(jekaCoreEntry())
                .withoutDuplicates()
                .toList().stream()
                .map(path -> path.toAbsolutePath().normalize())
                .distinct()
                .toList();
    }

    // The entries of the classpath running JeKa that the fork lacks. The fork loads them in a dedicated class loader,
    // only to read the callbacks defined there (e.g. a discovery configurer of jeka-src): tests don't see them.
    // JeKa loads its embedded libs in dedicated class loaders: the fork does too, so they are left out.
    private static List<String> callbackClasspath(List<Path> forkClasspath) {
        Set<Path> excluded = new HashSet<>();
        forkClasspath.forEach(path -> excluded.add(path.toAbsolutePath().normalize()));
        EmbeddedClassloader.embeddedLibs()
                .forEach(path -> excluded.add(path.toAbsolutePath().normalize()));
        return JkClassLoader.ofCurrent().getClasspath().withoutDuplicates().toList().stream()
                .filter(path -> !excluded.contains(path.toAbsolutePath().normalize()))
                .map(path -> path.toAbsolutePath().toString())
                .collect(Collectors.toList());
    }

    private static Path jekaCoreEntry() {
        try {
            return Paths.get(JkTestProcessor.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        } catch (URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }

    // Returns a copy of the forking process, set with the classpath and the JDK running the tests
    private JkJavaProcess forkProcess(List<Path> classpath) {
        if (JkLog.isDebug()) {
            JkLog.debug("------------ Test Classpath --------------");
            classpath.forEach(path -> JkLog.debug(path.toString()));
            JkLog.debug("------------------------------------------");
        }
        JkJavaProcess clonedProcess = forkingProcess.copy()
                .setClasspath(classpath);
        Path specificJdkHome = null;
        if (canForkOnTargetJvm(jvmHints.javaVersion)) {
            specificJdkHome = this.jvmHints.javaHome();
        } else {
            JkLog.info("Tests run on Java %s, the JDK running JeKa: its test launcher needs Java 21 or higher, "
                    + "and the target is Java %s.", JkJavaVersion.ofCurrent(), jvmHints.javaVersion);
        }
        if (specificJdkHome != null) {
            JkLog.verbose("Run tests on JVM %s", specificJdkHome);
            clonedProcess.setParamAt(0, specificJdkHome.resolve("bin/java").toString());
        }
        return clonedProcess;
    }

    // Counts the top-level classes matching the patterns: at most the number of test classes, as all may not
    // hold tests. Non-private for testing.
    static int countTestClasses(JkTestSelection testSelection) {
        List<Pattern> includes = testSelection.getIncludePatterns().stream().map(Pattern::compile)
                .collect(Collectors.toList());
        List<Pattern> excludes = testSelection.getExcludePatterns().stream().map(Pattern::compile)
                .collect(Collectors.toList());
        int count = 0;
        for (Path root : testSelection.getTestClassRoots()) {
            if (!Files.isDirectory(root)) {
                continue;
            }
            for (Path absoluteFile : JkPathTree.of(root).andMatching("**/*.class").getFiles()) {
                Path file = root.relativize(absoluteFile);
                String fileName = file.getFileName().toString();
                if (fileName.contains("$") || fileName.equals("module-info.class")
                        || fileName.equals("package-info.class")) {
                    continue;
                }
                String path = file.toString().replace(File.separatorChar, '/');
                String className = path.substring(0, path.length() - ".class".length()).replace('/', '.');
                boolean included = includes.isEmpty()
                        || includes.stream().anyMatch(pattern -> pattern.matcher(className).matches());
                boolean excluded = excludes.stream().anyMatch(pattern -> pattern.matcher(className).matches());
                if (included && !excluded) {
                    count++;
                }
            }
        }
        return count;
    }

    /**
     * Not part of the public API: entry point of the forked JVM running the tests.
     */
    public static void main(String[] args) {
        Path argFile = Paths.get(args[0]);
        Args data = IOUtils.deserialize(argFile);
        JkProgressStyle style;
        if (data.dispatch == null) {
            JkProgressStyle[] styleHolder = new JkProgressStyle[1];
            JkTestResult result = data.launch((behavior, selection) -> {
                styleHolder[0] = behavior.getProgressStyle();
                return JkInternalJunitDoer.instance(Collections.emptyList()).launch(behavior, selection);
            });
            IOUtils.serialize(result, Paths.get(data.resultFile));
            style = styleHolder[0];
        } else {
            style = runDispatched(data);
        }
        if (!showsTestOutput(style)) {
            // Shutdown hooks write after the tests (e.g. a Spring context closing its data source): like the output
            // of the tests, this progress style doesn't show it.
            System.setOut(IOUtils.nopPrintStream());
            System.setErr(IOUtils.nopPrintStream());
        }
        System.exit(0);  // Triggers shutdown hooks
    }

    // Whether the specified progress style shows what the tests write on the standard streams
    static boolean showsTestOutput(JkProgressStyle style) {
        return style == null || style == JkProgressStyle.FULL;
    }

    // Runs the units handed out by a TestForkPool, sending results to it unit by unit,
    // and returns the progress style of the run.
    static JkProgressStyle runDispatched(Args data) {
        return data.launch((behavior, selection) -> {
            try (TestForkClient client = TestForkClient.connect(data.dispatch)) {
                JkInternalJunitDoer.instance(Collections.emptyList())
                        .launchDispatched(behavior, selection, client);
                return behavior.getProgressStyle();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
    }

    /*
     * Arguments of the forked JVM. The engine behavior and the test selection may hold callbacks whose classes are
     * not on the fork classpath (e.g. a lambda of jeka-src): they are serialized apart, and read with a class loader
     * on the callback classpath.
     */
    static class Args implements Serializable {

        private static final long serialVersionUID = 2L;

        String resultFile;  // null when results are sent to the dispatcher

        TestForkPool.DispatchInfo dispatch;  // null when a single fork runs all the tests

        private List<String> callbackClasspath;

        private byte[] serializedLaunch;  // a Launch

        static Args of(JkEngineBehavior engineBehavior, JkTestSelection testSelection,
                       List<String> callbackClasspath) {
            Args args = new Args();
            args.callbackClasspath = new ArrayList<>(callbackClasspath);
            // Absolute: the fork may run in another working folder, as the base folder of the project
            JkTestSelection absoluteSelection = testSelection.withTestClassRoots(
                    testSelection.getTestClassRoots().toList().stream()
                            .map(path -> path.toAbsolutePath().normalize())
                            .toList());
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            IOUtils.serialize(new Launch(engineBehavior, absoluteSelection), bytes);
            args.serializedLaunch = bytes.toByteArray();
            return args;
        }

        Args withDispatch(TestForkPool.DispatchInfo dispatchInfo) {
            Args copy = new Args();
            copy.resultFile = resultFile;
            copy.dispatch = dispatchInfo;
            copy.callbackClasspath = callbackClasspath;
            copy.serializedLaunch = serializedLaunch;
            return copy;
        }

        // Reads the engine behavior and the test selection, and runs the launch with them
        <T> T launch(BiFunction<JkEngineBehavior, JkTestSelection, T> launch) {
            URL[] urls = callbackClasspath.stream()
                    .map(entry -> PathUtils.toUrl(Paths.get(entry)))
                    .toArray(URL[]::new);
            try (URLClassLoader callbackClassLoader = new URLClassLoader(urls,
                    JkTestProcessor.class.getClassLoader())) {
                Launch content = IOUtils.deserialize(new ByteArrayInputStream(serializedLaunch),
                        callbackClassLoader);
                return launch.apply(content.engineBehavior, content.testSelection);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }

    private static final class Launch implements Serializable {

        private static final long serialVersionUID = 1L;

        private final JkEngineBehavior engineBehavior;

        private final JkTestSelection testSelection;

        Launch(JkEngineBehavior engineBehavior, JkTestSelection testSelection) {
            this.engineBehavior = engineBehavior;
            this.testSelection = testSelection;
        }
    }

    /**
     * Behavior of the JUnit Platform engine: reports, progress display and launcher configuration.
     */
    public static class JkEngineBehavior implements Serializable {

        private static final long serialVersionUID = 123454355656443L;

        private String legacyReportDir; // Use String instead of Path for serialisation

        private JkProgressStyle progressDisplayer;

        private JkUnaryOperator<LauncherConfig.Builder> launcherConfigurer;

        private JkEngineBehavior() {
        }

        /**
         * Returns the folder where the legacy XML report is generated, or <code>null</code> if none is generated.
         */
        public Path getLegacyReportDir() {
            return legacyReportDir == null ? null : Paths.get(legacyReportDir);
        }

        /**
         * Returns how the test progress is displayed, or <code>null</code> if it is not displayed.
         */
        public JkProgressStyle getProgressStyle() {
            return progressDisplayer;
        }

        /**
         * Returns the configurer of the JUnit Platform launcher, or <code>null</code> if none is set.
         */
        public JkUnaryOperator<LauncherConfig.Builder> getLauncherConfigurer() {
            return launcherConfigurer;
        }

        /**
         * Sets the folder where the legacy XML report (JUnit 4 style) is generated.
         * If {@code null}, no such report is generated.
         */
        public JkEngineBehavior setLegacyReportDir(Path legacyReportDir) {
            // Absolute: the tests may run in a forked JVM with another working folder
            this.legacyReportDir = legacyReportDir == null ? null
                    : legacyReportDir.toAbsolutePath().normalize().toString();
            return this;
        }

        /**
         * Sets how the test progress is displayed on the console.
         * If {@code null}, no progress is displayed.
         */
        public JkEngineBehavior setProgressDisplayer(JkProgressStyle progressDisplayer) {
            this.progressDisplayer = progressDisplayer;
            return this;
        }

        /**
         * Sets a function customizing the JUnit Platform {@link LauncherConfig} used to build the
         * {@link org.junit.platform.launcher.Launcher}.
         * @param launcherConfigurer a function taking the default {@link LauncherConfig.Builder} and returning
         *                           the builder to use.
         */
        public JkEngineBehavior setLauncherConfigurer(JkUnaryOperator<LauncherConfig.Builder> launcherConfigurer) {
            this.launcherConfigurer = launcherConfigurer;
            return this;
        }

    }

    // The test launcher runs in the forked JVM, and is compiled for the Java version JeKa needs. Below, tests,
    // compiled for the target version, run on the JDK running JeKa, as with 'fork=false'. Non-private for testing.
    static boolean canForkOnTargetJvm(JkJavaVersion javaVersion) {
        return javaVersion == null || javaVersion.isEqualOrGreaterThan(JkJavaVersion.V21);
    }

    private static class JvmHints {
        final JkJavaCompilerToolChain.JkJdks jdks;
        final JkJavaVersion javaVersion;
        final String javaDistrib;

        JvmHints(JkJavaCompilerToolChain.JkJdks jdks, JkJavaVersion javaVersion, String javaDistrib) {
            this.jdks = jdks;
            this.javaVersion = javaVersion;
            this.javaDistrib = javaDistrib;
        }

        static JvmHints ofDefault() {
            return new JvmHints(JkJavaCompilerToolChain.JkJdks.of(), null, null);
        }

        Path javaHome() {
            if (javaVersion == null) {
                return null;
            }
            Path result = jdks.getHome(javaVersion);
            if (result != null) {
                return result;
            }
            if (!javaVersion.equals(JkJavaVersion.ofCurrent())) {
                return JkJdkCache.getJdk(Optional.ofNullable(javaDistrib).orElse("temurin"), javaVersion.toString());
            }
            return null;
        }
    }

    private Path resolvePlatformJar(String moduleId, String platformVersion)  {
        JkCoordinate coordinate = JkModuleId.of(moduleId).toCoordinate(platformVersion);
        JkCoordinateFileProxy coordinateFileProxy = JkCoordinateFileProxy.of(repoSetSupplier.get(), coordinate);
        return coordinateFileProxy.get();
    }


    private String guessPlatformVersion(JkPathSequence classpath) {
        if (platformVersionCache != null) {
            return platformVersionCache;
        }
        platformVersionCache = classpath.toList().stream()
                .filter(path -> path.getFileName().toString().startsWith(PLATFORM_COMMONS_JAR_NAME_PREFIX))
                .map(path -> path.getFileName().toString().substring(PLATFORM_COMMONS_JAR_NAME_PREFIX.length()))
                .map(name -> StringUtils.substringBeforeLast(name, "."))
                .findFirst().orElseGet(() -> {
                    JkLog.warn("Cannot identify junit-platform-common version from the classpath -> use default version :"
                            + DEFAULT_PLATFORM_VERSION);
                    JkLog.warn("Provide " + JUNIT_PLATFORM_LAUNCHER_MODULE +
                            " test dependency in test classpath if the default does not fit.");
                    return DEFAULT_PLATFORM_VERSION;
                });
        return platformVersionCache;
    }

}
