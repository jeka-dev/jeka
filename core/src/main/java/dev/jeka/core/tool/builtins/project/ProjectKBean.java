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

package dev.jeka.core.tool.builtins.project;

import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.api.depmanagement.JkDepSuggest;
import dev.jeka.core.api.depmanagement.JkRepoProperties;
import dev.jeka.core.api.depmanagement.JkCoordinate;
import dev.jeka.core.api.depmanagement.JkRepoSet;
import dev.jeka.core.api.depmanagement.JkVersionUpdateFinder;
import dev.jeka.core.api.depmanagement.sbom.JkCycloneDxSbom;
import dev.jeka.core.api.file.JkPathFile;
import dev.jeka.core.api.java.JkJavaCompilerToolChain;
import dev.jeka.core.api.java.JkJavaProcess;
import dev.jeka.core.api.java.JkJavaVersion;
import dev.jeka.core.internal.marshalling.xml.DomDocument;
import dev.jeka.core.api.project.*;
import dev.jeka.core.api.project.scaffold.JkProjectScaffold;
import dev.jeka.core.api.scaffold.JkScaffold;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.system.JkProperties;
import dev.jeka.core.api.testing.JkTestProcessor;
import dev.jeka.core.api.tooling.git.JkVersionFromGit;
import dev.jeka.core.internal.utils.StringUtils;
import dev.jeka.core.tool.*;
import dev.jeka.core.tool.builtins.scaffold.ScaffoldOptions;
import dev.jeka.core.tool.builtins.tooling.git.GitVersioning;
import org.w3c.dom.Document;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;


@JkDoc("""
        Manages the build and execution of a JVM project.
        
        It contains all information and methods for resolving dependencies, compiling, testing and packaging as JARs.
        """)
@JkDocUrl("https://jeka-dev.github.io/jeka/reference/kbeans-project/")
public final class ProjectKBean extends KBean implements JkIdeSupportSupplier, JkBuildable.Supplier {


    /**
     * Dependency scopes that <code>depTree</code> can be narrowed to.
     */
    public enum DepScope {
        COMPILE, RUNTIME, TEST, PROCESSOR,
    }

    // The underlying project managed by this KBean
    @JkDoc(hide = true)
    public final JkProject project = JkProject.of(this::getExternalProject,
            resolvableProperties(this.getRunbase().getProperties()));

    @JkDoc("Version of the project. Can be used by a CI/CD tool to inject version.")
    public String version;

    @JkDoc("Module id of the project. Only needed if the project is published on a Maven repository.")
    public String moduleId;

    @JkDoc("The encoding format used for handling source files within the project.")
    public String sourceEncoding;

    @JkDoc("Specifies the Java version used to compile and run the project. " +
            "By default, this is the same as the version used to run Jeka.")
    @JkSuggest({"17", "21", "25"})
    public String javaVersion;

    /**
     * Options for the packaging tasks (jar creation). These options can be set from the command line.
     */
    @JkDoc
    public final PackOptions pack = new PackOptions();

    /**
     * Options for running the project (<code>runJar</code> and <code>runMain</code>).
     */
    public final RunOptions run = new RunOptions();

    @JkDoc
    private final JkDependenciesOptions dependencies = new JkDependenciesOptions();

    /**
     * Options for the test tasks.
     */
    // Made public so that extension as springboot can override default
    @JkDoc
    public final TestOptions test = new TestOptions();

    /**
     * Options for the <code>scaffold</code> command.
     */
    public final ProjectScaffoldOptions scaffold = new ProjectScaffoldOptions();

    /**
     * Options for the directory layout of sources and resources.
     */
    @JkDoc
    public final LayoutOptions layout = new LayoutOptions();

    /**
     * Options for the compilation.
     */
    @JkDoc
    @JkPropValue // some nested fields are prop-injectable
    public final CompilationOptions compilation = new CompilationOptions();

    @JkDoc("Options of 'depOutdated' and 'depUpgrade'.")
    public final DepUpdatesOptions depUpdates = new DepUpdatesOptions();

