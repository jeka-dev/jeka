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

package dev.jeka.plugins.jacoco;

import dev.jeka.core.api.depmanagement.JkCoordinateFileProxy;
import dev.jeka.core.api.depmanagement.JkDepSuggest;
import dev.jeka.core.api.depmanagement.JkRepo;
import dev.jeka.core.api.depmanagement.JkRepoSet;
import dev.jeka.core.api.depmanagement.resolution.JkDependencyResolver;
import dev.jeka.core.api.file.JkPathMatcher;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.java.JkJavaProcess;
import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.testing.JkTestProcessor;
import dev.jeka.core.api.utils.JkUtilsAssert;
import dev.jeka.core.api.utils.JkUtilsObject;
import dev.jeka.core.api.utils.JkUtilsString;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Runs tests with the Jacoco agent to measure code coverage, then generates the coverage reports with the Jacoco
 * command-line tool. The agent and the command-line tool are fetched from a Maven repository.
 * <p>
 * Note: when running from an IDE, you may hit
 * <a href="https://stackoverflow.com/questions/31720139/jacoco-code-coverage-report-generator-showing-error-classes-in-bundle-code-c">this issue</a>.
 * <p>
 * See the Jacoco documentation of the
 * <a href="https://www.jacoco.org/jacoco/trunk/doc/cli.html">command-line tool</a> and of the
 * <a href="https://www.jacoco.org/jacoco/trunk/doc/agent.html">agent</a>.
 */
public final class JkJacoco {

    /**
     * Path of the Jacoco exec file (binary coverage data), relative to the project output directory.
     */
    public static final String OUTPUT_RELATIVE_PATH = "jacoco/jacoco.exec";

    /** Path of the XML report, relative to the project output directory. */
    public static final String OUTPUT_XML_RELATIVE_PATH = "jacoco/jacoco.xml";

    /** Path of the HTML report folder, relative to the project output directory. */
    public static final String OUTPUT_HTML_RELATIVE_PATH = "jacoco/html";  // this is a folder

    /** The Jacoco version used by default. */
    public static final String DEFAULT_VERSION = "0.8.16";

    /** Name of the test processor pre-action that adds the Jacoco agent. */
    public static final String JACOCO_AGENT_ACTION = "jacoco-agent";

    private final ToolProvider toolProvider;

    private Path execFile;

    private Path classDir;

    private JkPathMatcher classDirFilter;

    private boolean htmlReport = true;

    private boolean xmlReport = true;

    private List<Path> sourceDirs = new LinkedList<>();

    private final List<String> agentOptions = new LinkedList<>();

    private final List<String> reportOptions = new LinkedList<>();

    private JkJacoco(ToolProvider toolProvider) {
        super();
        this.toolProvider = toolProvider;
    }

    /**
     * Creates a {@link JkJacoco} using the Jacoco agent and command-line tool of the specified version, fetched from
     * the repositories of the specified resolver.
     */
    public static JkJacoco ofVersion(JkDependencyResolver dependencyResolver,
                                     @JkDepSuggest(versionOnly = true, hint = "org.jacoco:org.jacoco.agent") String version) {
        return new JkJacoco(new RepoToolProvider(dependencyResolver, version));
    }

    /**
     * @see #ofVersion(JkDependencyResolver, String)
     */
    public static JkJacoco ofVersion(JkRepoSet repos,
                                     @JkDepSuggest(versionOnly = true, hint = "org.jacoco:org.jacoco.agent") String version) {
        return ofVersion(JkDependencyResolver.of(repos), version);
    }

    /**
     * Same as {@link #ofVersion(JkDependencyResolver, String)} but fetches the tools from Maven Central.
     */
    public static JkJacoco ofVersion(@JkDepSuggest(versionOnly = true, hint = "org.jacoco:org.jacoco.agent") String version) {
        return ofVersion(JkRepo.ofMavenCentral().toSet(), version);
    }

    /**
     * Configures this object for the specified project: sets the exec file, the class directory, the source
     * directories and the report locations, under the project output directory.
     * Call {@link #setXmlReport(boolean)} and {@link #setHtmlReport(boolean)} before this method, as it reads them.
     */
    public JkJacoco configureFor(JkProject project) {
        this.setExecFile(project.getOutputDir().resolve(OUTPUT_RELATIVE_PATH))
                .setClassDir(project.compilation.layout.getClassDirPath());
        if (xmlReport) {
            this.addReportOptions("--xml",
                    project.getOutputDir().resolve(OUTPUT_XML_RELATIVE_PATH).toString());
        }
        if (htmlReport) {
            this.addReportOptions("--html",
                    project.getOutputDir().resolve(OUTPUT_HTML_RELATIVE_PATH).toString());
        }
        List<Path> sourceDirs = project.compilation.layout.getSources().getRootDirsOrZipFiles().stream()
                .map(path -> path.isAbsolute() ? path : project.getBaseDir().resolve(path))
                .collect(Collectors.toList());
        this.setSources(sourceDirs);
        return this;
    }

