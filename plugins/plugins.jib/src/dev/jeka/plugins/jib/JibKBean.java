/*
 * Copyright 2014-2026  the original author or authors.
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

package dev.jeka.plugins.jib;

import dev.jeka.core.api.depmanagement.JkModuleId;
import dev.jeka.core.api.depmanagement.JkVersion;
import dev.jeka.core.api.project.JkBuildable;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.internal.utils.StringUtils;
import dev.jeka.core.tool.JkDoc;
import dev.jeka.core.tool.JkDocUrl;
import dev.jeka.core.tool.JkMultiValue;
import dev.jeka.core.tool.JkPropValue;
import dev.jeka.core.tool.KBean;
import dev.jeka.core.tool.builtins.tooling.docker.DockerKBean;

import java.nio.file.Path;
import java.util.LinkedList;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Matcher;

@JkDoc("""
        Builds container images of the project with Jib, without a Docker daemon nor a Dockerfile.

        The image holds the runtime dependencies, resources and classes of the project (or the jekasrc KBean) in separate layers, \
        and runs its main class. It can be pushed to a registry, loaded in the local Docker daemon, or written to \
        a tar file.
        """)
@JkDocUrl("https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.jib")
public class JibKBean extends KBean {

    @JkDoc("Required by 'buildToRegistry', optional otherwise. Full name of the image, as " +
            "'ghcr.io/my-org/my-app:1.0'. It may include the placeholders '$groupId', '$artifactId' and '$version'.%n" +
            "If not specified, 'buildToDocker', 'buildToTar' and 'info' infer it from the project, as the 'docker' " +
            "KBean does; 'buildToRegistry' fails, as the image must name its registry.")
    public String imageName;

    @JkDoc("Optional. Space-separated list of additional tags of the image, as 'latest 1.0'.")
    public String tags;

    @JkDoc("Optional. Base image. Pulled from a registry, unless prefixed with 'docker://' (image of the local Docker daemon) " +
            "or 'tar://' (path of an image saved in a tar file).")
    public String baseImage = JkJib.DEFAULT_BASE_IMAGE;

    @JkDoc("Optional. Space-separated list of options of the java command running the application, as '-Xmx512m -Dfoo=bar'.")
    public String jvmOptions;

    @JkDoc("Optional. Space-separated list of arguments passed to the main class, when the container runs without arguments.")
    public String programArgs;

    @JkDoc("Optional. Space-separated list of ports to expose, as '8080 8443/tcp 53/udp 9000-9002'.")
    public String ports;

    @JkDoc("Optional. Environment variables of the image, as 'jib.env.SPRING_PROFILES_ACTIVE=prod'.")
    public final JkMultiValue<String> env = JkMultiValue.of(String.class);

    @JkDoc("Optional. Labels of the image. Their names may contain dots, so each one is given by an id of your choice, " +
            "as 'jib.labels.src.name=org.opencontainers.image.source' and " +
            "'jib.labels.src.value=https://github.com/my-org/my-app'.")
    public final JkMultiValue<Label> labels = JkMultiValue.of(Label.class);

    @JkDoc("Optional. Space-separated list of platforms of the image, as 'linux/amd64 linux/arm64'. The base image must " +
            "provide them. Defaults to 'linux/amd64'. 'buildToDocker' and 'buildToTar' accept only one platform.")
    public String platforms;

    @JkDoc("Optional. User running the application in the container, as '1000', '1000:1000' or 'nobody'. " +
            "Defaults to the user of the base image.")
    public String user;

    @JkPropValue // the credentials are prop-injectable
    @JkDoc("Options of the registry the image is pushed to, as '@jib.registry.allowInsecure=true'.")
    public final RegistryOptions registry = new RegistryOptions();

    /**
     * Options of the registry the image is pushed to.
     */
    public static class RegistryOptions {

        @JkPropValue("JEKA_JIB_REGISTRY_USERNAME")
        @JkDoc("Optional. Username to push to the registry of the image. Without it, the Docker configuration " +
                "(~/.docker/config.json) and the Docker credential helpers are used. " +
                "Can be set with the JEKA_JIB_REGISTRY_USERNAME environment variable.")
        public String username;

        @JkPropValue("JEKA_JIB_REGISTRY_PASSWORD")
        @JkDoc("Optional, with 'registry.username'. Password or token to push to the registry of the image. Never logged. Set it with the " +
                "JEKA_JIB_REGISTRY_PASSWORD environment variable, or in ~/.jeka/global.properties, " +
                "rather than in the jeka.properties of the project.")
        public String password;

        @JkDoc("Optional. If true, registries using HTTP or a self-signed certificate are allowed.")
        public boolean allowInsecure;

        private RegistryOptions() {
        }
    }

    private final List<Consumer<JkJib>> customizers = new LinkedList<>();

    @JkDoc("Builds the image and pushes it to its registry. Requires 'imageName' to include the registry, " +
            "unless it is Docker Hub.")
    public void buildToRegistry() {
        if (StringUtils.isBlank(imageName)) {
            throw new IllegalStateException("Set the image to push with @jib.imageName, " +
                    "as 'ghcr.io/my-org/my-app:$version'.");
        }
        createJib().buildToRegistry(resolveImageName(), tagList());
    }

    @JkDoc("Builds the image and loads it in the local Docker daemon. Requires the 'docker' command, " +
            "but no Dockerfile.")
    public void buildToDocker() {
        createJib().buildToDocker(resolveImageName(), tagList());
    }

    @JkDoc("Builds the image and writes it to jeka-output/jib-image.tar, loadable with 'docker load --input'. " +
            "Needs no Docker.")
    public void buildToTar() {
        createJib().buildToTar(getTarFile(), resolveImageName());
    }

    @JkDoc("Displays the image to build: name, base image, main class, options and layers content.")
    public void info() {
        String info = "Image name      : " + resolveImageName() + "\n"
                + "Additional tags : " + tagList() + "\n"
                + createJib().renderInfo();
        JkLog.info(info);
    }

    /**
     * Adds a customizer of the {@link JkJib} used to build the image, run after the configuration from the
     * properties of this KBean.
     */
    public JibKBean customize(Consumer<JkJib> customizer) {
        this.customizers.add(customizer);
        return this;
    }

    /**
     * Returns the path of the tar file written by {@link #buildToTar()}.
     */
    public Path getTarFile() {
        return getOutputDir().resolve("jib-image.tar");
    }

    /**
     * Returns the name of the image, with the placeholders replaced, or the name inferred from the project.
     */
    public String resolveImageName() {
        JkBuildable buildable = getRunbase().getBuildable();
        return StringUtils.isBlank(imageName)
                ? DockerKBean.computeImageName(buildable)
                : resolvePlaceHolders(imageName.trim(), buildable.getModuleId(), buildable.getVersion());
    }

    /**
     * Creates a {@link JkJib} configured with the project (or the jekasrc KBean) and the properties of this KBean.
     */
    public JkJib createJib() {
        JkJib jib = JkJib.of()
                .setBaseImage(baseImage)
                .addJvmOptions(split(jvmOptions))
                .addProgramArgs(split(programArgs))
                .addPorts(split(ports))
                .addPlatforms(split(platforms))
                .setUser(user)
                .setRegistryCredentials(registry.username, registry.password)
                .setAllowInsecureRegistries(registry.allowInsecure);
        env.getEntries().forEach(entry -> jib.putEnv(entry.getKey(), entry.getValue()));
        labels.getEntries().forEach(entry -> {
            Label label = entry.getValue();
            if (StringUtils.isBlank(label.name)) {
                throw new IllegalArgumentException("Label '" + entry.getKey() + "' has no name: set @jib.labels."
                        + entry.getKey() + ".name.");
            }
            jib.putLabel(label.name, label.value == null ? "" : label.value);
        });
        jib.adaptTo(getRunbase().getBuildable());
        customizers.forEach(customizer -> customizer.accept(jib));
        return jib;
    }

    /**
     * A label of the image, as set with <code>@jib.labels.&lt;id&gt;.name</code> and
     * <code>@jib.labels.&lt;id&gt;.value</code>.
     */
    public static final class Label {

        @JkDoc("Required for each label. Name of the label, as 'org.opencontainers.image.source'.")
        public String name;

        @JkDoc("Required for each label. Value of the label.")
        public String value;
    }

    private List<String> tagList() {
        return split(tags);
    }

    private static List<String> split(String value) {
        if (StringUtils.isBlank(value)) {
            return List.of();
        }
        return List.of(value.trim().split("\\s+"));
    }

    // '$name' form is needed cause '${name}' is interpolated prior reaching this KBean, when set from properties.
    static String resolvePlaceHolders(String candidateName, JkModuleId moduleId, JkVersion version) {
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

}