    static final String EMBED_SBOM_ACTION = "embed-sbom";

    @JkDoc("Options of 'sbom'.")
    public final SbomOptions sbom = new SbomOptions();

    @JkDoc("The output file for the xml dependency description.")
    public Path outputFile;

    @JkDoc("Combine with `depTree` to narrow the dependency analysis.")
    public DepScope scope;

    /**
     * Options to infer the project version from Git. Ignored when <code>version</code> is set.
     */
    public final GitVersioning gitVersioning = GitVersioning.of();

    private JkProjectScaffold projectScaffold;

    private JkVersionUpdateFinder updateFinder() {
        JkVersionUpdateFinder finder = JkVersionUpdateFinder.of(project.dependencyResolver.getRepos())
                .setIncludeUnstable(depUpdates.includeUnstable)
                .addIgnoredModules(splitPatterns(depUpdates.ignore))
                .setExcludedVersions(depUpdates.excludeVersions);
        for (String pattern : splitPatterns(depUpdates.patchOnly)) {
            finder.setMaxLevel(pattern, JkVersionUpdateFinder.Level.PATCH);
        }
        for (String pattern : splitPatterns(depUpdates.minorOnly)) {
            finder.setMaxLevel(pattern, JkVersionUpdateFinder.Level.MINOR);
        }
        return finder;
    }

    private static String[] splitPatterns(String value) {
        return value == null || value.isBlank() ? new String[0] : value.trim().split("\\s*,\\s*");
    }

    @JkDoc("Applies the specified configuration to the underlying `JkProject` instance.")
    @Override
    protected void init() {
        configureProject();
    }

    // ------------------------------- command line methods -----------------------------

    @JkDoc("Deletes the content of jeka-output directory and might execute extra clean actions")
    public void clean() {
        project.clean();
    }

    @JkDoc("Generates sources")
    public void generateSources() {
        project.compilation.generateSources();
    }

    @JkDoc("Performs compilation and resource processing")
    public void compile() {
        project.compilation.run();
    }

    @JkDoc("Compiles and runs tests defined within the project (typically Junit tests)")
    public void test() {    //NOSONAR
        project.test.run();
    }

    @JkDoc("Generates artifacts based on 'pack' options. Creates a single JAR by default. " +
            "Does not run tests: use 'test pack' or 'build' for that.")
    public void pack() {
        project.pack.run();
    }

    @JkDoc("Displays resolved dependency trees on console. Combine with 'scope' to narrow analysis.")
    public void depTree() {
        if (scope == null) {
            project.displayDependencyTree();
        } else {
            project.displayDependencyTree(scope.name().toLowerCase());
        }
    }

    @JkDoc("Displays resolved dependency trees as xml, on console.")
    public void depTreeAsXml() {
        Document document = DependencyTreesXml.of(project);
        String xml = DomDocument.of(document).toXml();
        if (outputFile == null) {
           JkLog.info(xml);
        } else {
            JkPathFile.of(outputFile).createIfNotExists().write(xml);
        }
    }

    @JkDoc("Lists the dependencies having a newer version (latest patch, minor and major), and where their " +
            "version is declared: compile, runtime and test dependencies, BOMs, 'jeka.version', versioned " +
            "'jeka.classpath' entries and @JkDep of jeka-src. Reads the repositories of the project. " +
            "Also writes jeka-output/outdated-dependencies.json.")
    public void depOutdated() {
        DependencyUpdates.of(project, getRunbase().getProperties()::get, updateFinder()).outdated(depUpdates.failOn);
    }

    @JkDoc("Writes the newer versions found by 'depOutdated', up to 'depUpdates.level', in the files declaring them: " +
            "jeka.project.deps, jeka.properties and @JkDep of jeka-src. Lists the versions set by code, left " +
            "unchanged. Also writes the changes in jeka-output/dependency-upgrades.md.")
    public void depUpgrade() {
        DependencyUpdates.of(project, getRunbase().getProperties()::get, updateFinder()).upgrade(depUpdates.level);
    }

