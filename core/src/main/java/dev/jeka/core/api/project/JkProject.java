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
import dev.jeka.core.internal.depmanagement.IdeDependencies;
import dev.jeka.core.internal.project.DependenciesTxt;
import dev.jeka.core.api.depmanagement.*;
import dev.jeka.core.api.depmanagement.artifact.JkArtifactLocator;
import dev.jeka.core.api.depmanagement.publication.JkMavenPublication;
import dev.jeka.core.api.depmanagement.resolution.JkDependencyResolver;
import dev.jeka.core.api.depmanagement.resolution.JkResolveResult;
import dev.jeka.core.api.depmanagement.resolution.JkResolvedDependencyNode;
import dev.jeka.core.api.file.JkPathSequence;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.function.JkConsumers;
import dev.jeka.core.api.function.JkRunnables;
import dev.jeka.core.api.java.*;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.system.JkProperties;
import dev.jeka.core.api.testing.JkTestProcessor;
import dev.jeka.core.api.testing.JkTestSelection;
import dev.jeka.core.internal.text.TwoColumnsText;
import dev.jeka.core.internal.utils.AssertUtils;
import dev.jeka.core.api.java.JkJdkCache;
import dev.jeka.core.internal.utils.PathUtils;
import dev.jeka.core.api.system.JkException;

import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * The model of a Java project for building purpose. It has the same purpose and scope as the Maven <i>POM</i>, but
 * it also holds methods to actually perform builds.<br/>
 * A complete overview is available <a href="https://jeka-dev.github.io/jeka/reference/api-project/">here</a>.
 * <p>
 * A <code>JkProject</code> consists of 3 main parts: <ul>
 *    <li>{@link JkProjectCompilation}: generates and compiles production sources</li>
 *    <li>{@link JkProjectTesting}: compiles test sources and runs tests</li>
 *    <li>{@link JkProjectPackaging}: creates javadoc, source and binary jars</li>
 * </ul>
 * Publication to Maven repositories is handled by {@link JkMavenPublication}, outside of this class.
 * <p>
 * The <code>project.pack.run()</code> method generates the artifacts locally (or performs other actions, such as
 * building a Docker image). By default, it generates a regular binary jar, but this can be customized. It does
 * not run tests.
 * <p>
 * The following represents a tree of the JkProject API.
 * <pre><code>
 * project
 * +- baseDir, outputDir, jvmTargetVersion, sourceEncoding, moduleId, version, duplicateConflictStrategy (getters and setters)
 * +- artifactLocator (defines where artifact files are created)
 * +- compilerToolChain
 * +- dependencyResolver
 * +- compilation  (produces binary files from production sources)
 * |  +- layout (location of source and resource files)
 * |  +- dependencies   (compile dependencies)
 * |  +- procDependencies  (annotation-processor dependencies, passed as -processorpath)
 * |  +- resourceProcessor
 * |  +- preCompileActions (including resource processing)
 * |  +- compileActions (including Java compilation. Compilation for other languages can be added here)
 * |  +- postCompileActions
 * |  +- methods : addSourceGenerator(), addJavaCompilerOptions(), generateSources(), resolveDependenciesAsFiles(), run()
 * +- test
 * |  +- compilation (same as above, for test sources)
 * |  +- processor
 * |  |  +- preActions
 * |  |  +- postActions
 * |  |  +- engineBehavior (progress display, JUnit platform launcher configuration)
 * |  |  +- methods : setForkingProcess()
 * |  +- selection (include/exclude patterns and tags)
 * |  +- postActions
 * |  +- methods : setSkipped(), setBreakOnFailures(), run()
 * +- pack (produces binary, fat, sources and javadoc JARs)
 * |  +- actions
 * |  +- runtimeDependencies
 * |  +- javadocProcessor
 * |  +- manifestCustomizer
 * |  +- methods : createBinJar(), createFatJar(), createSourceJar(), createJavadocJar(), customizeFatJarContent(),
 * |               resolveRuntimeDependencies(), run()
 * +- qualityCheck
 * |  +- methods : add(), run()
 * +- e2eTest
 * |  +- methods : add(), run()
 * +- flatFacade
 * +- methods : clean(), fullBuild(), toDependency(), asBuildable(), getInfo(), displayDependencyTree()
 * </code></pre>
 * <p>
 * Mutable: a build-structure object, configured in place with its <code>set…</code> and <code>add…</code> methods,
 * which return this object (see {@linkplain dev.jeka.core.api the rule of the API}).
 */
public final class JkProject implements JkIdeSupportSupplier, JkBuildable.Supplier {

    private static final String RUNTIME_SCOPE = "runtime";
    private static final String COMPILE_SCOPE = "compile";
    private static final String PROCESSOR_SCOPE = "processor";

    /**
     * Whether runtime dependencies are added to the classpath when running the main jar.
     */
    public enum RuntimeDeps {

        INCLUDE, EXCLUDE;

