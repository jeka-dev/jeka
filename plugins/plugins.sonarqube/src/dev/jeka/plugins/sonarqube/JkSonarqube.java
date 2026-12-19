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

package dev.jeka.plugins.sonarqube;

import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.api.depmanagement.*;
import dev.jeka.core.api.depmanagement.resolution.JkDependencyResolver;
import dev.jeka.core.api.depmanagement.resolution.JkResolveResult;
import dev.jeka.core.api.file.JkPathSequence;
import dev.jeka.core.internal.http.HttpRequest;
import dev.jeka.core.internal.http.HttpResponse;
import dev.jeka.core.api.java.JkJavaProcess;
import dev.jeka.core.api.java.JkJavaVersion;
import dev.jeka.core.api.project.JkCompileLayout;
import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.internal.system.ConsoleSpinner;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.system.JkProcResult;
import dev.jeka.core.api.system.JkProperties;
import dev.jeka.core.internal.utils.*;
import dev.jeka.core.api.system.JkException;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;

/**
 * Runs SonarQube analyses with the SonarScanner CLI, fetched from a Maven repository, and checks quality gates.
 * It is not specific to Java projects: it can analyse any kind of project supported by SonarQube.
 * <p>
 * Analysis parameters are set with {@link #setProperty(String, String)}. The keys of the constants of this class
 * are analysis parameters without their <code>sonar.</code> prefix.
 *
 * @author Jerome Angibaud
 */
public final class JkSonarqube {

    /** The SonarScanner CLI version used by default. */
    public static final String DEFAULT_SCANNER__VERSION = "8.5.0.16571";

    // Analysis parameter keys, without the 'sonar.' prefix

    public static final String PROJECT_KEY = "projectKey";
    public static final String PROJECT_NAME = "projectName";
    public static final String PROJECT_VERSION = "projectVersion";
    public static final String LANGUAGE = "language";
    public static final String PROFILE = "profile";
    public static final String BRANCH = "branch";
    public static final String TOKEN = "token";
    public static final String SOURCE_ENCODING = "sourceEncoding";
    public static final String VERBOSE = "verbose";
    public static final String WORKING_DIRECTORY = "working.directory";
    public static final String JUNIT_REPORTS_PATH = "junit.reportsPath";
    public static final String SUREFIRE_REPORTS_PATH = "surefire.reportsPath";
    public static final String JACOCO_LEGACY_REPORTS_PATHS = "jacoco.reportPaths";
    public static final String JACOCO_XML_REPORTS_PATHS = "coverage.jacoco.xmlReportPaths";
    public static final String COVERTURA_REPORTS_PATH = "cobertura.reportPath";
    public static final String CLOVER_REPORTS_PATH = "clover.reportPath";
    public static final String DYNAMIC_ANALYSIS = "dynamicAnalysis";
    public static final String PROJECT_BASE_DIR = "projectBaseDir";
    public static final String SOURCES = "sources";
    public static final String BINARIES = "binaries";
    public static final String JAVA_BINARIES = "java.binaries";
    public static final String TEST = "tests";
    public static final String TEST_INCLUSIONS = "test.inclusions";
    public static final String LIBRARIES = "libraries";
    public static final String EXCLUSIONS = "exclusions";
    public static final String JAVA_LIBRARIES = "java.libraries";
    public static final String JAVA_TEST_LIBRARIES = "java.test.libraries";
    public static final String JAVA_TEST_BINARIES = "java.test.binaries";
    public static final String SKIP_DESIGN = "skipDesign";
    public static final String HOST_URL = "host.url";
    public static final String JDBC_URL = "jdbc.url";
    public static final String JDBC_USERNAME = "jdbc.username";
    public static final String JDBC_PASSWORD = "jdbc.password";
    private static final String SONAR_PREFIX = "sonar.";

    private final Map<String, String> params = new HashMap<>();

    // Keys set explicitly (by the user, properties or system properties): configureFor doesn't override them
    private final Set<String> explicitKeys = new HashSet<>();

    private JkRepoSet repos;

    private String scannerVersion;

    private boolean logOutput = true;

    private boolean pingServer = true;

    private Path projectBaseDir = Paths.get("");