    @JkDoc("Writes the CycloneDX SBOM (Software Bill of Materials) of the runtime dependencies in " +
            "jeka-output/<name>-cyclonedx.json: components with purl, hashes and licenses, and the dependency " +
            "graph. Publish it with '@maven.pub.extraArtifacts=cyclonedx.json'.")
    public void sbom() {
        if (project.getModuleId() == null) {
            JkLog.warn("No module id: the SBOM describes the project as '%s'. Set '@project.moduleId'.",
                    sbomModuleId());
        }
        Path file = project.artifactLocator.getArtifactPath(JkCycloneDxSbom.ARTIFACT_ID);
        cycloneDxSbom(sbom.reproducible).write(project.pack.resolveRuntimeDependencies().getDependencyTree(), file);
        JkLog.info("SBOM written in %s.", project.getBaseDir().relativize(file));
    }

    private JkCycloneDxSbom cycloneDxSbom(boolean reproducible) {
        return JkCycloneDxSbom.of(JkCoordinate.of(sbomModuleId() + ":" + project.getVersion().getValue()))
                .setComponentType(isApplication() ? "application" : "library")
                .setReproducible(reproducible);
    }

    // Doesn't run the detection of the main class, which needs the compiled classes: the SBOM is embedded before
    private boolean isApplication() {
        return project.pack.isDetectMainClass() || project.pack.getMainClass() != null;
    }

    // Writes the SBOM in the class dir, so that the jars and the images built from them hold it
    private void embedSbom() {
        Path file = project.compilation.layout.resolveClassDir().resolve(JkCycloneDxSbom.EMBEDDED_PATH);
        cycloneDxSbom(true).write(project.pack.resolveRuntimeDependencies().getDependencyTree(), file);
    }

    private String sbomModuleId() {
        return project.getModuleId() != null ? project.getModuleId().toString()
                : "unknown:" + project.getBaseDir().toAbsolutePath().normalize().getFileName();
    }

    @JkDoc("Displays information about the Java project to build.")
    public void info() {
        JkLog.info(this.project.getInfo());
        JkLog.info("Execute 'project: depTree' to display dependency resolution.");
    }

    @JkDoc("Runs the generated jar.")
    public void runJar() {
        this.run.runJar();
    }

    @JkDoc("Runs the compiled classes.")
    public void runMain() {
        this.run.runMain();
    }
    
    @JkDoc("Scaffolds a JeKa project skeleton in working directory.")
    public void scaffold() {
        projectScaffold.run();
    }

    @JkDoc("Runs the registered end-to-end tests")
    public void e2eTest() {
        if (this.project.test.isSkipped()) {
            return;
        }
        this.project.e2eTest.run();
    }

    @JkDoc("Runs the quality checkers")
    public void checkQuality() {
        this.project.qualityCheck.run();
    }

    @JkDoc("Runs a full build: cleans, compiles, tests, packs, checks quality and runs end-to-end tests")
    public void build() {
        project.fullBuild();
    }

    @Override
    public JkIdeSupport getJavaIdeSupport() {
        return project.getJavaIdeSupport();
    }

    /**
     * Returns the project scaffold used by this KBean to perform {@link #scaffold()}.
     */
    public JkProjectScaffold getProjectScaffold() {
        return projectScaffold;
    }

    @Override
    public JkBuildable asBuildable() {
        return project.asBuildable();
    }

    // ------- static classes for configuration

    /**
     * Standard options for packaging java projects.
     */
    public static class PackOptions {

        @JkDoc("Type of jar to produce for the main artifact.")
        public JkProjectPackaging.JarType jarType = JkProjectPackaging.JarType.REGULAR;

        @JkDoc("If not blank, the project will produce an extra shade jar having the specified classifier name.\n" +
                "A shade Jar embeds classes coming from dependency jars. The dependency class packages are relocated to " +
                "avoid potential collisions with other jar present in the classpath.")
        @JkDepSuggest(versionOnly = true, hint = "uber,all")
        public String shadeJarClassifier;

