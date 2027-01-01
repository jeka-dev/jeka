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

package dev.jeka.core.api.project;

import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.api.depmanagement.JkDependencySet;
import dev.jeka.core.api.file.JkPathSequence;
import dev.jeka.core.api.function.JkRunnables;
import dev.jeka.core.api.java.JkJavaCompileSpec;
import dev.jeka.core.api.java.JkJavaCompilerToolChain;
import dev.jeka.core.api.java.JkJavaProcess;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.testing.JkTestProcessor;
import dev.jeka.core.api.testing.JkTestResult;
import dev.jeka.core.api.testing.JkTestSelection;
import dev.jeka.core.internal.utils.SystemUtils;

import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;

/**
 * Handles the test step of a project: test compilation and test execution.
 * The test compilation is configured through {@link #compilation} ({@link JkJavaCompilerToolChain},
 * {@link JkJavaCompileSpec}...), the execution through {@link #processor} and {@link #selection}.
 */
public class JkProjectTesting {

    private final JkProject project;

    /**
     * The compilation of the test sources and resources.
     */
    public final JkProjectCompilation compilation;

    /**
     * The processor running the tests.
     */
    public final JkTestProcessor processor;

    /**
     * The tests to run.
     */
    public final JkTestSelection selection;

    /**
     * Actions run after the tests are executed.
     */
    public final JkRunnables postActions = JkRunnables.of().setLogTasks(true);

    // relative path from output dir
    private String reportDir = "test-report";

    private boolean done;

    private boolean skipped;

    private boolean breakOnFailures = true;

    private boolean skipIfUpToDate = true;

    private final Path defaultReportDir;

    JkProjectTesting(JkProject project) {
        this.project = project;
        compilation = new JkProjectTestCompilation();
        processor = createDefaultProcessor();
        defaultReportDir = processor.engineBehavior.getLegacyReportDir();
        selection = JkTestSelection.of();
    }

    /**
     * Applies the specified consumer to this object, and returns this object.
     */
    public JkProjectTesting apply(Consumer<JkProjectTesting> consumer) {
        consumer.accept(this);
        return this;
    }

    /**
     * Returns the classpath to run the tests: test classes, production classes, test dependencies and
     * runtime dependencies, without duplicates.
     */
    public JkPathSequence getTestClasspath() {
        JkProjectCompilation prodCompilation = project.compilation;
        return JkPathSequence.of()
                .and(compilation.initialLayout().resolveClassDir())

                // The production classes must set be before test dependencies
                // As if we get in trouble if a test dependencies grab a transitive
                // dependency which is a previous version of the project we are building.
                // This is the case for apache.commons.lang
                .and(prodCompilation.layout.resolveClassDir())
                .and(compilation.resolveDependenciesAsFiles())
                .and(project.pack.resolveRuntimeDependenciesAsFiles())
                .withoutDuplicates();
    }

    /**
     * Returns <code>true</code> if the tests are skipped.
     */
    public boolean isSkipped() {
        return skipped;
    }

    /**
     * Sets whether the tests are skipped.
     */
    public JkProjectTesting setSkipped(boolean skipped) {
        this.skipped = skipped;
        return this;
    }

    /**
     * Returns <code>true</code> if {@link #run()} fails, throwing a <code>JkException</code>, when some tests fail.
     */
    public boolean isBreakOnFailures() {
        return breakOnFailures;
    }

    /**
     * Sets whether {@link #run()} fails, throwing a <code>JkException</code>, when some tests fail.
     */
    public JkProjectTesting setBreakOnFailures(boolean breakOnFailures) {
        this.breakOnFailures = breakOnFailures;
        return this;
    }

    /**
     * Returns <code>true</code> if {@link #run()} skips the tests when they are up to date.
     * @see #setSkipIfUpToDate(boolean)
     */
    public boolean isSkipIfUpToDate() {
        return skipIfUpToDate;
    }

    /**
     * Sets whether {@link #run()} skips the tests, and their post actions, when they are up to date: the test
     * classpath (class directories by content, jars by size and modification time), the test selection and the
     * test JVM are unchanged since their last successful run, the output folder was not cleaned since, and their
     * report, if any, is still there. Tests reading files
     * outside their classpath may need <code>false</code>, as a change of these files doesn't make them run again.
     */
    public JkProjectTesting setSkipIfUpToDate(boolean skipIfUpToDate) {
        this.skipIfUpToDate = skipIfUpToDate;
        return this;
    }

    /**
     * Returns the folder where the test reports are written.
     */
    public Path getReportDir() {
        return project.getOutputDir().resolve(reportDir);
    }

    /**
     * Sets the folder where the test reports are written, relative to the project output folder.
     */
    public JkProjectTesting setReportDir(String reportDir) {
        this.reportDir = reportDir;
        return this;
    }

    /**
     * Runs the whole test phase, unless tests are skipped: <ul>
     * <li>compiles the production code if needed</li>
     * <li>compiles the test code and processes the test resources</li>
     * <li>executes the tests, unless they are up to date (see {@link #setSkipIfUpToDate(boolean)})</li>
     * <li>runs the post actions</li>
     * </ul>
     */
    public void run() {
        if (skipped) {
            JkLog.info("Tests Skipped");
            return;
        }
        if (!project.compilation.isDone()) {
            this.project.compilation.runIfNeeded();
        }
        this.compilation.run();
        Path fingerprintFile = fingerprintFile();
        if (!skipIfUpToDate) {
            CompilationFingerprint.delete(fingerprintFile);
            executeWithTestProcessor();
            postActions.run();
            return;
        }
        String inputDigest = inputDigest();
        List<String> stored = CompilationFingerprint.read(fingerprintFile);
        if (stored.size() == 2 && stored.get(0).equals(inputDigest) && stored.get(1).equals(outputDigest())) {
            JkLog.info("Tests are up to date: not run again, as their classes, classpath and options are unchanged " +
                    "since their last successful run.");
            return;
        }

        // Deleted first, so a failure or an interruption leaves no fingerprint
        CompilationFingerprint.delete(fingerprintFile);
        JkTestResult result = executeWithTestProcessor();
        postActions.run();
        if (result.getFailures().isEmpty()) {
            CompilationFingerprint.write(fingerprintFile, inputDigest, outputDigest());
        }
    }

