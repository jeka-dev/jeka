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

package dev.jeka.core.api.kotlin;

import dev.jeka.core.api.depmanagement.*;
import dev.jeka.core.api.depmanagement.resolution.JkDependencyResolver;
import dev.jeka.core.api.file.JkPathFile;
import dev.jeka.core.api.file.JkPathMatcher;
import dev.jeka.core.api.file.JkPathSequence;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.java.JkJavaCompilerToolChain;
import dev.jeka.core.api.java.JkJavaProcess;
import dev.jeka.core.api.system.*;
import dev.jeka.core.internal.utils.AssertUtils;
import dev.jeka.core.internal.utils.CdsArchive;
import dev.jeka.core.internal.utils.PathUtils;
import dev.jeka.core.internal.utils.StringUtils;
import dev.jeka.core.internal.utils.SystemUtils;

import com.sun.management.HotSpotDiagnosticMXBean;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.lang.management.ManagementFactory;
import java.lang.reflect.InvocationTargetException;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * A Kotlin compiler, either installed on the host machine (command line) or downloaded and managed by JeKa
 * for a given Kotlin version.
 */
public final class JkKotlinCompiler {

    /**
     * Represents the possible target platforms for the Kotlin compiler.
     */
    public enum Target {
        JAVA, JS
    }

    /**
     * Coordinates of the Kotlin compiler, without version.
     */
    public static final String KOTLIN_COMPILER_COORDINATES = "org.jetbrains.kotlin:kotlin-compiler:";

    /**
     * Name of the property holding the Kotlin version used by {@link #ofJvm(JkRepoSet)}.
     */
    public static final String KOTLIN_VERSION_OPTION = "jeka.kotlin.version";

    /**
     * Matcher accepting Kotlin source files.
     */
    public static final JkPathMatcher KOTLIN_SOURCE_MATCHER = JkPathMatcher.of("**/*.kt", "*.kt");

    private static final String KOTLIN_HOME = "KOTLIN_HOME";

    private static final String DIGEST = "SHA-256";

    // 'false' runs the compiler in its own JVM, as with JVM options
    private static final String IN_PROCESS_OPTION = "jeka.kotlin.compiler.inProcess";

    /**
     * Name of the property that turns off incremental compilation, when set to <code>false</code>.
     */
    public static final String INCREMENTAL_OPTION = "jeka.kotlin.compiler.incremental";

    // The first one tested with the incremental compilation of JeKa
    private static final JkVersion INCREMENTAL_MIN_VERSION = JkVersion.of("2.4.0");

    private static final long MIN_CODE_CACHE = 128L * 1024 * 1024;

    // The libraries are in the classpath
    private static final List<String> NO_LIBS = List.of("-no-stdlib", "-no-reflect");

    private static final Map<String, KotlinIncrementalCompiler> INCREMENTAL_COMPILERS = new ConcurrentHashMap<>();

    private static final Map<String, ClassLoader> CLASS_LOADERS = new ConcurrentHashMap<>();

    // Exit code of kotlinc when the sources have errors. The others, as 2, tell that the compiler failed.
    private static final int COMPILATION_ERROR = 1;

    /**
     * Coordinates of the <i>all-open</i> compiler plugin, without version.
     */
    public static final String ALLOPEN_PLUGIN_COORDINATES = "org.jetbrains.kotlin:kotlin-allopen-compiler-plugin";

    /**
     * Id of the <i>all-open</i> compiler plugin, used in plugin options.
     */
    public static final String ALLOPEN_PLUGIN_ID = "org.jetbrains.kotlin.allopen";

    /**
     * Id of the <i>no-arg</i> compiler plugin, used in plugin options.
     */
    public static final String NOARG_PLUGIN_ID = "org.jetbrains.kotlin.noarg";

    /**
     * Id of the <i>kotlinx serialization</i> compiler plugin, used in plugin options.
     */
    public static final String SERIALIZATION_PLUGIN_ID = "org.jetbrains.kotlin.plugin.serialization";

    private boolean failOnError = true;

    private boolean logOutput = JkLog.isVerbose();

    private boolean logCommand = JkLog.isVerbose();

    private final List<String> jvmOptions = new LinkedList<>();

    private final List<String> options = new LinkedList<>();

    private JkRepoSet repos = JkRepoSet.of(JkRepo.ofMavenCentral());

    private final List<Plugin> plugins = new LinkedList<>();

    private final String command;

    private final JarsVersionAndTarget jarsVersionAndTarget;

    private String cachedVersion;  // for commandline compiler

    private JkKotlinCompiler(String command, JarsVersionAndTarget jarsVersionAndTarget) {
        super();
        this.command = command;
        this.jarsVersionAndTarget = jarsVersionAndTarget;
    }