        @JkDoc("If true, the main jar is not created again when its type, classes, resources, manifest and, for " +
                "fat and shade jars, runtime dependencies did not change since the previous one.")
        public boolean skipJarIfUpToDate = true;

        @JkDoc("Main class name to include in Manifest.")
        public String mainClass;

        @JkDoc("If true and no mainClass specified, it will be detected and added to the Manifest. A class with " +
                "'public static void main(String[])' is preferred; for code compiled for Java 25+, a main method " +
                "accepted by its launcher (instance or non-public main, compact source file) is taken otherwise.")
        public boolean detectMainClass;

        @JkDoc("Options to pass to javadoc tool when invoked. e.g '--notimestamp -doctitle \"My Project API\"'")
        public String javadocOptions;

    }

    /**
     * Options for the tests.
     */
    public static final class TestOptions {

        @JkDoc("Space-separated string to filter the test class names to run. " +
                "Use regex patterns like '.*', '.*Test', '.*IT', or 'ac.me.MyTest'.")
        public String includePatterns = null;//".*";

        /** If true, tests are skipped. */
        @JkDoc("If true, tests are not run.")
        @JkPropValue(JkConstants.TEST_SKIP_PROP)
        public boolean skip;

        /** If true, tests run in a forked process. */
        @JkDoc("If true, tests are executed in a forked process, running on the JDK of the project Java version. "
                + "Otherwise, they are executed in the JeKa process.")
        public boolean fork = true;

        /** Number of forked JVMs running tests in parallel. */
        @JkDoc("Number of forked JVMs running tests in parallel: an integer, a number per CPU core as '0.5C', " +
                "or 'auto'. With more than one, each fork takes the next test class from a shared queue, the " +
                "longest first. Forks get their number, from 1, in the 'jeka.test.forkNumber' system property.")
        @JkDepSuggest(versionOnly = true, hint = "1,2,4,0.5C,1C,auto")
        public String forkCount = "1";

        /** Number of test classes a fork runs before being replaced by a new one. */
        @JkDoc("Number of test classes a fork runs before being replaced by a new one, for test suites that " +
                "leak memory. 0 means no limit. Applies when 'forkCount' is more than 1.")
        public int forkEvery;

        /** Number of times a failed test is run again. */
        @JkDoc("Number of times a failed test is run again. A test passing on a retry counts as passed and is " +
                "reported as flaky; one failing on every retry fails the build. 0 means no retry.")
        public int retryCount;

        /** Options passed to the JVM when tests run in a forked process (e.g. <code>-Xms2G -Xmx2G</code>). */
        @JkDoc("Argument passed to the JVM if tests are executed in a forked process (example -Xms2G -Xmx2G).")
        public String jvmOptions;

        @JkDoc("If true, tests are not run again when their classes, classpath, selection and JVM options are " +
                "unchanged since their last successful run, and their report is still there. Set to false for " +
                "tests reading files outside their classpath.")
        public boolean skipIfUpToDate = true;

        @JkDoc("The style to use to show test execution progress.")
        // Should be default to null, has other kbean can check if
        // the value has explicitly been set.
        public JkTestProcessor.JkProgressStyle progress;

    }

    /**
     * Options for the directory layout of sources and resources.
     */
    public static class LayoutOptions {

        @JkDoc("Style of directory source structure (src/main/java or just src)")
        public JkCompileLayout.Style style = JkCompileLayout.Style.MAVEN;

        @JkDoc("If true, resource files are located in the same folder as Java code.")
        public boolean mixSourcesAndResources = false;

        @JkDoc("Extra source folders, comma-separated, relative to the base dir (e.g. 'src/main/module, src/main/generated').")
        public String extraSources;

        @JkDoc("Extra resource folders, comma-separated, relative to the base dir.")
        public String extraResources;

