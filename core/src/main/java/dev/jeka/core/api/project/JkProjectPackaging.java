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
import dev.jeka.core.api.depmanagement.JkRepoSet;
import dev.jeka.core.api.depmanagement.artifact.JkArtifactId;
import dev.jeka.core.api.depmanagement.resolution.JkResolveResult;
import dev.jeka.core.api.file.JkPathFile;
import dev.jeka.core.api.file.JkPathMatcher;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.file.JkPathTreeSet;
import dev.jeka.core.api.function.JkConsumers;
import dev.jeka.core.api.function.JkRunnables;
import dev.jeka.core.api.java.JkClassLoader;
import dev.jeka.core.internal.java.JarPacker;
import dev.jeka.core.internal.java.javac.JavacFileManagers;
import dev.jeka.core.internal.java.JarShader;
import dev.jeka.core.api.java.JkJavadocProcessor;
import dev.jeka.core.api.java.JkManifest;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.internal.utils.AssertUtils;
import dev.jeka.core.internal.utils.PathUtils;
import dev.jeka.core.internal.utils.StringUtils;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.jar.Attributes;
import java.util.jar.Manifest;

/**
 * Creates the binary, javadoc and source jars of a project, and manages its runtime dependencies and main class.
 */
public class JkProjectPackaging {

    /**
     * Name of the action of {@link #actions} creating the main jar.
     */
    public static final String CREATE_JAR_ACTION = "create-jar";

    /**
     * Kind of main jar.
     */
    public enum JarType {

        /** Jar containing only classes and resources of the project. */
        REGULAR,

        /** Jar including classes and resources of dependencies. This Jar is not shaded. */
        FAT,

        /**
         * Jar including classes and resources of dependencies, by relocating packages of dependencies for avoiding
         * classpath collisions.
         */
        SHADE
    }

    /**
     * Modifies the main jar in place, right after {@link #CREATE_JAR_ACTION} creates it: e.g. to add OSGi headers
     * to its manifest. See {@link #addJarPostProcessor(JarPostProcessor)}.
     */
    public interface JarPostProcessor {

        /**
         * Modifies the specified jar in place.
         */
        void process(Path jar);

        /**
         * Returns a text that changes whenever {@link #process(Path)} would give another result for the same jar,
         * e.g. its settings and the version of the tool it runs. It is part of the up-to-date check of the main
         * jar: when it is unchanged, as the classes, the jar is neither recreated nor processed again.
         */
        String fingerprint();
    }

    /**
     * Actions executed by {@link #run()} (<code>project.pack.run()</code>).<p>
     * By default, it holds a single action creating the main jar, as set by {@link #setJarMaker(Consumer)}.
     * Other actions can be added, to create other artifacts or, for example, to build a Docker image.
     * <p>
     * To insert an action before the jar creation, use {@link JkRunnables#insertBefore(String, String, Runnable)}
     * with {@link #CREATE_JAR_ACTION}.
     */
    public final JkRunnables actions = JkRunnables.of().setLogTasks(true);

    /**
     * Customizers applied to the manifest included in the created jar files.
     */
    public final JkConsumers<JkManifest> manifestCustomizer = JkConsumers.of();

    /**
     * Generates the javadoc. It fails on javadoc errors, so that a Javadoc jar is never
     * built from a failed run: call <code>setFailOnError(false)</code> to only warn.
     */
    public final JkJavadocProcessor javadocProcessor;

    /**
     * The runtime dependencies. By default, the compile dependencies plus the runtime ones declared in
     * <i>jeka.project.deps</i> and the local <i>libs</i> folders.
     */
    public final JkDependencySetModifier runtimeDependencies = JkDependencySetModifier.of()
            .modify(deps -> baseDependencies());

    private final JkProject project;

    private Consumer<Path> jarMaker = this::createBinJar;

    // Type of the jar made by jarMaker, null when the jar maker is a custom one
    private JarType jarType = JarType.REGULAR;

    private boolean skipJarIfUpToDate = true;

    private String mainArtifactExt = "jar";

    private final Object dependencyLock = new Object();

    // Count of compilations when the artifact used by the other projects was last brought up to date
    private int dependencyCompilationCount = -1;

    private final List<JarPostProcessor> jarPostProcessors = new ArrayList<>();

