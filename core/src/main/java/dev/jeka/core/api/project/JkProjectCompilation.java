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
import dev.jeka.core.api.depmanagement.JkDependencySetModifier;
import dev.jeka.core.api.file.JkPathSequence;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.file.JkPathTreeSet;
import dev.jeka.core.api.file.JkResourceProcessor;
import dev.jeka.core.api.function.JkRunnables;
import dev.jeka.core.api.java.JkJavaCompileSpec;
import dev.jeka.core.api.java.JkJavaCompilerToolChain;
import dev.jeka.core.api.java.JkJavaVersion;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.internal.utils.PathUtils;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.zip.ZipFile;

/**
 * Handles the compilation phase of a project: source generation, resource processing, dependency resolution
 * and Java compilation. The process can be customized through actions, source generators and compiler options.
 */
public class JkProjectCompilation {

    /**
     * Name of the action of {@link #preCompileActions} processing the resources.
     */
    public static final String RESOURCES_PROCESS_ACTION = "process-resources";

    private static final String MODULE_INFO_FILE = "module-info.java";

    // Those written by JkJavaCompileSpec and compileSpec()
    private static final Set<String> PATH_OPTIONS = Set.of("-d", "-s", "-cp", "-processorpath", "--module-path");

    private static final String PROCESSOR_SERVICE_FILE = "META-INF/services/javax.annotation.processing.Processor";

    /**
     * Name of the action of {@link #compileActions} compiling the Java sources.
     */
    public static final String JAVA_SOURCES_COMPILE_ACTION = "compile-java-sources";

    private final JkProject project;

    /**
     * Actions run after source generation and before compilation. Contains
     * {@link JkProjectCompilation#RESOURCES_PROCESS_ACTION} by default.
     */
    public final JkRunnables preCompileActions;


    /**
     * Actions compiling the sources. Contains {@link #JAVA_SOURCES_COMPILE_ACTION} by default: other
     * languages can add their own compilation action.
     */
    public final JkRunnables compileActions;

    private boolean skipJavaCompilation;

    /**
     * Actions run after compilation. Empty by default.
     */
    public final JkRunnables postCompileActions;

    /**
     * Copies the resources to the class folder, interpolating them if configured to.
     */
    public final JkResourceProcessor resourceProcessor;

    /**
     * The source, resource and output folders of this compilation.
     */
    public final JkCompileLayout layout;

    /**
     * The dependencies of the compilation classpath.
     */
    public final JkDependencySetModifier dependencies = JkDependencySetModifier.of()
            .modify(deps -> baseDependencies());

    /**
     * The dependencies of the annotation processor path.
     */
    public final JkDependencySetModifier procDependencies = JkDependencySetModifier.of()
            .modify(deps -> baseProcessorDependencies());

    private final LinkedList<String> extraJavaCompilerOptions = new LinkedList<>();

    private final List<JkProjectSourceGenerator> sourceGenerators = new LinkedList<>();

    private boolean done;

    private int runCount;

    private boolean skipIfUpToDate = true;

    private boolean incremental;

    private boolean modulePathIfModular = true;

    private boolean debugInfo;

    // Spec computed by the up-to-date check, reused by the compilation of the same run
    private JkJavaCompileSpec runCompileSpec;

    // ABI of the classpath of this spec, once computed
    private ClasspathAbi runClasspathAbi;

    JkProjectCompilation(JkProject project) {
        this.project = project;
        resourceProcessor = JkResourceProcessor.of();
        preCompileActions = JkRunnables.of()
                .setLogTasks(true)
                .setTaskSuffix(taskSuffix())
                .append(RESOURCES_PROCESS_ACTION, this::processResources);
        compileActions = JkRunnables.of()
                .setLogTasks(true)
                .setTaskSuffix(taskSuffix())
                .append(JAVA_SOURCES_COMPILE_ACTION, this::compileJava);
        postCompileActions = JkRunnables.of()
                .setTaskSuffix(taskSuffix())
                .setLogTasks(true);
        layout = initialLayout();
    }

    static JkProjectCompilation ofProd(JkProject project) {
        return new JkProjectCompilation(project);
    }