        @JkDoc("Extra test source folders, comma-separated, relative to the base dir (e.g. 'src/it/java').")
        public String extraTestSources;

        @JkDoc("Extra test resource folders, comma-separated, relative to the base dir.")
        public String extraTestResources;

    }

    public static class DepUpdatesOptions {

        @JkDoc("If true, proposes unstable versions too (alpha, beta, RC, milestone, snapshot...).")
        public boolean includeUnstable;

        @JkDoc("If set, 'depOutdated' fails when a dependency has an update of this level or higher.")
        public JkVersionUpdateFinder.Level failOn;

        @JkDoc("Highest level of the updates written by 'depUpgrade'.")
        public JkVersionUpdateFinder.Level level = JkVersionUpdateFinder.Level.MINOR;

        @JkDoc("Comma-separated modules never updated, as 'com.acme:*, org.springframework.boot:*'.")
        public String ignore;

        @JkDoc("Comma-separated modules limited to patch updates, as 'org.hibernate.orm:*'.")
        public String patchOnly;

        @JkDoc("Comma-separated modules limited to minor updates.")
        public String minorOnly;

        @JkDoc("Regular expression on the versions never proposed, as '.*-jre8.*'.")
        public String excludeVersions;

    }

    public static class SbomOptions {

        @JkDoc("If true, the SBOM has no timestamp, and a serial number computed from its content: the same " +
                "dependencies give the same file.")
        public boolean reproducible;

        @JkDoc("If true, the compilation also writes the SBOM in the classes, at " +
                "'META-INF/sbom/application.cdx.json': the jars, and the Docker and Jib images built from them, " +
                "hold it. Spring Boot Actuator serves it at '/actuator/sbom'. This SBOM is reproducible, so " +
                "that it doesn't make the jar change at each build.")
        public boolean embed;

    }

    /**
     * Options for the compilation of main and test sources.
     */
    public static class CompilationOptions {

        @JkDoc("If true, javac always runs in a separate process. If false, it runs in the JeKa process when the " +
                "target Java version is the one running JeKa, and the compiler options allow it: JVM options " +
                "(-J...) and compiler plugins (-Xplugin:..., as ErrorProne) need a separate process.")
        public boolean fork;

        @JkDoc("Extra arguments to be passed to the compiler (example -Xlint:unchecked).")
        @JkDepSuggest(versionOnly = true, hint = "-Xlint,-Xlint:deprecation,-Xlint:unchecked")
        public String compilerOptions;

        @JkDoc("If true, compiler module export options will be added to the compiler classpath, " +
                "allowing for better compile plugin compatibility.")
        public boolean addCompilerModuleExportOptions = true;

        @JkDoc("If true, Java compilation is skipped when sources, resources, classpath, compiler options, " +
                "Java version and compiled classes did not change since the previous one.")
        public boolean skipIfUpToDate = true;

        @JkDoc("If true, a change in some sources compiles only these sources and the ones depending on them. " +
                "Everything is compiled when it can't be told, as with annotation processors. Experimental.")
        public boolean incremental;

        @JkDoc("If true and a source folder holds a module-info.java at its root, the dependencies are passed " +
                "to javac on the module path instead of the classpath, as Maven and Gradle do.")
        public boolean modulePathIfModular = true;

        @JkDoc("If true, '-g' is passed to javac, so that class files hold all debugging information, " +
                "local variables included, as Maven and Gradle do. Not passed when 'compilerOptions' already " +
                "holds a '-g' variant (-g:none, -g:lines...). If false, javac uses its default: -g:source,lines.")
        public boolean debugInfo = true;

    }

    /**
     * Options for running the project from its jar or its compiled classes.
     */
    public class RunOptions {

        @JkDoc("JVM options to use when running generated jar")
        @JkDepSuggest(versionOnly = true, hint = "-Xms512m,-Xmx2g,-Xmn128m,-Xss1m,-Xlog:gc,-XX:+UseG1GC," +
                "-XX:+PrintGCDetails,-XX:+HeapDumpOnOutOfMemoryError,-Xdiag,-XshowSettings,-Xlog:exceptions")
        public String jvmOptions = "";