        /**
         * Returns {@link #INCLUDE} if <code>include</code> is <code>true</code>, {@link #EXCLUDE} otherwise.
         */
        public static RuntimeDeps of(boolean include) {
            return include ? INCLUDE : EXCLUDE;
        }
    }

    /**
     * Name of the file, in the base folder, declaring the project dependencies.
     *
     * @see DependenciesTxt
     */
    public static final String PROJECT_DEPENDENCIES_FILE = "jeka.project.deps";

    // Replaced by PROJECT_DEPENDENCIES_FILE: still detected, to fail with a clear message
    private static final String LEGACY_DEPENDENCIES_FILE = "dependencies.txt";

    /**
     * Name of the folder, in the base folder, holding local dependency jars, in one sub-folder per scope.
     */
    public static final String PROJECT_LIBS_DIR = "libs";

    private static final String DEFAULT_ENCODING = "UTF-8";

    /**
     * Provides the conventional paths where artifact files are generated.
     */
    public final JkArtifactLocator artifactLocator;

    /**
     * Resolves the dependencies. Uses Maven Central by default.
     */
    public final JkDependencyResolver dependencyResolver;

    /**
     * The tool compiling both production and test Java sources.
     */
    public final JkJavaCompilerToolChain compilerToolChain;

    /**
     * Generates and compiles the production sources.
     */
    public final JkProjectCompilation compilation;

    /**
     * Creates the binary, fat, javadoc and source jars.
     * It also defines the runtime dependencies of this project.
     */
    public final JkProjectPackaging pack;

    /**
     * Compiles and runs the tests.
     */
    public final JkProjectTesting test;

    /**
     * Runs the end-to-end tests: a container where end-to-end tests are registered, to run them in a later
     * phase.
     */
    public final JkProjectE2eTest e2eTest = new JkProjectE2eTest();

    /**
     * Runs the quality checkers: a container where quality checkers are registered, to run them in a later
     * phase.
     */
    public final JkRunnableContainer qualityCheck = new JkRunnableContainer("check-quality");

    /**
     * Customizers of the {@link JkIdeSupport} used for configuring IDEs. Append to it: each customizer adds to the
     * changes of the previous ones.
     */
    public final JkConsumers<JkIdeSupport> ideSupportCustomizer = JkConsumers.of();

    /**
     * Defines extra actions to execute when {@link JkProject#clean()} is invoked.
     */
    public final JkRunnables cleanExtraActions = JkRunnables.of();

    /**
     * Customizes the Java options used to run the application (main method or jar).
     *
     * @see #getRunJavaOptions()
     */
    public final JkConsumers<List<String>> runJavaOptionCustomizer = JkConsumers.of();

    /**
     * The JPMS module path and modules added to run the application.
     */
    public final JpmsModules jpmsModules = new JpmsModules();

    /**
     * Convenient facade for configuring the project.
     */
    public final JkProjectFlatFacade flatFacade;

    private Path baseDir = Paths.get("");

    private String outputDir = JkLocator.OUTPUT_PATH;

    private JkJavaVersion jvmTargetVersion;

    private String sourceEncoding = DEFAULT_ENCODING;

    private JkModuleId moduleId;

    private JkVersion version;

    private Supplier<JkVersion> versionSupplier = () -> null;

    private JkCoordinate.ConflictStrategy duplicateConflictStrategy = JkCoordinate.ConflictStrategy.FAIL;

    private boolean includeTextAndLocalDependencies = true;

    private LocalAndTxtDependencies cachedTextAndLocalDeps;

    private URL dependencyTxtUrl;

    private final Function<Path, JkProject> projectResolver;

    private final Map<String, String> properties;



    private JkProject(Function<Path, JkProject> projectResolver, Map<String, String> properties) {
        artifactLocator = artifactLocator();
        compilerToolChain = JkJavaCompilerToolChain.of();
        compilation = JkProjectCompilation.ofProd(this);
        test = new JkProjectTesting(this);
        pack = new JkProjectPackaging(this);
        dependencyResolver = JkDependencyResolver.of(JkRepo.ofMavenCentral())
                .setUseInMemoryCache(true);
        flatFacade = new JkProjectFlatFacade(this);
        this.projectResolver = projectResolver;
        this.properties = properties;
    }

    /**
     * Creates a project having the current working directory as base folder.
     *
     * @param projectPathMapper Returns the project located in a given folder, to resolve the project dependencies
     *                          declared by path in <i>jeka.project.deps</i>.
     * @param properties Values used to interpolate <code>${...}</code> expressions of <i>jeka.project.deps</i>.
     */
    public static JkProject of(Function<Path, JkProject> projectPathMapper, Map<String, String> properties) {
        return new JkProject(projectPathMapper, properties);
    }

    /**
     * Creates a project having the current working directory as base folder.
     */
    public static JkProject of() {
        return new JkProject(path -> null, JkProperties.ofSysPropsThenEnv().getAll());
    }