    private JkSonarqube(JkRepoSet repos,
                        @JkDepSuggest(versionOnly = true, hint = "org.sonarsource.scanner.cli:sonar-scanner-cli:") String scannerVersion) {
        this.repos = repos;
        this.scannerVersion = scannerVersion;
        params.put(WORKING_DIRECTORY, workDir(Paths.get("")).toString());
    }

    /**
     * Creates a {@link JkSonarqube} using the specified SonarScanner CLI version, fetched from the specified repos.
     * @param scannerVersion The version of <code>org.sonarsource.scanner.cli:sonar-scanner-cli</code> to use,
     *                       or '+' for the latest one.
     */
    public static JkSonarqube ofVersion(JkRepoSet repos,
                                        @JkDepSuggest(versionOnly = true, hint = "org.sonarsource.scanner.cli:sonar-scanner-cli:") String scannerVersion) {
        return new JkSonarqube(repos, scannerVersion);
    }

    /**
     * Same as {@link #ofVersion(JkRepoSet, String)} but fetches the scanner from the repositories of the specified
     * resolver.
     */
    public static JkSonarqube ofVersion(JkDependencyResolver dependencyResolver,
                                        @JkDepSuggest(versionOnly = true, hint = "org.sonarsource.scanner.cli:sonar-scanner-cli:") String scannerVersion) {
        return new JkSonarqube(dependencyResolver.getRepos(), scannerVersion);
    }

    /**
     * Same as {@link #ofVersion(JkRepoSet, String)} but fetches the scanner from Maven Central.
     */
    public static JkSonarqube ofVersion(@JkDepSuggest(versionOnly = true, hint = "org.sonarsource.scanner.cli:sonar-scanner-cli:") String scannerVersion) {
        return ofVersion(JkRepo.ofMavenCentral().toSet(), scannerVersion);
    }

    /**
     * Returns a copy of this object, including its analysis parameters.
     */
    public JkSonarqube copyWithProperties() {
        JkSonarqube copy = copyWithoutProperties();
        copy.params.putAll(this.params);
        copy.explicitKeys.addAll(this.explicitKeys);
        return copy;
    }

    /**
     * Returns the value of the specified analysis parameter, as set, or <code>null</code> if it is not set.
     */
    public String getProperty(String key) {
        return params.get(key);
    }

    /**
     * Returns a copy of this object without its analysis parameters: only the scanner version, the repositories,
     * and the <i>logOutput</i> and <i>pingServer</i> settings are copied.
     */
    public JkSonarqube copyWithoutProperties() {
        JkSonarqube copy = new JkSonarqube(this.repos, this.scannerVersion);
        copy.logOutput = this.logOutput;
        copy.pingServer = this.pingServer;
        return copy;
    }

    /**
     * Sets the version of the SonarQube scanner and the repositories from which to download it.
     *
     * @param downloadRepos The repositories from which to download the SonarQube scanner.
     * @param scannerVersion The version of <code>org.sonarsource.scanner.cli:sonar-scanner-cli</code>, as
     *                       <code>8.5.0.16571</code>, or '+' for the latest one.
     */
    public JkSonarqube setVersion(JkRepoSet downloadRepos, @JkDepSuggest(versionOnly = true, hint = "org.sonarsource.scanner.cli:sonar-scanner-cli:") String scannerVersion) {
        this.repos = downloadRepos;
        this.scannerVersion = scannerVersion;
        return this;
    }

    /**
     * Sets the key, name and version of the analysed project. Also sets the system properties starting with
     * <code>sonar.</code> as analysis parameters.
     */
    public JkSonarqube setProjectId(String projectKey, String projectName, String version) {
        final Map<String, String> map = new HashMap<>();
        map.put(PROJECT_KEY, projectKey);
        map.put(PROJECT_NAME, projectName);
        map.put(PROJECT_VERSION, version);
        map.putAll(sonarSystemProperties());
        this.setProperties(map);
        return this;
    }

    private static Map<String, String> sonarSystemProperties() {
        final Map<String, String> map = new HashMap<>();
        final Properties properties = System.getProperties();
        for (final Object keyObject : properties.keySet()) {
            final String key = (String) keyObject;
            if (key.startsWith(SONAR_PREFIX)) {
                map.put(key.substring(SONAR_PREFIX.length()), properties.getProperty(key));
            }
        }
        return map;
    }

    /**
     * Sets whether the SonarQube scanner logs should be displayed.
     */
    public JkSonarqube setLogOutput(boolean logOutput) {
        this.logOutput = logOutput;
        return this;
    }