    private JkPathTreeSet fatJarExtraContent = JkPathTreeSet.of();

    private final PathMatcher fatJarFilter = JkPathMatcher.of(); // take all

    String mainClass;

    private boolean detectMainClass;

    private Supplier<String> mainClassFinder;

    private JkResolveResult cachedJkResolveResult;


    JkProjectPackaging(JkProject project) {
        this.project = project;
        this.javadocProcessor = JkJavadocProcessor.of().setFailOnError(true);
        this.mainClassFinder = this::findMainClass;
        actions.append(CREATE_JAR_ACTION, () -> {
            writeJavaOptions();
            createMainJar(project.artifactLocator.getMainArtifactPath());
        });
    }

    /**
     * Compiles the project if needed, then runs {@link #actions}, creating the jar files. Tests are not run.
     *
     * @see #actions
     */
    public void run() {
        this.project.compilation.runIfNeeded();  // Better to launch it first explicitly for log clarity
        this.actions.run();
    }

    /**
     * Adds a processor modifying the main jar in place, right after {@link #CREATE_JAR_ACTION} creates it.
     * Processors run in the order they are added. When the main jar is up to date, it is not recreated and
     * the processors don't run: they have already processed it.
     */
    public JkProjectPackaging addJarPostProcessor(JarPostProcessor jarPostProcessor) {
        this.jarPostProcessors.add(jarPostProcessor);
        return this;
    }

    /**
     * Sets the function creating the main jar at the specified path, as done by the {@link #CREATE_JAR_ACTION}
     * action. The main jar is also used by {@link JkProject#prepareRunJar(JkProject.RuntimeDeps)}.
     */
    public JkProjectPackaging setJarMaker(Consumer<Path> jarMaker) {
        this.jarMaker = jarMaker;
        this.jarType = null;  // inputs of a custom jar maker are unknown
        return this;
    }

    /**
     * Sets the kind of main jar created by the {@link #CREATE_JAR_ACTION} action: regular, fat or shaded.
     *
     * @throws IllegalArgumentException if the jar type is <code>null</code>.
     */
    public JkProjectPackaging setJarType(JarType jarType) {
        if (jarType == JarType.REGULAR) {
            this.jarMaker = this::createBinJar;
        } else if (jarType == JarType.FAT) {
            this.jarMaker = this::createFatJar;
        } else if (jarType == JarType.SHADE) {
            this.jarMaker = this::createShadeJar;
        } else {
            throw new IllegalArgumentException("Jar type " + jarType + " is not handled.");
        }
        this.jarType = jarType;
        return this;
    }

    /**
     * Returns the kind of main jar created by the {@link #CREATE_JAR_ACTION} action, or <code>null</code> if it is
     * created by a custom jar maker (see {@link #setJarMaker(Consumer)}).
     */
    public JarType getJarType() {
        return jarType;
    }

    /**
     * Returns <code>true</code> if the {@link #CREATE_JAR_ACTION} action skips the creation of the main jar when
     * nothing changed since the previous one.
     * @see #setSkipJarIfUpToDate(boolean)
     */
    public boolean isSkipJarIfUpToDate() {
        return skipJarIfUpToDate;
    }

    /**
     * Sets whether the {@link #CREATE_JAR_ACTION} action skips the creation of the main jar when nothing changed
     * since the previous one: the jar type and location, the compiled classes and resources, the manifest
     * (except its <i>Build-Time</i> attribute), and for fat and shade jars, the runtime dependencies and the
     * extra content. The jar itself must not have been modified or deleted.
     * <p>
     * The check does not apply when the jar is created by a custom jar maker (see {@link #setJarMaker(Consumer)}),
     * as its inputs are unknown. Default is <code>true</code>.
     * <p>
     * Other actions of {@link #actions} can skip their own work in the same way, using
     * {@link JkPathTree#checksum(String)}.
     */
    public JkProjectPackaging setSkipJarIfUpToDate(boolean skipJarIfUpToDate) {
        this.skipJarIfUpToDate = skipJarIfUpToDate;
        return this;
    }

    /**
     * Returns the extension of the main artifact: <i>jar</i> unless set otherwise.
     * @see #setMainArtifactExt(String)
     */
    public String getMainArtifactExt() {
        return mainArtifactExt;
    }