    /**
     * Applies the specified configuration consumer to this project.
     */
    public JkProject apply(Consumer<JkProject> projectConsumer) {
        projectConsumer.accept(this);
        return this;
    }

    // ---------------------------- Getters / setters --------------------------------------------

    /**
     * Returns the base folder, against which the relative paths of this project (source folders...) are resolved.
     */
    public Path getBaseDir() {
        return this.baseDir;
    }

    /**
     * Sets the base folder of this project. It is stored relative to the working directory, when possible.
     *
     * @see #getBaseDir()
     */
    public JkProject setBaseDir(Path baseDir) {
        this.baseDir = PathUtils.relativizeFromWorkingDir(baseDir);
        return this;
    }
    
    /**
     * Returns the folder where build files are generated.
     */
    public Path getOutputDir() {
        return baseDir.resolve(outputDir);
    }

    /**
     * Sets the output folder, relative to the base folder. Initial value is <i>jeka-output</i>.
     */
    public JkProject setOutputDir(String relativePath) {
        this.outputDir = relativePath;
        return this;
    }

    /**
     * Returns the JVM version targeted by the compiled bytecode, or <code>null</code> if not set: the version
     * of the JDK running JeKa is then used.
     */
    public JkJavaVersion getJvmTargetVersion() {
        return jvmTargetVersion;
    }

    /**
     * Sets the JVM version targeted by the compiled bytecode. It also selects the JDK used to compile, test and
     * run.
     */
    public JkProject setJvmTargetVersion(JkJavaVersion jvmTargetVersion) {
        this.jvmTargetVersion = jvmTargetVersion;
        return this;
    }

    /**
     * Returns the encoding of the source files. Initial value is UTF-8.
     */
    public String getSourceEncoding() {
        return sourceEncoding;
    }

    /**
     * Sets the encoding of the source files.
     */
    public JkProject setSourceEncoding(String sourceEncoding) {
        this.sourceEncoding = sourceEncoding;
        return this;
    }

    /**
     * Returns the strategy applied when two dependencies with distinct versions of the same module are declared
     * in the project dependencies. Initial value is <code>FAIL</code>.
     */
    public JkCoordinate.ConflictStrategy getDuplicateConflictStrategy() {
        return duplicateConflictStrategy;
    }

    /**
     * Sets the strategy applied when two dependencies with distinct versions of the same module are declared
     * in the project dependencies.
     */
    public JkProject setDuplicateConflictStrategy(JkCoordinate.ConflictStrategy duplicateConflictStrategy) {
        this.duplicateConflictStrategy = duplicateConflictStrategy;
        return this;
    }

    // ------------------------- Run ---------------------------

    /**
     * Creates a {@link JkJavaProcess} running the main class of this project on the class folder and runtime
     * dependencies. Compiles first if the class folder is empty.
     *
     * @throws IllegalStateException if no main class is defined or found.
     */
    public JkJavaProcess prepareRunMain() {
        String mainClass = pack.getMainClass();
        AssertUtils.state(mainClass != null, "No main class defined or found on this project.");
        Path classDir = compilation.layout.resolveClassDir();
        if (!JkPathTree.of(classDir).containFiles()) {
            compilation.run();
        }
        JkPathSequence classpath = JkPathSequence.of(this.compilation.layout.resolveClassDir())
                .and(this.pack.resolveRuntimeDependenciesAsFiles());
        JkJavaProcess javaProcess;
        if (this.jvmTargetVersion != null && !JkJavaVersion.ofCurrent().equals(this.jvmTargetVersion)) {
            Path jdkPath = runJdkHome();
            javaProcess = JkJavaProcess.ofJavaFromJdk(jdkPath, mainClass);
        } else {
            javaProcess = JkJavaProcess.ofJava(mainClass);
        }
        List<String> javaOptions = getRunJavaOptions();
        return javaProcess
                .addJavaOptions(javaOptions)
                .setClasspath(classpath)
                .setDestroyAtJvmShutdown(true)
                .setLogCommand(true)
                .setInheritIO(true);
    }

    // A JDK set with 'jeka.jdk.[version]' prevails, as for compilation
    private Path runJdkHome() {
        Path explicitHome = compilerToolChain.getJdks().getHome(jvmTargetVersion);
        if (explicitHome != null) {
            return explicitHome;
        }
        return JkJdkCache.getJdk(compilerToolChain.getJavaDistrib(), jvmTargetVersion.toString());
    }