    /**
     * Applies the specified consumer to this object, and returns this object.
     */
    public JkProjectCompilation apply(Consumer<JkProjectCompilation> consumer) {
        consumer.accept(this);
        return this;
    }

    /**
     * Runs the registered source generators, each in its own folder under the generated source folder.
     */
    public void generateSources() {
        if (!sourceGenerators.isEmpty()) {
            JkLog.startTask("generate-sources");
        }
        for (JkProjectSourceGenerator sourceGenerator : sourceGenerators) {
            Path path = layout.resolveGeneratedSourceDir().resolve(sourceGenerator.getDirName());
            sourceGenerator.generate(this.project, path);
            JkLog.info("Sources generated in " + path);
        }
        if (!sourceGenerators.isEmpty()) {
            JkLog.endTask();
        }
    }

    /**
     * Runs the whole compilation phase: source generation, pre-compile, compile and post-compile actions.
     * Java compilation is skipped when the classes are up to date.
     * @see #setSkipIfUpToDate(boolean)
     */
    public void run() {
        // Not when resolving the classpath: this is also done to display information
        JkProject.updateLocalProjects(dependencies.get());
        JkProject.updateLocalProjects(procDependencies.get());
        if (!isUpToDateCheckApplicable()) {
            fullRun();
            return;
        }
        if (!hasOnlyDefaultPreCompileActions()) {
            runWithCustomPreCompileActions();
            return;
        }
        generateSources();
        Path fingerprintFile = fingerprintFile();
        try {
            runCompileSpec = compileSpec();
            String inputDigest = inputDigest(runCompileSpec);
            List<String> stored = CompilationFingerprint.read(fingerprintFile);
            String abiDigest = abiDigest(runCompileSpec, stored, inputDigest, "");
            boolean upToDate = isUnchanged(stored, inputDigest, abiDigest)
                    && stored.get(1).equals(outputDigest(layout.resolveClassDir()))
                    && JkPathTree.of(layout.resolveClassDir()).containFiles();

            // Deleted first, so a failure leaves no fingerprint
            CompilationFingerprint.delete(fingerprintFile);
            if (upToDate) {
                // Resources are processed again, as interpolated values are not part of the fingerprint.
                preCompileActions.run();
                logNothingToCompile();
            } else {
                compileWhatChanged();
            }
            CompilationFingerprint.write(fingerprintFile, inputDigest, outputDigest(layout.resolveClassDir()), abiDigest);
        } finally {
            runCompileSpec = null;
            runClasspathAbi = null;
        }
        markDone();
    }

    // What the added actions read is unknown, so they always run, in an empty class dir as for a full compilation.
    // Then, everything the compiler reads is known: if it is the same as for the previous compilation, the previous
    // class dir, set aside meanwhile, is put back. It holds what a compilation would give, without the files that
    // the actions no longer write.
    private void runWithCustomPreCompileActions() {
        Path classDir = layout.resolveClassDir();
        Path previousClassDir = classDir.resolveSibling(classDir.getFileName() + "-previous");
        Path fingerprintFile = fingerprintFile();
        List<String> stored = CompilationFingerprint.read(fingerprintFile);

        // Deleted first, so a failure leaves no fingerprint
        CompilationFingerprint.delete(fingerprintFile);
        PathUtils.deleteIfExists(incrementalStateFile());
        generateSources();
        JkPathTree.of(previousClassDir).deleteRoot();   // left by an interrupted build
        try {
            boolean setAside = stored.size() >= 2 && moveDir(classDir, previousClassDir);
            if (setAside) {
                JkPathTree.of(classDir).createIfNotExists();
            } else {
                JkPathTree.of(classDir).deleteContent();
            }
            preCompileActions.run();

            // Computed before compiling: a source modified while the compiler runs is compiled by the next build
            runCompileSpec = compileSpec();
            String writtenByActions = JkPathTree.of(classDir).checksum("SHA-256");
            String inputDigest = CompilationFingerprint.of()
                    .addText("inputs", inputDigest(runCompileSpec))
                    .addText("written-by-actions", writtenByActions)
                    .get();
            String abiDigest = abiDigest(runCompileSpec, stored, inputDigest, writtenByActions);

            // An action may have added compile or post-compile actions, which may change the classes
            boolean checkApplicable = isUpToDateCheckApplicable();
            boolean upToDate = checkApplicable
                    && setAside
                    && isUnchanged(stored, inputDigest, abiDigest)
                    && stored.get(1).equals(outputDigest(previousClassDir))
                    && JkPathTree.of(previousClassDir).containFiles();
            if (upToDate) {
                JkPathTree.of(classDir).deleteRoot();
                upToDate = moveDir(previousClassDir, classDir);
                if (!upToDate) {
                    JkPathTree.of(classDir).createIfNotExists();
                    preCompileActions.run();
                }
            }
            if (upToDate) {
                logNothingToCompile();
            } else {
                compileActions.run();
                postCompileActions.run();
            }
            if (checkApplicable) {
                CompilationFingerprint.write(fingerprintFile, inputDigest, outputDigest(classDir), abiDigest);
            }
        } finally {
            runCompileSpec = null;
            runClasspathAbi = null;
            JkPathTree.of(previousClassDir).deleteRoot();
        }
        markDone();
    }

