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

package dev.jeka.core.api.java;

import dev.jeka.core.api.file.JkPathMatcher;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.system.JkProcess;
import dev.jeka.core.api.system.JkProperties;
import dev.jeka.core.internal.java.javac.JavacFileManagers;
import dev.jeka.core.internal.utils.CdsArchive;
import dev.jeka.core.internal.utils.PathUtils;
import dev.jeka.core.internal.utils.StringUtils;
import dev.jeka.core.internal.utils.SystemUtils;

import javax.tools.*;
import javax.tools.JavaCompiler.CompilationTask;
import java.io.File;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.nio.file.Paths;
import java.util.*;

/**
 * Compiler for Java source code. It uses either a {@link JavaCompiler} instance (in-process) or an external
 * <code>javac</code> process (forked mode).
 * The compiler is selected according to these rules:
 * <ul>
 *     <li>If a compiler tool is specified, compilation uses it.</li>
 *     <li>If a compiler process is specified, compilation uses it.</li>
 *     <li>If the target Java version is unknown or is the version of the running JDK, compilation uses the
 *         running JDK.</li>
 *     <li>Otherwise, compilation uses the JDK specified for this version in the JDK hints, or a JDK downloaded
 *         for this version. If the download fails, it falls back on the running JDK with <code>--release</code>.</li>
 * </ul>
 */
public final class JkJavaCompilerToolChain {

    private static final String JAVA_HOME_PROP = "java.home";

    /**
     * Outcome of a compilation.
     */
    public enum Status {
        SUCCESS, FAILED, NO_SOURCES
    }

    /**
     * Filter to consider only Java sources.
     */
    public static final PathMatcher JAVA_SOURCE_MATCHER = JkPathMatcher.of(true, "**/*.java", "*.java");

    private ToolOrProcess toolOrProcess = new ToolOrProcess(null, null, null);

    private String[] toolParams = new String[0];

    private JdkHints jdkHints = JdkHints.ofDefault();

    private String javaDistrib = "temurin";

    private boolean addCompilerModuleExportOptions = true;

    private JkJavaCompilerToolChain() {
    }

    /**
     * Creates a {@link JkJavaCompilerToolChain} without specifying a {@link JavaCompiler} instance or an external process.
     * The compiler is then selected at compile time, according to the target Java version.
     */
    public static JkJavaCompilerToolChain of() {
        return new JkJavaCompilerToolChain();
    }

    /**
     * Sets the in-process Java compiler tool to use, with extra options passed to it.
     * This replaces any compile process previously set.
     */
    public JkJavaCompilerToolChain setCompileTool(JavaCompiler tool, String... params) {
        this.toolOrProcess = new ToolOrProcess(tool, null);
        this.toolParams = params;
        return this;
    }

    /**
     * Sets the process used to compile. The process is typically a 'javac' command.
     * This replaces any compiler tool previously set.
     */
    public JkJavaCompilerToolChain setJavacProcess(JkProcess compileProcess) {
        this.toolOrProcess = new ToolOrProcess(null, compileProcess);
        return this;
    }

    /**
     * Sets the JDK hints: the available JDKs, and whether to prefer the in-process tool for compilation.
     * By default, the available JDKs are those of {@link JkJdks#ofStandardProperties()}.
     *
     * @param jdks The JDKs to use for compiling to specific Java versions.
     * @param preferInProcess If true, the in-process compiler tool is preferred over a <code>javac</code> process
     *                        when compiling with the running JDK.
     */
    public JkJavaCompilerToolChain setJdkHints(JkJdks jdks, boolean preferInProcess) {
        JdkHints hints = new JdkHints(jdks, preferInProcess);
        this.jdkHints = hints;
        return this;
    }

    /**
     * Sets the distribution of the JDKs downloaded when no JDK is available for the target version.
     * Default is <code>temurin</code>.
     */
    public JkJavaCompilerToolChain setJavaDistrib(String distrib) {
        this.javaDistrib = distrib;
        return this;
    }