    /**
     * Configures this object for the specified project (see {@link #configureFor(JkProject)}), then applies it to
     * the test processor of the project.
     */
    public JkJacoco configureAndApplyTo(JkProject project) {
        configureFor(project).applyTo(project.test.processor);
        return this;
    }

    /**
     * Applies these settings to the specified {@link JkTestProcessor}, so it runs tests in a forked process
     * instrumented by the Jacoco agent, then generates the reports.
     *
     * @throws IllegalStateException if the exec file has not been set.
     */
    public void applyTo(JkTestProcessor testProcessor) {
        JkUtilsAssert.state(execFile != null, "The exec file has not been specified.");
        testProcessor.preActions.append(JACOCO_AGENT_ACTION, () -> {
            String agentOptions = agentOptions();
            JkJavaProcess process = JkUtilsObject.firstNonNull(testProcessor.getForkingProcess(),
                    JkJavaProcess.ofJava(JkTestProcessor.class.getName()));
            process.addAgent(toolProvider.getAgentJar(), agentOptions);
            String message = "Instrument tests with Jacoco";
            if (JkLog.isVerbose()) {
                message += " agent options : " + agentOptions;
            }
            JkLog.verbose(message);
            testProcessor.setForkingProcess(process);
            testProcessor.postActions.append(this::generateExport);
        });
    }

    /**
     * Sets whether {@link #configureFor(JkProject)} adds an HTML report. Default is <code>true</code>.
     */
    public JkJacoco setHtmlReport(boolean htmlReport) {
        this.htmlReport = htmlReport;
        return this;
    }

    /**
     * Sets whether {@link #configureFor(JkProject)} adds an XML report. Default is <code>true</code>.
     */
    public JkJacoco setXmlReport(boolean xmlReport) {
        this.xmlReport = xmlReport;
        return this;
    }

    /**
     * Sets the exec file where the agent writes the coverage data, and from which the reports are generated.
     */
    public JkJacoco setExecFile(Path destFile) {
        this.execFile = destFile;
        return this;
    }

    /**
     * Adds options to pass to the Jacoco agent, each one as <code>option=value</code>.
     * If no <code>destfile</code> option is given, it is set to the exec file.
     *
     * @see <a href="https://www.jacoco.org/jacoco/trunk/doc/agent.html">Jacoco agent options</a>
     */
    public JkJacoco addAgentOptions(String ...args) {
        agentOptions.addAll(Arrays.asList(args));
        return this;
    }

    /**
     * Sets the directory of the compiled classes to report on. Required to generate reports.
     */
    public JkJacoco setClassDir(Path classDir) {
        this.classDir = classDir;
        return this;
    }

    /**
     * Sets a filter on the files of the class directory to include in the reports.
     */
    public JkJacoco setClassDirFilter(JkPathMatcher pathMatcher) {
        this.classDirFilter = pathMatcher;
        return this;
    }

    /**
     * Sets glob patterns, separated with ',', of the files of the class directory to exclude from the reports.
     */
    public JkJacoco setClassDirFilter(String pathDirExcludes) {
        JkPathMatcher pathMatcher = JkPathMatcher.of(false, pathDirExcludes.split(","));
        this.classDirFilter = pathMatcher;
        return this;
    }

    /**
     * Adds options to pass to the <code>report</code> command of the Jacoco command-line tool, such as
     * <code>"--xml", "path/to/report.xml"</code>.
     *
     * @see <a href="https://www.jacoco.org/jacoco/trunk/doc/cli.html">Jacoco command-line options</a>
     */
    public JkJacoco addReportOptions(String ...args) {
        reportOptions.addAll(Arrays.asList(args));
        return this;
    }

    /**
     * Sets the source directories of the classes to report on.
     */
    public JkJacoco setSources(List<Path> sourceDirs) {
        this.sourceDirs = sourceDirs;
        return this;
    }

    /**
     * Returns the options passed to the <code>report</code> command of the Jacoco command-line tool.
     */
    public List<String> getReportOptions() {
        return reportOptions;
    }