    /**
     * Creates a {@link JkJavaProcess} running the main jar of this project. The jar is created first, by the
     * pack actions, if it does not exist.
     *
     * @param runtimeDepInclusion If <code>INCLUDE</code>, the runtime dependencies are added to the classpath.
     *                            Use <code>EXCLUDE</code> for a <i>fat</i> jar.
     */
    public JkJavaProcess prepareRunJar(RuntimeDeps runtimeDepInclusion) {
        Path artifactPath = artifactLocator.getMainArtifactPath();
        if (!Files.exists(artifactPath)) {
            pack.actions.run();
        }
        JkJavaProcess javaProcess;
        if (this.jvmTargetVersion != null && !JkJavaVersion.ofCurrent().equals(this.jvmTargetVersion)) {
            Path jdkPath = runJdkHome();
            javaProcess = JkJavaProcess.ofJavaJarFromJdk(jdkPath, artifactPath);
        } else {
            javaProcess = JkJavaProcess.ofJavaJar(artifactPath);
        }
        List<String> javaOptions = getRunJavaOptions();
        javaProcess
                .addJavaOptions(javaOptions)
                .setDestroyAtJvmShutdown(true)
                .setLogCommand(true)
                .setInheritIO(true);
        if (runtimeDepInclusion == RuntimeDeps.INCLUDE) {
            javaProcess.setClasspath(pack.resolveRuntimeDependenciesAsFiles());
        }
        return javaProcess;
    }

    // -------------------------- Other -------------------------

    @Override
    public String toString() {
        return "project " + getBaseDir().toAbsolutePath().getFileName();
    }

    /**
     * Deletes the content of the output folder (jars, generated sources, classes, reports...), then runs
     * {@link #cleanExtraActions}.
     */
    public JkProject clean() {
        Path output = getOutputDir();
        JkLog.verbose("Clean output directory %s", output.toAbsolutePath().normalize());
        if (Files.exists(output)) {
            JkPathTree.of(output).deleteContent();
        }
        cleanExtraActions.run();
        return this;
    }

    /**
     * Executes the full build, as <code>jeka project: build</code> does: clean, test, pack, quality checks and
     * end-to-end tests. End-to-end tests are not run when tests are skipped.
     */
    public void fullBuild() {
        clean();
        test.run();
        pack.run();
        qualityCheck.run();
        if (!test.isSkipped()) {
            e2eTest.run();
        }
    }

    /**
     * Returns a human-readable text describing the settings of this project (source locations, file count,
     * declared dependencies...).
     */
    public String getInfo() {
        JkDependencySet compileDependencies = compilation.dependencies.get();
        JkDependencySet runtimeDependencies = pack.runtimeDependencies.get();
        JkDependencySet testDependencies = test.compilation.dependencies.get();
        StringBuilder builder = new StringBuilder();

        String declaredMainClassName;
        String manifest;
        try {
            declaredMainClassName = pack.getMainClass();
            manifest = pack.getManifest().asTrimmedString();
        } catch (IllegalStateException e) {
            declaredMainClassName = "Cannot compute cause: " + e.getMessage();
            manifest = declaredMainClassName;
        }

        TwoColumnsText columnsText = TwoColumnsText.of(30, 200).setAdjustLeft(true)
                .add("ModuleId", moduleId != null ? moduleId : "UNSPECIFIED")
                .add("Version", version != null ? version : "UNSPECIFIED (defaulted to " + getVersion() + ")")
                .add("Java Version", jvmTargetVersion == null ? "UNSPECIFIED (inherit from JeKa: " + JkJavaVersion.ofCurrent() + ")" : jvmTargetVersion  )
                .add("Fork Compilation", compilation.isCompilationForked())
                .add("Base Dir", this.getBaseDir().toAbsolutePath().normalize())
                .add("Main Class Name", Optional.ofNullable(declaredMainClassName).orElse("UNSPECIFIED"))
                .add("Source Encoding", sourceEncoding + "\n")
                .add("Production Sources", compilation.layout.getInfo())
                .add("Test Sources", test.compilation.layout.getInfo())
                .add("Source File Count", compilation.layout.resolveSources()
                        .count(Integer.MAX_VALUE, false))
                .add("Test Source file count       ", test.compilation.layout.resolveSources()
                        .count(Integer.MAX_VALUE, false))
                .add("Test Class Dirs", test.selection.getTestClassRoots())
                .add("Test Inclusions", test.selection.getIncludePatterns())
                .add("Test Exclusions", test.selection.getExcludePatterns())
                .add("Test Progress Style", test.processor.engineBehavior.getProgressStyle())
                .add("Jmps module path", jpmsModules.getModulePaths())
                .add("Jmps add modules", jpmsModules.getAddModules())
                .add("Download Repositories", dependencyResolver.getRepos().getRepos().stream()
                        .map(JkRepo::getUrl).collect(Collectors.toList()))
                .add("Pack actions", this.pack.actions.getRunnableNames())
                .add("Manifest Base", manifest); // manifest ad extra '' queuing char, this causes a extra empty line when displaying
        builder.append(columnsText.toString());

        if (JkLog.isVerbose()) { // add declared dependencies
            builder.append("\nCompile Dependencies          : \n");
            compileDependencies.getVersionedDependencies().forEach(dep -> builder.append("    " + dep + "\n"));
            builder.append("Runtime Dependencies          : \n");
            runtimeDependencies.getVersionedDependencies().forEach(dep -> builder.append("    " + dep + "\n"));
            builder.append("Test Dependencies             : \n");
            testDependencies.getVersionedDependencies().forEach(dep -> builder.append("    " + dep + "\n"));
        } else {
            builder.append("\nUse the --verbose option to display declared dependencies.");
        }
        return builder.toString();
    }