    // Returns false if the directory can't be moved, e.g. when another process uses it on Windows
    private static boolean moveDir(Path dir, Path target) {
        if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) {
            return false;
        }
        try {
            Files.move(dir, target);
            return true;
        } catch (IOException e) {
            JkLog.verbose("Cannot move %s to %s: %s", dir, target, e);
            return false;
        }
    }

    private void logNothingToCompile() {
        JkLog.startTask(JAVA_SOURCES_COMPILE_ACTION + taskSuffix());
        JkLog.info("Nothing to compile: classes are up to date.");
        JkLog.endTask();
    }

    private void fullRun() {
        CompilationFingerprint.delete(fingerprintFile());
        PathUtils.deleteIfExists(incrementalStateFile());
        generateSources();
        cleanAndCompile();
        markDone();
    }

    // Compiles only the sources affected by the changes when it is possible, otherwise all of them
    private void compileWhatChanged() {
        JkJavaCompileSpec fullSpec = runCompileSpec;
        if (!isIncrementalApplicable(fullSpec)) {
            PathUtils.deleteIfExists(incrementalStateFile());
            cleanAndCompile();
            return;
        }
        String environment = inputFingerprint(fullSpec, false)
                .addText("classpath", classpathAbi(fullSpec).structureDigest())
                .get();
        IncrementalJavaCompilation compilation =
                new IncrementalJavaCompilation(incrementalStateFile(), fullSpec, environment, classpathAbi(fullSpec));
        Map<Path, String> checksums = compilation.checksums();
        Optional<Set<Path>> toCompile = compilation.findSourcesToCompile();
        if (toCompile.isPresent()) {
            runCompileSpec = compilation.prepare(toCompile.get());
            preCompileActions.run();
            if (!toCompile.get().isEmpty()) {
                compileActions.run();
            }
            runCompileSpec = fullSpec;
            if (compilation.complete(toCompile.get(), checksums)) {
                return;
            }
        }
        compilation.deleteState();
        cleanAndCompile();
        compilation.completeFull(checksums);
    }

    private boolean isIncrementalApplicable(JkJavaCompileSpec compileSpec) {
        Path classDir = layout.resolveClassDir();
        return incremental
                && !skipJavaCompilation
                && !isModular()
                && !readsMoreThanAbi(compileSpec)
                && !declaresProcessor(classDir)  // these classes will be in the classpath
                && IncrementalJavaCompilation.isApplicable(compileSpec)
                && !JkPathTree.of(classDir).andMatching("**/*.java", "*.java").containFiles();
    }

    private Path incrementalStateFile() {
        return project.getBaseDir().resolve(JkLocator.JEKA_WORK_PATH)
                .resolve("compile-incremental-" + purpose() + ".txt");
    }

    private void cleanAndCompile() {
        // Classes and resources of deleted sources must not end up in the jars
        JkPathTree.of(layout.resolveClassDir()).deleteContent();
        preCompileActions.run();
        compileActions.run();
        postCompileActions.run();
    }

    private void markDone() {
        done = true;
        runCount++;
    }

    int getRunCount() {
        return runCount;
    }

    /**
     * Same as {@link #run()}, but does nothing if the compilation has already been run.
     */
    public void runIfNeeded() {
        if (done) {
            JkLog.debug(JAVA_SOURCES_COMPILE_ACTION + " already done. Won't perform again.");
        } else {
            run();
        }
    }

    /**
     * Returns <code>true</code> if {@link #run()} skips Java compilation when nothing changed since the previous one.
     * @see #setSkipIfUpToDate(boolean)
     */
    public boolean isSkipIfUpToDate() {
        return skipIfUpToDate;
    }

    /**
     * Sets whether {@link #run()} skips Java compilation when nothing changed since the previous one: the
     * sources, resources, classpath, processor path, compiler options, Java version and compiled classes.
     * When something changed, all sources are compiled again.
     * <p>
     * The class directories of the classpath, and the jars of the other projects of the build, count for what the compiler sees of them: a change in the body of a
     * production method doesn't compile the tests again. They count for their whole content with annotation processors,
     * compiler plugins, or a compiler set explicitly.
     * <p>
     * Actions added to {@link #preCompileActions} run on each build, in an empty class directory, as their inputs
     * are unknown. Java compilation is then skipped if they changed nothing for the compiler: neither the items
     * above, nor the files written in the class directory before the compilation.
     * <p>
     * The check does not apply when {@link #compileActions} are not the default ones, or when there are
     * {@link #postCompileActions}, as these actions may change the classes. Default is <code>true</code>.
     */
    public JkProjectCompilation setSkipIfUpToDate(boolean skipIfUpToDate) {
        this.skipIfUpToDate = skipIfUpToDate;
        return this;
    }

    /**
     * Returns <code>true</code> if only the sources affected by a change are compiled.
     * @see #setIncremental(boolean)
     */
    public boolean isIncremental() {
        return incremental;
    }

    /**
     * Sets whether a change in some sources compiles only these sources, and the ones depending on them, directly or not.
     * The up-to-date check must be on (see {@link #setSkipIfUpToDate(boolean)}). Default is <code>false</code>, as this is
     * experimental.
     * <p>
     * The sources using a class of a directory of the classpath, as the tests do with the production ones, are compiled when
     * its signatures changed.
     * <p>
     * Everything is compiled when more than half of the sources are affected, when a source is added or deleted, when
     * something else than the sources changed, and after a failure. So it is with annotation processors, compiler
     * plugins, a compiler set explicitly, a <code>module-info.java</code>, actions added to {@link #preCompileActions},
     * {@link #compileActions} or {@link #postCompileActions}, or compiler options which are not known to be compatible.
     * <p>
     * The warnings of the compiler are only those of the compiled sources.
     */
    public JkProjectCompilation setIncremental(boolean incremental) {
        this.incremental = incremental;
        return this;
    }

    /**
     * Returns whether the dependencies are passed to javac on the module path when the sources are modular.
     *
     * @see #setModulePathIfModular(boolean)
     */
    public boolean isModulePathIfModular() {
        return modulePathIfModular;
    }

    /**
     * Sets whether the dependencies are passed to javac on the module path (<code>--module-path</code>) instead
     * of the classpath when a source folder holds a <code>module-info.java</code> at its root, as Maven and Gradle
     * do. Otherwise, javac doesn't find the modules required by <code>module-info.java</code>. Then, the
     * dependencies are the annotation processor path too, unless one is set, as javac no longer looks for
     * processors in the classpath. Default is <code>true</code>.
     */
    public JkProjectCompilation setModulePathIfModular(boolean modulePathIfModular) {
        this.modulePathIfModular = modulePathIfModular;
        return this;
    }

    /**
     * Returns whether <code>-g</code> is passed to javac.
     *
     * @see #setDebugInfo(boolean)
     */
    public boolean isDebugInfo() {
        return debugInfo;
    }

    /**
     * Sets whether <code>-g</code> is passed to javac, so that class files hold all debugging information,
     * local variables included, as Maven and Gradle do. It is not passed when the compiler options already
     * hold a <code>-g</code> variant (<code>-g:none</code>, <code>-g:lines</code>...). Otherwise, javac uses
     * its default, <code>-g:source,lines</code>. Default is <code>false</code>, but <code>ProjectKBean</code>
     * sets it to <code>true</code>.
     */
    public JkProjectCompilation setDebugInfo(boolean debugInfo) {
        this.debugInfo = debugInfo;
        return this;
    }

    /**
     * Returns <code>true</code> if a source folder holds a <code>module-info.java</code> at its root.
     */
    public boolean isModular() {
        JkPathTreeSet sources = layout.resolveSources().and(getGeneratedSourceDirs().toArray(new Path[0]));
        return sources.toList().stream()
                .anyMatch(tree -> Files.isRegularFile(tree.getRoot().resolve(MODULE_INFO_FILE)));
    }

    /**
     * Sets whether the Java compilation action is skipped, for projects without Java sources.
     * The action stays in {@link #compileActions} and does nothing while skipped.
     */
    public JkProjectCompilation setSkipJavaCompilation(boolean skip) {
        this.skipJavaCompilation = skip;
        return this;
    }

    /**
     * Returns <code>true</code> if the Java compilation action is skipped.
     */
    public boolean isSkipJavaCompilation() {
        return skipJavaCompilation;
    }


    /**
     * Returns the extra options passed to the Java compiler.
     */
    public List<String> getExtraJavaCompilerOptions() {
        return Collections.unmodifiableList(extraJavaCompilerOptions);
    }

    /**
     * Adds options passed to the Java compiler.
     */
    public JkProjectCompilation addJavaCompilerOptions(String ... options) {
        this.extraJavaCompilerOptions.addAll(Arrays.asList(options));
        return this;
    }


    /**
     * Resolves the compile dependencies and returns their files.
     */
    public List<Path> resolveDependenciesAsFiles() {
        return project.dependencyResolver.resolveFiles(this.purpose(), dependencies.get());
    }

    /**
     * Resolves the annotation processor dependencies and returns their files.
     */
    public List<Path> resolveProcessorPathAsFiles() {
        return project.dependencyResolver.resolveFiles("processor", procDependencies.get());
    }

    /**
     * Adds a source generator, run before compilation.
     */
    public JkProjectCompilation addSourceGenerator(JkProjectSourceGenerator sourceGenerator) {
        this.sourceGenerators.add(sourceGenerator);
        return this;
    }

    /**
     * Adds a source generator, run before compilation.
     *
     * @param generatorName the name of the generator, also used as the name of its output folder
     * @param generator generates the sources, taking the project and the folder where to generate them
     */
    public JkProjectCompilation addSourceGenerator(String generatorName, BiConsumer<JkProject, Path> generator) {
        return addSourceGenerator(new JkProjectSourceGenerator() {

            @Override
            public String getDirName() {
                return generatorName;
            }

            @Override
            public void generate(JkProject project, Path generatedSourceDir) {
                generator.accept(project, generatedSourceDir);
            }

        });
    }

    /**
     * Adds a source generator, run before compilation.
     *
     * @param generatorName the name of the generator, also used as the name of its output folder
     * @param generator generates the sources, taking the folder where to generate them
     */
    public JkProjectCompilation addSourceGenerator(String generatorName, Consumer<Path> generator) {
        return addSourceGenerator(generatorName, (unusedProject, generatedSourceDir)
                -> generator.accept(generatedSourceDir));
    }

    /**
     * Returns <code>true</code> if the compilation has already been run.
     */
    public boolean isDone() {
        return done;
    }

    /**
     * Returns the output folders of the registered source generators.
     */
    public List<Path> getGeneratedSourceDirs() {
        return sourceGenerators.stream()
                .map(sourceGenerator ->
                        layout.resolveGeneratedSourceDir().resolve(sourceGenerator.getDirName()))
                .collect(Collectors.toList());
    }


    boolean isCompilationForked() {
        return project.compilerToolChain.isCompilationForked(project.getJvmTargetVersion(), compileSpec());
    }

    private void processResources() {
        this.resourceProcessor.generate(layout.resolveResources(), layout.resolveClassDir());
    }

    private void compileJava() {
        if (skipJavaCompilation) {
            JkLog.verbose("Java compilation skipped.");
            return;
        }
        warnIfKotlinSourcesIgnored();
        PathUtils.createDirectories(getGeneratedSourcesForAnnoProcessors());
        JkJavaVersion javaVersion = project.getJvmTargetVersion() == null ? JkJavaVersion.ofCurrent()
                : project.getJvmTargetVersion();
        JkJavaCompileSpec compileSpec = runCompileSpec != null ? runCompileSpec : compileSpec();
        JkJavaCompilerToolChain.Status status = project.compilerToolChain.compile(javaVersion, compileSpec);
        if (status == JkJavaCompilerToolChain.Status.SUCCESS) {
            int count = compileSpec.getSources().count(Integer.MAX_VALUE, false);
            JkLog.info("%s Java source files compiled successfully.", count);  // must log something otherwise next task will indent badly
        }
        if (status == JkJavaCompilerToolChain.Status.FAILED) {
            throw new IllegalStateException("Compilation of Java sources failed.");
        }
    }

    // The 'kotlin' plugin compiles them in a pre-compile action: without any, nothing does.
    private void warnIfKotlinSourcesIgnored() {
        Path kotlinDir = project.getBaseDir().resolve("src").resolve("production".equals(purpose()) ? "main" : "test").resolve("kotlin");
        if (hasOnlyDefaultPreCompileActions() && Files.isDirectory(kotlinDir)
                && JkPathTree.of(kotlinDir).andMatching("**/*.kt", "*.kt").containFiles()) {
            JkLog.warn("The Kotlin sources of %s are not compiled. Add 'dev.jeka:kotlin-plugin' to 'jeka.classpath', "
                    + "and '@kotlin=on' to jeka.properties.", project.getBaseDir().relativize(kotlinDir));
        }
    }

    private boolean isUpToDateCheckApplicable() {
        return skipIfUpToDate
                && compileActions.getRunnableNames().equals(List.of(JAVA_SOURCES_COMPILE_ACTION))
                && postCompileActions.getSize() == 0;
    }

    private boolean hasOnlyDefaultPreCompileActions() {
        return preCompileActions.getRunnableNames().equals(List.of(RESOURCES_PROCESS_ACTION));
    }

    private Path fingerprintFile() {
        return project.getBaseDir().resolve(JkLocator.JEKA_WORK_PATH)
                .resolve("compile-fingerprint-" + purpose() + ".txt");
    }

    private static boolean isUnchanged(List<String> stored, String inputDigest, String abiDigest) {
        return stored.size() >= 2 && (stored.get(0).equals(inputDigest)
                || !abiDigest.isEmpty() && stored.size() == 3 && stored.get(2).equals(abiDigest));
    }

    // Same as the input digest, with the ABI of the classes of the classpath instead of their content: a change in the
    // body of a production method doesn't compile the tests again. Empty when the compilation may read more than that.
    // It is computed only when something changed.
    private String abiDigest(JkJavaCompileSpec compileSpec, List<String> stored, String inputDigest,
                             String writtenByActions) {
        if (stored.size() == 3 && stored.get(0).equals(inputDigest)) {
            return stored.get(2);
        }
        // Without class directory nor jar of another project, as for the production sources of most projects, it says nothing
        // more
        boolean hasProjectClasses = compileSpec.getClasspath().and(compileSpec.getModulePath()).toList().stream()
                .anyMatch(Files::isDirectory)
                || !JkProject.localProjectArtifacts(dependencies.get()).isEmpty();
        if (!hasProjectClasses || readsMoreThanAbi(compileSpec)) {
            return "";
        }
        return inputFingerprint(compileSpec, true)
                .addText("written-by-actions", writtenByActions)
                .addText("classpath", classpathAbi(compileSpec).digest())
                .get();
    }

    private ClasspathAbi classpathAbi(JkJavaCompileSpec compileSpec) {
        if (runClasspathAbi == null) {
            runClasspathAbi = ClasspathAbi.read(compileSpec.getClasspath(), compileSpec.getModulePath(),
                    JkProject.localProjectArtifacts(dependencies.get()));
        }
        return runClasspathAbi;
    }

    // Annotation processors and compiler plugins can see private members, and a custom compiler anything
    private boolean readsMoreThanAbi(JkJavaCompileSpec compileSpec) {
        List<String> options = compileSpec.getOptions();
        if (project.compilerToolChain.isToolOrProcessSpecified() || options.stream().anyMatch(option ->
                option.startsWith("-Xplugin") || option.startsWith("-J") || option.startsWith("@"))) {
            return true;
        }
        if (options.contains("-proc:none")) {
            return false;
        }
        return options.stream().anyMatch(option -> option.startsWith("-processor") || option.startsWith("--processor"))
                || compileSpec.getClasspath().toList().stream().anyMatch(JkProjectCompilation::declaresProcessor);
    }

    private static boolean declaresProcessor(Path classpathEntry) {
        if (Files.isDirectory(classpathEntry)) {
            return Files.exists(classpathEntry.resolve(PROCESSOR_SERVICE_FILE));
        }
        if (!Files.isRegularFile(classpathEntry)) {
            return false;
        }
        try (ZipFile jar = new ZipFile(classpathEntry.toFile())) {
            return jar.getEntry(PROCESSOR_SERVICE_FILE) != null;
        } catch (IOException e) {
            return true;  // can't tell
        }
    }

    private String inputDigest(JkJavaCompileSpec compileSpec) {
        return inputFingerprint(compileSpec, true)
                .addClasspath("classpath", compileSpec.getClasspath())
                .addClasspath("module-path", compileSpec.getModulePath())
                .get();
    }

    // All the inputs but the classpath and the module path
    private CompilationFingerprint inputFingerprint(JkJavaCompileSpec compileSpec, boolean withSources) {
        JkJavaVersion javaVersion = project.getJvmTargetVersion() == null ? JkJavaVersion.ofCurrent()
                : project.getJvmTargetVersion();
        List<String> options = compileSpec.getOptions().stream()
                .filter(option -> !"-verbose".equals(option))   // added in debug mode only
                .collect(Collectors.toList());
        return CompilationFingerprint.of()
                .addText("class-dir", layout.resolveClassDir().toAbsolutePath().normalize())
                .addText("java-version", javaVersion)
                .addText("java-distrib", project.compilerToolChain.getJavaDistrib())
                .addText("forked", project.compilerToolChain.isCompilationForked(javaVersion, compileSpec))
                .addText("running-jdk", System.getProperty("java.home"))
                .addText("options", String.join(" ", withAbsolutePaths(options)))
                .addText("skip-java-compilation", skipJavaCompilation)
                .addTreeContents("sources", withSources ? compileSpec.getSources() : JkPathTreeSet.of())
                .addTreeContents("resources", layout.resolveResources())
                .addClasspath("processor-path", compileSpec.getProcessorPath());
    }

    // The paths are relative to the current directory: those of a module differ from the root of the build and from the module
    private static List<String> withAbsolutePaths(List<String> options) {
        List<String> result = new ArrayList<>(options);
        for (int i = 1; i < result.size(); i++) {
            if (PATH_OPTIONS.contains(result.get(i - 1))) {
                result.set(i, Arrays.stream(result.get(i).split(File.pathSeparator))
                        .map(path -> path.isEmpty() ? path : Path.of(path).toAbsolutePath().normalize().toString())
                        .collect(Collectors.joining(File.pathSeparator)));
            }
        }
        return result;
    }

    private static String outputDigest(Path classDir) {
        return CompilationFingerprint.of()
                .addTreeAttributes("classes", classDir)
                .get();
    }

    private JkJavaCompileSpec compileSpec() {
        JkPathSequence classpath = classpath();
        JkPathSequence processorPath = processorPath();
        JkJavaCompileSpec compileSpec = JkJavaCompileSpec.of().setEncoding(project.getSourceEncoding());
        if (modulePathIfModular && isModular()) {
            compileSpec.setModulePath(classpath)

                    // Without classpath, javac looks for annotation processors in the processor path only
                    .setProcessorPath(processorPath.toList().isEmpty() ? classpath : processorPath);
        } else {
            compileSpec.setClasspath(classpath).setProcessorPath(processorPath);
            addClassesOfPreCompileActions(compileSpec, classpath, processorPath);
        }
        compileSpec
            .setSources(layout.resolveSources().and(getGeneratedSourceDirs().toArray(new Path[0])))
            .addOptions(extraJavaCompilerOptions)
            .addOptions(debugInfoOptions())
            .addOptions("-s", getGeneratedSourcesForAnnoProcessors().toString())
            .setOutputDir(layout.resolveClassDir());
        if (JkLog.isDebug()) {
            compileSpec.addOptions("-verbose");
        }
        return compileSpec;
    }

    // Pre-compile actions may write classes in the class dir, as the 'kotlin' plugin does: Java sources can use them.
    // With only the default action, the classes found here are those of the previous compilation. With the module path,
    // javac already looks in its output dir.
    private void addClassesOfPreCompileActions(JkJavaCompileSpec compileSpec, JkPathSequence classpath,
                                               JkPathSequence processorPath) {
        Path classDir = layout.resolveClassDir().toAbsolutePath().normalize();
        if (hasOnlyDefaultPreCompileActions()
                || !JkPathTree.of(classDir).andMatching("**/*.class", "*.class").containFiles()) {
            return;
        }
        compileSpec.setClasspath(classpath.andPrepend(List.of(classDir)));

        // Without processor path, javac looks for processors in the classpath: it would find the one that this
        // project declares, before compiling it.
        boolean declaresProcessor = Files.exists(
                classDir.resolve(PROCESSOR_SERVICE_FILE));
        if (declaresProcessor && processorPath.toList().isEmpty()) {
            compileSpec.setProcessorPath(classpath.toList().isEmpty()
                    ? List.of(getGeneratedSourcesForAnnoProcessors()) : classpath);
        }
    }

    private List<String> debugInfoOptions() {
        boolean gSpecified = extraJavaCompilerOptions.stream()
                .anyMatch(option -> option.equals("-g") || option.startsWith("-g:"));
        return debugInfo && !gSpecified ? List.of("-g") : List.of();
    }

    private Path getGeneratedSourcesForAnnoProcessors() {
        return project.getOutputDir().resolve(JkCompileLayout.GENERATED_SOURCE_PATH
                + "/annotation-processors");
    }

    // -------- methods to override for test compilation

    /**
     * Returns the initial layout of this compilation. Overridden for test compilation.
     */
    protected JkCompileLayout initialLayout() {
        return JkCompileLayout.of()
                .setBaseDirSupplier(project::getBaseDir)
                .setOutputDirSupplier(project::getOutputDir);
    }

    /**
     * Returns the compilation classpath.
     */
    protected JkPathSequence classpath() {
        return JkPathSequence.of(resolveDependenciesAsFiles());
    }

    /**
     * Returns the annotation processor path.
     */
    protected JkPathSequence processorPath() {
        return JkPathSequence.of(resolveProcessorPathAsFiles());
    }

    /**
     * Returns the dependencies before modification by {@link #dependencies}: those of <i>jeka.project.deps</i>
     * and of the local <i>libs</i> folders, if included.
     */
    protected JkDependencySet baseDependencies() {
        if (project.isIncludeTextAndLocalDependencies()) {
            return project.textAndLocalDeps().getCompile();
        }
        return JkDependencySet.of();
    }

    private JkDependencySet baseProcessorDependencies() {
        if (project.isIncludeTextAndLocalDependencies()) {
            return project.textAndLocalDeps().getProcessor();
        }
        return JkDependencySet.of();
    }

    /**
     * Returns the purpose of this compilation, as displayed in logs: <i>production</i> or <i>tests</i>.
     */
    protected String purpose() {
        return "production";
    }

    private String taskSuffix() {
        return "production".equals(this.purpose()) ? "" : " (" + this.purpose() + ")"
                + project.relativeLocationLabel();
    }

}