        @JkDoc("Program arguments to use when running generated jar")
        public String programArgs = "";

        @JkDoc("If true, the resolved runbase classpath will be used when running the generated jar. " +
                "If the generated jar is a Uber jar or contains all the needed dependencies, leave it to 'false'")
        public boolean useRuntimeDepsForClasspath;

        void runJar() {
            project.prepareRunJar(JkProject.RuntimeDeps.of(useRuntimeDepsForClasspath))
                    .addParams(StringUtils.parseCommandline(programArgs))
                    .exec();
        }

        void runMain() {
            project.prepareRunMain()
                    .addParams(StringUtils.parseCommandline(programArgs))
                    .exec();
        }
    }

    /**
     * Options for the artifacts to publish along the main jar.
     */
    public static class PublishOptions {

        /** If true, javadoc is generated and packed in a jar file. */
        @JkDoc("If true, javadoc jar is added in the list of artifact to produce/publish.")
        public boolean javadoc = true;

        /** If true, sources are packed in a jar file. */
        @JkDoc("If true, sources jar is added in the list of artifact to produce/publish.")
        public boolean sources = true;

    }

    /**
     * Options for scaffolding a project, on top of the common scaffold options.
     */
    public class ProjectScaffoldOptions extends ScaffoldOptions {

        @JkDoc("Generate libs sub-folders for hosting local libraries")
        private boolean generateLibsFolders = false;

        @JkDoc("The kind of project to generate. EMPTY generates no sample code, neither in the sources nor in jeka-src.")
        private JkProjectScaffold.Kind kind = JkProjectScaffold.Kind.REGULAR;

        /**
         * Returns the template used to scaffold the project.
         */
        public JkProjectScaffold.Kind getKind() {
            return kind;
        }

        @Override
        public void applyTo(JkScaffold scaffold) {
            super.applyTo(scaffold);
            // Scaffold project structure including build class
            JkProjectScaffold jkProjectScaffold = (JkProjectScaffold) scaffold;
            jkProjectScaffold.setKind(kind);
            jkProjectScaffold.setModuleId(moduleId);
            jkProjectScaffold.setUseSimpleStyle(ProjectKBean.this.layout.style == JkCompileLayout.Style.SIMPLE);
            jkProjectScaffold.setMixSourcesAndResources(ProjectKBean.this.layout.mixSourcesAndResources);

            // Create 'jeka.project.deps' file if needed
            List<String> compileDeps = dependencies.toList(dependencies.compile);
            List<String> runtimeDeps = dependencies.toList(dependencies.runtime);
            List<String> testDeps = dependencies.toList(dependencies.test);
            jkProjectScaffold.compileDeps.addAll(compileDeps);
            jkProjectScaffold.runtimeDeps.addAll(runtimeDeps);
            jkProjectScaffold.testDeps.addAll(testDeps);

            // Create local lib folder structure if needed
            if (generateLibsFolders) {
                jkProjectScaffold.setGenerateLibsFolders(true);
            }
        }
    }

    @Override
    public String toString() {
        return project.toString();
    }

    // ------- private methods

    private JkJavaCompilerToolChain.JkJdks jdks() {
        return JkJavaCompilerToolChain.JkJdks.ofJdkHomeProps(getRunbase().getProperties().getAllStartingWith("jeka.jdk.", false));
    }

    private void applyRepoConfigOn(JkProject project) {

        // set dependency resolver
        JkRepoProperties repoProperties = JkRepoProperties.of(this.getRunbase().getProperties());
        final JkRepoSet downloadRepos = repoProperties.getDownloadRepos();
        if (!downloadRepos.getRepos().isEmpty()) {
            project.dependencyResolver.setRepos(downloadRepos);
        }
    }