    // For the tests
    static JkKotlinCompiler ofJars(JkPathSequence jars, String version) {
        return new JkKotlinCompiler(null, new JarsVersionAndTarget(() -> jars, version, Target.JAVA, null));
    }

    /**
     * Creates a {@link JkKotlinCompiler} running the specified command. The command must be reachable from the
     * working directory, or from the PATH. Examples of command are "kotlinc", "kotlinc-native",
     * "/my/kotlin/home/kotlin-js", ... On Windows, ".bat" is appended if missing.
     */
    public static JkKotlinCompiler ofCommand(String command) {
        String effectiveCommand = command;
        if (SystemUtils.IS_WINDOWS && !command.toLowerCase().endsWith(".bat")) {
            effectiveCommand = command + ".bat";
        }
        return new JkKotlinCompiler(effectiveCommand, null);
    }

    /**
     * Creates a {@link JkKotlinCompiler} running the specified command, located in the <code>bin</code> directory
     * of <code>KOTLIN_HOME</code>. Examples of command are "kotlinc", "kotlin-jvm", "kotlin-js".
     *
     * @throws IllegalStateException if the <code>KOTLIN_HOME</code> environment variable is not defined.
     */
    public static JkKotlinCompiler ofKotlinHomeCommand(String command) {
        String kotlinHome = System.getenv(KOTLIN_HOME);
        AssertUtils.state(kotlinHome != null, "%s", KOTLIN_HOME
                + " environment variable is not defined. "
                + "Please define this environment variable in order to compile Kotlin sources.");
        String commandPath = kotlinHome + File.separator + "bin" + File.separator + command;
        return ofCommand(commandPath);
    }

    /**
     * Creates a {@link JkKotlinCompiler} of the specified Kotlin version for the specified target platform. The
     * compiler is downloaded from the specified repos, unless already present in the JeKa cache.
     */
    public static JkKotlinCompiler ofTarget(
            JkRepoSet repos,
            Target target,
            @JkDepSuggest(versionOnly = true, hint = KOTLIN_COMPILER_COORDINATES) String kotlinVersion) {

        // Downloaded when used: the incremental compilation has its own compiler
        return new JkKotlinCompiler(null, new JarsVersionAndTarget(
                () -> fetch(repos, KOTLIN_COMPILER_COORDINATES + kotlinVersion, "Kotlin compiler " + kotlinVersion,
                        getLibsDir(kotlinVersion)),
                kotlinVersion, target, repos));
    }

    private static JkPathSequence fetch(JkRepoSet repos, String coordinate, String name, Path dir) {
        JkPathTree tree = JkPathTree.of(dir);
        if (tree.exists() && tree.containFiles()) {
            return JkPathSequence.of(tree.getFiles());
        }
        JkLog.startTask("Downloading " + name);
        JkPathSequence files;
        try {
            files = JkDependencyResolver.of(repos)
                    .resolve("fetching " + name, JkDependencySet.of().and(coordinate))
                    .assertNoError()
                    .getFiles();
        } finally {
            JkLog.endTask();
        }
        install(files.toList(), dir);
        return files;
    }

    /**
     * Creates a {@link JkKotlinCompiler} for the JVM, of the specified version, downloaded from the specified repos.
     *
     * @param repos The repository set to download the Kotlin compiler from.
     * @param version The version of Kotlin to use.
     *
     * @throws IllegalArgumentException if <code>version</code> is null.
     */
    public static JkKotlinCompiler ofJvm(
            JkRepoSet repos,
            @JkDepSuggest(versionOnly = true, hint = KOTLIN_COMPILER_COORDINATES) String version) {

        AssertUtils.argument(version != null, "Kotlin version cannot be null. You mist provide one.");
        return ofTarget(repos, Target.JAVA, version);
    }

    /**
     * Creates a {@link JkKotlinCompiler} for the JVM, of the version specified by the <code>jeka.kotlin.version</code>
     * property, downloaded from the specified repos. If the property is not set, it uses the <code>kotlinc</code>
     * command of <code>KOTLIN_HOME</code>.
     *
     * @param repos The repository set to download the Kotlin compiler from.
     */
    public static JkKotlinCompiler ofJvm(JkRepoSet repos) {
        JkProperties props = JkProperties.ofStandardProperties();
        String version = props.get(KOTLIN_VERSION_OPTION);
        if (version == null) {
            JkLog.info("No jeka.kotlin.version specified, try to resolce Kotlin compiler on local machine");
            return ofKotlinHomeCommand("kotlinc");
        }
        JkLog.info("Kotlin JVM compiler resoled to version " + version);
        return ofJvm(repos, version);
    }

    /**
     * Returns <code>true</code> if this compiler is provided by the host machine, meaning it has not been
     * downloaded and managed by JeKa.
     */
    public boolean isProvidedCompiler() {
        return command != null;
    }