    /**
     * Generates the reports from the exec file, with the Jacoco command-line tool.
     * Does nothing if no report option is set, and only logs a warning if the class directory is not set
     * or the exec file does not exist.
     */
    public void generateExport() {
        JkLog.verbose("Jacoco internal report created at : %s", execFile);
        if (!reportOptions.isEmpty()) {
            if (classDir == null) {
                JkLog.warn("No class dir specified. Cannot run jacoco report.");
                return;
            }
            if (!Files.exists(execFile)) {
                JkLog.warn("File " + execFile + " not found. Cannot run jacoco report.");
                return;
            }
            JkPathTree pathTree = null;
            if (classDirFilter != null) {
                pathTree = JkPathTree.of(classDir).withMatcher(classDirFilter);
            }
            List<String> args = new LinkedList<>();
            args.add("report");
            args.add(execFile.toString());
            if (classDirFilter == null) {
                args.add("--classfiles");
                args.add(classDir.toString());
            } else {
                pathTree.getFiles().forEach(file ->  {
                    args.add("--classfiles");
                    args.add(file.toString());
                });
            }
            for (Path sourceRoot : sourceDirs) {
                if (Files.isDirectory(sourceRoot)) {  // the CLI only reads source directories
                    args.add("--sourcefiles");
                    args.add(sourceRoot.toString());
                }
            }
            args.add("--encoding");
            args.add("utf-8");
            args.addAll(reportOptions);
            if (!JkLog.isVerbose()) {
                args.add("--quiet");
            }
            JkJavaProcess.ofJavaJar(toolProvider.getCmdLineJar())
                    .setFailOnError(true)
                    .setLogCommand(JkLog.isVerbose())
                    .addParams(args)
                    .exec();
            int xmlIndex = reportOptions.indexOf("--xml");
            if (xmlIndex >= 0 && xmlIndex + 1 < reportOptions.size()) {
                JkLog.verbose("Jacoco XML report generated at : %s", reportOptions.get(xmlIndex + 1));
            }

        }
    }

    /**
     * Returns the path of the Jacoco agent jar, used to instrument tests. The jar is downloaded if needed.
     */
    public Path getAgentJar() {
        return this.getToolProvider().getAgentJar();
    }

    /**
     * Returns the exec file: the binary file where the Jacoco agent writes the coverage data.
     */
    public Path getExecFile() {
        return execFile;
    }

    private ToolProvider getToolProvider() {
        return toolProvider;
    }



    private JkPathTree pathTree() {
        JkUtilsAssert.state(classDir != null, "Class dir has not been specified.");
        JkPathTree result = JkPathTree.of(classDir);
        if (classDirFilter != null) {
            result = result.withMatcher(classDirFilter);
        }
        return result;
    }

    private String agentOptions() {
        String result = String.join(",", agentOptions);
        boolean hasDestFile = agentOptions.stream()
                .anyMatch(option -> option.startsWith("destfile="));
        if (!hasDestFile) {
            if (!JkUtilsString.isBlank(result)) {
                result = result + ",";
            }
            // Absolute: the tests may run in another working folder, as the base folder of the project
            result = result + "destfile=" + execFile.toAbsolutePath().normalize();
        }
        return result;
    }

    private interface ToolProvider {

        Path getAgentJar();

        Path getCmdLineJar();

    }

    /**
     * Provides the Jacoco agent and command-line jars of a given version, fetched from Maven repositories.
     */
    public static class RepoToolProvider implements ToolProvider {

        JkDependencyResolver dependencyResolver;

        String version;

        RepoToolProvider(JkDependencyResolver dependencyResolver, String version) {
            this.dependencyResolver = dependencyResolver;
            this.version = version;
        }

        /**
         * Returns the path of the agent jar (<code>org.jacoco:org.jacoco.agent:runtime</code>), downloading it if
         * needed.
         */
        public Path getAgentJar() {
            return JkCoordinateFileProxy.of(dependencyResolver.getRepos(),
                    "org.jacoco:org.jacoco.agent:runtime:" + version).get();
        }

        /**
         * Returns the path of the command-line tool jar (<code>org.jacoco:org.jacoco.cli:nodeps</code>),
         * downloading it if needed.
         */
        public Path getCmdLineJar() {
            return JkCoordinateFileProxy.of(dependencyResolver.getRepos(),
                    "org.jacoco:org.jacoco.cli:nodeps:" + version).get();
        }
    }

}
