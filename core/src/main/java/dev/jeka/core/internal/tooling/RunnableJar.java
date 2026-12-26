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

package dev.jeka.core.internal.tooling;

import dev.jeka.core.api.depmanagement.JkCoordinate;
import dev.jeka.core.internal.utils.PathUtils;
import dev.jeka.core.internal.utils.StringUtils;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.Manifest;

/**
 * Finds and reads the runnable jar left by a build in a directory, whatever the build tool.
 */
public final class RunnableJar {

    private RunnableJar() {
        // Can't be instantiated
    }

    /**
     * Returns the jar to run in the specified directory. As the 'jeka' scripts do, skips the jars that Maven, Gradle or a
     * publication create besides the runnable one.
     */
    public static Optional<Path> findIn(Path dir) {
        return PathUtils.listDirectChildren(dir).stream()
                .filter(Files::isRegularFile)
                .filter(path -> isCandidate(path.getFileName().toString()))
                .findFirst();
    }

    /**
     * Returns the main class declared in the manifest of the specified jar, or <code>null</code> if there is none.
     */
    public static String mainClassOf(Path jar) {
        try (JarFile jarFile = new JarFile(jar.toFile())) {
            Manifest manifest = jarFile.getManifest();
            return manifest == null ? null : manifest.getMainAttributes().getValue("Main-Class");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Returns whether the specified jar holds its libraries as nested jars, as Spring Boot does.
     */
    public static boolean hasNestedJars(Path jar) {
        try (JarFile jarFile = new JarFile(jar.toFile())) {
            return jarFile.stream().anyMatch(entry -> entry.getName().endsWith(".jar"));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Returns the libraries merged in the specified jar, from the 'pom.properties' files that Maven puts in the jars it
     * builds. The libraries built with another tool have none, so are missing.
     */
    public static List<JkCoordinate> mergedLibrariesOf(Path jar) {
        List<JkCoordinate> result = new ArrayList<>();
        try (JarFile jarFile = new JarFile(jar.toFile())) {
            for (JarEntry entry : jarFile.stream().toList()) {
                if (!entry.getName().matches("META-INF/maven/[^/]+/[^/]+/pom\\.properties")) {
                    continue;
                }
                Properties properties = new Properties();
                try (InputStream inputStream = jarFile.getInputStream(entry)) {
                    properties.load(inputStream);
                }
                String group = properties.getProperty("groupId");
                String name = properties.getProperty("artifactId");
                String version = properties.getProperty("version");
                if (!StringUtils.isBlank(group) && !StringUtils.isBlank(name) && !StringUtils.isBlank(version)) {
                    result.add(JkCoordinate.of(group, name, version));
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return result;
    }

    private static boolean isCandidate(String fileName) {
        return fileName.endsWith(".jar")
                && !fileName.endsWith("-sources.jar")
                && !fileName.endsWith("-javadoc.jar")
                && !fileName.endsWith("-plain.jar")  // Spring Boot Gradle plugin
                && !fileName.startsWith("original-");  // maven-shade-plugin
    }

}