    /**
     * Returns the version of Kotlin this compiler stands for. If this compiler is provided by the host machine,
     * the version is obtained by running the command with <code>-version</code>.
     */
    public String getVersion() {
        if (jarsVersionAndTarget != null) {
            return jarsVersionAndTarget.version;
        }
        if (cachedVersion != null) {
            return cachedVersion;
        }
        List<String> lines = JkProcess.of(command, "-version").setCollectStdout(true).exec().getStdoutAsMultiline();
        String line = lines.get(0);
        cachedVersion=  line.split(" ")[2].trim();
        return cachedVersion;
    }

    /**
     * Returns the path of the Kotlin stdlib jar: the one of <code>KOTLIN_HOME</code> if the compiler is provided by
     * the host machine, otherwise the one of the compiler version, downloaded from the repos.
     */
    public Path getStdLib() {
        if (isProvidedCompiler()) {
            String value = System.getenv(KOTLIN_HOME);
            AssertUtils.state(value != null, "%s", KOTLIN_HOME + " environment variable is not defined.");
            return Paths.get(value).resolve("lib/kotlin-stdlib.jar");
        }
        JkCoordinate coordinate = JkCoordinate.of(JkKotlinModules.STDLIB).withVersion(this.getVersion());
        return JkCoordinateFileProxy.of(repos, coordinate).get();
    }

    /**
     * Returns the jars of the Kotlin stdlib, including its JDK 7 and JDK 8 extensions, taken from
     * <code>KOTLIN_HOME</code> or from the downloaded compiler.
     */
    public JkPathSequence getStdJdk8Lib() {
        final Path jarDir;
        if (isProvidedCompiler()) {
            String value = System.getenv(KOTLIN_HOME);
            AssertUtils.state(value != null, "%s", KOTLIN_HOME + " environment variable is not defined.");
            jarDir = Paths.get(value).resolve("lib");
            return JkPathSequence.of()
                    .and(jarDir.resolve("kotlin-stdlib.jar"))
                    .and(jarDir.resolve("kotlin-stdlib-jdk7.jar"))
                    .and(jarDir.resolve("kotlin-stdlib-jdk8.jar"));
        } else {
            jarsVersionAndTarget.jars();  // downloaded if missing
            jarDir = getLibsDir(getVersion());
            return JkPathSequence.of()
                    .and(jarDir.resolve(String.format("kotlin-stdlib-%s.jar", getVersion())))
                    .and(jarDir.resolve(String.format("kotlin-stdlib-jdk7-%s.jar", getVersion())))
                    .and(jarDir.resolve(String.format("kotlin-stdlib-jdk8-%s.jar", getVersion())));
        }

    }

    /**
     * Sets whether a compilation error throws an exception. Default is <code>true</code>.
     */
    public JkKotlinCompiler setFailOnError(boolean fail) {
        this.failOnError = fail;
        return this;
    }

    /**
     * Sets whether the compiler command is logged.
     */
    public JkKotlinCompiler setLogCommand(boolean log) {
        this.logCommand = log;
        return this;
    }

    /**
     * Sets whether the compiler output is logged.
     */
    public JkKotlinCompiler setLogOutput(boolean log) {
        this.logOutput = log;
        return this;
    }

    /**
     * Returns the repositories used to fetch the stdlib and plugins.
     */
    public JkRepoSet getRepos() {
        return repos;
    }

    /**
     * Sets the repositories used to fetch the stdlib and plugins.
     */
    public JkKotlinCompiler setRepos(JkRepoSet repos) {
        this.repos = repos;
        return this;
    }

    /**
     * Adds an option to pass to the JVM running the compiler.
     */
    public JkKotlinCompiler addJvmOption(String option) {
        this.jvmOptions.add(toWindowsArg(option));
        return this;
    }

    /**
     * Adds a plugin option to the Kotlin compiler, as <code>-P plugin:[pluginId]:[name]=[value]</code>.
     */
    public JkKotlinCompiler addPluginOption(String pluginId, String name, String value) {
        this.options.addAll(toPluginOption(pluginId, name, value));
        return this;
    }

    List<String> toPluginOption(String pluginId, String name, String value) {
        List<String> result = new ArrayList<>();
        result.add("-P");
        result.add("plugin:" + pluginId + ":" + name + "=" + value);
        return result;
    }

    /**
     * Adds a plugin JAR file to the Kotlin compiler.
     */
    public JkKotlinCompiler addPlugin(Path pluginJar) {
        Plugin plugin = new Plugin();
        plugin.jar = pluginJar;
        plugins.add(plugin);
        return this;
    }

