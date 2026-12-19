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

package dev.jeka.core.api.tooling.docker;

import dev.jeka.core.internal.depmanagement.CoordinateCache;
import dev.jeka.core.api.depmanagement.*;
import dev.jeka.core.api.file.JkPathFile;
import dev.jeka.core.api.file.JkPathMatcher;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.project.JkBuildable;
import dev.jeka.core.api.system.JkAnsi;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.internal.utils.AssertUtils;
import dev.jeka.core.internal.utils.PathUtils;
import dev.jeka.core.internal.utils.StringUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Docker build creating images that run JVM applications.<br/>
 *
 * Provides settings tailored to JVM programs, such as classes, classpath, main class, JVM options and
 * agents, plus the Maven repositories to fetch agents from. Released libraries, snapshot libraries, resources and
 * classes are copied in distinct layers.
 */
public class JkDockerJvmBuild extends JkDockerBuild {

    /**
     * Common base images for JVM applications.
     */
    public enum PopularBaseImage {

        /**
         * Eclipse Temurin JRE on a minimal Red Hat UBI image.
         */
        TEMURIN_JRE_MINIMAL_IMAGE ("eclipse-temurin:25-jre-ubi10-minimal"),

        /**
         * Eclipse Temurin JRE on Alpine. This is the default.
         */
        TEMURIN_JRE_ALPINE_IMAGE("eclipse-temurin:25-jre-alpine");

        /**
         * The name of the image.
         */
        public final String imageName;

        PopularBaseImage(String imageName) {
            this.imageName = imageName;
        }
    }

    /**
     * The default base image.
     */
    public static final String DEFAULT_BASE_IMAGE = PopularBaseImage.TEMURIN_JRE_ALPINE_IMAGE.imageName;

    private static final Predicate<Path> CHANGING_LIB = path -> path.toString().endsWith("-SNAPSHOT.jar");

    private static final JkPathMatcher CLASS_MATCHER = JkPathMatcher.of("**/*.class", "*.class");

    private JkPathTree classes;

    private final List<String> jvmOptions = new ArrayList<>();

    private List<Path> classpath = Collections.emptyList();

    private String mainClass;

    /**
     * The repositories to download agents from.
     */
    protected JkRepoSet repos = JkRepo.ofMavenCentral().toSet();

    //. agent jar or coordinate -> agent option string
    private final Map<PathOrCoordinate, String> agents = new HashMap<>();

    private JkDockerJvmBuild() {

        // Create template
        this.setBaseImage(DEFAULT_BASE_IMAGE);
        dockerfileTemplate
                .moveCursorBeforeUserNonRoot()
                .addNonRootMkDirs("/app", "/workdir")
                .moveCursorNext()  // move after user switch
                .add("COPY agents /app/agents")
                .add("COPY libs /app/libs")
                .add("COPY snapshot-libs /app/snapshot-libs")
                .add("COPY classpath.txt /app/classpath.txt")
                .add("COPY resources /app/classes")
                .add("COPY classes /app/classes")

                .add("WORKDIR /workdir")

                 // Create command line
                .add("ENTRYPOINT [ ${javaCmdLine} ]")
                .add("CMD []");

        // Resolve template tokens
        addTokenResolver("javaCmdLine", this::javaCommandLine);

        // Create needed files in build context dir
        addFsOperation(this::importFiles);
    }

    /**
     * Creates an empty {@link JkDockerJvmBuild}: classes, classpath and main class remain to be set.
     */
    public static JkDockerJvmBuild of() {
        return new JkDockerJvmBuild();
    }

    /**
     * Creates a {@link JkDockerJvmBuild} for the specified buildable (project or base).
     *
     * @see #adaptTo(JkBuildable)
     */
    public static JkDockerJvmBuild of(JkBuildable buildable) {
        return of().adaptTo(buildable);
    }

    @Override
    public void buildImage(Path contextDir, String imageName) {
        super.buildImage(contextDir, imageName);
        JkLog.info("    - Pass additional JVM options using the '%s' option.",
                JkAnsi.colorize(JkAnsi.Color.YELLOW, "-e JAVA_TOOL_OPTIONS=..."));
        JkLog.info("    - Pass program arguments by appending them to the end of the command line.");
        JkLog.info("    - Map the host's current directory to the container's working directory using the '%s' option.",
                JkAnsi.colorize(JkAnsi.Color.YELLOW, "-v $PWD:/workdir"));

    }

    /**
     * Configures this build from the specified buildable: classes, runtime classpath, main class and
     * repositories. Compiles the buildable first if it has no compiled classes.
     *
     * @throws IllegalStateException if the buildable has no main class.
     */
    public JkDockerJvmBuild adaptTo(JkBuildable buildable) {
        JkPathTree classTree = JkPathTree.of(buildable.getClassDir());
        if (!classTree.withMatcher(JkPathMatcher.of("**/*class")).containFiles()) {
            JkLog.verbose("No compiled classes found. Force compile.");
            buildable.compileIfNeeded();
        }
        String effectiveMainClass = buildable.getMainClass();
        AssertUtils.state(effectiveMainClass != null, "No main class has been defined or found on this project. Please, set the @project.pack.mainClass property.");

        // Agents are fetched from the repositories of the buildable, as its dependencies
        this.repos = buildable.getDependencyResolver().getRepos();
        return this
                .setClasses(classTree)
                .setClasspath(buildable.getRuntimeDependenciesAsFiles())
                .setMainClass(effectiveMainClass);
    }