    private void configureProject() {
        project.setBaseDir(getBaseDir());
        if (!JkLog.isAcceptAnimation()) {
            project.test.processor.engineBehavior.setProgressDisplayer(
                    JkTestProcessor.JkProgressStyle.MUTE);
        }
        if (!StringUtils.isBlank(version)) {
            project.setVersion(version);
        } else if (gitVersioning.enable) {
            JkVersionFromGit.ofShared(project.getBaseDir(), gitVersioning.tagPrefix).handleVersioning(project);
        }
        if (!StringUtils.isBlank(moduleId)) {
            project.setModuleId(moduleId);
        }
        if (!StringUtils.isBlank(sourceEncoding)) {
            project.setSourceEncoding(sourceEncoding);
        }
        project.dependencyResolver.setFileSystemCacheDir(getBaseDir().resolve(JkLocator.JEKA_WORK_PATH)
                .resolve("project-dep-resolution-cache"));
        project.dependencyResolver.setUseFileSystemCache(true);
        if (!StringUtils.isBlank(javaVersion)) {
            JkJavaVersion jvmVersion = JkJavaVersion.of(javaVersion);
            project.setJvmTargetVersion(jvmVersion);
        }
        if (!StringUtils.isBlank(run.jvmOptions)) {
            project.runJavaOptionCustomizer.append(options ->
                    options.addAll(StringUtils.parseCommandlineAsList(run.jvmOptions)));
        }
        applyRepoConfigOn(project);
        project.flatFacade.setLayoutStyle(layout.style);
        splitDirs(layout.extraSources).forEach(project.compilation.layout::addSources);
        splitDirs(layout.extraTestSources).forEach(project.test.compilation.layout::addSources);

        // After the extra sources: in a mixed layout, they hold resources too
        if (layout.mixSourcesAndResources) {
            project.flatFacade.setMixResourcesAndSources();
        }
        splitDirs(layout.extraResources).forEach(project.compilation.layout::addResources);
        splitDirs(layout.extraTestResources).forEach(project.test.compilation.layout::addResources);
        String javaDistrib = getRunbase().getProperties().get(JkConstants.JEKA_JAVA_DISTRIB_PROP);
        configureCompilerToolChain(javaDistrib);
        configurePack();
        configureSbom();
        configureTestProcessor(javaDistrib);
        project.test.setSkipped(test.skip);
        project.test.setSkipIfUpToDate(test.skipIfUpToDate);

        // -- The style should not be forced by default as it is determined by the presence of a console, and the log level
        if (test.progress != null) {
            project.test.processor.engineBehavior.setProgressDisplayer(test.progress);
        }
        project.compilation.setSkipIfUpToDate(compilation.skipIfUpToDate);
        project.test.compilation.setSkipIfUpToDate(compilation.skipIfUpToDate);
        project.compilation.setIncremental(compilation.incremental);
        project.test.compilation.setIncremental(compilation.incremental);
        project.compilation.setModulePathIfModular(compilation.modulePathIfModular);
        project.test.compilation.setModulePathIfModular(compilation.modulePathIfModular);
        project.compilation.setDebugInfo(compilation.debugInfo);
        project.test.compilation.setDebugInfo(compilation.debugInfo);
        if (compilation.compilerOptions != null) {
            String[] options = StringUtils.parseCommandline(compilation.compilerOptions);
            project.compilation.addJavaCompilerOptions(options);
            project.test.compilation.addJavaCompilerOptions(options);
        }
        List<String> includePatterns = StringUtils.splitWhiteSpaces(test.includePatterns);
        project.test.selection.addIncludePatterns(includePatterns);

        // Configure scaffold
        this.projectScaffold = JkProjectScaffold.of(project);
        this.scaffold.applyTo(projectScaffold); // apply basic configuration from KBean fields
    }

    private void configureCompilerToolChain(String javaDistrib) {
        JkJavaCompilerToolChain compilerToolChain = project.compilerToolChain;
        if (!compilerToolChain.isToolOrProcessSpecified()) {
            compilerToolChain.setJdkHints(jdks(), !compilation.fork);
            if (!StringUtils.isBlank(javaDistrib)) {
                compilerToolChain.setJavaDistrib(javaDistrib);
            }
        }
        if (!"8".equals(javaVersion) && !"1.8".equals(javaVersion)) {
            compilerToolChain.setAddCompilerModuleExportOptions(compilation.addCompilerModuleExportOptions);
        }
    }