    /**
     * Instructs this compiler to use the plugin identified by the specified coordinates.
     * If the coordinates do not mention the version, the Kotlin version of this compiler is used.<p>
     * {@link JkKotlinModules} provides constants for the most common plugin coordinates.
     */
    public JkKotlinCompiler addPlugin(@JkDepSuggest(hint = "org.jetbrains.kotlin:") String coordinate) {
        Plugin plugin = new Plugin();
        if (StringUtils.isBlank(coordinate)) {
            plugin.pluginCoordinate = null;
        } else {
            JkCoordinate effectiveCoordinate = JkCoordinate.of(coordinate);
            if (effectiveCoordinate.getVersion().isUnspecified()) {
                effectiveCoordinate = effectiveCoordinate.withVersion(getVersion());
            }
            plugin.pluginCoordinate = effectiveCoordinate;
        }
        plugins.add(plugin);
        return this;
    }

    /**
     * Adds an option to the Kotlin compiler.
     */
    public JkKotlinCompiler addOption(String option) {
        this.options.add(toWindowsArg(option));
        return this;
    }

    /**
     * Compiles the sources of the specified spec to its output directory. Java sources of the spec are passed to
     * the compiler too, so that Kotlin code can reference them.
     *
     * @return <code>false</code> if a compilation error occurred.
     *
     * @throws IllegalStateException if a compilation error occurred and the <code>failOnError</code> flag is
     * <code>true</code>, or if the spec has no output dir.
     */
    @SuppressWarnings("unchecked")
    public boolean compile(JkKotlinJvmCompileSpec compileSpec) {
        if (compileSpec.getSources().count(1, false) == 0) {
            JkLog.warn("No source to compile in " + compileSpec.getSources());
            return true;
        }
        final Path outputDir = compileSpec.getOutputDir();
        List<String> effectiveOptions = new LinkedList<>(this.options);
        effectiveOptions.addAll(compileSpec.getOptions());
        if (outputDir == null) {
            throw new IllegalStateException("Output dir option (-d) has not been specified on the compiler. Specified options : " + effectiveOptions);
        }
        PathUtils.createDirectories(outputDir);

        JkLog.verboseStartTask("compile-kotlin-sources");
        JkLog.verbose("Compiling Kotlin sources " + compileSpec.getSources());
        if (JkLog.isVerbose()) {
            JkLog.verbose("Options: " + StringUtils.formatOptions(effectiveOptions));

        }
        final Result result = compileSpec.getCacheDir() == null ? run(compileSpec) : runWithCache(compileSpec);
        JkLog.verboseEndTask();
        if (!result.success) {
            if (failOnError) {
                throw new IllegalStateException(result.exitCode == COMPILATION_ERROR
                        ? "Kotlin compilation failed: see the errors above. --verbose shows the command."
                        : "Kotlin compiler failed with exit code " + result.exitCode + ".");
            }
            return false;
        }
        return true;
    }

    /**
     * Returns the plugins used by this compiler, as <code>-Xplugin=[jar path]</code> options.
     */
    public List<String> getPlugins() {
        return this.plugins.stream()
                .map(Plugin::toOption)
                .collect(Collectors.toList());
    }

    /**
     * Returns the plugin options (<code>-P</code> options) used by this compiler.
     */
    public List<String> getPluginOptions() {
        List<String> result = new LinkedList<>();
        for (Iterator<String> it = this.options.iterator(); it.hasNext();) {
            String option = it.next();
            if (option.equals("-P") && it.hasNext()) {
                result.add(option);
                result.add(it.next());
            }
        }
        return Collections.unmodifiableList(result);

    }

    /**
     * Returns the options passed to the compiler, including plugin options.
     */
    public List<String> getOptions() {
        return Collections.unmodifiableList(this.options);
    }

    private static Path getLibsDir(
            @JkDepSuggest(versionOnly = true, hint = KOTLIN_COMPILER_COORDINATES) String version) {

        return JkLocator.getCacheDir().resolve("kotlinc").resolve(version);
    }

