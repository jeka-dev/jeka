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

import com.google.cloud.tools.jib.api.CacheDirectoryCreationException;
import com.google.cloud.tools.jib.api.Containerizer;
import com.google.cloud.tools.jib.api.DockerDaemonImage;
import com.google.cloud.tools.jib.api.ImageReference;
import com.google.cloud.tools.jib.api.InvalidImageReferenceException;
import com.google.cloud.tools.jib.api.JavaContainerBuilder;
import com.google.cloud.tools.jib.api.JibContainer;
import com.google.cloud.tools.jib.api.JibContainerBuilder;
import com.google.cloud.tools.jib.api.LogEvent;
import com.google.cloud.tools.jib.api.RegistryException;
import com.google.cloud.tools.jib.api.RegistryImage;
import com.google.cloud.tools.jib.api.TarImage;
import com.google.cloud.tools.jib.api.buildplan.Platform;
import com.google.cloud.tools.jib.api.buildplan.Port;
import com.google.cloud.tools.jib.frontend.CredentialRetrieverFactory;
import dev.jeka.core.api.file.JkPathMatcher;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.project.JkBuildable;
import dev.jeka.core.api.system.JkInfo;
import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.tooling.docker.JkDockerJvmBuild;
import dev.jeka.core.api.utils.JkUtilsAssert;
import dev.jeka.core.api.utils.JkUtilsPath;
import dev.jeka.core.api.utils.JkUtilsString;
import org.apache.http.HttpRequest;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Builds a container image of a Java application with <a href="https://github.com/GoogleContainerTools/jib">Jib</a>,
 * without a Docker daemon nor a Dockerfile.
 * <p>
 * The application is laid out in layers, from the least to the most likely to change: dependencies, resources and
 * classes, so that rebuilding an image after a code change only rebuilds and pushes the last layers.
 * The image runs <code>java [jvmOptions] -cp /app/resources:/app/classes:/app/libs/* [mainClass]</code>.
 * <p>
 * The image can be pushed to a registry ({@link #buildToRegistry(String, List)}), loaded in the local Docker
 * daemon ({@link #buildToDocker(String, List)}), or written to a tar file ({@link #buildToTar(Path, String)}),
 * loadable with <code>docker load</code>.
 * <p>
 * This class exposes no Jib type, as Jib is relocated in the plugin jar.
 */
public final class JkJib {

    /**
     * Base image used when none is specified: the same as for the <code>docker</code> KBean of the running JeKa.
     */
    public static final String DEFAULT_BASE_IMAGE = JkDockerJvmBuild.DEFAULT_BASE_IMAGE;

    private static final String DOCKER_PREFIX = "docker://";

    private static final String TAR_PREFIX = "tar://";

    private static final String REGISTRY_PREFIX = "registry://";

    // jib-core silences Apache HttpClient with its commons-logging.properties file, which the relocated
    // commons-logging of the plugin jar doesn't read: it would log warnings as 'Invalid cookie header' to
    // java.util.logging. The logger name comes from a class, so that it follows the relocation.
    private static final Logger HTTP_CLIENT_LOGGER = Logger.getLogger(HttpRequest.class.getPackageName());

    static {
        if (!JkLog.isDebug()) {
            HTTP_CLIENT_LOGGER.setLevel(Level.OFF);
        }
    }

    private String baseImage = DEFAULT_BASE_IMAGE;

    private Path classDir;

    private List<Path> classpath = Collections.emptyList();

    private String mainClass;

    private final List<String> jvmOptions = new ArrayList<>();

    private final List<String> programArgs = new ArrayList<>();

    private final Set<String> ports = new LinkedHashSet<>();

    private final Map<String, String> env = new LinkedHashMap<>();

    private final Map<String, String> labels = new LinkedHashMap<>();

    private final Set<String> platforms = new LinkedHashSet<>();

    private String user;

    private String registryUsername;

    private String registryPassword;

    private boolean allowInsecureRegistries;

    private Path baseImageLayersCache = JkLocator.getCacheDir().resolve("jib").resolve("base-image-layers");