    /**
     * Displays the resolved dependency trees and classpaths of the compile, runtime, test and processor scopes.
     */
    public void displayDependencyTree() {
        displayDependencyTree(COMPILE_SCOPE, compilation.dependencies.get());
        displayDependencyTree(RUNTIME_SCOPE, pack.runtimeDependencies.get());
        displayDependencyTree("test", test.compilation.dependencies.get());
        displayDependencyTree(PROCESSOR_SCOPE, compilation.procDependencies.get());
    }

    /**
     * Displays the resolved dependency tree and classpath of the specified scope.
     *
     * @param scope One of <i>compile</i>, <i>runtime</i>, <i>test</i> or <i>processor</i>.
     * @throws IllegalArgumentException if the scope is unknown.
     */
    public void displayDependencyTree(String scope) {
        if (COMPILE_SCOPE.equals(scope)) {
            displayDependencyTree(COMPILE_SCOPE, compilation.dependencies.get());
        } else if (RUNTIME_SCOPE.equals(scope)) {
            displayDependencyTree(RUNTIME_SCOPE, pack.runtimeDependencies.get());
        } else if ("test".equals(scope)) {
            displayDependencyTree("test", test.compilation.dependencies.get());
        } else  if (PROCESSOR_SCOPE.equals(scope)) {
            displayDependencyTree(PROCESSOR_SCOPE, compilation.procDependencies.get());
        } else {
            throw new IllegalArgumentException("Unknown scope: " + scope);
        }


    }

    /**
     * Returns the IDE support of this project, customized by {@link #ideSupportCustomizer}.
     */
    @Override
    public JkIdeSupport getJavaIdeSupport() {
        JkQualifiedDependencySet qualifiedDependencies = IdeDependencies.compute(
                compilation.dependencies.get(),
                pack.runtimeDependencies.get(),
                test.compilation.dependencies.get(),
                JkCoordinate.ConflictStrategy.TAKE_FIRST);
        JkIdeSupport ideSupport = JkIdeSupport.of(baseDir)
            .setSourceVersion(jvmTargetVersion)
            .setProdLayout(compilation.layout)
            .setTestLayout(test.compilation.layout)
            .setGeneratedSourceDirs(compilation.getGeneratedSourceDirs())
            .setDependencies(qualifiedDependencies)
            .setDependencyResolver(dependencyResolver)
            .setCompilerOptions(compilation.getExtraJavaCompilerOptions())
            .setProcessorPath(compilation.resolveProcessorPathAsFiles());
        ideSupportCustomizer.accept(ideSupport);
        return ideSupport;
    }

    /**
     * Creates a dependency on the regular binary jar of this project, with runtime transitivity.
     * @see #toDependency(JkTransitivity)
     */
    public JkLocalProjectDependency toDependency() {
        return toDependency(JkTransitivity.RUNTIME);
    }

    /**
     * Creates a dependency on the regular binary jar of this project, with the specified transitivity. <p>
     * If the project produces a fat jar, you may prefer {@link #toDependency(Runnable, Path, JkTransitivity)},
     * to control the provided artifact.
     * @see #toDependency(Runnable, Path, JkTransitivity)
     */
    public JkLocalProjectDependency toDependency(JkTransitivity transitivity) {
        Path mainArtifact = artifactLocator.getMainArtifactPath().toAbsolutePath();
        // A main artifact other than a jar, as the aar of an Android library, is made by the jar maker
        Runnable artifactMaker = "jar".equals(pack.getMainArtifactExt()) ? pack::createBinJar
                : () -> {
                    compilation.runIfNeeded();
                    pack.createMainJar(mainArtifact);
                };
        return toDependency(artifactMaker, mainArtifact, transitivity)
                .withUpdater(() -> pack.updateDependencyArtifact(mainArtifact, artifactMaker))
                .withCoordinate(() -> moduleId == null ? null : JkCoordinate.of(moduleId, getVersion()));
    }

    /**
     * Creates a dependency on an artifact created by this project, meant to be consumed by another project.
     * It carries the compile and runtime dependencies of this project, except compile-only ones.
     *
     * @param artifactMaker Creates the artifact.
     * @param artifactPath The path of the created artifact.
     */
    public JkLocalProjectDependency toDependency(Runnable artifactMaker, Path artifactPath, JkTransitivity transitivity) {
       JkDependencySet compileDependencies = compilation.dependencies.get();
       JkDependencySet runtimeDependencies = pack.runtimeDependencies.get();

       // As in Maven, compile-only dependencies are not transitive
       List<JkDependency> compileOnlyDependencies = compileDependencies.getEntries().stream()
               .filter(dependency -> runtimeDependencies.findMatching(dependency).isEmpty())
               .collect(Collectors.toList());
       JkDependencySet exportedDependencies = compileDependencies.merge(runtimeDependencies).getResult()
               .minus(compileOnlyDependencies);
        return JkLocalProjectDependency.of(artifactMaker, artifactPath, this.baseDir, exportedDependencies)
                .withTransitivity(transitivity);
    }