    /**
     * Sets whether {@link #run()} checks that the server is reachable before running the analysis.
     * Default is <code>true</code>.
     */
    public JkSonarqube setPingServer(boolean pingServer) {
        this.pingServer = pingServer;
        return this;
    }

    /**
     * Runs the SonarQube analysis and sends the results to the server (<code>http://localhost:9000</code> if
     * no host URL is set).
     *
     * @throws JkException if the server is not reachable or the analysis fails.
     */
    public void run() {
        String hostUrl = getHostUrl();

        JkLog.startTask("run-sonar-analysis");
        if (pingServer) {
            if (!NetUtils.isStatusOk(hostUrl, JkLog.isVerbose())) {
                throw new JkException("The Sonarqube url %s is not available.%nCheck server " +
                        "or disable this ping check with `-D@sonarqube.pingServer=false`", hostUrl);
            }
        }
        ConsoleSpinner.of("Running Sonarqube").run(this::runOrFail);
        JkLog.info("SonarQube analysis available at %s/dashboard?id=%s",
                this.getHostUrl(), this.getProperty(JkSonarqube.PROJECT_KEY) );
        JkLog.endTask();
    }

    /**
     * Checks whether the last analysis passes its quality gate. Waits for the server to finish processing the
     * analysis if needed. The server is authenticated with the <code>token</code> parameter, or the
     * <code>SONAR_TOKEN</code> environment variable.
     *
     * @throws IllegalStateException if no analysis report is found: run {@link #run()} first.
     */
    public QualityGateResponse checkQualityGate() {
        JkLog.startTask("sonar-check-quality-gates");
        Path reportTask = reportTaskFile();
        AssertUtils.state(Files.exists(reportTask), "No sonarqube report file %s found. " +
                "Run analysis prior checking quality gates.", reportTask);
        String taskId = JkProperties.ofFile(reportTask).get("ceTaskId");

        // Query for analysisId
        String host = getHostUrl();
        if (!host.endsWith("/")) {
            host =  host + "/";
        }
        Map<String, String> headers = new HashMap<>();
        String sonarToken = getProperty(JkSonarqube.TOKEN);
        if (StringUtils.isBlank(sonarToken)) {
            sonarToken = System.getenv("SONAR_TOKEN");
        }
        headers.put("Authorization", "Bearer " + sonarToken);
        String taskUrl = host + "api/ce/task?id=" + taskId;
        JkLog.debug("Extracted taskId=%s from sonarqube report.", taskId);
        boolean pending = true;
        JkLog.debug("Querying for analysisId %s.", taskUrl);
        HttpResponse response = null;
        while (pending) {
            response = HttpRequest.of(taskUrl).addHeaders(headers).execute();
            response.assertNoError();
            String status = extractJsonValue(response.getBody(), "status");
            pending = "PENDING".equals(status) || "IN_PROGRESS".equals(status);
            if (pending) {
                JkLog.info("Waiting for the analysis to be ready for quality gates...");
                SystemUtils.sleep(2000);
            }
        }
        String analysisId = extractJsonValue(response.getBody(), "analysisId");
        AssertUtils.state(!StringUtils.isBlank(analysisId), "Field analysisId not found in %s.", response.getBody());
        JkLog.verbose("Extract analysisId=%s from querying sonarqube server.", analysisId);

        // Query for quality gate
        String gatUrl = host + "api/qualitygates/project_status?analysisId=" + analysisId;
        HttpResponse gateResponse = HttpRequest.of(gatUrl).addHeaders(headers).execute();
        gateResponse.assertNoError();
        String status = extractJsonValue(gateResponse.getBody(), "status");
        boolean result = !status.equals("ERROR");
        JkLog.info("Result: %s", result? "✅ Ok" : "❌ Fail");
        JkLog.endTask();
        return new QualityGateResponse(result, gateResponse.getBody());
    }

    private void runOrFail() {
        Path jar = getToolJar();
        JkProcResult procResult = javaProcess(jar)
                .addParamsIf(JkLog.getVerbosity() == JkLog.Verbosity.DEBUG, "-X")
                .exec();
        if (!procResult.isSuccess()) {
            throw new JkException("SonarScanner command failed. Use --debug to get more details.");
        }
    }