    private JkJib() {
    }

    /**
     * Creates a {@link JkJib} using {@link #DEFAULT_BASE_IMAGE}.
     */
    public static JkJib of() {
        return new JkJib();
    }

    /**
     * Sets the classes, the runtime dependencies and the main class of the specified project or base.
     * Compiles it if it has no compiled class.
     */
    public JkJib adaptTo(JkBuildable buildable) {
        JkPathTree classTree = JkPathTree.of(buildable.getClassDir());
        if (!classTree.withMatcher(JkPathMatcher.of("**/*.class")).containFiles()) {
            JkLog.verbose("No compiled classes found. Force compile.");
            buildable.compileIfNeeded();
        }
        String buildableMainClass = buildable.getMainClass();
        JkUtilsAssert.state(buildableMainClass != null,
                "No main class has been defined or found on this project. " +
                        "Please, set the @project.pack.mainClass property.");
        return this
                .setClassDir(buildable.getClassDir())
                .setClasspath(buildable.getRuntimeDependenciesAsFiles())
                .setMainClass(buildableMainClass);
    }

    /**
     * Sets the base image. It is pulled from a registry, unless it is prefixed with <code>docker://</code>
     * (an image of the local Docker daemon) or <code>tar://</code> (an image saved in a tar file, followed by its
     * path). <code>scratch</code> means an empty base image, without Java.
     */
    public JkJib setBaseImage(String baseImage) {
        JkUtilsAssert.argument(!JkUtilsString.isBlank(baseImage), "Base image can't be blank.");
        this.baseImage = baseImage.trim();
        return this;
    }

    /**
     * Returns the base image, as set with {@link #setBaseImage(String)}.
     */
    public String getBaseImage() {
        return baseImage;
    }

    /**
     * Sets the directory of the compiled classes and of the resources. Its <code>.class</code> files go to the
     * classes layer (<code>/app/classes</code>), its other files to the resources layer (<code>/app/resources</code>).
     */
    public JkJib setClassDir(Path classDir) {
        this.classDir = classDir;
        return this;
    }

    /**
     * Sets the jars of the runtime dependencies. They go to <code>/app/libs</code>, in a layer for the
     * snapshot jars, and another one for the others.
     */
    public JkJib setClasspath(List<Path> classpath) {
        this.classpath = List.copyOf(classpath);
        return this;
    }

    /**
     * Sets the fully qualified name of the class run by the container. Required to build the image.
     */
    public JkJib setMainClass(String mainClass) {
        this.mainClass = mainClass;
        return this;
    }

    /**
     * Adds options to the <code>java</code> command running the application (e.g. <code>-Xmx512m</code>).
     */
    public JkJib addJvmOptions(List<String> options) {
        this.jvmOptions.addAll(options);
        return this;
    }

    /**
     * Adds arguments passed to the main class, when the container is run without arguments.
     */
    public JkJib addProgramArgs(List<String> args) {
        this.programArgs.addAll(args);
        return this;
    }

    /**
     * Adds ports to expose, as <code>8080</code>, <code>8080/tcp</code>, <code>53/udp</code>, or a range as
     * <code>9000-9002</code>.
     */
    public JkJib addPorts(List<String> ports) {
        ports.forEach(port -> toPorts(port));  // fail early on invalid ports
        this.ports.addAll(ports);
        return this;
    }

    /**
     * Adds an environment variable to the image.
     */
    public JkJib putEnv(String name, String value) {
        this.env.put(name, value);
        return this;
    }

    /**
     * Adds a label to the image.
     */
    public JkJib putLabel(String name, String value) {
        this.labels.put(name, value);
        return this;
    }

    /**
     * Adds platforms to build the image for, as <code>linux/amd64</code> or <code>linux/arm64</code>. The base
     * image must provide them. Without platform, Jib builds for <code>linux/amd64</code>. Images loaded in the
     * Docker daemon or written in a tar file can have only one platform.
     */
    public JkJib addPlatforms(List<String> platforms) {
        platforms.forEach(JkJib::toPlatform);  // fail early on invalid platforms
        this.platforms.addAll(platforms);
        return this;
    }

