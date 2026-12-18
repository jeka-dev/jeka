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

package dev.jeka.core.tool.builtins.tooling.docker;

import dev.jeka.core.api.depmanagement.JkDepSuggest;
import dev.jeka.core.api.depmanagement.JkModuleId;
import dev.jeka.core.api.depmanagement.JkVersion;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.function.JkConsumers;
import dev.jeka.core.api.project.JkBuildable;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.tooling.docker.JkDockerAppTester;
import dev.jeka.core.api.tooling.docker.JkDockerBuild;
import dev.jeka.core.api.tooling.docker.JkDockerJvmBuild;
import dev.jeka.core.api.tooling.docker.JkDockerNativeBuild;
import dev.jeka.core.api.tooling.nativeimage.JkNativeCompilation;
import dev.jeka.core.internal.utils.StringUtils;
import dev.jeka.core.tool.*;
import dev.jeka.core.tool.builtins.tooling.nativeimage.NativeKBean;

import java.nio.file.Path;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.Objects;

@JkDoc("""
        Builds Docker images from a project or a base.
        
        This KBean can build JVM and Native (AOT) images from an existing project or base.
        """)
@JkDocUrl("https://jeka-dev.github.io/jeka/reference/kbeans-docker/")
public final class DockerKBean extends KBean {

    private static final String DOCKER_BUILD_PREFIX = "docker-build-";

    @JkDoc("Explicit full name of the JVM image to build. It may include the placeholders '$groupId', '$artifactId', and '$version'.\n"
            + "If not specified, the image name will be inferred from the project information.")
    public String jvmImageName;

    @JkDoc("Explicit full name of the native image to build. It may include the placeholders '$groupId', '$artifactId', and '$version'.\n"
            + "If not specified, the image name will be inferred from the project information.")
    public String nativeImageName;

    @JkDoc("Base image to construct the Docker image.")
    public String jvmBaseImage = JkDockerJvmBuild.DEFAULT_BASE_IMAGE;

    @JkDoc("Space-separated list of additional JVM options to use when running the container's Java process.")
    @JkDepSuggest(versionOnly = true, hint = "-Xms512m,-Xmx2g,-Xmn128m,-Xss1m,-Xlog:gc,-XX:+UseG1GC," +
            "-XX:+PrintGCDetails,-XX:+HeapDumpOnOutOfMemoryError,-Xdiag,-XshowSettings,-Xlog:exceptions")
    public String jvmOptions;



    @JkDoc("Base image for the native Docker image to build. " +
            "It can be replaced by a distro-less image as 'gcr.io/distroless/static-debian12:nonroot'")
    public String nativeBaseImage = JkDockerNativeBuild.DEFAULT_BASE_IMAGE;

    @JkDoc("Specifies the policy for creating a non-root user in the native Docker image.")
    public JkDockerBuild.NonRootMode nativeNonRootUser = JkDockerBuild.NonRootMode.AUTO;

    @JkDoc("Specifies the policy for creating a non-root user in the JVM Docker image.")
    public JkDockerBuild.NonRootMode jvmNonRootUser = JkDockerBuild.NonRootMode.AUTO;

    @JkDoc("Agents to bind to the JVM")
    public JkMultiValue<JvmAgentOptions> jvmAgents = JkMultiValue.of(JvmAgentOptions.class);

    /*
     * Handler on the Docker build configuration for customizing built images.
     */
    private final JkConsumers<JkDockerJvmBuild> jvmImageCustomizer = JkConsumers.of();

    private final JkConsumers<JkDockerNativeBuild> nativeImageCustomizer = JkConsumers.of();

    @Override
    protected void init() {
        jvmAgents.getValues().forEach(jvmAgentOptions -> {
            jvmImageCustomizer.append(dockerJvmBuild -> {
                String optionLine = Objects.requireNonNullElse(jvmAgentOptions.optionLine, "");
                dockerJvmBuild.addAgent(jvmAgentOptions.coordinate, optionLine);
            });
        });
    }

    @JkRequire
    private static Class<? extends KBean> requireBuildable(JkRunbase runbase) {
        return runbase.getBuildableKBeanClass();
    }

    @JkDoc("Builds Docker image in local registry.")
    public void build() {
        JkBuildable buildable = getBuildable(true);
        String imageName = resolveJvmImageName();
        String dirName = DOCKER_BUILD_PREFIX + imageName.replace(':', '#');
        JkLog.startTask("build-jvm-docker-image");
        JkLog.info("Image Name: " + imageName);
        Path contextDir = getOutputDir().resolve(dirName);
        jvmDockerBuild(buildable).buildImage(contextDir, imageName);
        JkLog.endTask();
    }