    /**
     * Sets the compiled classes and resources of the program to run.
     */
    public JkDockerJvmBuild setClasses(JkPathTree classes) {
        this.classes = classes;
        return this;
    }

    /**
     * Sets the jar files making the classpath of the program to run. Folders are ignored.
     */
    public JkDockerJvmBuild setClasspath(List<Path> classpath) {
        this.classpath = classpath;
        return this;
    }

    /**
     * Sets the main class of the program to run.
     */
    public JkDockerJvmBuild setMainClass(String mainClass) {
        this.mainClass = mainClass;
        return this;
    }

    /**
     * Adds the specified agent to the JVM running the program.
     *
     * @param file The agent jar file on the host system.
     * @param agentOptions The agent options, appended to the '-javaagent:' option after a '='. Can be empty.
     */
    public JkDockerJvmBuild addAgent(Path file, String agentOptions) {
        this.agents.put(new PathOrCoordinate(file), agentOptions);
        return this;
    }

    /**
     * Adds the specified agent to the JVM running the program.
     *
     * @param agentCoordinate The Maven coordinate of the agent, downloaded from {@link #getDownloadMavenRepos()}.
     * @param agentOptions The agent options, appended to the '-javaagent:' option after a '='. Can be empty.
     */
    public JkDockerJvmBuild addAgent(@JkDepSuggest String agentCoordinate, String agentOptions) {
        this.agents.put(new PathOrCoordinate(agentCoordinate), agentOptions);
        return this;
    }

    /**
     * Adds the specified agent to the JVM running the program, without options.
     *
     * @param agentCoordinate The Maven coordinate of the agent, downloaded from {@link #getDownloadMavenRepos()}.
     */
    public JkDockerJvmBuild addAgent(@JkDepSuggest String agentCoordinate) {
        return addAgent(agentCoordinate, "");
    }

    /**
     * Adds the specified JVM options to the <code>java</code> command running the program.
     */
    public JkDockerJvmBuild addJvmOptions(List<String> jvmOptions) {
        this.jvmOptions.addAll(jvmOptions);
        return this;
    }

    /**
     * Returns the Maven repositories used for downloading agent jars.
     */
    public JkRepoSet getDownloadMavenRepos() {
        return repos;
    }

    /**
     * Sets the Maven repositories used for downloading agent jars. Initial value is
     * Maven Central, replaced by the repositories of the buildable when {@link #adaptTo(JkBuildable)} is invoked.
     */
    public final JkDockerJvmBuild setDownloadMavenRepos(JkRepoSet repos) {
        this.repos = repos;
        return this;
    }

    /**
     * Returns a human-readable description of this Docker build: agents, libraries, files, main class and
     * classpath, followed by the generic build information.
     */
    @Override
    public String renderInfo() {
        StringBuilder sb = new StringBuilder();

        sb.append("Agents            : ").append("\n");
        this.agents.entrySet().forEach(entry
                -> sb.append("  " + entry.getKey()  + "=" + entry.getValue() + "\n"));
        List<Path> libs = sanitizedLibs();
        sb.append("Released libs     :").append("\n");
        libs.stream().filter(CHANGING_LIB.negate()).forEach(item -> sb.append("  " + item + "\n"));
        sb.append("Snapshot libs     :").append("\n");
        libs.stream().filter(CHANGING_LIB).forEach(item -> sb.append("  " + item + "\n"));

        sb.append("Resources Files   : " ).append("\n");
        JkPathTree resourceTree = resourceFiles();
        resourceTree.getFiles().forEach(path -> sb.append("  " + resourceTree.getRoot().relativize(path) + "\n"));

        sb.append("Class Files       : " ).append("\n");
        JkPathTree classTree = classFiles();
        classTree.getFiles().forEach(path -> sb.append("  " + classTree.getRoot().relativize(path) + "\n"));

        sb.append("Main class        : " + this.mainClass).append("\n");
        sb.append("Classpath         : " ).append("\n");
        this.classpath.forEach(item -> sb.append("  " + item + "\n"));
        sb.append(super.renderInfo());
        return sb.toString();
    }

    private String javaCommandLine() {
        List<String> cmdLine = new ArrayList<>();
        cmdLine.add("java");
        cmdLine.addAll(computeAgentArgumentsAsList());
        cmdLine.addAll(jvmOptions);
        cmdLine.add("-cp");
        cmdLine.add("@/app/classpath.txt");
        cmdLine.add(mainClass);
        return toDoubleQuotedArgs(cmdLine);
    }