    /**
     * Sets the user running the application in the container, as <code>1000</code>, <code>1000:1000</code> or
     * <code>nobody</code>. Without it, the user of the base image is used (often root).
     */
    public JkJib setUser(String user) {
        this.user = user;
        return this;
    }

    /**
     * Sets the credentials to push the image to its registry. Without them, Jib reads the Docker configuration
     * (<code>~/.docker/config.json</code>) and the Docker credential helpers. The password is never logged.
     */
    public JkJib setRegistryCredentials(String username, String password) {
        this.registryUsername = username;
        this.registryPassword = password;
        return this;
    }

    /**
     * Allows registries using HTTP or a self-signed certificate.
     */
    public JkJib setAllowInsecureRegistries(boolean allowInsecureRegistries) {
        this.allowInsecureRegistries = allowInsecureRegistries;
        return this;
    }

    /**
     * Sets the directory caching the layers of base images. Defaults to <code>[jeka cache]/jib/base-image-layers</code>.
     */
    public JkJib setBaseImageLayersCache(Path dir) {
        this.baseImageLayersCache = dir;
        return this;
    }

    /**
     * Builds the image and pushes it to its registry, with the additional tags.
     *
     * @param imageName The image reference, including the registry, as <code>ghcr.io/my-org/my-app:1.0</code>.
     *                  Without registry, the image goes to Docker Hub.
     * @return The digest of the pushed image.
     */
    public String buildToRegistry(String imageName, List<String> additionalTags) {
        RegistryImage target = registryImage(imageName, true);
        return containerize(Containerizer.to(target), imageName, additionalTags, "registry");
    }

    /**
     * Builds the image and loads it in the local Docker daemon, with the additional tags. Requires the
     * <code>docker</code> command, but no Dockerfile.
     *
     * @return The id of the image.
     */
    public String buildToDocker(String imageName, List<String> additionalTags) {
        DockerDaemonImage target;
        try {
            target = DockerDaemonImage.named(imageName);
        } catch (InvalidImageReferenceException e) {
            throw invalidImageName(imageName, e);
        }
        return containerize(Containerizer.to(target), imageName, additionalTags, "Docker daemon");
    }

    /**
     * Builds the image and writes it to the specified tar file, loadable with <code>docker load --input</code>.
     *
     * @param imageName The name the image gets when loaded.
     * @return The id of the image.
     */
    public String buildToTar(Path tarFile, String imageName) {
        TarImage target;
        try {
            target = TarImage.at(tarFile.toAbsolutePath()).named(imageName);
        } catch (InvalidImageReferenceException e) {
            throw invalidImageName(imageName, e);
        }
        JkUtilsPath.createDirectories(tarFile.toAbsolutePath().getParent());
        return containerize(Containerizer.to(target), imageName, List.of(), "tar file " + tarFile);
    }

    /**
     * Returns a description of the image to build. The registry password is not included.
     */
    public String renderInfo() {
        StringBuilder sb = new StringBuilder();
        sb.append("Base image      : ").append(baseImage).append("\n");
        sb.append("Main class      : ").append(mainClass).append("\n");
        sb.append("JVM options     : ").append(jvmOptions).append("\n");
        sb.append("Program args    : ").append(programArgs).append("\n");
        sb.append("Exposed ports   : ").append(ports).append("\n");
        sb.append("Environment     : ").append(env).append("\n");
        sb.append("Labels          : ").append(labels).append("\n");
        sb.append("Platforms       : ").append(platforms.isEmpty() ? "linux/amd64 (default)" : platforms).append("\n");
        sb.append("User            : ").append(user == null ? "(user of the base image)" : user).append("\n");
        sb.append("Registry user   : ").append(registryUsername == null
                ? "(from Docker config or credential helpers)" : registryUsername).append("\n");
        sb.append("Class dir       : ").append(classDir).append("\n");
        sb.append("Dependencies    : ").append(classpath.size()).append(" jar(s)");
        classpath.forEach(path -> sb.append("\n  ").append(path.getFileName()));
        return sb.toString();
    }