    /**
     * Sets whether the options exporting the internal packages of <code>jdk.compiler</code> are added when compiling
     * in a forked process (see {@link JkJavaCompileSpec#addCompilerModuleExportOptions()}). Default is
     * <code>true</code>.
     */
    public JkJavaCompilerToolChain setAddCompilerModuleExportOptions(boolean add) {
        this.addCompilerModuleExportOptions = add;
        return this;
    }

    /**
     * Returns the distribution of the JDKs downloaded when no JDK is available for the target version.
     */
    public String getJavaDistrib() {
        return javaDistrib;
    }

    /**
     * Returns the JDKs explicitly specified to compile for specific Java versions. If none has been set with
     * {@link #setJdkHints(JkJdks, boolean)}, returns those of {@link JkJdks#ofStandardProperties()}.
     */
    public JkJdks getJdks() {
        if (jdkHints.jdks == null) {
            jdkHints = new JdkHints(JkJdks.ofStandardProperties(), jdkHints.preferTool);
        }
        return jdkHints.jdks;
    }

    /**
     * Sets whether the compilation with the running JDK is forked into an external <code>javac</code> process.
     * Compiling with another JDK is always forked.
     *
     * @param forkCompiler If true, the compilation is forked into an external process. If false, it runs in-process.
     */
    public JkJavaCompilerToolChain setForkCompiler(boolean forkCompiler) {
        this.jdkHints = new JdkHints(this.jdkHints.jdks, !forkCompiler);
        return this;
    }

    /**
     * Returns <code>true</code> if a compiler tool or a compile process has been set explicitly.
     */
    public boolean isToolOrProcessSpecified() {
        return toolOrProcess.isSpecified();
    }

    /**
     * Compiles the source files to the output directory. <br/>
     * This toolchain selects the most suitable JDK to perform the compilation.
     *
     * @param targetVersion Can be <code>null</code>. The Java version to compile for, which selects the JDK
     *                    running <i>javac</i>. If <code>null</code>, it is inferred from the compile spec.
     * @param compileSpec Contains the sources, versions and other options to pass to the Java compiler.
     *
     * @return {@link Status#NO_SOURCES} if there is no Java source to compile, {@link Status#FAILED} if
     * a compilation error occurred, {@link Status#SUCCESS} otherwise.
     *
     * @throws IllegalArgumentException if the compile spec has no output dir.
     */
    public Status compile(JkJavaVersion targetVersion, JkJavaCompileSpec compileSpec) {
        final Path outputDir = compileSpec.getOutputDir();
        List<String> options = compileSpec.getOptions();
        if (outputDir == null) {
            throw new IllegalArgumentException("Output dir option (-d) has not been specified on the compiler." +
                    " Specified options : " + StringUtils.readableCommandAgs("    ", options));
        }
        if (!compileSpec.getSources().andMatcher(JAVA_SOURCE_MATCHER).containFiles()) {
            JkLog.warn("No Java source files found in %s", compileSpec.getSources());
            return Status.NO_SOURCES;
        }
        PathUtils.createDirectories(outputDir);

        JkLog.verboseStartTask("run-compiler");
        JkLog.verbose("sources      : " + compileSpec.getSources());
        JkLog.verbose("class dir    : " + compileSpec.getOutputDir());
        JkLog.verbose("source count : " + compileSpec.getSources().count(Integer.MAX_VALUE, false));

        JkLog.debug("with options : " );
        JkLog.debug(StringUtils.readableCommandAgs("    ", compileSpec.getOptions()));

        JkJavaVersion effectiveJavaVersion = Optional.ofNullable(targetVersion)
                .orElse(compileSpec.minJavaVersion());
        final boolean result = runCompiler(effectiveJavaVersion, compileSpec);
        JkLog.verboseEndTask();
        return result ? Status.SUCCESS : Status.FAILED;
    }

    /**
     * @see #compile(JkJavaVersion, JkJavaCompileSpec)
     */
    public Status compile(JkJavaCompileSpec compileSpec) {
        return compile(null, compileSpec);
    }