    /**
     * Sets the extension of the main artifact, as <i>aar</i> for an Android library. It changes its file name,
     * given by <code>project.artifactLocator.getMainArtifactPath()</code>, and the <code>&lt;packaging&gt;</code> of
     * the published POM. The {@link #CREATE_JAR_ACTION} action must then create this artifact: set it with
     * {@link #setJarMaker(Consumer)}. Default is <i>jar</i>.
     */
    public JkProjectPackaging setMainArtifactExt(String mainArtifactExt) {
        AssertUtils.argument(mainArtifactExt != null && !mainArtifactExt.isBlank(),
                "Main artifact extension cannot be blank.");
        this.mainArtifactExt = mainArtifactExt.trim();
        return this;
    }

    /**
     * Returns the folder where the javadoc is generated.
     */
    public Path getJavadocDir() {
        return project.getOutputDir().resolve("javadoc");
    }

    /**
     * Returns the manifest to include in the jars: the default one, holding implementation, main class and build
     * information, modified by {@link #manifestCustomizer}.
     */
    public JkManifest getManifest() {
        JkManifest manifest = defaultManifest();
        manifestCustomizer.accept(manifest);
        return manifest;
    }

    /**
     * Generates the javadoc and creates a javadoc jar at the specified location. Does nothing, with a warning,
     * if there is no source.
     */
    public void createJavadocJar(Path target) {
        boolean created = createJavadocFiles();
        if (!created) {
            JkLog.warn("No javadoc files generated : skip javadoc jar.");
            return;
        }
        Path javadocDir = getJavadocDir();
        PathUtils.deleteIfExists(target);  // zipTo() appends to an existing archive
        JkPathTree.of(javadocDir).zipTo(target);
    }

    /**
     * Creates a javadoc jar at the conventional location, and returns this location.
     */
    public Path createJavadocJar() {
        Path path = project.artifactLocator.getArtifactPath(JkArtifactId.JAVADOC_ARTIFACT_ID);
        createJavadocJar(path);
        return path;
    }

    /**
     * Creates a jar of the sources, including the generated ones, at the specified location. Does nothing,
     * with a warning, if there is no source.
     */
    public void createSourceJar(Path target) {
        JkProjectCompilation compilation = project.compilation;
        JkPathTreeSet allSources = compilation.layout.resolveSources().and(compilation
                .layout.resolveGeneratedSourceDir());
        if (!allSources.containFiles()) {
            JkLog.warn("No sources found : skip sources jar.");
            return;
        }
        PathUtils.deleteIfExists(target);  // zipTo() appends to an existing archive
        compilation.layout.resolveSources().and(compilation
                .layout.resolveGeneratedSourceDir()).zipTo(target);
    }

    /**
     * Creates a source jar at the conventional location, and returns this location.
     */
    public Path createSourceJar() {
        Path path = project.artifactLocator.getArtifactPath(JkArtifactId.SOURCES_ARTIFACT_ID);
        createSourceJar(path);
        return path;
    }

    /**
     * Compiles if needed and creates a binary jar, without dependencies, at the specified location.
     */
    public void createBinJar(Path target) {
        boolean done = createBinJarQuiet(target);
        if (done) {
            JkLog.info("Jar created at: " + friendlyPath(target));
        }
    }

    /**
     * Creates a binary jar at the conventional location, and returns this location.
     */
    public Path createBinJar() {
        Path path = project.artifactLocator.getArtifactPath(JkArtifactId.ofMainArtifact("jar"));
        createBinJar(friendlyPath(path));
        return path;
    }

    /**
     * Compiles if needed and creates a fat jar, containing all the runtime dependencies, at the specified
     * location.
     */
    public void createFatJar(Path target) {
        project.compilation.runIfNeeded();
        List<Path> classpath = resolveRuntimeDependenciesAsFiles();
        JarPacker.of(project.compilation.layout.resolveClassDir())
                .withManifest(getManifest())
                .withExtraFiles(getFatJarExtraContent())
                .makeFatJar(target, classpath, this.fatJarFilter);
        JkLog.info("Fat Jar created at: " + friendlyPath(target));
    }

