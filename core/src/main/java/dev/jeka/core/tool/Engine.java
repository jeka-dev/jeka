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

package dev.jeka.core.tool;

import dev.jeka.core.api.system.JkException;
import dev.jeka.core.api.java.JkClassLoader;
import dev.jeka.core.api.depmanagement.JkDependency;
import dev.jeka.core.api.depmanagement.JkDependencySet;
import dev.jeka.core.api.depmanagement.JkRepoSet;
import dev.jeka.core.api.depmanagement.resolution.JkDependencyResolver;
import dev.jeka.core.api.file.JkPathMatcher;
import dev.jeka.core.api.file.JkPathSequence;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.file.JkPathTreeSet;
import dev.jeka.core.api.java.JkJavaCompileSpec;
import dev.jeka.core.api.java.JkJavaCompilerToolChain;
import dev.jeka.core.api.kotlin.JkKotlinCompiler;
import dev.jeka.core.api.kotlin.JkKotlinJvmCompileSpec;
import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.system.JkProperties;
import dev.jeka.core.internal.utils.IterableUtils;
import dev.jeka.core.internal.utils.StringUtils;

import javax.tools.ToolProvider;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Core of the execution engine, one instance per base directory. It:
 * <ul>
 *     <li>parses jeka-src to extract compilation options and dependencies,</li>
 *     <li>resolves dependencies and compiles jeka-src on the fly,</li>
 *     <li>finds the available KBeans,</li>
 *     <li>creates the runbase and runs the requested actions.</li>
 * </ul>
 */
class Engine {

    // '-parameters': frameworks as Spring read the parameter names by reflection, and an application can be written in
    // jeka-src. Plugins can't add options: they are loaded after this compilation.
    static final List<String> JEKA_SRC_JAVA_OPTIONS = List.of("-proc:full", "-parameters");

    private static final String UNDERSCORE_PATTERN = "**/_*";

    // Replaced by 'jeka.classpath': still detected, to fail with a clear message
    private static final String LEGACY_CLASSPATH_PROP = "jeka.inject.classpath";

    private static final String[] PRIVATE_GLOB_PATTERN = {UNDERSCORE_PATTERN, "_*"};

    private static final JkPathMatcher JAVA_JEKA_SRC_MATCHER = JkPathMatcher.of(true, "**.java")
            .and(false, PRIVATE_GLOB_PATTERN);

    private static final JkPathMatcher JAVA_CLASS_MATCHER = JkPathMatcher.of(true, "**.class")
            .and(false, PRIVATE_GLOB_PATTERN);

    private static final JkPathMatcher KOTLIN_JEKA_SRC_MATCHER = JkPathMatcher.of(true, "**.kt")
            .and(false, PRIVATE_GLOB_PATTERN);

    private static final JkPathMatcher JAVA_DEF_SOURCE_MATCHER = JkPathMatcher.of(true, "**.java")
            .and(false, UNDERSCORE_PATTERN, "_*");

    private static final JkPathMatcher KOTLIN_DEF_SOURCE_MATCHER = JkPathMatcher.of(true, "**.kt")
            .and(false, UNDERSCORE_PATTERN, "_*");

    static final JkPathMatcher JAVA_OR_KOTLIN_SOURCE_MATCHER = JAVA_DEF_SOURCE_MATCHER.or(KOTLIN_DEF_SOURCE_MATCHER);

    private static final String NO_JDK_MSG = String.format(
            "The running Java platform %s is not a valid JDK (no javac found).%n" +
                    "Please provide a JDK by specifying 'jeka.java.version' in jeka.properties file.%n" +
                    "Or set JAVA_HOME environment variable to a valid JDK.", System.getProperty("java.home"));

    private static final Map<Path, Engine> MAP = new HashMap<>();

    final Path baseDir;

    private final boolean isMaster;

    private final JkDependencyResolver dependencyResolver;

    private final JkDependencySet commandLineDependencies;

    // Computed values

    private final JkProperties properties;

    private final Path jekaSrcDir;

    private final Path jekaSrcClassDir;