    /**
     * Runs the annotation processors on the sources of the compile spec, without compiling them.
     * The <code>-proc:only</code> option is added automatically. The generated sources are written to the
     * directory given by the <code>-s</code> option, which is mandatory.
     */
    public Status runAnnotationProcessors(JkJavaVersion targetVersion, JkJavaCompileSpec compileSpec) {
        final Path outputDir = compileSpec.getGeneratedSourceOutputDir();
        List<String> options = new LinkedList<>(compileSpec.getOptions());
        JkJavaCompileSpec spec = compileSpec.copy();
        spec.prependOptions("-proc:only");

        if (outputDir == null) {
            throw new IllegalArgumentException("Output dir option (-s) has not been specified on the compiler." +
                    " Specified options : " + StringUtils.readableCommandAgs("    ", options));
        }
        if (!spec.getSources().andMatcher(JAVA_SOURCE_MATCHER).containFiles()) {
            JkLog.warn("No Java source files found in %s", spec.getSources());
            return Status.NO_SOURCES;
        }
        PathUtils.createDirectories(outputDir);

        JkLog.verboseStartTask("run-compiler-annotation-processor");
        JkLog.verbose("sources      : " + spec.getSources());
        JkLog.verbose("Generated source dir    : " + spec.getGeneratedSourceOutputDir());

        JkLog.debug("with options : " );
        JkLog.debug(StringUtils.readableCommandAgs("    ", options));

        JkJavaVersion effectiveJavaVersion = Optional.ofNullable(targetVersion)
                .orElse(spec.minJavaVersion());
        final boolean result = runCompiler(effectiveJavaVersion, spec);
        JkLog.verbose("Annotation processors " + (result ? "completed successfully" : "failed"));
        JkLog.verboseEndTask();
        return result ? Status.SUCCESS : Status.FAILED;
    }

    /**
     * Returns <code>true</code> if compiling the specified spec for the specified Java version would run in an
     * external process, as selected by the toolchain. A compiler tool or process set explicitly is not considered.
     */
    public boolean isCompilationForked(JkJavaVersion javaVersion, JkJavaCompileSpec compileSpec) {
        JkJavaVersion effectiveJavaVersion = Optional.ofNullable(javaVersion)
                .orElse(compileSpec.minJavaVersion());
        ToolOrProcess guessedToolOrProcess = guess(effectiveJavaVersion, compileSpec);
        return guessedToolOrProcess.isForkedInProcess();
    }

    // Visible for testing
    static String runningJdkVersion(String fullVersion) {
        String[] items = fullVersion.split("\\.");
        if (items.length == 1 ) {
            return fullVersion;
        }
        if ("1".equals(items[0])) {
            return items[1];
        }
        return items[0];
    }

    private static JavaCompiler compileToolOrFail() {
        JavaCompiler result = ToolProvider.getSystemJavaCompiler();
        if (result == null) {
            throw new IllegalArgumentException("The current running Java platform does not provide a compiler. " +
                    "Please, run this program with a JDK and not a JRE");
        }
        return result;
    }

    private boolean runCompiler(JkJavaVersion javaVersion, JkJavaCompileSpec compileSpec) {
        if (toolOrProcess.isSpecified()) {
            return toolOrProcess.run(compileSpec);
        }
        return guess(javaVersion, compileSpec).run(compileSpec);
    }

    /**
     * Returns <code>true</code> if the specified options can't be passed to the in-process compiler: JVM options of
     * javac (<code>-J...</code>), or compiler plugins (<code>-Xplugin:...</code>, as ErrorProne), which need the
     * internal packages of <code>jdk.compiler</code> to be exported to them.
     */
    static boolean needsForkedCompiler(List<String> options) {
        return options.stream().anyMatch(option -> option.startsWith("-J") || option.startsWith("-Xplugin:"));
    }