    // In the output folder: deleted by a clean, the tests run again, as their classes are compiled again
    private Path fingerprintFile() {
        return project.getOutputDir().resolve("test-fingerprint.txt");
    }

    // What the tests run on: classes and dependencies, selection, and the JVM running them
    private String inputDigest() {
        JkJavaProcess forkingProcess = processor.getForkingProcess();
        return CompilationFingerprint.of()
                .addClasspath("classpath", getTestClasspath())
                .addText("include-patterns", selection.getIncludePatterns())
                .addText("exclude-patterns", selection.getExcludePatterns())
                .addText("include-tags", selection.getIncludeTags())
                .addText("exclude-tags", selection.getExcludeTags())
                .addText("unique-ids", selection.getUniqueIds())
                .addText("fork", forkingProcess == null ? "none" : String.join(" ", forkingProcess.getParams()))
                .addText("fork-count", processor.getForkCount())
                .addText("fork-every", processor.getForkEvery())
                .addText("retry-count", processor.getRetryCount())
                .addText("running-jdk", System.getProperty("java.home"))
                .get();
    }

    // The report, if any: deleted, the tests run again
    private String outputDigest() {
        return CompilationFingerprint.of()
                .addTreeAttributes("report", getReportDir())
                .get();
    }

    /**
     * Same as {@link #run()}, but does nothing if the tests have already been run by this method.
     */
    public void runIfNeeded() {
        if (done) {
            JkLog.verbose("Tests has already been performed. Won't do it again.");
        } else {
            run();
            done = true;
        }
    }

    /**
     * Creates the default test processor of this project, running the tests on the test classpath and
     * writing reports in the report folder.
     */
    public JkTestProcessor createDefaultProcessor() {
        JkTestProcessor result = JkTestProcessor.of(
                () -> project.test.getTestClasspath(),   // cannot use lambda cause testing may not be present
                () -> project.test.compilation.layout.resolveClassDir()   // same
        );
        final Path effectiveReportDir = compilation.layout.getOutputDir().resolve(this.reportDir);
        result
                .setRepoSetSupplier(() -> project.dependencyResolver.getRepos()) // cannot use lambda cause dependencyResolver may not be present
                .setDurationsFile(() -> project.getBaseDir().resolve(JkLocator.JEKA_WORK_PATH)
                        .resolve("test-durations.properties"))
                .engineBehavior
                    .setLegacyReportDir(effectiveReportDir)
                    .setProgressDisplayer(defaultProgressStyle());
        return result;
    }

    private JkTestResult executeWithTestProcessor() {
        setDefaultWorkingDir();
        // The default processor is created before the base folder of the project is set: its report folder is the one of the
        // current directory, shared by all the modules of a build run from its root
        if (defaultReportDir.equals(processor.engineBehavior.getLegacyReportDir())) {
            processor.engineBehavior.setLegacyReportDir(getReportDir());
        }
        JkTestResult result = processor.run(selection);
        if (breakOnFailures) {
            result.assertSuccess();
        }
        return result;
    }

    // As Maven and Gradle, forked tests run in the base folder of the project, unless a working folder is set: the
    // relative paths of the tests resolve against the project, also for a module of a build run from its root
    void setDefaultWorkingDir() {
        JkJavaProcess forkingProcess = processor.getForkingProcess();
        if (forkingProcess != null && forkingProcess.getWorkingDir() == null) {
            forkingProcess.setWorkingDir(project.getBaseDir().toAbsolutePath().normalize());
        }
    }

    private static JkTestProcessor.JkProgressStyle defaultProgressStyle() {
        if (JkLog.isDebug()) {
            return JkTestProcessor.JkProgressStyle.FULL;
        }
        if (!JkLog.isAcceptAnimation()) {
            return JkTestProcessor.JkProgressStyle.STEP;
        }
        return SystemUtils.CONSOLE == null ? JkTestProcessor.JkProgressStyle.STEP :
                JkTestProcessor.JkProgressStyle.BAR;
    }

    private class JkProjectTestCompilation extends JkProjectCompilation {

        public JkProjectTestCompilation() {
            super(JkProjectTesting.this.project);
        }

        @Override
        protected String purpose() {
            return "tests";
        }

        @Override
        protected JkDependencySet baseDependencies() {
            JkDependencySet base = project.pack.runtimeDependencies.get()
                    .merge(project.compilation.dependencies.get()).getResult();
            if (project.isIncludeTextAndLocalDependencies()) {
                base = project.textAndLocalDeps().getTest().and(base);
            }
            return base.withoutDuplicate();
        }

        @Override
        protected JkCompileLayout initialLayout() {
            return super.initialLayout()
                    .setSourceMavenStyle(JkCompileLayout.Concern.TEST)
                    .setStandardOutputDirs(JkCompileLayout.Concern.TEST);
        }

        @Override
        protected JkPathSequence classpath() {
            return super.classpath()
                    .andPrepend(project.compilation.layout.resolveClassDir());
        }
    }

}