    /**
     * Copies the files to a directory that appears at once, with all of them: several JeKa processes may do it at the
     * same time, as a build and 'android: emulator' on the first use. The first one wins, the others use its files.
     */
    static void install(List<Path> files, Path dir) {
        try {
            // Not a temp directory: only its owner could read it
            Path staging = Files.createDirectories(dir.resolveSibling(".installing-" + UUID.randomUUID()));
            try {
                for (Path file : files) {
                    Files.copy(file, staging.resolve(file.getFileName().toString()), StandardCopyOption.REPLACE_EXISTING);
                }
                moveUnlessInstalled(staging, dir);
            } finally {
                JkPathTree.of(staging).deleteRoot();
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void moveUnlessInstalled(Path staging, Path dir) throws IOException {
        try {
            Files.move(staging, dir);
        } catch (IOException e) {
            // The exception depends on the platform. All is well when another process has just installed the files.
            JkPathTree installed = JkPathTree.of(dir);
            if (installed.exists() && installed.containFiles()) {
                return;
            }
            if (!Files.deleteIfExists(dir)) {  // an empty one, left by an interrupted run
                throw e;
            }
            Files.move(staging, dir);
        }
    }

    // The compiler writes in the cache, whose classes are then copied to the output directory: it can hold other files,
    // as resources, and be emptied by each build.
    private Result runWithCache(JkKotlinJvmCompileSpec compileSpec) {
        Path classes = compileSpec.getCacheDir().resolve("classes");
        Path fingerprintFile = compileSpec.getCacheDir().resolve("fingerprint.txt");
        try {
            String fingerprint = fingerprint(compileSpec);  // before compiling: a source may change meanwhile
            String expected = Files.isRegularFile(fingerprintFile) ? Files.readString(fingerprintFile) : "";
            if (Files.isDirectory(classes) && expected.equals(fingerprint + JkPathTree.of(classes).checksum(DIGEST))) {
                JkLog.verbose("Kotlin sources, classpath and options unchanged: classes taken from %s", classes);
                JkPathTree.of(classes).copyTo(compileSpec.getOutputDir(), StandardCopyOption.REPLACE_EXISTING);
                return new Result(0);
            }
            Files.deleteIfExists(fingerprintFile);
            Path incrementalDir = compileSpec.getCacheDir().resolve("incremental");
            Result result = runIncrementally(compileSpec, classes, incrementalDir);
            if (result == null) {
                JkPathTree.of(incrementalDir).deleteRoot();
                JkPathTree.of(classes).createIfNotExists().deleteContent();
                result = run(compileSpec.copy().setOption("-d", classes.toString()));
            }
            if (result.success) {
                JkPathTree.of(classes).copyTo(compileSpec.getOutputDir(), StandardCopyOption.REPLACE_EXISTING);
                Files.writeString(fingerprintFile, fingerprint + JkPathTree.of(classes).checksum(DIGEST));
            }
            return result;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // Compiles the sources affected by the changes since the last time. Returns null to compile everything instead: when it
    // is turned off, not supported, or when it fails for another reason than the sources.
    private Result runIncrementally(JkKotlinJvmCompileSpec compileSpec, Path classes, Path workDir) throws IOException {
        List<Path> sources = new LinkedList<>(compileSpec.getSources()
                .andMatcher(KOTLIN_SOURCE_MATCHER.or(JkJavaCompilerToolChain.JAVA_SOURCE_MATCHER)).getFiles());
        if (!supportsIncremental(compileSpec) || sources.isEmpty()) {
            return null;
        }
        Path stateFile = workDir.resolve("state.txt");
        Thread thread = Thread.currentThread();
        ClassLoader previous = thread.getContextClassLoader();
        try {
            List<String> args = new LinkedList<>(NO_LIBS);
            args.addAll(compileSpec.copy().setOption("-d", "").getOptions());
            int outputDir = args.lastIndexOf("-d");
            args.subList(outputDir, outputDir + 2).clear();
            for (Plugin plugin : plugins) {
                args.add(plugin.toEmbeddableOption());
            }
            args.addAll(options);
            List<String> unquoted = args.stream().map(JkKotlinCompiler::unquote).toList();

            // The state is the one of these classes, compiled with these options. The classpath may differ: the compiler
            // finds what changed there.
            JkKotlinJvmCompileSpec withoutClasspath = compileSpec.copy().setOption("-cp", "").setOption("-d", "");
            // Its paths are absolute: it is useless in a copy of the project, or once the project is moved.
            String configuration = classes.toAbsolutePath().normalize() + "\n" + getVersion()
                    + withoutClasspath.getOptions() + options + getPlugins() + "\n";
            String state = Files.isRegularFile(stateFile) ? Files.readString(stateFile) : "";
            boolean usable = Files.isDirectory(classes)
                    && state.equals(configuration + JkPathTree.of(classes).checksum(DIGEST));
            if (!usable) {
                JkPathTree.of(workDir).deleteRoot();
                JkPathTree.of(classes).createIfNotExists().deleteContent();
            }
            Files.createDirectories(workDir);
            Files.deleteIfExists(stateFile);  // if this build is interrupted

            KotlinIncrementalCompiler compiler = incrementalCompiler();
            thread.setContextClassLoader(compiler.classLoader());
            KotlinIncrementalCompiler.Outcome outcome = compiler.compile(unquoted, sources, compileSpec.getClasspath(),
                    classes, workDir);
            if (outcome.success()) {
                CdsArchive.notifyKotlinCompilation("kotlin-" + jarsVersionAndTarget.version);
                Files.writeString(stateFile, configuration + JkPathTree.of(classes).checksum(DIGEST));
            } else if (usable) {
                Files.writeString(stateFile, state);  // the classes are restored
            }
            int exitCode = outcome.success() ? 0 : COMPILATION_ERROR;
            logMessages(exitCode, outcome.messages());
            return new Result(exitCode);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            JkLog.warn("Kotlin incremental compilation failed: compiling all the sources. -D%s=false turns it off. Cause: %s",
                    INCREMENTAL_OPTION, e);
            return null;
        } finally {
            thread.setContextClassLoader(previous);
        }
    }

    private boolean supportsIncremental(JkKotlinJvmCompileSpec compileSpec) {
        if (jarsVersionAndTarget == null || jarsVersionAndTarget.repos == null || jarsVersionAndTarget.target != Target.JAVA
                || !jvmOptions.isEmpty() || logCommand || !inProcess()
                || "false".equals(JkProperties.ofStandardProperties().get(INCREMENTAL_OPTION))) {
            return false;
        }
        if (INCREMENTAL_MIN_VERSION.isGreaterThan(JkVersion.of(jarsVersionAndTarget.version))) {
            return false;
        }
        // Plugins given as jars are made for the regular compiler
        return plugins.stream().allMatch(Plugin::hasEmbeddable)
                && options.stream().noneMatch(option -> unquote(option).startsWith("-Xplugin"))
                && compileSpec.getOptions().stream().noneMatch(option -> unquote(option).startsWith("-Xplugin"));
    }

    private KotlinIncrementalCompiler incrementalCompiler() throws ReflectiveOperationException {
        String version = jarsVersionAndTarget.version;
        KotlinIncrementalCompiler result = INCREMENTAL_COMPILERS.get(version);
        if (result == null) {
            JkPathSequence jars = fetch(jarsVersionAndTarget.repos, KotlinIncrementalCompiler.COORDINATES + version,
                    "Kotlin incremental compiler " + version,
                    JkLocator.getCacheDir().resolve("kotlinc-incremental").resolve(version));
            result = new KotlinIncrementalCompiler(
                    new URLClassLoader(toUrls(jars), ClassLoader.getPlatformClassLoader()), version);
            INCREMENTAL_COMPILERS.put(version, result);
        }
        return result;
    }

    // Of all that the compiler reads. Jars are identified by their size and date, as for the Java compilation.
    private String fingerprint(JkKotlinJvmCompileSpec compileSpec) throws IOException {
        StringBuilder parts = new StringBuilder();
        parts.append(command).append('\n').append(getVersion()).append('\n').append(jvmOptions).append('\n')
                .append(options).append('\n').append(compileSpec.getOptions()).append('\n');
        List<Path> read = new LinkedList<>();
        compileSpec.getClasspath().forEach(read::add);
        for (String plugin : getPlugins()) {
            parts.append(plugin).append('\n');
            read.add(Paths.get(plugin.substring(plugin.indexOf('=') + 1)));
        }
        for (Path entry : read) {
            parts.append(entry.toAbsolutePath().normalize());
            if (Files.isDirectory(entry)) {
                parts.append(' ').append(JkPathTree.of(entry).checksum(DIGEST));
            } else if (Files.exists(entry)) {
                parts.append(' ').append(Files.size(entry)).append(' ')
                        .append(Files.getLastModifiedTime(entry).toMillis());
            }
            parts.append('\n');
        }
        JkPathMatcher filter = KOTLIN_SOURCE_MATCHER.or(JkJavaCompilerToolChain.JAVA_SOURCE_MATCHER);
        for (Path source : compileSpec.getSources().andMatcher(filter).getFiles()) {
            parts.append(source.toAbsolutePath().normalize()).append(' ')
                    .append(JkPathFile.of(source).checksum(DIGEST)).append('\n');
        }
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance(DIGEST)
                    .digest(parts.toString().getBytes(StandardCharsets.UTF_8))) + "\n";
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private Result run(JkKotlinJvmCompileSpec compileSpec) {
        JkPathMatcher filter = KOTLIN_SOURCE_MATCHER.or(JkJavaCompilerToolChain.JAVA_SOURCE_MATCHER);
        final List<String> sourcePaths = new LinkedList<>();
        for (final Path file : compileSpec.getSources().andMatcher(filter).getFiles()) {
            sourcePaths.add(file.toString());

        }
        if (sourcePaths.isEmpty()) {
            JkLog.warn("No Kotlin source found in " + compileSpec.getSources());
            return new Result(0);
        }
        JkLog.verbose("%s files to compile.", sourcePaths.size());
        JkLog.verbose("Kotlin version : %s, Target JVM : %s", getVersion() ,compileSpec.getTargetVersion() );
        List<String> loggedOptions = new LinkedList<>(this.options);
        JkKotlinJvmCompileSpec effectiveSpec = compileSpec.copy();
        for (Plugin plugin : this.plugins) {
            effectiveSpec.addOptions(plugin.toOption());
            loggedOptions.add(plugin.toOption());
        }
        if (command == null && jvmOptions.isEmpty() && !logCommand && inProcess()) {
            List<String> args = new LinkedList<>(NO_LIBS);
            args.addAll(effectiveSpec.getOptions());
            args.addAll(options);
            args.addAll(sourcePaths);
            return runInProcess(args.stream().map(JkKotlinCompiler::unquote).toList());
        }
        JkAbstractProcess<?> kotlincProcess;
        if (command != null) {
            JkLog.verbose("Use kotlinc compiler : %s with options %s", command, StringUtils.formatOptions(loggedOptions));
            kotlincProcess = JkProcess.of(command)
                    .addParams(this.jvmOptions.stream()
                            .map(JkKotlinCompiler::toJavaOption)
                            .collect(Collectors.toList()));
        } else {
            JkPathSequence kotlincClasspath = jarsVersionAndTarget.jars();
            JkLog.verbose("Use Java-Kotlin compiler using jars: %n%s", kotlincClasspath.toPathMultiLine("  "));
            JkLog.verbose("Use Kotlin compiler with options %s", StringUtils.formatOptions(loggedOptions));
            kotlincProcess = JkJavaProcess.ofJava( "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler")
                    .setClasspath(kotlincClasspath)
                    .addJavaOptions(this.jvmOptions)
                    .addParams(NO_LIBS);
        }
        kotlincProcess
                    .addParams(toWindowsArgs(effectiveSpec.getOptions()))
                    .addParams(toWindowsArgs(options))
                    .addParams(toWindowsArgs(sourcePaths))
                    .setFailOnError(false)  // see logFailure
                    .setLogCommand(this.logCommand)
                    .setCollectStdout(!this.logOutput)
                    .setCollectStderr(!this.logOutput)
                    .setLogWithJekaDecorator(this.logOutput);
        final JkProcResult result = kotlincProcess.exec();
        if (!result.isSuccess() && failOnError) {
            logFailure(result, kotlincProcess.getParams());
        }
        return new Result(result.getExitCode());
    }

    // The compiler is loaded once in the JVM of JeKa: compiling the main sources warms it up for the test ones, and for
    // the other modules.
    private static boolean inProcess() {
        return !"false".equals(System.getProperty(IN_PROCESS_OPTION)) && isEnoughCodeCache(jvmOption("ReservedCodeCacheSize"));
    }

    // Without -XX:ReservedCodeCacheSize, a JVM limited to C1 reserves 48 MB for the compiled code. The compiler, with others
    // as D8, may fill it: the JVM then stops compiling, or fails.
    static boolean isEnoughCodeCache(long bytes) {
        if (bytes >= MIN_CODE_CACHE) {
            return true;
        }
        JkLog.verbose("The Kotlin compiler runs in its own JVM: the one of JeKa has too little room for compiled code. "
                + "Update the JeKa wrapper, or add -XX:ReservedCodeCacheSize=240m to JEKA_OPTS.");
        return false;
    }

    static long jvmOption(String name) {
        try {
            return Long.parseLong(ManagementFactory.getPlatformMXBean(HotSpotDiagnosticMXBean.class)
                    .getVMOption(name).getValue());
        } catch (RuntimeException e) {
            return Long.MAX_VALUE;  // another JVM than HotSpot
        }
    }

    private Result runInProcess(List<String> args) {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        Thread thread = Thread.currentThread();
        ClassLoader previous = thread.getContextClassLoader();
        int exitCode;
        try {
            ClassLoader classLoader = CLASS_LOADERS.computeIfAbsent(jarsVersionAndTarget.jars().toPath(),
                    key -> new URLClassLoader(toUrls(jarsVersionAndTarget.jars()), ClassLoader.getPlatformClassLoader()));
            thread.setContextClassLoader(classLoader);
            Class<?> compilerClass = classLoader.loadClass("org.jetbrains.kotlin.cli.jvm.K2JVMCompiler");
            Object compiler = compilerClass.getConstructor().newInstance();
            Object result = compilerClass.getMethod("exec", PrintStream.class, String[].class).invoke(compiler,
                    new PrintStream(output, true, StandardCharsets.UTF_8), args.toArray(new String[0]));
            exitCode = (int) result.getClass().getMethod("getCode").invoke(result);
        } catch (InvocationTargetException e) {
            throw new IllegalStateException("The Kotlin compiler crashed", e.getCause());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot run the Kotlin compiler " + jarsVersionAndTarget.version, e);
        } finally {
            thread.setContextClassLoader(previous);
        }
        if (exitCode == 0) {
            CdsArchive.notifyKotlinCompilation("kotlinc-" + jarsVersionAndTarget.version);  // not the same classes
        }
        if (exitCode != 0 && failOnError && exitCode != COMPILATION_ERROR) {
            JkLog.error("Arguments of the Kotlin compiler: %s", String.join(" ", args));
        }
        logMessages(exitCode, output.toString(StandardCharsets.UTF_8));
        return new Result(exitCode);
    }

    private void logMessages(int exitCode, String messages) {
        if (!messages.isBlank() && (logOutput || exitCode != 0 && failOnError)) {
            JkLog.getOutPrintStream().println(messages.stripTrailing());
            JkLog.getOutPrintStream().flush();
        }
    }

    private static URL[] toUrls(JkPathSequence jars) {
        List<URL> result = new LinkedList<>();
        for (Path jar : jars) {
            try {
                result.add(jar.toUri().toURL());
            } catch (MalformedURLException e) {
                throw new UncheckedIOException(e);
            }
        }
        return result.toArray(new URL[0]);
    }

    // An error in the sources: the messages of the compiler only. Its command holds the whole classpath, one line per
    // jar, which would hide them. It is shown when the compiler itself fails, as for a wrong option or a crash.
    private void logFailure(JkProcResult result, List<String> params) {
        if (result.getExitCode() != COMPILATION_ERROR && !logCommand) {
            JkLog.error("Command of the Kotlin compiler: %s", String.join(" ", params));
        }
        if (logOutput) {
            return;  // already shown
        }
        for (String output : List.of(result.getStdoutAsString(), result.getStderrAsString())) {
            if (!output.isBlank()) {
                JkLog.getOutPrintStream().println(output.stripTrailing());
            }
        }
        JkLog.getOutPrintStream().flush();
    }

    private static class Result {
        final boolean success;
        final int exitCode;

        Result(int exitCode) {
            this.success = exitCode == 0;
            this.exitCode = exitCode;
        }
    }

    private static List<String> toWindowsArgs(List<String> args) {
        return args.stream().map(JkKotlinCompiler::toWindowsArg).collect(Collectors.toList());
    }

    // Quotes are for the command line of a process only
    private static String unquote(String arg) {
        boolean quoted = SystemUtils.IS_WINDOWS && arg.length() > 1 && arg.startsWith("\"") && arg.endsWith("\"");
        return quoted ? arg.substring(1, arg.length() - 1) : arg;
    }

    private static String toWindowsArg(String arg) {
        if (!SystemUtils.IS_WINDOWS) {
            return arg;
        }
        if (arg.startsWith("\"") && arg.endsWith("\"")) {
            return arg;
        }
        if (arg.contains(" ") || arg.contains(";") || arg.contains(",") || arg.contains("=")) {
            return '"' + arg + '"';
        }
        return arg;
    }

    private static class JarsVersionAndTarget {

        private final Supplier<JkPathSequence> supplier;

        private JkPathSequence jars;

        final String version;

        final Target target;

        final JkRepoSet repos;  // null for given jars

        JarsVersionAndTarget(Supplier<JkPathSequence> supplier, String version, Target target, JkRepoSet repos) {
            AssertUtils.argument(version != null, "version cannot be null");
            AssertUtils.argument(target != null, "target cannot be null");
            this.supplier = supplier;
            this.version = version;
            this.target = target;
            this.repos = repos;
        }

        synchronized JkPathSequence jars() {
            if (jars == null) {
                jars = supplier.get();
            }
            return jars;
        }

        @Override
        public String toString() {
            return "JarsVersionAndTarget{" +
                    "version='" + version + '\'' +
                    ", target=" + target +
                    '}';
        }

    }

    private static String toJavaOption(String option) {
        String result = option.startsWith("-") ? option.substring(1) : option;
        return "-J" + result;
    }

    private class Plugin {

        Path jar;

        JkCoordinate pluginCoordinate;

        private Path getJar() {
            if (jar != null) {
                return jar;
            }
            return JkCoordinateFileProxy.of(repos, pluginCoordinate).get();
        }

        private String toOption() {
            return "-Xplugin=" + getJar();
        }

        // The compiler used for the incremental compilation has some packages renamed: Kotlin publishes its own plugins
        // for both, the second one named after the first one.
        private boolean hasEmbeddable() {
            return pluginCoordinate != null
                    && pluginCoordinate.getModuleId().getGroup().equals("org.jetbrains.kotlin")
                    && pluginCoordinate.getModuleId().getName().endsWith("-compiler-plugin");
        }

        private String toEmbeddableOption() {
            JkCoordinate embeddable = JkCoordinate.of(pluginCoordinate.getModuleId().getGroup() + ":"
                    + pluginCoordinate.getModuleId().getName() + "-embeddable")
                    .withVersion(pluginCoordinate.getVersion());
            return "-Xplugin=" + JkCoordinateFileProxy.of(repos, embeddable).get();
        }

    }

}