    private ToolOrProcess guess(JkJavaVersion javaVersion, JkJavaCompileSpec compileSpec) {
        boolean preferTool = jdkHints.preferTool && !needsForkedCompiler(compileSpec.getOptions());
        String javacFileName = SystemUtils.IS_WINDOWS ? "javac.exe" : "javac";
        if (javaVersion == null) {
            return guessForCurrentJava(javacFileName, preferTool);
        }
        Path currentJavaHome = Paths.get(System.getProperty(JAVA_HOME_PROP));
        boolean hasJavac = Files.exists(currentJavaHome.resolve("bin").resolve(javacFileName));

        // It may be running on the jre home
        if (!hasJavac) {
            hasJavac = Files.exists(currentJavaHome.resolve("../bin").resolve(javacFileName));
        }

        boolean currentVersionMatch = javaVersion.equals(JkJavaVersion.ofCurrent());
        if (currentVersionMatch) {
            if (preferTool || !hasJavac) {
                return new ToolOrProcess(compileToolOrFail());
            }
            return new ToolOrProcess(currentJavaHome, javaVersion);
        }
        Path specificJavaHome = getJdks().getHome(javaVersion);
        if (specificJavaHome != null) {
            JkLog.info("Use JDK %s to compile for JVM %s", specificJavaHome, javaVersion);
            return new ToolOrProcess(specificJavaHome, javaVersion);
        }
        return downloadedJdk(javaVersion);
    }

    private ToolOrProcess guessForCurrentJava(String javacFileName, boolean preferTool) {
        if (preferTool && ToolProvider.getSystemJavaCompiler() != null) {
            JkLog.verbose("Use current JDK tool to compile.");
            return new ToolOrProcess(compileToolOrFail());
        }
        Path javaHome = Paths.get(System.getProperty(JAVA_HOME_PROP));
        if (!Files.exists(javaHome.resolve("bin").resolve(javacFileName))) {
            javaHome = javaHome.getParent();
        }
        if (!Files.exists(javaHome.resolve("bin").resolve(javacFileName))) {
            throw new IllegalStateException("The current Java: " + javaHome + " is not a JDK." +
                    " Please run a JDK or precise the java version to run.");
        }
        return new ToolOrProcess(javaHome, JkJavaVersion.ofCurrent());
    }

    // Falls back to the embedded compiler with --release if the JDK can't be downloaded
    private ToolOrProcess downloadedJdk(JkJavaVersion javaVersion) {
        JkLog.verbose("Compile using JDK %s %s...", javaDistrib, javaVersion);
        try {
            Path downloadedPath = JkJdkCache.getJdk(javaDistrib, javaVersion.toString());
            return new ToolOrProcess(downloadedPath, javaVersion);
        } catch (Exception e) {
            JkLog.warn("Downloading JDK %s failed. Will use embedded compiler %s with --release %s: dependencies "
                            + "compiled for a newer Java are not detected. Set jeka.jdk.%s to use an installed JDK.",
                    javaVersion, JkJavaVersion.ofCurrent(), javaVersion, javaVersion);
            return new ToolOrProcess(compileToolOrFail(), null, null, javaVersion);
        }
    }

    private static boolean runOnTool(JkJavaCompileSpec compileSpec, JavaCompiler compiler, String[] toolOptions) {
        List<File> files = PathUtils.toFiles(compileSpec.getSources().andMatcher(JAVA_SOURCE_MATCHER).getFiles());
        List<String> options = new LinkedList<>();
        options.addAll(Arrays.asList(toolOptions));
        options.addAll(compileSpec.getOptions());
        if (JkLog.isVerbose()) {
            JkLog.verbose("Compile in-process with %s.", compiler.getClass().getName());
            if (JkLog.isVerbose()) {
                JkLog.verbose("Compile options: %s", StringUtils.formatOptions(options));
            }
        }
        boolean success = JavacFileManagers.compile(compiler, options,
                fileManager -> runTask(compiler, fileManager, options, files));
        if (success) {
            CdsArchive.notifyCompilation(true);
        }
        return success;
    }