    // Brings up to date the artifacts of the projects found in the specified dependencies, before using them
    static void updateLocalProjects(JkDependencySet dependencies) {
        localProjects(dependencies).forEach(JkLocalProjectDependency::update);
    }

    // The artifacts of the projects found in the specified dependencies, once up to date
    static Set<Path> localProjectArtifacts(JkDependencySet dependencies) {
        return localProjects(dependencies).stream()
                .flatMap(dependency -> dependency.getFiles().stream())
                .map(path -> path.toAbsolutePath().normalize())
                .collect(Collectors.toSet());
    }

    private static List<JkLocalProjectDependency> localProjects(JkDependencySet dependencies) {
        List<JkLocalProjectDependency> result = new LinkedList<>();
        for (JkDependency dependency : dependencies.getEntries()) {
            if (dependency instanceof JkLocalProjectDependency localProject) {
                result.addAll(localProjects(localProject.getExportedDependencies()));
                result.add(localProject);
            }
        }
        return result;
    }

    /**
     * Returns <code>true</code> if the project dependencies include those of the <i>jeka.project.deps</i> file
     * and of the <i>libs</i> folder.
     */
    public boolean isIncludeTextAndLocalDependencies() {
        return includeTextAndLocalDependencies;
    }

    /**
     * Sets whether the project dependencies include those of the <i>jeka.project.deps</i> file and of the
     * <i>libs</i> folder. Initial value is <code>true</code>.
     */
    public JkProject setIncludeTextAndLocalDependencies(boolean includeTextAndLocalDependencies) {
        this.includeTextAndLocalDependencies = includeTextAndLocalDependencies;
        return this;
    }

    /**
     * Returns the module id of this project, possibly <code>null</code>. The module id is used to:
     * <ul>
     *     <li>Publish artifact to Maven repository</li>
     *     <li>Populate Manifest</li>
     *     <li>Reference additional reports</li>
     *     <li>Infer produced artifact file name</li>
     *     <li>Name Docker images</li>
     *     <li>...</li>
     * </ul>
     */
    public JkModuleId getModuleId() {
        return moduleId;
    }

    /**
     * Sets the module id of this project.
     */
    public JkProject setModuleId(JkModuleId moduleId) {
        this.moduleId = moduleId;
        return this;
    }

    /**
     * Sets the module id of this project, formatted as <i>group:name</i>.
     */
    public JkProject setModuleId(String moduleId) {
        return setModuleId(JkModuleId.of(moduleId));
    }

    /**
     * Returns the version of this project: the one set by {@link #setVersion(String)}, if any; otherwise the one
     * returned by the version supplier, or {@link JkVersion#UNSPECIFIED}.
     * <p>
     * The version is used to:
     * <ul>
     *     <li>Publish artifact to Maven repository</li>
     *     <li>Populate Manifest</li>
     *     <li>Reference additional reports</li>
     *     <li>Name Docker images</li>
     *     <li>...</li>
     * </ul>
     */
    public JkVersion getVersion() {
        if (version != null && !version.isUnspecified()) {
            return version;
        }
        return Optional.ofNullable(versionSupplier.get()).orElse(JkVersion.UNSPECIFIED);
    }

    /**
     * Sets the supplier of the project version, used when no version is set explicitly. It can return a
     * hard-coded version or compute one from the VCS.
     */
    public JkProject setVersionSupplier(Supplier<JkVersion> versionSupplier) {
        this.versionSupplier = versionSupplier;
        return this;
    }

    /**
     * Sets the version of this project, overriding the version supplier.
     */
    public JkProject setVersion(String version) {
        this.version = JkVersion.of(version);
        return this;
    }

    /**
     * Returns the Java options to run the application: the JPMS options, then those added by
     * {@link #runJavaOptionCustomizer}.
     */
    public List<String> getRunJavaOptions() {
        List<String> javaOptions = new LinkedList<>();
        JkPathSequence modulePath = jpmsModules.getModulePaths();
        if (!modulePath.toList().isEmpty()) {
            javaOptions.add("--module-path");
            javaOptions.add(modulePath.toPath());
        }
        List<String> addModules = jpmsModules.getAddModules();
        if (!addModules.isEmpty()) {
            javaOptions.add("--add-modules");
            javaOptions.add(String.join(",", addModules));
        }
        runJavaOptionCustomizer.accept(javaOptions);
        return javaOptions;
    }

    /**
     * Returns the Java version used for compiling and running: the target version, or the version of the running
     * JDK if not set.
     */
    public String getEffectiveJavaVersion() {
        return Optional.ofNullable(this.jvmTargetVersion).orElse(JkJavaVersion.ofCurrent()).toString();
    }