    private void importFiles(Path buildContextDir) {
        Map<PathOrCoordinate, String> agentFileContainerPaths = computeAgentFileContainerPaths();

        // Handle Java layers
        List<Path> sanitizedLibs = sanitizedLibs();

        // -- Create non-snapshot layer
        Path libs = buildContextDir.resolve("libs");
        PathUtils.createDirectories(libs);
        sanitizedLibs.stream()
                .filter(path -> !CHANGING_LIB.test(path))
                .map(JkPathFile::of)
                .forEach(file -> file.copyToDir(libs, StandardCopyOption.REPLACE_EXISTING));


        // -- Create snapshot layer
        Path snapshotLibs = buildContextDir.resolve("snapshot-libs");
        PathUtils.createDirectories(snapshotLibs);
        sanitizedLibs.stream()
                .filter(CHANGING_LIB)
                .map(JkPathFile::of)
                .forEach(file -> file.copyToDir(snapshotLibs, StandardCopyOption.REPLACE_EXISTING));


        // -- Add classpath.txt layer
        Path classpathTxt =buildContextDir.resolve("classpath.txt");
        String classpathTxtContent = createClasspathArgs(sanitizedLibs);
        JkPathFile.of(classpathTxt).deleteIfExists().write(classpathTxtContent);


        // -- add resource layer
        Path resources = buildContextDir.resolve("resources");
        PathUtils.createDirectories(resources);
        resourceFiles().copyTo(resources, StandardCopyOption.REPLACE_EXISTING);


        // -- add class layer
        Path classesDir = buildContextDir.resolve("classes");
        PathUtils.createDirectories(classesDir);
        classFiles().copyTo(classesDir, StandardCopyOption.REPLACE_EXISTING);


        // Handle agents
        Path agentDir = buildContextDir.resolve("agents");
        PathUtils.createDirectories(agentDir);
        agentFileContainerPaths.forEach( (fileOrCoordinate, containerPath) -> {
            JkPathFile.of(fileOrCoordinate.getOrFetch()).copyToDir(agentDir, StandardCopyOption.REPLACE_EXISTING);
        });
    }

    private List<String> computeAgentArgumentsAsList() {
        Map<PathOrCoordinate, String> agentFileContainerPaths = computeAgentFileContainerPaths();
        List<String> result = new ArrayList<>();
        for (Map.Entry<PathOrCoordinate, String> entry : agents.entrySet()) {
            String agentPath =  agentFileContainerPaths.get(entry.getKey());
            String arg = "-javaagent:" + agentPath;
            if (!StringUtils.isBlank(entry.getValue())) {
                arg = arg + "=" + entry.getValue();
            }
            result.add(arg);
        }
        return result;
    }

    private Map<PathOrCoordinate, String> computeAgentFileContainerPaths() {
        Map<PathOrCoordinate, String> result = new HashMap<>();
        for (Map.Entry<PathOrCoordinate, String> entry : this.agents.entrySet()) {
            String fileName = entry.getKey().toPathLocation().getFileName().toString();
            result.put(entry.getKey(), "/app/agents/" + fileName);
        }
        return result;
    }


    private JkPathTree classFiles() {
        return classes.andMatcher(CLASS_MATCHER);
    }

    private JkPathTree resourceFiles() {
        return classes.andMatcher(CLASS_MATCHER.negate());
    }

    private List<Path> sanitizedLibs() {
        return classpath.stream()
                .filter(path -> !Files.isDirectory(path))
                .collect(Collectors.toList());
    }

    private String createClasspathArgs(List<Path> sanitizedLibs) {
        StringBuilder classpathValue = new StringBuilder();
        if (classes != null && classes.containFiles()) {
            classpathValue.append("/app/classes:/app/resources");
        }
        sanitizedLibs.forEach(path -> {
            String dir = CHANGING_LIB.test(path) ? "/app/snapshot-libs/" : "/app/libs/";
            classpathValue.append(":").append(dir).append(path.getFileName());
        });

        return classpathValue.toString();
    }

    private class PathOrCoordinate {

        private final Path path;

        private final JkCoordinate coordinate;

        private PathOrCoordinate(Path path, JkCoordinate coordinate) {
            this.path = path;
            this.coordinate = coordinate;
        }

        PathOrCoordinate(Path path) {
            this(path, null);
        }

        PathOrCoordinate(String coordinate) {
            this(null, JkCoordinate.of(coordinate));
        }

        // Get path without downloading
        Path toPathLocation() {
            if (path != null) {
                return path;
            }
            return CoordinateCache.path(coordinate);
        }

        Path getOrFetch() {
            if (path != null) {
                return path;
            }
            return JkCoordinateFileProxy.of(repos, coordinate).get();
        }

        @Override
        public final boolean equals(Object o) {
            if (!(o instanceof PathOrCoordinate)) return false;

            PathOrCoordinate that = (PathOrCoordinate) o;
            return Objects.equals(path, that.path) && Objects.equals(coordinate, that.coordinate);
        }

        @Override
        public int hashCode() {
            int result = Objects.hashCode(path);
            result = 31 * result + Objects.hashCode(coordinate);
            return result;
        }

        @Override
        public String toString() {
            return path != null ? path.toString() : coordinate.toString();
        }
    }
}