    private static boolean runTask(JavaCompiler compiler, StandardJavaFileManager fileManager, List<String> options,
                                   List<File> files) {
        StandardJavaFileManager sourceManager = fileManager != null ? fileManager
                : compiler.getStandardFileManager(null, null, null);
        CompilationTask task = compiler.getTask(new PrintWriter(JkLog.getOutPrintStream()),
                fileManager, new JkDiagnosticListener(), options, null, sourceManager.getJavaFileObjectsFromFiles(files));
        return task.call();
    }

    private static boolean runOnProcess(JkJavaCompileSpec compileSpec, JkProcess process) {
        JkLog.verbose("Fork compile using command " + process.getParamAt(0));
        JkLog.verbose("Compile options: " + StringUtils.formatOptions(compileSpec.getOptions()));
        final List<String> sourcePaths = new LinkedList<>();
        List<Path> sourceFiles = compileSpec.getSources().andMatcher(JAVA_SOURCE_MATCHER).getFiles();
        sourceFiles.forEach(file -> sourcePaths.add(file.toString()));
        List<String> params = new LinkedList<>(compileSpec.getOptions());
        params.addAll(sourcePaths);
        process.setPrintDetailsOnError(!JkLog.isVerbose()); // When verbose details are already printed
        boolean success = process.execWith(params).isSuccess();  // the process is reused: don't add params to it
        if (success) {
            CdsArchive.notifyCompilation(false);
        }
        return success;
    }

    @SuppressWarnings("rawtypes")
    private static class JkDiagnosticListener implements DiagnosticListener {

        @Override
        public void report(Diagnostic diagnostic) {
            if (!diagnostic.getKind().equals(Diagnostic.Kind.ERROR)) {
                JkLog.warn(diagnostic.toString());
            } else {
                System.err.println(diagnostic);
            }
        }
    }

    private static class JdkHints {
        final JkJdks jdks;  // null until the default ones are needed: they are read from a file
        final boolean preferTool;

        JdkHints(JkJdks jdks, boolean preferTool) {
            this.jdks = jdks;
            this.preferTool = preferTool;
        }

        static JdkHints ofDefault() {
            return new JdkHints(null, true);
        }
    }

    private class ToolOrProcess {

        final JkProcess compileProcess;

        final JavaCompiler compileTool;

        // Version of the JDK running the compile process, null if unknown
        final JkJavaVersion processJdkVersion;

        // Version to compile for with the compile tool, when it differs from the running JDK; null otherwise
        final JkJavaVersion toolReleaseVersion;

        ToolOrProcess(JavaCompiler compileTool, JkProcess compileProcess, JkJavaVersion processJdkVersion,
                      JkJavaVersion toolReleaseVersion) {
            this.compileProcess = compileProcess;
            this.compileTool = compileTool;
            this.processJdkVersion = processJdkVersion;
            this.toolReleaseVersion = toolReleaseVersion;
        }

        ToolOrProcess(JavaCompiler compileTool, JkProcess compileProcess, JkJavaVersion processJdkVersion) {
            this(compileTool, compileProcess, processJdkVersion, null);
        }

        ToolOrProcess(JavaCompiler compileTool, JkProcess compileProcess) {
            this(compileTool, compileProcess, null);
        }

        ToolOrProcess(JavaCompiler compileTool) {
            this(compileTool, null);
        }

        ToolOrProcess(Path javaHome, JkJavaVersion jdkVersion) {
            this(null, JkProcess.of(findJavac(javaHome).toString()), jdkVersion);
        }

        boolean isSpecified() {
            return compileTool != null || compileProcess != null;
        }

