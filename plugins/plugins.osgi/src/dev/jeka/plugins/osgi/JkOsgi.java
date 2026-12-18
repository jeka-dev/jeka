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
package dev.jeka.plugins.osgi;

import dev.jeka.core.api.depmanagement.JkModuleId;
import dev.jeka.core.api.depmanagement.JkVersion;
import dev.jeka.core.api.depmanagement.resolution.JkDependencyResolver;
import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.api.project.JkProjectPackaging;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.internal.utils.StringUtils;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.MalformedURLException;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Adds the OSGi bundle headers (<code>Bundle-SymbolicName</code>, <code>Export-Package</code>,
 * <code>Import-Package</code>, ...) to a jar manifest, computing them with
 * <a href="https://bnd.bndtools.org/">bnd</a> from bnd instructions, as Gradle's <code>biz.aQute.bnd.builder</code>
 * and Maven's <code>maven-bundle-plugin</code> do.
 * <p>
 * bndlib is resolved at first use and runs in an isolated class loader: it doesn't reach the build classpath.
 */
public final class JkOsgi {

    /**
     * Version of bndlib used by default.
     */
    public static final String DEFAULT_BND_VERSION = "7.5.0";

    static final String BNDLIB_MODULE = "biz.aQute.bnd:biz.aQute.bndlib";

    // bndlib logs with SLF4J 1.7: without a binding, SLF4J prints "Failed to load class StaticLoggerBinder"
    private static final String SLF4J_NOP = "org.slf4j:slf4j-nop:1.7.36";

    private final JkDependencyResolver resolver;

    private String bndVersion = DEFAULT_BND_VERSION;

    private final Map<String, String> instructions = new TreeMap<>();

    private JkOsgi(JkDependencyResolver resolver) {
        this.resolver = resolver;
    }

    /**
     * Creates a {@link JkOsgi} resolving bndlib with the specified resolver.
     */
    public static JkOsgi of(JkDependencyResolver resolver) {
        return new JkOsgi(resolver);
    }

    /**
     * Sets the version of bndlib (<code>biz.aQute.bnd:biz.aQute.bndlib</code>) to use.
     */
    public JkOsgi setBndVersion(String bndVersion) {
        this.bndVersion = bndVersion;
        return this;
    }

    public String getBndVersion() {
        return bndVersion;
    }

    /**
     * Sets a bnd instruction: a manifest header such as <code>Export-Package</code>, or a bnd directive such as
     * <code>-noextraheaders</code>. See <a href="https://bnd.bndtools.org/chapters/825-instructions-ref.html">bnd
     * instructions</a>.
     */
    public JkOsgi setInstruction(String name, String value) {
        this.instructions.put(name, value);
        return this;
    }

    /**
     * Returns the instructions, sorted by name.
     */
    public Map<String, String> getInstructions() {
        return Collections.unmodifiableMap(instructions);
    }

    /**
     * Configures the project so that its main jar gets the OSGi headers, right after it is created.
     * <p>
     * Unless the instructions set them, <code>Bundle-SymbolicName</code> defaults to the project module id
     * (<code>group.name</code>), <code>Bundle-Version</code> to the project version converted to an OSGi
     * version (<code>1.0.0-SNAPSHOT</code> becomes <code>1.0.0.SNAPSHOT</code>), and
     * <code>-noextraheaders</code> to <code>true</code>, so that the manifest holds no build time.
     * The compile dependencies are given to bnd, to compute the versions of the imported packages.
     */
    public JkOsgi configure(JkProject project) {
        project.pack.addJarPostProcessor(new JkProjectPackaging.JarPostProcessor() {

            @Override
            public void process(Path jar) {
                addHeaders(jar, project.compilation.resolveDependenciesAsFiles(), projectInstructions(project),
                        projectVersion(project));
            }

            @Override
            public String fingerprint() {
                return fingerprintOf(projectInstructions(project), projectVersion(project),
                        project.compilation.resolveDependenciesAsFiles());
            }
        });
        return this;
    }