    @JkDoc("Displays info about the Docker image.")
    public void info() {
        String imageName = resolveJvmImageName();
        JkBuildable buildable = getRunbase().getBuildable();
        String buildInfo = jvmDockerBuild(buildable).renderInfo(); // May trigger a compilation to find the main class
        JkLog.info("Image Name        : " + imageName);
        JkLog.info(buildInfo);
    }

    @JkDoc("Builds native Docker image in local registry.")
    public void buildNative() {
        JkBuildable buildable = getBuildable(true);
        String imageName = resolveNativeImageName();
        String dirName = DOCKER_BUILD_PREFIX + imageName.replace(':', '#');
        JkLog.startTask("build-native-docker-image");
        JkLog.info("Image Name: " + imageName);
        Path contextDir = getOutputDir().resolve(dirName);
        nativeDockerBuild(buildable).buildImage(contextDir, imageName);
        JkLog.endTask();
    }

    @JkDoc("Displays info about the native Docker image.")
    public void infoNative() {
        String imageName = resolveNativeImageName();
        JkBuildable buildable = getRunbase().getBuildable();
        JkLog.info("Image Name        : " + imageName);
        JkLog.startTask("prepare-native-compilation-data");
        String info = nativeDockerBuild(buildable).renderInfo(); // May trigger a compilation to find the main class
        JkLog.endTask();
        JkLog.info(info);
    }

    /**
     * Computes the default name of the JVM Docker image of the specified buildable, as <code>name:version</code>.
     * The name comes from the module id (<code>group-name</code>, or <code>name</code> when both are equal) or,
     * when there is none, from the base directory name. Snapshot versions are tagged <code>latest</code>.
     *
     * @param buildable The project or base providing the module id, version and base directory.
     * @return The computed image name.
     */
    public static String computeImageName(JkBuildable buildable) {
        return computeImageName(buildable.getModuleId(), buildable.getVersion(), buildable.getBaseDir());
    }

    /**
     * Adds a customizer of the Docker build that creates the JVM image.
     */
    public void customizeJvmImage(Consumer<JkDockerJvmBuild> dockerBuildCustomizer) {
        jvmImageCustomizer.append(dockerBuildCustomizer);
    }

    /**
     * Adds a customizer of the Docker build that creates the native image.
     */
    public void customizeNativeImage(Consumer<JkDockerNativeBuild> dockerBuildCustomizer) {
        nativeImageCustomizer.append(dockerBuildCustomizer);
    }

    /**
     * Returns the resolved name of the built JVM image, substituting placeholders and falling back to a
     * default if no name is explicitly defined.
     */
    public String resolveJvmImageName() {
        JkBuildable buildable = getBuildable(false);
        return StringUtils.isBlank(jvmImageName)
                ? computeImageName(buildable)
                : resolvePlaceHolder(jvmImageName, buildable);
    }

    /**
     * Returns the resolved name of the built native image, substituting placeholders and falling back to
     * <code>native-</code> followed by the default JVM image name if no name is explicitly defined.
     */
    public String resolveNativeImageName() {
        JkBuildable buildable = getBuildable(false);
        return StringUtils.isBlank(nativeImageName)
                ? "native-" + computeImageName(buildable)
                : resolvePlaceHolder(nativeImageName, buildable);
    }

    /**
     * Creates a {@link JkDockerAppTester} instance configured for testing a JVM-based Docker application.
     * The image is built under the JVM image name suffixed with <code>-e2e-test</code>.
     *
     * @param tester The tests to execute against the running application. It receives the base URL of the
     *               application, including the port.
     */
    public JkDockerAppTester createJvmAppTester(Consumer<String> tester) {
        JkDockerBuild dockerBuild = jvmDockerBuild(this.getBuildable(true));
        String imageName = resolveJvmImageName() + "-e2e-test";
        String dirName = DOCKER_BUILD_PREFIX + imageName.replace(':', '#');
        return JkDockerAppTester.of(dockerBuild, tester)
                .setImageName(imageName)
                .setContextPath(getOutputDir().resolve(dirName));
    }

    /**
     * Creates a {@link JkDockerAppTester} instance configured for testing a native Docker application.
     * The image is built under the native image name suffixed with <code>-e2e-test</code>.
     *
     * @param tester The tests to execute against the running application. It receives the base URL of the
     *               application, including the port.
     */
    public JkDockerAppTester createNativeAppTester(Consumer<String> tester) {
        JkDockerBuild dockerBuild = nativeDockerBuild(this.getBuildable(true));
        String imageName = resolveNativeImageName() + "-e2e-test";
        String dirName = DOCKER_BUILD_PREFIX + imageName.replace(':', '#');
        return JkDockerAppTester.of(dockerBuild, tester)
                .setImageName(imageName)
                .setContextPath(getOutputDir().resolve(dirName));
    }