    LocalAndTxtDependencies textAndLocalDeps() {
        if (cachedTextAndLocalDeps != null) {
            return cachedTextAndLocalDeps;
        }
        LocalAndTxtDependencies localDeps = LocalAndTxtDependencies.ofLocal(
                baseDir.resolve(PROJECT_LIBS_DIR));
        Path projectDepsFile = baseDir.resolve(PROJECT_DEPENDENCIES_FILE);
        if (dependencyTxtUrl == null && !Files.exists(projectDepsFile)
                && Files.exists(baseDir.resolve(LEGACY_DEPENDENCIES_FILE))) {
            throw new JkException("'%s' file is no longer supported: rename it to '%s'.",
                    LEGACY_DEPENDENCIES_FILE, PROJECT_DEPENDENCIES_FILE);
        }
        LocalAndTxtDependencies textDeps = dependencyTxtUrl == null
                ? LocalAndTxtDependencies.ofOptionalTextDescription(
                projectDepsFile, baseDir, projectResolver, properties)
                : LocalAndTxtDependencies.ofTextDescription(dependencyTxtUrl, baseDir, projectResolver, properties);

        cachedTextAndLocalDeps = localDeps.and(textDeps);
        return cachedTextAndLocalDeps;
    }

    JkProject setDependencyTxtUrl(URL url) {
        this.dependencyTxtUrl = url;
        return this;
    }

    String relativeLocationLabel() {
        Path workingDir = Paths.get("").toAbsolutePath();
        Path absoluteBaseDir = getBaseDir().toAbsolutePath().normalize();
        if (workingDir.equals(absoluteBaseDir)) {
            return "";
        }
        return " [from " + PathUtils.relativizeIfPossible(workingDir, absoluteBaseDir) + "]";
    }

    private void displayDependencyTree(String purpose, JkDependencySet deps) {
        final JkResolveResult resolveResult = dependencyResolver.resolve(purpose, deps);
        final JkResolvedDependencyNode tree = resolveResult.getDependencyTree();
        JkLog.info("------------------------------------------------------------");
        JkLog.info("Dependency tree for " + purpose + " : ");
        JkLog.info("------------------------------------------------------------");
        JkLog.info(String.join("\n", tree.toStrings()));
        JkLog.info("");
        JkLog.info("");
        String msg = "Classpath for " + purpose + " : ";
        JkLog.info(msg);
        JkLog.info("-".repeat(msg.length()));
        resolveResult.getFiles().toList().forEach(path -> JkLog.info(displayName(path)));
        System.out.println();
    }

    // The jar of an extracted Android library is always named 'classes.jar': its folder tells the library
    private static String displayName(Path file) {
        String name = file.getFileName().toString();
        return "classes.jar".equals(name) && file.getParent() != null && file.getParent().getFileName() != null
                ? file.getParent().getFileName() + "/" + name : name;
    }

    private JkArtifactLocator artifactLocator() {
        return JkArtifactLocator.of(
                () -> baseDir.resolve(outputDir),
                () -> moduleId != null ? moduleId.toDotNotation()
                        : baseDir.toAbsolutePath().getFileName().toString(),
                () -> pack.getMainArtifactExt()  // NOSONAR: not a method reference, pack is not yet set here
        );
    }