    private ClasspathSetupResult classpathSetupResult;

    private KBeanResolution kbeanResolution;

    private KBeanAction.Container actionContainer;

    private JkRunbase runbase;

    private Engine(boolean isMaster, Path baseDir,
                   JkRepoSet downloadRepos,
                   JkDependencySet commandLineDependencies) {

        this.baseDir = baseDir;
        this.isMaster = isMaster;
        this.commandLineDependencies = commandLineDependencies;
        this.properties = PropertiesHandler.constructProperties(baseDir, BehaviorSettings.INSTANCE.adminMode);
        this.jekaSrcDir = baseDir.resolve(JkLocator.JEKA_SRC_DIR);
        this.jekaSrcClassDir = baseDir.resolve(JkLocator.JEKA_SRC_CLASSES_DIR);

        // Set dependency resolver
        this.dependencyResolver = JkDependencyResolver.of(downloadRepos)
                .setUseFileSystemCache(true)
                .setFileSystemCacheDir(baseDir.resolve(JkLocator.JEKA_WORK_PATH).resolve("jeka-src-deps"));

        // In lenient mode, we ignore dep resolution failure
        this.dependencyResolver.getDefaultParams().setFailOnDependencyResolutionError(
                !BehaviorSettings.INSTANCE.forceMode);
    }

    /*
     * Dependencies declared in jeka.properties ('jeka.classpath') and in jeka-src (@JkDep), including private ones.
     */
    static JkDependencySet fullDependencies(Path baseDir, JkProperties properties,
                                            ParsedSourceInfo parsedSourceInfo) {
        if (properties.get(LEGACY_CLASSPATH_PROP) != null) {
            throw new JkException("Property '%s' is no longer supported: use '%s' instead.",
                    LEGACY_CLASSPATH_PROP, JkConstants.CLASSPATH_PROP);
        }
        String classpathProp = properties.get(JkConstants.CLASSPATH_PROP, "");
        List<JkDependency> jekaPropsDeps = Arrays.stream(classpathProp.split(" "))
                .flatMap(desc -> Arrays.stream(desc.split(",")))     // handle ' ' or ',' separators
                .map(String::trim)
                .filter(desc -> !desc.isEmpty())
                .map(desc -> JkDependency.of(baseDir, desc))
                .collect(Collectors.toList());
        return JkDependencySet.of(jekaPropsDeps)
                .and(parsedSourceInfo.getSanitizedDeps())
                .andVersionProvider(JkConstants.JEKA_VERSION_PROVIDER);
    }

    /*
     * Dependencies of the application hosted in jeka-src: all of them, unless private ones are declared.
     */
    static JkDependencySet exportedDependencies(ParsedSourceInfo parsedSourceInfo) {
        JkDependencySet deps = parsedSourceInfo.hasPrivateDependencies()
                ? parsedSourceInfo.getExportedDependencies()
                : parsedSourceInfo.getDependencies();
        return deps.andVersionProvider(JkConstants.JEKA_VERSION_PROVIDER);
    }

    static Engine of(boolean isMaster, Path baseDir, JkRepoSet downloadRepos,
                     JkDependencySet commandLineDependencies) {

        Path path = normalize(baseDir);


        // ensure only 1 baseProcessor per base
        return MAP.computeIfAbsent(path,
                key -> new Engine(isMaster, key, downloadRepos, commandLineDependencies));
    }

    static Path normalize(Path baseDir) {
        return baseDir.toAbsolutePath().normalize();
    }

    static void forgetAll() {
        MAP.clear();
    }

    Engine withBaseDir(Path baseDir) {
        return of(false, baseDir, this.dependencyResolver.getRepos(), this.commandLineDependencies);
    }

    @Override
    public final boolean equals(Object o) {
        if (!(o instanceof Engine)) return false;

        Engine engine = (Engine) o;
        return baseDir.equals(engine.baseDir);
    }

    @Override
    public int hashCode() {
        return baseDir.hashCode();
    }