    private void configureSbom() {
        if (sbom.embed) {
            project.compilation.preCompileActions.append(EMBED_SBOM_ACTION, this::embedSbom);
        }
    }

    private void configurePack() {
        if (pack.jarType != null) {
            project.flatFacade.setMainArtifactJarType(pack.jarType);
        }
        project.pack.setSkipJarIfUpToDate(pack.skipJarIfUpToDate);
        if (pack.mainClass != null) {
            project.pack.setMainClass(pack.mainClass);
        }
        project.pack.setDetectMainClass(pack.detectMainClass);
        if (!StringUtils.isBlank(pack.shadeJarClassifier)) {
            project.flatFacade.addShadeJarArtifact(pack.shadeJarClassifier);
        }
        if (!StringUtils.isBlank(pack.javadocOptions)) {
            project.pack.javadocProcessor.addOptions(StringUtils.parseCommandline(pack.javadocOptions));
        }
    }

    private void configureTestProcessor(String javaDistrib) {
        JkTestProcessor testProcessor = project.test.processor;
        testProcessor.setToolChain(jdks(), project.getJvmTargetVersion(), javaDistrib);
        testProcessor.setForkCount(test.forkCount).setForkEvery(test.forkEvery).setRetryCount(test.retryCount);
        if (!test.fork) {
            testProcessor.setFork(false);
            return;
        }
        JkJavaProcess javaProcess = JkJavaProcess.ofJava(JkTestProcessor.class.getName());
        if (!StringUtils.isBlank(this.test.jvmOptions)) {
            javaProcess.addJavaOptions(StringUtils.parseCommandlineAsList(this.test.jvmOptions));
        }
        // The JDK running the forked tests is chosen by the test processor, from the tool chain set above
        testProcessor.setForkingProcess(javaProcess);
    }

    private static class JkDependenciesOptions {

        @JkDoc("Comma separated compile dependencies to include at scaffold time")
        public String compile;

        @JkDoc("Comma separated runtime dependencies to include at scaffold time")
        public String runtime;

        @JkDoc("Comma separated test dependencies to include at scaffold time")
        public String test;

        List<String> toList(String description) {
            if (description == null) {
                return Collections.emptyList();
            }
            return Arrays.asList(description.split(","));
        }
    }

    private JkProject getExternalProject(Path baseDir) {
        JkRunbase runbase = this.getRunbase().getInjectedRunbases().stream()
                .filter(rb -> baseDir.toAbsolutePath().normalize().equals(rb.getBaseDir()))
                .findFirst().orElse(null);
        if (runbase == null) {
            return null;
        }
        return runbase.load(ProjectKBean.class).project;
    }


    private static List<String> splitDirs(String dirs) {
        if (StringUtils.isBlank(dirs)) {
            return List.of();
        }
        return Arrays.stream(dirs.split(","))
                .map(String::trim)
                .filter(dir -> !dir.isEmpty())
                .toList();
    }

    /*
     * The properties used to interpolate the '${...}' of jeka.project.deps. Those referencing an undefined value, as
     * credentials written by 'setup: importMavenSettings' before their variable is defined, are left out: a project
     * that doesn't use them must not fail. A dependency that uses one fails on its own undefined reference.
     */
    private static Map<String, String> resolvableProperties(JkProperties properties) {
        Map<String, String> result = new HashMap<>();
        for (String key : properties.find("")) {
            try {
                String value = properties.get(key);
                if (value != null) {
                    result.put(key, value);
                }
            } catch (IllegalArgumentException e) {
                JkLog.debug("Property %s not available to jeka.project.deps: %s", key, e.getMessage());
            }
        }
        return result;
    }

}
