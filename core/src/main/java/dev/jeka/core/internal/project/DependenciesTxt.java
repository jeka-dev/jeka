/*
 * Copyright 2014-2025  the original author or authors.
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

package dev.jeka.core.internal.project;

import dev.jeka.core.api.depmanagement.*;
import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.internal.utils.PathUtils;
import dev.jeka.core.internal.utils.StringUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Dependencies declared in a <i>jeka.project.deps</i> file. The file is made of sections, such as
 * <code>[compile]</code>, <code>[runtime]</code>, <code>[test]</code>, <code>[processor]</code> and
 * <code>[version]</code>, listing one dependency per line: a coordinate, a file path or the path of another
 * JeKa project. A coordinate followed by <code>optional</code> declares an optional dependency. A line starting
 * with '!' excludes a dependency from the previous one, '!!' excludes it globally. Versions declared in the
 * <i>jeka.project.deps</i> file of the parent folder are inherited.
 */
public class DependenciesTxt {

    /**
     * Name of the section of the compile dependencies, also included at runtime.
     */
    public static final String COMPILE = "compile";

    static final String COMPILE_ONLY = "compile-only";

    /**
     * Name of the section of the dependencies needed at runtime only.
     */
    public static final String RUNTIME = "runtime";

    /**
     * Name of the section of the dependencies needed for tests only.
     */
    public static final String TEST = "test";

    private static final String VERSION = "version";

    private static final String PROCESSOR = "processor";

    static final String PROJECT_DEPENDENCIES_FILE = "jeka.project.deps";


    private static final String LOCAL_EXCLUDE_SYMBOL = "!";

    private static final String GLOBAL_EXCLUDE_SYMBOL = "!!";

    // Marker following the coordinate of an optional dependency, as 'group:name:version optional'
    private static final String OPTIONAL_MARKER = "optional";

    private final Map<String, JkDependencySet> dependencySets;

    private final JkVersionProvider versionProvider;

    private DependenciesTxt(Map<String, JkDependencySet> dependencySets, JkVersionProvider versionProvider) {
        this.dependencySets = dependencySets;
        this.versionProvider = versionProvider;
    }

    /**
     * Returns the JeKa projects declared as dependencies, by path, in the <i>jeka.project.deps</i> file of the
     * specified folder. Returns an empty list if the file does not exist.
     */
    public static List<Path> getModuleDependencies(Path baseDir) {
        Path projectDepsFile = baseDir.resolve(PROJECT_DEPENDENCIES_FILE);
        if (!Files.exists(projectDepsFile)) {
            return Collections.emptyList();
        }
        return PathUtils.readAllLines(projectDepsFile).stream()
                .map(String::trim)
                .filter(line -> !line.startsWith("#"))
                .filter(line -> !line.startsWith("-"))
                .filter(line -> !line.isEmpty())
                .filter(line -> !JkDependency.isCoordinate(line))
                .map(baseDir::resolve)
                .filter(Files::exists)
                .filter(JkLocator::isJekaProject)
                .map(Path::normalize)
                .distinct()
                .collect(Collectors.toList());
    }

    public static DependenciesTxt parse(Path dependenciesXmlPath, Path baseDir, Function<Path, JkDependency> projectResolver,
                                   Map<String, String> properties) {
        Map<String, JkDependencySet> raw = parseFile(dependenciesXmlPath, baseDir, projectResolver, properties);

        // Manage Version provider
        JkVersionProvider versionProvider = JkVersionProvider.of();
        for (JkDependency dependency : raw.getOrDefault(VERSION, JkDependencySet.of()).getEntries()) {
            if (! (dependency instanceof JkCoordinateDependency)) {
                String msg = String.format("%s file : %s mentioned in [version] section is not a valid coordinate" +
                                " as `groupId:artifactId:version`",
                        dependenciesXmlPath, dependency);
                throw new IllegalStateException(msg);
            }
            JkCoordinateDependency coordinateDependency = (JkCoordinateDependency) dependency;
            JkCoordinate coordinate = coordinateDependency.getCoordinate();
            if (coordinate.getVersion() == null) {
                String msg = String.format("%s file : %s instruction in [version] section should mention a version as " +
                                "`groupId:artifactId:version`",
                        dependenciesXmlPath, dependency);
                throw new IllegalStateException(msg);
            }
            if (coordinate.isBom()) {
                versionProvider = versionProvider.andBom(coordinate);
            } else {
                versionProvider = versionProvider.and(coordinate.getModuleId(), coordinate.getVersion());
            }
        }

        Path parent = dependenciesXmlPath.getParent().getParent().resolve(PROJECT_DEPENDENCIES_FILE);
        if (Files.exists(parent)) {
            DependenciesTxt parsedDependenciesTxt = DependenciesTxt.parse(parent, baseDir, projectResolver,
                    properties);
            versionProvider = parsedDependenciesTxt.versionProvider.and(versionProvider);
        }

        return new DependenciesTxt(raw, versionProvider);
    }

    JkDependencySet getDependencies(String section) {
        return dependencySets.get(section);
    }