    /**
     * Same as {@link #createFatJar(Path)}, but relocates the packages of the dependencies, so that they do not
     * collide with other versions of the same libraries in the classpath.
     */
    public void createShadeJar(Path target) {
        Path mainJar = PathUtils.createTempFile("jk_original-shade-", ".jar");
        PathUtils.deleteIfExists(mainJar);
        createBinJarQuiet(mainJar);
        Iterable<Path> classpath = resolveRuntimeDependenciesAsFiles();
        JkRepoSet repos = project.dependencyResolver.getRepos();
        JarShader.of(repos).makeShadeJar(mainJar, classpath, target);
        PathUtils.deleteIfExists(mainJar);
        JkLog.info("Shade jar created at: " + friendlyPath(target));
    }

    /**
     * Creates a fat jar at the conventional location (classifier <i>fat</i>), and returns this location.
     */
    public Path createFatJar() {
        Path path = project.artifactLocator.getArtifactPath(JkArtifactId.of("fat", "jar"));
        createFatJar(path);
        return path;
    }

    /**
     * Creates a shaded jar at the conventional location (classifier <i>shade</i>), and returns this location.
     */
    public Path createShadeJar() {
        Path path = project.artifactLocator.getArtifactPath(JkArtifactId.of("shade", "jar"));
        createShadeJar(path);
        return path;
    }

    // Creates the main artifact with the jar maker: package-private, for the dependencies on this project
    void createMainJar(Path target) {
        createMainJar(target, true);
        if (Files.isRegularFile(target)) {
            CompilationFingerprint.write(dependencyFingerprintFile(), classesDigest());
        }
    }

    /**
     * Brings the artifact used by the other projects up to date with the classes of this one. The file is left as is when
     * they didn't change, so that the other projects have nothing to do.
     *
     * @param maker makes the artifact when it differs from the one of the jar maker: a fat jar, for instance, is not made
     *              only to compile the other projects. The one made by a pack is kept until the classes change.
     */
    void updateDependencyArtifact(Path target, Runnable maker) {
        synchronized (dependencyLock) {  // child bases running in parallel can share a dependency
            project.compilation.runIfNeeded();
            int compilationCount = project.compilation.getRunCount();
            if (compilationCount == dependencyCompilationCount && Files.exists(target)) {
                return;
            }
            if (jarType == JarType.REGULAR && "jar".equals(mainArtifactExt)) {
                if (Files.exists(project.compilation.layout.resolveClassDir())) {
                    createMainJar(target, false);
                }
            } else {
                Path fingerprintFile = dependencyFingerprintFile();
                String digest = classesDigest();
                if (!Files.exists(target) || !CompilationFingerprint.read(fingerprintFile).equals(List.of(digest))) {
                    CompilationFingerprint.delete(fingerprintFile);
                    JavacFileManagers.release(target);
                    maker.run();
                    CompilationFingerprint.write(fingerprintFile, digest);
                }
            }
            dependencyCompilationCount = compilationCount;
        }
    }

    private Path dependencyFingerprintFile() {
        return project.getBaseDir().resolve(JkLocator.JEKA_WORK_PATH).resolve("dependency-fingerprint.txt");
    }

    private String classesDigest() {
        return CompilationFingerprint.of()
                .addTreeContents("classes", JkPathTreeSet.ofRoots(project.compilation.layout.resolveClassDir()))
                .get();
    }

    private void createMainJar(Path target, boolean logUpToDate) {
        Path fingerprintFile = jarFingerprintFile();
        if (jarType == null || !skipJarIfUpToDate) {
            CompilationFingerprint.delete(fingerprintFile);
            makeAndPostProcessJar(target);
            return;
        }
        project.compilation.runIfNeeded();
        String inputDigest = jarInputDigest(target);
        List<String> stored = CompilationFingerprint.read(fingerprintFile);
        boolean upToDate = stored.size() == 2
                && stored.get(0).equals(inputDigest)
                && stored.get(1).equals(jarOutputDigest(target))
                && Files.isRegularFile(target);

        // Deleted first, so a failure leaves no fingerprint
        CompilationFingerprint.delete(fingerprintFile);
        if (upToDate) {
            if (logUpToDate) {
                JkLog.info("Jar is up to date: " + friendlyPath(target));
            }
        } else {
            makeAndPostProcessJar(target);
        }
        if (Files.isRegularFile(target)) {
            CompilationFingerprint.write(fingerprintFile, inputDigest, jarOutputDigest(target));
        }
    }