    String getHostUrl() {
        String result = Optional.ofNullable(params.get(HOST_URL)).orElse("http://localhost:9000").trim();
        if (result.endsWith("/")) {
            result = result.substring(0, result.length() - 1);
        }
        return result;
    }

    /**
     * Sets a SonarQube property (aka analysis parameter) as listed
     * <a href="https://docs.sonarsource.com/sonarqube/9.9/analyzing-source-code/analysis-parameters/">here</a>.
     * <p>
     * SonarQube properties all start with prefix 'sonar.', but you can omit it: it is
     * prepended at launch time if missing.
     */
    public JkSonarqube setProperty(String key, String value) {
        this.params.put(key, value);
        this.explicitKeys.add(key);
        return this;
    }

    // Sets a value computed from the project, unless the property has been set explicitly
    private JkSonarqube setDefaultProperty(String key, String value) {
        if (!explicitKeys.contains(key)) {
            this.params.put(key, value);
        }
        return this;
    }

    private JkSonarqube setDefaultPathProperty(String key, Iterable<Path> value) {
        return setDefaultProperty(key, toPaths(value));
    }

    /**
     * Sets a SonarQube property (aka analysis parameter) with a comma-separated list of paths. Paths under the
     * project base directory are made relative to it, so this directory should be set first
     * (see {@link #setProjectBaseDir(Path)}): otherwise, the working directory is used.
     *
     * @param key   The key of the property.
     * @param value The paths.
     * @see <a href="https://docs.sonarsource.com/sonarqube/9.9/analyzing-source-code/analysis-parameters/">SonarQube Analysis Parameters</a>
     */
    public JkSonarqube setPathProperty(String key, Iterable<Path> value) {
        return setProperty(key, toPaths(value));
    }

    /**
     * Sets the specified SonarQube analysis properties, keeping the other ones.
     */
    public JkSonarqube setProperties(Map<String, String> props) {
        props.forEach(this::setProperty);
        return this;
    }

    /**
     * Sets all the properties starting with the 'sonar.' prefix of the specified {@link JkProperties} object.
     * @see #setProperty(String, String)
     */
    public JkSonarqube setProperties(JkProperties properties) {
        this.setProperties(properties.getAllStartingWith("sonar.", false));
        return this;
    }

    /**
     * Sets the base directory of the analysed project (<code>sonar.projectBaseDir</code>).
     */
    public JkSonarqube setProjectBaseDir(Path baseDir) {
        return setProperty(PROJECT_BASE_DIR, baseDir.toAbsolutePath().normalize().toString());
    }

    /**
     * Sets the directories of the compiled classes (<code>sonar.binaries</code> and
     * <code>sonar.java.binaries</code>).
     */
    public JkSonarqube setBinaries(Iterable<Path> files) {
        String path = toPaths(PathUtils.disambiguate(files));
        return setProperty(BINARIES, path).setProperty(JAVA_BINARIES, path);
    }

    /**
     * Same as {@link #setBinaries(Iterable)}.
     */
    public JkSonarqube setBinaries(Path... files) {
        return setBinaries(Arrays.asList(files));
    }

    /**
     * Sets the <code>sonar.skipDesign</code> property.
     */
    public JkSonarqube setSkipDesign(boolean skip) {
        return setProperty(SKIP_DESIGN, Boolean.toString(skip));
    }

    /**
     * Sets the URL of the SonarQube server (<code>sonar.host.url</code>). Default is
     * <code>http://localhost:9000</code>.
     */
    public JkSonarqube setHostUrl(String url) {
        return setProperty(HOST_URL, url);
    }

    /**
     * Sets the <code>sonar.jdbc.url</code> property, used by old SonarQube versions.
     */
    public JkSonarqube setJdbcUrl(String url) {
        return setProperty(JDBC_URL, url);
    }

    /**
     * Sets the <code>sonar.jdbc.username</code> property, used by old SonarQube versions.
     */
    public JkSonarqube setJdbcUserName(String userName) {
        return setProperty(JDBC_USERNAME, userName);
    }

    /**
     * Sets the <code>sonar.jdbc.password</code> property, used by old SonarQube versions.
     */
    public JkSonarqube setJdbcPassword(String pwd) {
        return setProperty(JDBC_PASSWORD, pwd);
    }