    /*
     * Resolves the dependencies and compiles the sources of jeka-src, after doing the same for the base
     * directories it depends on. The result holds the classpaths to run with and to scan for KBeans.
     */
    ClasspathSetupResult resolveClassPaths() {

        if (classpathSetupResult != null) {
            return classpathSetupResult;
        }

        if (BehaviorSettings.INSTANCE.adminMode) {
            this.classpathSetupResult = ClasspathSetupResult.ofEmpty();
            return classpathSetupResult;
        }

        JkLog.debugStartTask("Resolve classpath for jeka-src");

        if (BehaviorSettings.INSTANCE.cleanWork) {
            Path workDir = baseDir.resolve(JkLocator.JEKA_WORK_PATH);
            JkLog.debug("Clean .jaka-work directory  %s ", workDir.toAbsolutePath().normalize());
            JkPathTree.of(workDir).deleteContent();
        }

        // That is nice that this clean occurs here, because it will happen for sub-basedir as well.
        if (BehaviorSettings.INSTANCE.cleanOutput) {
            Path outputDir = baseDir.resolve(JkLocator.OUTPUT_PATH);
            JkPathTree.of(outputDir).deleteContent();
            JkLog.verbose("Clean %s dir", outputDir);
        }

        // Parse info from source code
        JkLog.debugStartTask("Scan jeka-src code for finding dependencies");
        final ParsedSourceInfo parsedSourceInfo = SourceParser.of(this.baseDir).parse();

        Collection<Path> depBaseDirs = parsedSourceInfo.getDepBaseDirs();
        JkLog.debug("Dependency base-dirs for %s: %s", baseDir, depBaseDirs);
        JkLog.debugEndTask();

        // Compute and get the classpath from sub-dirs
        List<Engine> subEngines = depBaseDirs.stream()
                .map(this::withBaseDir)
                .collect(Collectors.toList());

        JkPathSequence addedClasspathFromSubDirs = subEngines.stream()
                .map(Engine::resolveClassPaths)
                .map(setupResult -> setupResult.runClasspath)
                .reduce(JkPathSequence.of(), JkPathSequence::and);

        // compute classpath to look in for finding KBeans
        JkDependencySet dependencies = commandLineDependencies
                .and(fullDependencies(baseDir, properties, parsedSourceInfo));

        JkPathSequence kbeanClasspath = JkPathSequence.of(dependencyResolver.resolveFiles(dependencies))
                .and(JkLocator.getJekaJarPath());

        if (BehaviorSettings.INSTANCE.skipCompile) {
            JkLog.debugEndTask();
            this.classpathSetupResult = compileLessClasspathResult(parsedSourceInfo, subEngines, kbeanClasspath,
                    withSubBaseDependencies(dependencies, subEngines));
            return this.classpathSetupResult;
        }

        // compute classpath for compiling 'jeka-src'
        JkPathSequence compileClasspath = kbeanClasspath
                .and(addedClasspathFromSubDirs)
                .and(JkPathTree.of(baseDir.resolve(JkConstants.JEKA_BOOT_DIR)).getFiles());

        // Compile jeka-src
        CompileResult compileResult = compileJekaSrc(compileClasspath, parsedSourceInfo.compileOptions);

        // Add the compilation result to the run classpath
        JkPathSequence runClasspath = compileClasspath.and(compileResult.extraClasspath).withoutDuplicates();

        // If private dependencies have been defined, this means that jeka-src is supposed to host
        // an application that wants to control its classpath. Thus, we only put the dependency explicitly
        // exported.
        final JkPathSequence exportedClasspath;
        final JkDependencySet exportedDependencies;
        if (parsedSourceInfo.hasPrivateDependencies()) {
            exportedDependencies = parsedSourceInfo.getExportedDependencies()
                    .andVersionProvider(JkConstants.JEKA_VERSION_PROVIDER);
            exportedClasspath = JkPathSequence.of(
                    dependencyResolver.resolveFiles(parsedSourceInfo.getExportedDependencies()));
        } else {
            exportedDependencies = parsedSourceInfo.getDependencies();
            exportedClasspath = compileClasspath;
        }

        // Prepare result and return
        this.classpathSetupResult = new ClasspathSetupResult(compileResult.success,
                runClasspath, kbeanClasspath, exportedClasspath, exportedDependencies, subEngines,
                withSubBaseDependencies(dependencies, subEngines));


        JkLog.debugEndTask();
        return classpathSetupResult;
    }