    private void makeAndPostProcessJar(Path target) {
        JavacFileManagers.release(target);  // a module depending on this one may have been compiled with it
        jarMaker.accept(target);
        if (Files.isRegularFile(target)) {
            jarPostProcessors.forEach(jarPostProcessor -> jarPostProcessor.process(target));
        }
    }

    private Path jarFingerprintFile() {
        return project.getBaseDir().resolve(JkLocator.JEKA_WORK_PATH).resolve("jar-fingerprint.txt");
    }

    private String jarInputDigest(Path target) {
        // Build-Time changes on each run: it would make the jar never up to date
        Manifest manifest = new Manifest(getManifest().getManifest());
        manifest.getMainAttributes().remove(new Attributes.Name(JkManifest.BUILD_TIME));
        ByteArrayOutputStream manifestContent = new ByteArrayOutputStream();
        try {
            manifest.write(manifestContent);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        // The manifest of the class dir is not packed (see JarPacker)
        JkPathTree classes = JkPathTree.of(project.compilation.layout.resolveClassDir())
                .andMatcher(JkPathMatcher.of(false, JkManifest.STANDARD_LOCATION));
        CompilationFingerprint fingerprint = CompilationFingerprint.of()
                .addText("jar-type", jarType)
                .addText("target", target.toAbsolutePath().normalize())
                .addText("manifest", manifestContent.toString(StandardCharsets.UTF_8))
                .addTreeContents("classes", JkPathTreeSet.of(classes));
        for (JarPostProcessor jarPostProcessor : jarPostProcessors) {
            fingerprint.addText("post-processor", jarPostProcessor.fingerprint());
        }
        if (jarType != JarType.REGULAR) {
            fingerprint
                    .addClasspath("runtime-classpath", resolveRuntimeDependenciesAsFiles())
                    .addTreeContents("extra-content", getFatJarExtraContent());
        }
        return fingerprint.get();
    }

    private static String jarOutputDigest(Path jar) {
        return CompilationFingerprint.of().addClasspath("jar", List.of(jar)).get();
    }

    private static Path friendlyPath(Path path) {
        if (path.toString().startsWith("..")) {
            return path.toAbsolutePath().normalize();
        }
        return path;
    }

    private boolean createBinJarQuiet(Path target) {
        project.compilation.runIfNeeded();
        Path classDir = project.compilation.layout.resolveClassDir();
        if (!Files.exists(classDir)) {
            JkLog.warn("No class dir found : skip bin jar.");
            return false;
        }
        JarPacker.of(classDir)
                .withManifest(getManifest())
                .makeJar(target);
        return true;
    }

    /**
     * Sets whether the main class is detected, by reading the compiled classes, when it is not set explicitly.
     * A class with <code>public static void main(String[])</code> is preferred; for code compiled for Java 25 or
     * later, a main method that the Java 25 launcher accepts is taken otherwise (see
     * {@link JkClassLoader#findClassesHavingMainMethod()}).
     */
    public JkProjectPackaging setDetectMainClass(boolean detectMainClass) {
        this.detectMainClass = detectMainClass;
        return this;
    }

    /**
     * Returns <code>true</code> if the main class is detected when it is not set explicitly.
     */
    public boolean isDetectMainClass() {
        return detectMainClass;
    }

    /**
     * Sets the name of the main class, used to run the application and to build Docker images.
     */
    public JkProjectPackaging setMainClass(String mainClass) {
        this.mainClass = mainClass;
        return this;
    }

    /**
     * Sets the function finding the main class when it is not set explicitly. By default, it returns the
     * first compiled class having a <code>main</code> method.
     */
    public JkProjectPackaging setMainClassFinder(Supplier<String> mainClassFinder) {
        this.mainClassFinder = mainClassFinder;
        return this;
    }

    /**
     * Returns the name of the main class: the one set explicitly or, if none and detection is enabled, the one
     * found by the main class finder. It may be <code>null</code>, typically for libraries.
     */
    public String getMainClass() {
        if (StringUtils.isBlank(mainClass) && detectMainClass) {
            return mainClassFinder.get();
        }
        return this.mainClass;
    }

    /**
     * Returns the name of the main class set explicitly or, if none, the one found by the main class finder,
     * whether detection is enabled or not.
     */
    public String getOrFindMainClass() {
        if (!StringUtils.isBlank(mainClass)) {
            return mainClass;
        }
        return this.mainClassFinder.get();
    }

    /**
     * Customizes the extra content added to the fat jar.
     */
    public JkProjectPackaging customizeFatJarContent(Function<JkPathTreeSet, JkPathTreeSet> customizer) {
        this.fatJarExtraContent = customizer.apply(fatJarExtraContent);
        return this;
    }

    /**
     * Returns the resolved (and cached) dependencies needed at runtime.
     */
    public JkResolveResult resolveRuntimeDependencies() {
        if (cachedJkResolveResult != null) {
            return cachedJkResolveResult;
        }
        JkProject.updateLocalProjects(runtimeDependencies.get());
        cachedJkResolveResult = project.dependencyResolver.resolve("runtime", runtimeDependencies.get()
                .normalized(project.getDuplicateConflictStrategy()));
        return cachedJkResolveResult;
    }

    /**
     * Resolves the runtime dependencies and returns their files.
     */
    public List<Path> resolveRuntimeDependenciesAsFiles() {
        JkDependencySet dependencies = runtimeDependencies.get();
        JkProject.updateLocalProjects(dependencies);
        return project.dependencyResolver.resolveFiles("runtime", dependencies);
    }

    /**
     * Compiles and runs the tests if needed, then writes the manifest in the <i>META-INF</i> folder of the
     * class folder.
     */
    public void copyManifestInClassDir() {
        project.compilation.runIfNeeded();
        project.test.runIfNeeded();
        Path classDir = project.compilation.layout.resolveClassDir();
        if (!Files.exists(classDir)) {
            JkLog.warn("No class dir found.");
        }
        getManifest().writeToStandardLocation(project.compilation.layout.resolveClassDir());
    }

    String declaredMainClass() {
        return mainClass;
    }

    /*
     * Returns the base dependencies upon which to construct runtime deps.
     * It includes compile dependencies + dependencies declared as runtime
     * in both jeka.project.deps and file located in conventional dir.
     */
    private JkDependencySet baseDependencies() {
        JkDependencySet baseDependencies = project.compilation.dependencies.get();
        if (project.isIncludeTextAndLocalDependencies()) {
            baseDependencies = baseDependencies
                    .minus(project.textAndLocalDeps().getCompile().getEntries())
                    .and(project.textAndLocalDeps().getRuntime());
        }
        return baseDependencies;
    }

    private String findMainClass() {
        JkClassLoader classLoader = JkClassLoader.of(project.compilation.layout.resolveClassDir(),
                ClassLoader.getSystemClassLoader());
        return classLoader.findClassesHavingMainMethod().stream()
                .findFirst().orElse(null);
    }

    private JkPathTreeSet getFatJarExtraContent() {
        return this.fatJarExtraContent;
    }

    private JkManifest defaultManifest() {
        return JkManifest.of()
                .addImplementationInfo(project.getModuleId(), project.getVersion())
                .addMainClass(this.getMainClass())
                .addBuildInfo();
    }

    /*
     * Generates javadoc files (files + zip)
     */
    private boolean createJavadocFiles() {
        JkProjectCompilation compilation = project.compilation;
        Iterable<Path> classpath = project.dependencyResolver
                .resolve("compilation (Javadoc)", compilation.dependencies.get().normalized(project.getDuplicateConflictStrategy())).getFiles();
        JkPathTreeSet sources = compilation.layout.resolveSources();
        if (!sources.containFiles()) {
            return false;
        }
        JkPathTree.of(getJavadocDir()).deleteContent();  // pages of deleted classes must not stay
        javadocProcessor.make(classpath, sources, getJavadocDir());
        return true;
    }

    private void writeJavaOptions() {
        List<String> options = project.getRunJavaOptions();
        if (options.isEmpty()) {
            return;
        }
        String line = String.join("\n", options);
        Path file = project.getOutputDir().resolve("run.jvmoptions");
        JkPathFile.of(file).deleteIfExists().write(line);
    }

}