    // non-private for testing
    JibContainerBuilder containerBuilder() {
        JkUtilsAssert.state(classDir != null, "No class dir has been set.");
        JkUtilsAssert.state(!JkUtilsString.isBlank(mainClass), "No main class has been set.");
        try {
            JavaContainerBuilder javaBuilder = javaContainerBuilder();
            // The classpath of the image follows the order of these calls: resources and classes come before the
            // dependencies, as in the Jib Maven and Gradle plugins, so the project's own files take precedence. With the
            // dependencies first, 'classpath:graphql/' (Spring GraphQL's schema location) resolves to the 'graphql'
            // package of graphql-java, and the schemas of the project are not found.
            if (Files.isDirectory(classDir)) {
                javaBuilder
                        .addResources(classDir, path -> !path.toString().endsWith(".class"))
                        .addClasses(classDir, path -> path.toString().endsWith(".class"));
            }
            if (!classpath.isEmpty()) {
                javaBuilder.addDependencies(new ArrayList<>(classpath));
            }
            javaBuilder.addJvmFlags(jvmOptions).setMainClass(mainClass);
            JibContainerBuilder builder = javaBuilder.toContainerBuilder();
            Set<Port> exposedPorts = new LinkedHashSet<>();
            ports.forEach(port -> exposedPorts.addAll(toPorts(port)));
            builder.setExposedPorts(exposedPorts);
            builder.setEnvironment(env);
            builder.setLabels(labels);
            if (!programArgs.isEmpty()) {
                builder.setProgramArguments(programArgs);
            }
            if (!platforms.isEmpty()) {
                Set<Platform> platformSet = new LinkedHashSet<>();
                platforms.forEach(platform -> platformSet.add(toPlatform(platform)));
                builder.setPlatforms(platformSet);
            }
            if (!JkUtilsString.isBlank(user)) {
                builder.setUser(user);
            }
            return builder;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private JavaContainerBuilder javaContainerBuilder() {
        if (baseImage.startsWith(DOCKER_PREFIX)) {
            String name = baseImage.substring(DOCKER_PREFIX.length());
            try {
                return JavaContainerBuilder.from(DockerDaemonImage.named(name));
            } catch (InvalidImageReferenceException e) {
                throw invalidImageName(name, e);
            }
        }
        if (baseImage.startsWith(TAR_PREFIX)) {
            return JavaContainerBuilder.from(TarImage.at(Path.of(baseImage.substring(TAR_PREFIX.length()))));
        }
        String name = baseImage.startsWith(REGISTRY_PREFIX)
                ? baseImage.substring(REGISTRY_PREFIX.length()) : baseImage;
        ImageReference reference = imageReference(name);
        if (reference.isScratch()) {
            return JavaContainerBuilder.from(reference);
        }
        // Registry credentials are only used for the target image
        return JavaContainerBuilder.from(registryImage(name, false));
    }

    private RegistryImage registryImage(String imageName, boolean target) {
        ImageReference reference = imageReference(imageName);
        RegistryImage registryImage = RegistryImage.named(reference);
        if (target && !JkUtilsString.isBlank(registryUsername)) {
            JkUtilsAssert.state(registryPassword != null,
                    "A registry username is set, but no password.");
            registryImage.addCredential(registryUsername, registryPassword);
        }
        CredentialRetrieverFactory factory = CredentialRetrieverFactory.forImage(reference, JkJib::logCredentialLookup);
        return registryImage
                .addCredentialRetriever(factory.dockerConfig())
                .addCredentialRetriever(factory.wellKnownCredentialHelpers())
                .addCredentialRetriever(factory.googleApplicationDefaultCredentials());
    }

    private String containerize(Containerizer containerizer, String imageName, List<String> additionalTags,
                                String targetDescription) {
        additionalTags.forEach(containerizer::withAdditionalTag);
        containerizer
                .setToolName("jeka")
                .setToolVersion(JkInfo.getJekaVersion())
                .setAllowInsecureRegistries(allowInsecureRegistries)
                .setBaseImageLayersCache(baseImageLayersCache)
                .addEventHandler(LogEvent.class, JkJib::log);
        JkLog.startTask("build-jib-image");
        JkLog.info("Building image %s from %s to %s", imageName, baseImage, targetDescription);
        try {
            JibContainer container = containerBuilder().containerize(containerizer);
            String digest = container.getDigest().toString();
            JkLog.info("Image %s built (digest %s, id %s).", imageName, digest, container.getImageId());
            if (!container.getTags().isEmpty()) {
                JkLog.info("Tags: %s", String.join(", ", container.getTags()));
            }
            return container.isImagePushed() ? digest : container.getImageId().toString();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Image build interrupted.", e);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            throw new IllegalStateException("Jib failed to build image " + imageName + ": " + cause.getMessage(),
                    cause);
        } catch (RegistryException | CacheDirectoryCreationException e) {
            throw new IllegalStateException("Jib failed to build image " + imageName + ": " + e.getMessage(), e);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            JkLog.endTask();
        }
    }

    private static void log(LogEvent event) {
        String message = event.getMessage();
        switch (event.getLevel()) {
            // Jib messages may contain '%': they are not format strings
            case ERROR, WARN -> JkLog.warn("%s", message);
            case LIFECYCLE -> JkLog.info("%s", message);
            case INFO -> JkLog.verbose("%s", message);
            case DEBUG -> JkLog.debug("%s", message);
            default -> { }  // PROGRESS: Jib progress bars, not logged
        }
    }

    // Credentials are looked up in several places: missing ones are expected, as for public images.
    // Jib fails with an explanation when a registry refuses the access.
    private static void logCredentialLookup(LogEvent event) {
        if (event.getLevel() == LogEvent.Level.ERROR) {
            JkLog.warn("%s", event.getMessage());
        } else {
            JkLog.verbose("%s", event.getMessage().trim());
        }
    }

    private static ImageReference imageReference(String imageName) {
        try {
            return ImageReference.parse(imageName);
        } catch (InvalidImageReferenceException e) {
            throw invalidImageName(imageName, e);
        }
    }

    private static IllegalArgumentException invalidImageName(String imageName, Exception e) {
        return new IllegalArgumentException("Invalid image name '" + imageName + "': " + e.getMessage(), e);
    }

    // Accepts '8080', '8080/tcp', '53/udp', '9000-9002', '9000-9002/udp'
    static Set<Port> toPorts(String port) {
        String value = port.trim();
        String protocol = "tcp";
        int slash = value.indexOf('/');
        if (slash >= 0) {
            protocol = value.substring(slash + 1).toLowerCase();
            value = value.substring(0, slash);
        }
        if (!protocol.equals("tcp") && !protocol.equals("udp")) {
            throw new IllegalArgumentException("Invalid port '" + port + "': protocol must be 'tcp' or 'udp'.");
        }
        int first;
        int last;
        try {
            int dash = value.indexOf('-');
            first = Integer.parseInt(dash < 0 ? value : value.substring(0, dash));
            last = dash < 0 ? first : Integer.parseInt(value.substring(dash + 1));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Invalid port '" + port + "': expected as '8080', '8080/udp' " +
                    "or '9000-9002'.", e);
        }
        if (first < 1 || last > 65535 || first > last) {
            throw new IllegalArgumentException("Invalid port '" + port + "': must be between 1 and 65535.");
        }
        Set<Port> result = new LinkedHashSet<>();
        for (int i = first; i <= last; i++) {
            result.add(Port.parseProtocol(i, protocol));
        }
        return result;
    }

    // Accepts 'linux/amd64', 'linux/arm64'
    static Platform toPlatform(String platform) {
        String[] parts = platform.trim().split("/");
        if (parts.length != 2 || parts[0].isBlank() || parts[1].isBlank()) {
            throw new IllegalArgumentException("Invalid platform '" + platform + "': expected as 'linux/amd64'.");
        }
        return new Platform(parts[1], parts[0]);
    }

}