    /**
     * Configures the analysis for the specified {@link JkProject}: project id, base directory, sources, binaries,
     * test and coverage reports, encoding and libraries.
     * <p>
     * The values are computed from the project, except for the properties already set, with
     * {@link #setProperty(String, String)}, {@link #setProperties(JkProperties)}... or as <code>sonar.</code> system
     * properties: those are kept.
     * @param provideProdLibs If true, the list of production dependency files will be provided to sonarqube.
     * @param provideTestLibs If true, the list of test dependency files will be provided to sonarqube.
     */
    public JkSonarqube configureFor(JkProject project, boolean provideProdLibs, boolean provideTestLibs) {
        this.projectBaseDir = project.getBaseDir();
        final JkCompileLayout prodLayout = project.compilation.layout;
        final JkCompileLayout testLayout = project.test.compilation.layout;
        final Path baseDir = project.getBaseDir();
        JkPathSequence libs = JkPathSequence.of();
        if (provideProdLibs) {
            JkDependencySet deps = project.compilation.dependencies.get()
                    .merge(project.pack.runtimeDependencies.get()).getResult();
            libs = project.dependencyResolver.resolve("production libs", deps).getFiles();
        }
        final Path testReportDir = project.test.getReportDir().toAbsolutePath();
        JkModuleId jkModuleId = project.getModuleId();
        if (jkModuleId == null) {
            String baseDirName = baseDir.getFileName().toString();
            if (StringUtils.isBlank(baseDirName)) {
                baseDirName = baseDir.toAbsolutePath().getFileName().toString();
            }
            jkModuleId = JkModuleId.of(baseDirName, baseDirName);
        }
        final String version = project.getVersion().getValue();
        final String fullName = jkModuleId.toDotNotation();
        final String name = jkModuleId.getName();
        this
                .setProperties(sonarSystemProperties())
                .setDefaultProperty(PROJECT_KEY, fullName)
                .setDefaultProperty(PROJECT_NAME, name)
                .setDefaultProperty(PROJECT_VERSION, version)
                .setDefaultProperty(PROJECT_BASE_DIR, baseDir.toAbsolutePath().normalize().toString());
        final String binaries = toPaths(project.compilation.layout.resolveClassDir());  // relative to the base dir
        this
                .setDefaultProperty(BINARIES, binaries)
                .setDefaultProperty(JAVA_BINARIES, binaries)
                .setDefaultProperty(VERBOSE, Boolean.toString(JkLog.isVerbose()))
                .setDefaultPathProperty(SOURCES, prodLayout.resolveSources().getRootDirsOrZipFiles())
                .setDefaultPathProperty(TEST, testLayout.resolveSources().getRootDirsOrZipFiles())
                .setDefaultProperty(WORKING_DIRECTORY,
                        project.getBaseDir().toAbsolutePath().resolve(JkLocator.JEKA_WORK_PATH).resolve(".sonarscanner").toString())
                .setDefaultProperty(JUNIT_REPORTS_PATH,
                        testReportDir.resolve("junit").toString())
                .setDefaultProperty(SUREFIRE_REPORTS_PATH,
                        testReportDir.resolve("junit").toString())
                .setDefaultProperty(SOURCE_ENCODING, project.getSourceEncoding())
                .setDefaultProperty(JACOCO_XML_REPORTS_PATHS,
                        project.getOutputDir().toAbsolutePath().resolve("jacoco/jacoco.xml").toString())
                .setDefaultPathProperty(JAVA_LIBRARIES, libs);

        if (Files.exists(testLayout.resolveClassDir())) {
            this.setDefaultPathProperty(JAVA_TEST_BINARIES, testLayout.resolveClassDir());
        }
        if (provideTestLibs) {
            JkDependencySet deps = project.test.compilation.dependencies.get();
            JkPathSequence testLibs = project.dependencyResolver.resolve("test libs (Sonarqube)", deps).getFiles();
            this.setDefaultPathProperty(JAVA_TEST_LIBRARIES, testLibs);
        }
        return this;
    }

    /**
     * Same as {@link #configureFor(JkProject, boolean, boolean)}, providing the production libraries only.
     */
    public JkSonarqube configureFor(JkProject project) {
        return configureFor(project, true, false);
    }

    static Path workDir(Path baseDir) {
        return baseDir.resolve(JkLocator.OUTPUT_PATH + "/sonarqube-scanner");
    }