    /**
     * A Java agent to bind to the JVM running in the container.
     */
    public static final class JvmAgentOptions {

        @JkDepSuggest
        @JkDoc("Coordinate of the JVM agent, e.g. 'io.opentelemetry.javaagent:opentelemetry-javaagent:1.32.0'")
        public String coordinate;

        @JkDoc("Option line to pass to the agent, e.g. '-Dotel.traces.exporter=otlp,-Dotel.metrics.exporter=otlp'")
        public String optionLine;
    }

    private JkBuildable getBuildable(boolean ensureClassesAreCompiled) {

        // compile java if not already done
        JkBuildable buildable = getRunbase().getBuildable();
        if (!JkPathTree.of(buildable.getClassDir()).containFiles() && ensureClassesAreCompiled) {
            buildable.compileIfNeeded();
        }
        return buildable;
    }

    JkDockerJvmBuild jvmDockerBuild(JkBuildable buildable) {  // non-private for testing
        JkDockerJvmBuild dockerBuild = JkDockerJvmBuild.of();
        dockerBuild.setBaseImage(jvmBaseImage);
        dockerBuild.setNonRootUserCreationMode(jvmNonRootUser);
        JkLog.verbose("Configure JVM Docker image for %s", buildable);
        dockerBuild.addJvmOptions(StringUtils.splitWhiteSpaces(jvmOptions));
        dockerBuild.adaptTo(buildable);
        jvmImageCustomizer.accept(dockerBuild);
        return dockerBuild;
    }

    private JkDockerNativeBuild nativeDockerBuild(JkBuildable buildable) {
        NativeKBean nativeKBean = this.load(NativeKBean.class);
        JkLog.verbose("Configure native Docker image for %s", buildable);
        JkNativeCompilation nativeImage =  nativeKBean.createNativeCompilation(buildable);
        JkDockerNativeBuild dockerBuild = JkDockerNativeBuild.of(nativeImage);
        dockerBuild.setBaseImage(nativeBaseImage);
        dockerBuild.setNonRootUserCreationMode(nativeNonRootUser);
        nativeImageCustomizer.accept(dockerBuild);
        return dockerBuild;
    }

    private static String computeImageName(JkModuleId moduleId, JkVersion version, Path baseDir) {
        String name;
        String versionTag = computeVersion(version);
        if (moduleId != null && moduleId.getGroup().equals(moduleId.getName())) {
            name = moduleId.getName();  // module ID without group, as 'my-app'
        } else if (moduleId != null) {
            name = moduleId.toString().replace(":", "-");
        } else {
            name =  baseDir.toAbsolutePath().getFileName().toString();
            if (name.contains("#")) {   // Remote dir may contains # for indicating version
                if (version.isSnapshot()) {
                    return name.replace("#", ":");
                }
                name = StringUtils.substringBeforeFirst(name, "#");
            }
        }
        return name + ":" + versionTag;
    }

    private static String computeVersion(JkVersion version) {
        if (version.isSnapshot()) {
            return "latest";
        }
        return version.toString();
    }

    private String resolvePlaceHolder(String candidateName, JkBuildable buildable) {
        return resolvePlaceHolder(candidateName, buildable.getModuleId(), buildable.getVersion());
    }

    // '$name' form is needed cause '${name}' is interpolated prior reaching this KBean, when set from properties.
    static String resolvePlaceHolder(String candidateName, JkModuleId moduleId, JkVersion version) {
        String result = candidateName;
        if (moduleId != null) {
            result = replacePlaceHolder(result, "groupId", moduleId.getGroup());
            result = replacePlaceHolder(result, "artifactId", moduleId.getName());
        }
        return replacePlaceHolder(result, "version", version.toString());
    }

    private static String replacePlaceHolder(String candidateName, String name, String value) {
        return candidateName
                .replace("${" + name + "}", value)
                .replaceAll("\\$" + name + "\\b", Matcher.quoteReplacement(value));
    }

    /**
     * Configuration of a JVM image. Not used by this KBean.
     */
    public static class JvmConfig {

        /** Name of the image. */
        public String imageName;

        /** Base image to build from. */
        public String baseImage;

        /** JVM options. */
        public String options;

        /** Java agents to bind to the JVM. */
        public final JkMultiValue<Agent> agents = JkMultiValue.of(Agent.class);

        /**
         * A Java agent to bind to the JVM.
         */
        public static class Agent {

            /** Coordinate of the agent jar. */
            @JkDepSuggest
            public String coordinate;

            /** Options to pass to the agent. */
            public String options;
        }
    }

}