    /*
     * Adds the dependencies of the bases declared with @JkDep("other-base-dir"), which are already resolved, so that
     * the full dependencies match the jeka-src classpath (IDE source download, dependency reports). The KBean
     * classpath does not include them: KBeans of other bases are reached with @JkInject.
     */
    private static JkDependencySet withSubBaseDependencies(JkDependencySet dependencies, List<Engine> subEngines) {
        JkDependencySet result = dependencies;
        for (Engine subEngine : subEngines) {
            JkDependencySet subDependencies = subEngine.classpathSetupResult.fullDependencies;
            List<JkDependency> currentEntries = result.getEntries();
            List<JkDependency> newEntries = subDependencies.getEntries().stream()
                    .filter(dependency -> !currentEntries.contains(dependency))
                    .collect(Collectors.toList());
            result = result.and(newEntries).andVersionProvider(subDependencies.getVersionProvider());
        }
        return result;
    }

    KBeanResolution resolveKBeans() {
        if (kbeanResolution != null) {
            return kbeanResolution;
        }
        if (classpathSetupResult == null) {
            resolveClassPaths();
        }

        // Find all KBean class available for this
        List<String> kbeanClassNames = findKBeanClassNames();
        this.kbeanResolution = KBeanResolution.of(isMaster, this.properties, baseDir, kbeanClassNames,
                classpathSetupResult.compileSuccess, classpathSetupResult.runClasspath);
        return kbeanResolution;
    }

    JkRunbase getOrCreateRunbase(KBeanAction.Container actionContainer, boolean isMaster) {
        if (runbase != null) {
            return runbase;
        }
        this.actionContainer = actionContainer;

        runbase = new JkRunbase(baseDir);
        if (isMaster) {
            JkRunbase.setMaster(runbase);
        }
        runbase.setKbeanResolution(getKbeanResolution());
        runbase.setDependencyResolver(dependencyResolver);
        runbase.setClasspath(classpathSetupResult.runClasspath);
        runbase.setExportedClassPath(classpathSetupResult.exportedClasspath);
        runbase.setExportedDependencies(classpathSetupResult.exportedDependencies);
        runbase.setFullDependencies(classpathSetupResult.fullDependencies);
        runbase.assertValid(); // fail-fast. bugfix purpose


        // initialise runbase with resolved commands
        runbase.init(this.actionContainer, isMaster);
        return runbase;
    }

    void run() {
        runbase.run(actionContainer, true);
    }

    String defaultKBeanClassName(List<String> kbeanClassNames, List<String> localKbeanClassNames) {
        Iterable<Path> runClasspath = classpathSetupResult == null ? List.of() : classpathSetupResult.runClasspath;
        return DefaultKBeanResolver.get(isMaster, this.properties, kbeanClassNames, localKbeanClassNames, runClasspath);
    }

    JkRunbase getRunbase() {
        return runbase;
    }

    ClasspathSetupResult getClasspathSetupResult() {
        return classpathSetupResult;
    }

    KBeanResolution getKbeanResolution() {
        return kbeanResolution;
    }