    // The scanner writes report-task.txt in its working directory, resolved from the project base dir as it does.
    Path reportTaskFile() {
        String workingDir = getProperty(WORKING_DIRECTORY);
        Path dir = StringUtils.isBlank(workingDir) ? workDir(projectBaseDir) : projectBaseDir.resolve(workingDir);
        return dir.resolve("report-task.txt");
    }

    static String extractJsonValue(String json, String propertyName) {
        String token = "\"" + propertyName + "\"";
        String after = StringUtils.substringAfterFirst(json, token);
        String afterFirstQuote = StringUtils.substringAfterFirst(after, "\"");
        return StringUtils.substringBeforeFirst(afterFirstQuote, "\"");
    }

    private JkJavaProcess javaProcess(Path jar) {
        return JkJavaProcess.ofJava("org.sonarsource.scanner.cli.Main")
                .setClasspath(jar)
                .setFailOnError(JkLog.isVerbose())
                .addParams(toProperties())
                .setLogCommand(JkLog.isVerbose())
                .setLogWithJekaDecorator(logOutput && (JkLog.isVerbose() || !JkLog.isAcceptAnimation()));
    }

    private List<String> toProperties() {
        final List<String> result = new LinkedList<>();
        for (final Map.Entry<String, String> entry : this.params.entrySet()) {
            String key = entry.getKey();
            if (!key.startsWith(SONAR_PREFIX)) {
                key = SONAR_PREFIX + key;
            }
            result.add("-D" + key + "=" + entry.getValue());
        }
        return result;
    }

    private String toPaths(Iterable<Path> files) {
        final Iterator<Path> it = PathUtils.disambiguate(files).iterator();
        final StringBuilder result = new StringBuilder();
        final Path projectDir = projectDir();
        while (it.hasNext()) {
            final Path file = it.next().toAbsolutePath().normalize();
            String path;
            if (file.startsWith(projectDir)) {
                path = projectDir.relativize(file).toString();
            } else {
                path = file.toString();
            }
            result.append(path);
            if (it.hasNext()) {
                result.append(",");
            }
        }
        return result.toString();
    }

    private Path projectDir() {
        String baseDir = this.params.get(PROJECT_BASE_DIR);
        Path dir = baseDir == null ? this.projectBaseDir : Paths.get(baseDir);
        return dir.toAbsolutePath().normalize();

    }

    private Path getToolJar() {
        JkJavaVersion javaVersion = JkJavaVersion.of(System.getProperty("java.version"));
        AssertUtils.state(javaVersion.compareTo(JkJavaVersion.V11) >= 0,
                "%s", "Sonarqube has to run on JRE >= 11. You are running on version " + javaVersion);
        JkCoordinate coordinate = JkCoordinate.of("org.sonarsource.scanner.cli", "sonar-scanner-cli",
                this.scannerVersion);
        JkCoordinateDependency coordinateDependency = JkCoordinateDependency
                .of(coordinate)
                .withTransitivity(JkTransitivity.NONE);
        JkDependencyResolver dependencyResolver = JkDependencyResolver.of(repos);
        dependencyResolver
                .getDefaultParams()
                    .setFailOnDependencyResolutionError(false);
        JkResolveResult resolveResult = dependencyResolver.resolve("fetching sonar-scanner cli",
                JkDependencySet.of().and(coordinateDependency));
        if (resolveResult.getErrorReport().hasErrors()) {
            StringBuilder sb = new StringBuilder();
            sb.append("Cannot find dependency " + coordinate + "\n");
            List<String> versions = repos.findVersionsOf(coordinate.getModuleId().toColonNotation());
            sb.append("Known versions are : \n");
            versions.forEach(name -> sb.append(name + "\n"));
            throw new IllegalStateException(sb.toString());
        }
        JkVersion effectiveVersion = resolveResult.findVersionOf(coordinate.getModuleId()).orElse(null);  // Get effective version if specified one is '+'
        JkLog.verbose("Use sonar scanner %s", effectiveVersion);
        return resolveResult.getFiles().toList().get(0);
    }


    /**
     * The result of a quality gate check.
     */
    public static class QualityGateResponse {

        /** <code>true</code> if the quality gate status is not <code>ERROR</code>. */
        public final boolean success;

        /** The JSON response of the server, detailing the quality gate status. */
        public final String details;

        /**
         * Creates a {@link QualityGateResponse}.
         */
        public QualityGateResponse(boolean success, String details) {
            this.success = success;
            this.details = details;
        }
    }

}