        boolean run(JkJavaCompileSpec compileSpec) {
             if (compileTool != null) {
                 return runOnTool(withToolRelease(compileSpec), compileTool, toolParams);
             } else if (compileProcess != null) {
                 // JDK 8 and below do not know about modules: their JVM fails on '--add-exports'
                 boolean supportsModules = processJdkVersion == null || processJdkVersion.isEqualOrGreaterThan(9);
                 JkJavaCompileSpec effectiveSpec = compileSpec;
                 if (JkJavaCompilerToolChain.this.addCompilerModuleExportOptions && supportsModules) {
                     effectiveSpec = compileSpec.copy().addCompilerModuleExportOptions();
                 }
                 return runOnProcess(effectiveSpec, compileProcess);

             } else {
                 throw new IllegalStateException("Neither compilation tool or process has been specified.");
             }
        }

        boolean isForkedInProcess() {
            return compileTool == null;
        }

        // Without it, the running JDK would produce classes of its own version, silently
        private JkJavaCompileSpec withToolRelease(JkJavaCompileSpec compileSpec) {
            if (toolReleaseVersion == null || compileSpec.minJavaVersion() != null
                    || compileSpec.getOptions().contains(JkJavaCompileSpec.RELEASE_OPTS)) {
                return compileSpec;
            }
            return compileSpec.copy().addOptions(JkJavaCompileSpec.RELEASE_OPTS, toolReleaseVersion.toString());
        }

    }

    private static Path findJavac(Path javaHome) {
        String javacFileName = SystemUtils.IS_WINDOWS ? "javac.exe" : "javac";
        Path javac = javaHome.resolve("bin").resolve(javacFileName);
        if (!Files.exists(javac)) {
            javac = javaHome.getParent().resolve("bin").resolve(javacFileName);
        }
        return javac;
    }

    /**
     * JDK homes to use for compiling to specific Java versions.
     */
    public static class JkJdks {

        private final Map<JkJavaVersion, Path> explicitJdkHomes;

        private JkJdks(Map<JkJavaVersion, Path> explicitJdkHomes) {
            this.explicitJdkHomes = explicitJdkHomes;
        }

        /**
         * Creates an instance with no explicit JDK.
         */
        public static JkJdks of() {
            return new JkJdks(Collections.emptyMap());
        }

        /**
         * Creates an instance from the <code>jeka.jdk.[version]</code> properties found in
         * {@link JkProperties#ofStandardProperties()}: system properties, environment variables and
         * <i>global.properties</i>. The <i>jeka.properties</i> files are not read.
         */
        public static JkJdks ofStandardProperties() {
            return ofJdkHomeProps(JkProperties.ofStandardProperties().getAllStartingWith("jeka.jdk.", false));
        }

        /**
         * Creates an instance from a map of JDK homes keyed by Java version (e.g. "17" -&gt; "/path/to/jdk17").
         * Entries whose key is not a Java version, or whose home is blank, are ignored.
         */
        public static JkJdks ofJdkHomeProps(Map<String, String> homes) {
            Map<JkJavaVersion, Path> map = new HashMap<>();
            for (Map.Entry<String, String> entry : homes.entrySet()) {
                JkJavaVersion javaVersion;
                try {
                    javaVersion = JkJavaVersion.of(entry.getKey().trim());
                } catch (IllegalArgumentException e) {
                    javaVersion = null;  // handle JEKA_JDK_HOME (which translate to jeka.jdk.home)
                }
                if (javaVersion != null && !StringUtils.isBlank(entry.getValue())) {
                    map.put(javaVersion, Paths.get(entry.getValue().trim()));
                }
            }
            return new JkJdks(map);
        }

        /**
         * Returns the home of the JDK for the specified Java version, or the running JDK home if it has this version.
         * Returns <code>null</code> if none is known, or if the specified home does not exist.
         */
        public Path getHome(JkJavaVersion javaVersion) {
            Path result = explicitJdkHomes.get(javaVersion);
            if (result == null && javaVersion.equals(JkJavaVersion.ofCurrent())) {
                return Paths.get(System.getProperty(JAVA_HOME_PROP));
            }
            if (result != null && !Files.exists(result)) {
                JkLog.warn("Specified path for JDK %s does not exists", result);
                return null;
            }
            return result;
        }
    }

}