    /**
     * Rewrites the specified jar with the OSGi headers computed from the instructions.
     *
     * @param classpath      The dependencies of the jar, read by bnd to compute the versions of the imported
     *                       packages.
     * @param defaultVersion A Maven-like version used, converted to an OSGi version, as <code>Bundle-Version</code>
     *                       when the instructions hold none. Can be <code>null</code>.
     */
    public void addHeaders(Path jar, List<Path> classpath, String defaultVersion) {
        addHeaders(jar, classpath, instructions, defaultVersion);
    }

    /**
     * Returns the default <code>Bundle-SymbolicName</code> for the specified module id: <code>group.name</code>.
     */
    static String defaultSymbolicName(JkModuleId moduleId) {
        return moduleId.getGroup() + "." + moduleId.getName();
    }

    Map<String, String> projectInstructions(JkProject project) {
        Map<String, String> result = new TreeMap<>(instructions);
        JkModuleId moduleId = project.getModuleId();
        if (moduleId != null) {
            result.putIfAbsent("Bundle-SymbolicName", defaultSymbolicName(moduleId));
        }
        result.putIfAbsent("-noextraheaders", "true");
        return result;
    }

    private static String projectVersion(JkProject project) {
        JkVersion version = project.getVersion();
        return version.isUnspecified() ? null : version.getValue();
    }

    private String fingerprintOf(Map<String, String> allInstructions, String version, List<Path> classpath) {
        StringBuilder sb = new StringBuilder("bnd=").append(bndVersion).append("\nversion=").append(version);
        allInstructions.forEach((name, value) -> sb.append('\n').append(name).append('=').append(value));
        for (Path entry : classpath) {
            sb.append("\ncp=").append(entry.toAbsolutePath().normalize());
            try {
                if (Files.isRegularFile(entry)) {
                    sb.append(':').append(Files.size(entry)).append(':').append(Files.getLastModifiedTime(entry));
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return sb.toString();
    }

    private void addHeaders(Path jar, List<Path> classpath, Map<String, String> allInstructions,
                            String defaultVersion) {
        JkLog.verbose("Add OSGi headers to %s with bnd %s.", jar, bndVersion);
        List<URL> urls = new ArrayList<>();
        resolver.resolveFiles(BNDLIB_MODULE + ":" + bndVersion).forEach(path -> urls.add(toUrl(path)));
        resolver.resolveFiles(SLF4J_NOP).forEach(path -> urls.add(toUrl(path)));
        urls.add(ownCodeLocation());

        // The parent is the platform class loader: bnd and its dependencies don't clash with the build classpath
        try (URLClassLoader classLoader = new URLClassLoader(urls.toArray(new URL[0]),
                ClassLoader.getPlatformClassLoader())) {
            Class<?> runnerClass = classLoader.loadClass(BndRunner.class.getName());
            Method method = runnerClass.getDeclaredMethod("addHeaders", Path.class, List.class, Map.class,
                    String.class);
            method.setAccessible(true);
            @SuppressWarnings("unchecked")
            List<String> warnings = (List<String>) method.invoke(null, jar, classpath, allInstructions,
                    defaultVersion);
            warnings.forEach(warning -> JkLog.warn("bnd: %s", warning));
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new IllegalStateException("bnd failed on " + jar, cause);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        JkLog.info("OSGi headers added to %s.", friendly(jar));
    }

    private static String friendly(Path path) {
        Path rel = path.toAbsolutePath().normalize();
        Path workDir = Path.of("").toAbsolutePath();
        return rel.startsWith(workDir) ? workDir.relativize(rel).toString() : rel.toString();
    }

    // The jar or class dir holding BndRunner, loaded again in the isolated class loader
    private static URL ownCodeLocation() {
        try {
            return BndRunner.class.getProtectionDomain().getCodeSource().getLocation().toURI().toURL();
        } catch (URISyntaxException | MalformedURLException e) {
            throw new IllegalStateException(e);
        }
    }

    private static URL toUrl(Path path) {
        try {
            return path.toUri().toURL();
        } catch (MalformedURLException e) {
            throw new IllegalStateException(e);
        }
    }

}