    /**
     * Returns this project as a {@link JkBuildable}.
     */
    public JkBuildable asBuildable() {

        return new JkBuildable() {

            @Override
            public void compileIfNeeded() {
                compilation.runIfNeeded();
            }

            @Override
            public JkDependencyResolver getDependencyResolver() {
                return dependencyResolver;
            }

            @Override
            public Path getMainJarPath() {
                return artifactLocator.getMainArtifactPath();
            }

            @Override
            public Adapted getAdapted() {
                return Adapted.PROJECT;
            }

            @Override
            public boolean compile(JkJavaCompileSpec compileSpec) {
                // The forked JDK has the target version: JDK 8 and below do not know about modules
                JkJavaVersion targetVersion = JkProject.this.getJvmTargetVersion();
                boolean supportsModules = targetVersion == null || targetVersion.isEqualOrGreaterThan(9);
                if (JkProject.this.compilation.isCompilationForked() && supportsModules) {
                    compileSpec.addCompilerModuleExportOptions();
                }
                return JkProject.this.compilerToolChain.compile(compileSpec) != JkJavaCompilerToolChain.Status.FAILED;
            }

            @Override
            public JkDependencySet getCompiledDependencies() {
                return JkProject.this.compilation.dependencies.get();
            }

            @Override
            public JkDependencySet getRuntimesDependencies() {
                return JkProject.this.pack.runtimeDependencies.get();
            }

            @Override
            public JkCoordinate.ConflictStrategy getDependencyConflictStrategy() {
                return JkProject.this.getDuplicateConflictStrategy();
            }

            @Override
            public void createSourceJar(Path targetFile) {
                JkProject.this.pack.createSourceJar(targetFile);
            }

            @Override
            public void createJavadocJar(Path targetFile) {
                JkProject.this.pack.createJavadocJar(targetFile);
            }

            @Override
            public void setVersionSupplier(java.util.function.Supplier<JkVersion> versionSupplier) {
                JkProject.this.setVersionSupplier(versionSupplier);
            }

            @Override
            public JkConsumers<JkManifest> getManifestCustomizers() {
                return JkProject.this.pack.manifestCustomizer;
            }

            @Override
            public JkJavaProcess prepareRunJar() {
                return JkProject.this.prepareRunJar(RuntimeDeps.EXCLUDE);
            }

            @Override
            public JkArtifactLocator getArtifactLocator() {
                return JkProject.this.artifactLocator;
            }

            @Override
            public Path getClassDir() {
                return compilation.layout.resolveClassDir();
            }

            @Override
            public JkResolveResult resolveRuntimeDependencies() {
                return pack.resolveRuntimeDependencies();
            }

            @Override
            public List<Path> getRuntimeDependenciesAsFiles() {
                return pack.resolveRuntimeDependenciesAsFiles();
            }

            @Override
            public JkVersion getVersion() {
                return JkProject.this.getVersion();
            }

            @Override
            public JkModuleId getModuleId() {
                return moduleId;
            }

            @Override
            public Path getOutputDir() {
                return JkProject.this.getOutputDir();
            }

            @Override
            public Path getBaseDir() {
                return JkProject.this.getBaseDir();
            }

            @Override
            public String getMainClass() {
                return pack.getOrFindMainClass();
            }

            @Override
            public String toString() {
                return JkProject.this.toString();
            }
        };
    }

    /**
     * A named container of runnables, run in a task.
     */
    public static class JkRunnableContainer {

        private final String containerName;

        private final JkRunnables runnables = JkRunnables.of().setLogTasks(true);

        /**
         * Creates a container with the specified name, used as task name.
         */
        public JkRunnableContainer(String containerName) {
            this.containerName = containerName;
        }

        /**
         * Registers a runnable under the specified name.
         */
        public JkRunnableContainer add(String name, Runnable runnable) {
            runnables.append(name, runnable);
            return this;
        }

        /**
         * Runs the registered runnables, in their registration order.
         */
        public void run() {
            JkLog.startTask(containerName);
            if (runnables.getSize() == 0) {
                JkLog.info("No %s processor registered.", containerName);
            } else if (runnables.getSize() == 1) {
                runnables.setLogTasks(false);
                runnables.getRunnable(0).run();
                runnables.setLogTasks(true);
            } else {
                runnables.run();
            }
            JkLog.endTask();
        }

    }

    /**
     * Container of the end-to-end tests of the project.
     */
    public class JkProjectE2eTest extends JkRunnableContainer{

        /**
         * Creates an empty container of end-to-end tests.
         */
        public JkProjectE2eTest() {
            super("test-end-to-end");
        }

        /**
         * Configures the standard end-to-end test setup: the tests of the <i>e2e</i> root package are excluded from
         * the regular tests, and registered to run in this container.
         */
        public void setupBasic() {
            test.selection.addExcludePatterns(JkTestSelection.E2E_PATTERN);
            this.add("", () -> {
                JkTestProcessor processor = createProcessor();
                processor
                        .runMatchingPatterns(JkTestSelection.E2E_PATTERN)
                        .assertSuccess();
            });
        }

        /**
         * Creates a test processor configured as the default one of the project, with the full progress style. Its
         * reports go to <i>e2e-test-report</i> in the output folder, so that they don't replace those of the tests.
         */
        public JkTestProcessor createProcessor() {
            JkTestProcessor processor = test.createDefaultProcessor();
            processor.engineBehavior
                    .setProgressDisplayer(JkTestProcessor.JkProgressStyle.FULL)
                    .setLegacyReportDir(JkProject.this.getOutputDir().resolve("e2e-test-report"));
            return processor;
        }

    }

    /**
     * The JPMS module path and modules added to run the application.
     */
    public static final class JpmsModules {

        private JpmsModules() {}

        /**
         * Customizers adding entries to the module path.
         */
        public final JkConsumers<List<Path>> modulePathCustomizer = JkConsumers.of();

        /**
         * Customizers adding modules to pass as <code>--add-modules</code>.
         */
        public final JkConsumers<List<String>> addModulesCustomizer = JkConsumers.of();

        /**
         * Returns the module path built by the customizers.
         */
        public JkPathSequence getModulePaths() {
            List<Path> paths = new LinkedList<>();
            modulePathCustomizer.accept(paths);
            return JkPathSequence.of(paths);
        }

        /**
         * Returns the modules to add, built by the customizers.
         */
        public List<String> getAddModules() {
            List<String> modules = new LinkedList<>();
            addModulesCustomizer.accept(modules);
            return modules;
        }
    }


}