    private CompileResult compileJekaSrc(JkPathSequence classpath, List<String> compileOptions) {

        JkPathSequence extraClasspath = JkPathSequence.of();
        boolean hasKotlinSources = hasKotlinSource();

        // Avoid compilation if sources didn't change
        EngineCompilationUpdateTracker updateTracker = new EngineCompilationUpdateTracker(baseDir);
        if (!updateTracker.needRecompile(classpath)) {
            if (hasKotlinSources) {
                JkPathSequence kotlinStdLibPath = updateTracker.readKotlinLibsFile();
                extraClasspath = extraClasspath.and(kotlinStdLibPath);
            }
            extraClasspath = extraClasspath.and(jekaSrcClassDir);
            return new CompileResult(true, extraClasspath);
        }

        // Remove the classes of deleted or renamed sources
        JkPathTree.of(jekaSrcClassDir).deleteContent();

        // Compile Kotlin code if any
        KotlinCompileResult kotlinCompileResult = new KotlinCompileResult(true, JkPathSequence.of());
        if (hasKotlinSource()) {
            kotlinCompileResult = compileWithKotlin(classpath, compileOptions);
            extraClasspath = extraClasspath.and(kotlinCompileResult.kotlinLibPath);
            updateTracker.updateKotlinLibs(kotlinCompileResult.kotlinLibPath);
        }

        // Compile  Java
        boolean javaCompileSuccess = compileJava(classpath, compileOptions);

        // Copy resources
        if (Files.isDirectory(jekaSrcDir)) {
            JkPathTree.of(jekaSrcDir)
                    .andMatching(false, "**/*.java", "*.java", "**/*.kt", "*.kt")
                    .copyTo(jekaSrcClassDir, StandardCopyOption.REPLACE_EXISTING);
        }

        // Prepare and return result
        if (JkLocator.isJekaProject(baseDir)) {
            updateTracker.updateJekaSrcHash();
        }
        extraClasspath = extraClasspath.and(jekaSrcClassDir);
        boolean globalSuccess = javaCompileSuccess && kotlinCompileResult.success;
        if (!globalSuccess && !BehaviorSettings.INSTANCE.forceMode) {
            throw new JkException("Compilation of %s failed.", jekaSrcDir);
        }

        return new CompileResult(globalSuccess, extraClasspath);
    }

    private boolean hasKotlinSource() {
        return JkPathTree.of(jekaSrcDir).andMatcher(KOTLIN_JEKA_SRC_MATCHER)
                .count(1, false) > 0;
    }

    private KotlinCompileResult compileWithKotlin(JkPathSequence classpath, List<String> compileOptions) {
        String kotVer = properties.get(JkKotlinCompiler.KOTLIN_VERSION_OPTION);
        if (StringUtils.isBlank(kotVer)) {
            String message = String.format( "No Kotlin version has been defined for %s.%n" +
                            " Please, mention 'jeka.kotlin.version=xxx' in %s.",
                    baseDir,
                    baseDir.resolve(JkLocator.PROPERTIES_FILE));
            if (BehaviorSettings.INSTANCE.forceMode) {
                JkLog.warn(message);
                return new KotlinCompileResult(false, JkPathSequence.of());
            }
            throw new IllegalStateException(message);
        }
        JkKotlinCompiler kotlinCompiler = JkKotlinCompiler.ofJvm(dependencyResolver.getRepos(), kotVer)
                .setLogOutput(true)
                .setFailOnError(!BehaviorSettings.INSTANCE.forceMode)
                .addOption("-nowarn");
        compileOptions.forEach(kotlinCompiler::addOption);
        JkPathSequence kotlinClasspath = classpath.and(kotlinCompiler.getStdJdk8Lib());
        final JkKotlinJvmCompileSpec kotlinCompileSpec = JkKotlinJvmCompileSpec.of()
                .setClasspath(kotlinClasspath)
                .setSources(JkPathTreeSet.ofRoots(jekaSrcDir))
                .setOutputDir(jekaSrcClassDir);
        if (JkLog.isVerbose()) {
            kotlinCompiler.addOption("-verbose");
        }

        // perform compilation in console spinner
        boolean success = kotlinCompiler.compile(kotlinCompileSpec);

        return new KotlinCompileResult(success, kotlinCompiler.getStdJdk8Lib());
    }