    JkVersionProvider getVersionProvider() {
        return versionProvider;
    }

    /**
     * Returns the dependencies of the <code>compile</code> and <code>compile-only</code> sections, with the
     * declared versions.
     */
    public JkDependencySet computeCompileDeps() {
        return dependencySets.getOrDefault(COMPILE, JkDependencySet.of())
                .and(dependencySets.getOrDefault(COMPILE_ONLY, JkDependencySet.of()))
                    .andVersionProvider(versionProvider);
    }

    /**
     * Returns the dependencies of the <code>runtime</code> and <code>compile</code> sections, with the
     * declared versions.
     */
    public JkDependencySet computeRuntimeDeps() {
        return dependencySets.getOrDefault(RUNTIME, JkDependencySet.of())
                .and(dependencySets.getOrDefault(COMPILE, JkDependencySet.of()))
                .andVersionProvider(versionProvider);
    }

    /**
     * Returns the dependencies of the <code>test</code> section followed by the runtime dependencies.
     */
    public JkDependencySet computeTestDeps() {
        return dependencySets.getOrDefault(TEST, JkDependencySet.of()).and(computeRuntimeDeps());
    }

    /**
     * Returns the annotation processor dependencies, from the <code>processor</code> section.
     */
    public JkDependencySet computeProcessorDeps() {
        return dependencySets.getOrDefault(PROCESSOR, JkDependencySet.of()).andVersionProvider(versionProvider);
    }

    private static Map<String, JkDependencySet> parseFile(Path dependenciesXmlPath,
                                                          Path baseDir,
                                                          Function<Path, JkDependency> projectResolver,
                                                          Map<String, String> properties) {
        Map<String, JkDependencySet> result = new LinkedHashMap<>();
        Map<String, List<String>> sectionLines = parseToStrings(dependenciesXmlPath, properties);
        sectionLines.forEach((key, value) -> {
            JkDependencySet dependencySet = JkDependencySet.of();
            for (String line : value) {
                dependencySet = apply(line, dependencySet, baseDir, projectResolver);
            }
            result.putIfAbsent(key, dependencySet);
        });
        return result;
    }

    private static Map<String, List<String>> parseToStrings(Path path, Map<String, String> properties) {
        Map<String, List<String>> sections = new LinkedHashMap<>();
        List<String> currentList = null;
        String currentSection;

        for (String rawLine : PathUtils.readAllLines(path)) {
           String line = StringUtils.interpolate(rawLine,
                   token -> StringUtils.resolveReference(token, properties::get)).trim();

            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            if (line.contains("#")) {
                line = StringUtils.substringBeforeFirst(line, "#").trim();
            }
            if (line.startsWith("[") && line.endsWith("]")) {
                currentSection = line.substring(1, line.length() - 1);
                currentList = new ArrayList<>();
                sections.put(currentSection, currentList);
            } else if (currentList != null)  {
                currentList.add(line);
            }
        }
        return sections;
    }

    private static JkDependencySet apply(String line, JkDependencySet current,
                                         Path baseDir, Function<Path, JkDependency> projectResolver) {
        // Should be tested first, cause the local symbol is a prefix of the global one
        if (line.startsWith(GLOBAL_EXCLUDE_SYMBOL)) {
            String coordinate = line.substring(GLOBAL_EXCLUDE_SYMBOL.length()).trim();
            return current.andGlobalExclusion(coordinate);
        }
        if (line.startsWith(LOCAL_EXCLUDE_SYMBOL)) {
            String coordinate = line.substring(LOCAL_EXCLUDE_SYMBOL.length()).trim();
            return current.withLocalExclusions(coordinate);
        } else {
            return current.and(translate(line, baseDir, projectResolver));
        }
    }

    private static JkDependency translate(String line, Path baseDir, Function<Path, JkDependency> projectResolver) {
        String[] tokens = line.trim().split("\\s+");
        if (tokens.length > 1 && JkDependency.isCoordinate(tokens[0])) {
            for (int i = 1; i < tokens.length; i++) {
                if (!OPTIONAL_MARKER.equals(tokens[i])) {
                    throw new IllegalStateException(String.format("Unknown marker '%s' in line '%s' of %s: " +
                            "only '%s' is accepted after a coordinate.", tokens[i], line, PROJECT_DEPENDENCIES_FILE,
                            OPTIONAL_MARKER));
                }
            }
            return JkCoordinateDependency.of(tokens[0]).withOptional(true);
        }
        if (JkDependency.isCoordinate(line)) {
            return JkCoordinateDependency.of(line.trim());
        }
        Path file = Paths.get(line.trim());
        if (file.isAbsolute()) {
            return JkFileSystemDependency.of(file);
        }
        file = baseDir.resolve(file).toAbsolutePath().normalize();
        if (JkLocator.isJekaProject(file)) {
            JkDependency projectDependency = projectResolver.apply(file);
            if (projectDependency != null) {
                return projectDependency;
            }
        }
        return JkFileSystemDependency.of(file);
    }
}