    private boolean compileJava(JkPathSequence classpath, List<String> compileOptions) {
        final JkPathTree jekaSource = JkPathTree.of(jekaSrcDir).andMatcher(JAVA_JEKA_SRC_MATCHER);
        JkJavaCompileSpec javaCompileSpec = JkJavaCompileSpec.of()
                .setClasspath(classpath.and(jekaSrcClassDir)) // for handling compiled kotlin code
                .setOutputDir(jekaSrcClassDir)
                .setSources(jekaSource.toSet())
                .addOptions(JEKA_SRC_JAVA_OPTIONS)
                .addOptions(compileOptions);
        if (javaCompileSpec.getSources().containFiles() && ToolProvider.getSystemJavaCompiler() == null) {
            throw new JkException(NO_JDK_MSG);
        }
        if (jekaSource.containFiles()) {
            return JkJavaCompilerToolChain.of().compile(javaCompileSpec) != JkJavaCompilerToolChain.Status.FAILED;
        }
        JkLog.verbose("jeka-src dir does not contain sources. Skip compile");
        return true;
    }

    private List<String> findKBeanClassNames() {

        // Find classes in jeka-src-classes, by reading their class file headers. Superclasses outside jeka-src
        // (e.g. a KBean of a plugin) are read from the run classpath.
        final List<String> jekaSrcKBeans;
        if (JkPathTree.of(jekaSrcClassDir).withMatcher(JAVA_CLASS_MATCHER).containFiles()
                && !BehaviorSettings.INSTANCE.skipCompile) {

            // Only used for reading superclasses: closed afterward, to not keep files open
            try (URLClassLoader runClassloader = (URLClassLoader) JkClassLoader.of(classpathSetupResult.runClasspath,
                    ClassLoader.getPlatformClassLoader()).get()) {
                jekaSrcKBeans = KBeanClassScanner.find(Collections.singletonList(jekaSrcClassDir), runClassloader);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        } else {
            jekaSrcKBeans = Collections.emptyList();
        }

        // Jars (and class dirs) of the classpath declare their KBeans in META-INF/jeka-kbeans: they are not scanned.
        JkPathSequence kbeanClasspath = classpathSetupResult.kbeanClasspath;
        List<Path> declaringEntries = new LinkedList<>(kbeanClasspath.toList());
        final List<String> ideKBeans;
        if (BehaviorSettings.INSTANCE.skipCompile) {

            // jeka-src is not compiled by JeKa but probably by the IDE, in class dirs of the parent classloaders:
            // these dirs are scanned, as jeka-src-classes is. Jars of the IDE classpath declare their KBeans.
            try (URLClassLoader depClassloader = (URLClassLoader) JkClassLoader.of(kbeanClasspath).get()) {
                ideKBeans = KBeanClassScanner.find(classDirs(depClassloader), depClassloader);
                declaringEntries.addAll(KBeanDeclarations.entriesHavingDeclaration(depClassloader));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        } else {
            ideKBeans = Collections.emptyList();
        }
        List<String> declaredKBeans = KBeanDeclarations.read(declaringEntries, JkLocator.getJekaJarPath());

        // Written for IDE tools, which read the KBeans of a base dir from these files
        if (JkLocator.isJekaProject(baseDir)) {
            Path workDir = baseDir.resolve(JkLocator.JEKA_WORK_PATH);
            kbeanClasspath.writeTo(workDir.resolve(JkConstants.KBEAN_CLASSPATH_CACHE_FILE));
            IterableUtils.writeStringsTo(workDir.resolve(JkConstants.KBEAN_CLASS_NAMES_CACHE_FILE), "\n",
                    declaredKBeans);
        }

        // Prepare and return result
        Set<String> result = new LinkedHashSet<>(jekaSrcKBeans);
        result.addAll(ideKBeans);
        result.addAll(declaredKBeans);
        return new LinkedList<>(result);
    }

    /*
     * Returns the class dirs visible from the specified class loader: those of the URL class loaders of its
     * hierarchy, and those of the application class path (the IDE one when running from the IDE).
     */
    private static List<Path> classDirs(ClassLoader classLoader) {
        Set<Path> entries = new LinkedHashSet<>();
        for (ClassLoader current = classLoader; current != null; current = current.getParent()) {
            if (current instanceof URLClassLoader) {
                for (java.net.URL url : ((URLClassLoader) current).getURLs()) {
                    if ("file".equals(url.getProtocol())) {
                        try {
                            entries.add(Paths.get(url.toURI()));
                        } catch (java.net.URISyntaxException | RuntimeException e) {
                            JkLog.debug("Skip class path entry %s: %s", url, e);
                        }
                    }
                }
            }
        }
        entries.addAll(classPathDirCandidates(System.getProperty("java.class.path", "")));
        return entries.stream()
                .filter(Files::isDirectory)
                .map(path -> path.toAbsolutePath().normalize())
                .distinct()
                .collect(Collectors.toList());
    }

    /*
     * The entries of a class path string that may be class dirs. An entry whose last element is '*' stands for the
     * jars of its directory (the JeKa scripts put 'jeka-boot/*' in the class path), so it is skipped, as are entries
     * that are not valid paths: on Windows, Paths.get rejects '*'.
     */
    static List<Path> classPathDirCandidates(String classPath) {
        List<Path> result = new ArrayList<>();
        for (String entry : classPath.split(java.io.File.pathSeparator)) {
            if (entry.isBlank() || entry.equals("*") || entry.endsWith("/*")
                    || entry.endsWith(java.io.File.separator + "*")) {
                continue;
            }
            try {
                result.add(Paths.get(entry));
            } catch (InvalidPathException e) {
                JkLog.debug("Class path entry %s skipped: %s", entry, e.getMessage());
            }
        }
        return result;
    }

    static class ClasspathSetupResult {

        final JkPathSequence runClasspath;
        final JkPathSequence kbeanClasspath;
        final JkPathSequence exportedClasspath;
        final JkDependencySet exportedDependencies;
        final boolean compileSuccess;
        final JkDependencySet fullDependencies;
        final List<Engine> subEngines;

        ClasspathSetupResult(boolean compileSuccess,
                             JkPathSequence runClasspath,  // The full classpath to run Jeka upon
                             JkPathSequence kbeanClasspath, // The classpath to find in KBeans
                             JkPathSequence exportedClasspath,
                             JkDependencySet exportedDependencies,
                             List<Engine> subEngines,
                             JkDependencySet fullDependencies) {
            this.compileSuccess = compileSuccess;
            this.runClasspath = runClasspath;
            this.kbeanClasspath = kbeanClasspath;  // does not contain jeka-src-classes
            this.exportedClasspath = exportedClasspath;
            this.exportedDependencies = exportedDependencies;
            this.subEngines = subEngines;
            this.fullDependencies = fullDependencies;
        }

        static ClasspathSetupResult ofEmpty() {
            return new ClasspathSetupResult(
                    true,
                    JkPathSequence.of(),
                    JkPathSequence.of(JkLocator.getJekaJarPath()),
                    JkPathSequence.of(),
                    JkDependencySet.of(),
                    List.of(),
                    JkDependencySet.of());
        }
    }



    // For test-purpose only
    void setKBeanResolution(KBeanResolution kbeanResolution) {
        this.kbeanResolution = kbeanResolution;
    }

    private static class KotlinCompileResult {

        final boolean success;

        final JkPathSequence kotlinLibPath;


        public KotlinCompileResult(boolean success, JkPathSequence kotlinLibPath) {
            this.success = success;
            this.kotlinLibPath = kotlinLibPath;
        }
    }

    private static class CompileResult {

        final boolean success;

        private final JkPathSequence extraClasspath;

        CompileResult(boolean success, JkPathSequence extraClasspath) {
            this.success = success;
            this.extraClasspath = extraClasspath;
        }
    }

    private ClasspathSetupResult compileLessClasspathResult(
            ParsedSourceInfo parsedSourceInfo,
            List<Engine> subBaseDirs,
            JkPathSequence classpath,
            JkDependencySet fullDependencies) {

        return new ClasspathSetupResult(
                true,
                classpath,
                classpath,
                JkPathSequence.of(
                        dependencyResolver.resolveFiles(parsedSourceInfo.getExportedDependencies())),
                parsedSourceInfo.getExportedDependencies()
                        .andVersionProvider(JkConstants.JEKA_VERSION_PROVIDER),
                subBaseDirs,
                fullDependencies);
    }

}
