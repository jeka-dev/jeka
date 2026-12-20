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

import dev.jeka.core.api.depmanagement.JkCoordinate;
import dev.jeka.core.api.depmanagement.JkCoordinateDependency;
import dev.jeka.core.api.depmanagement.JkDependency;
import dev.jeka.core.api.depmanagement.JkDependencySet;
import dev.jeka.core.api.depmanagement.JkModuleId;
import dev.jeka.core.api.depmanagement.JkVersion;
import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.api.system.JkLocator;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/*
 * The versioned dependencies of a project and of its build, with the place where each version is declared:
 * a line of 'jeka.project.deps', 'jeka.properties' or of a '@JkDep' annotation, or the code.
 */
final class DependencyDeclarations {

    /*
     * Where a version is declared.
     *
     * file: null when the version comes from code. line: 1-based. versionText: the version as written in the file,
     * to replace when upgrading. property: the property holding the version, when the file uses '${property}'.
     */
    record Location(Path file, int line, String versionText, String property) {

        static final Location CODE = new Location(null, 0, null, null);

        boolean isInFile() {
            return file != null;
        }

        String label(Path baseDir) {
            if (file == null) {
                return "code";
            }
            Path absolute = file.toAbsolutePath().normalize();
            Path base = baseDir.toAbsolutePath().normalize();
            String path = absolute.startsWith(base) ? base.relativize(absolute).toString() : absolute.toString();
            return path.replace('\\', '/') + ":" + line;
        }
    }

    // A dependency with an explicit version, and the scope it comes from: compile, runtime, test, bom or build
    record Declaration(JkModuleId moduleId, JkVersion version, String scope, Location location) {
    }

    // 'group:name' or 'group:name:...:version', a whole token
    private static final Pattern JK_DEP = Pattern.compile("@JkDep\\(\\s*\"([^\"]+)\"\\s*\\)");

    private static final Pattern PROPERTY_REF = Pattern.compile("^\\$\\{([^}]+)}$");

    private final Path baseDir;

    private final Function<String, String> properties;

    private DependencyDeclarations(Path baseDir, Function<String, String> properties) {
        this.baseDir = baseDir;
        this.properties = properties;
    }

    static DependencyDeclarations of(Path baseDir, Function<String, String> properties) {
        return new DependencyDeclarations(baseDir, properties);
    }

    /*
     * Returns the versioned dependencies of the project (compile, runtime, test and BOMs), of the build
     * (jeka.version, versioned jeka.classpath entries, @JkDep of jeka-src). A dependency whose version comes from a
     * BOM is not listed: its BOM is.
     */
    List<Declaration> collect(JkProject project) {
        Map<String, Declaration> result = new LinkedHashMap<>();
        addDependencySet(result, project.compilation.dependencies.get(), "compile");
        addDependencySet(result, project.pack.runtimeDependencies.get(), "runtime");
        addDependencySet(result, project.test.compilation.dependencies.get(), "test");
        addBuildDependencies(result);
        return new ArrayList<>(result.values());
    }

    private void addDependencySet(Map<String, Declaration> result, JkDependencySet dependencySet, String scope) {
        for (JkCoordinate bom : dependencySet.getVersionProvider().getBoms()) {
            put(result, bom.getModuleId(), bom.getVersion(), "bom");
        }
        for (JkDependency dependency : dependencySet.getEntries()) {
            if (!(dependency instanceof JkCoordinateDependency coordinateDependency)) {
                continue;
            }
            JkCoordinate coordinate = coordinateDependency.getCoordinate();
            JkModuleId moduleId = coordinate.getModuleId();
            if ("pom".equals(coordinate.getArtifactSpecification().getType())) {
                put(result, moduleId, coordinate.getVersion(), "bom");
                continue;
            }
            JkVersion version = coordinate.getVersion();
            if (version.isUnspecified()) {

                // A version given explicitly to the version provider, not by a BOM
                Optional<JkVersion> provided = dependencySet.getVersionProvider().toMap().entrySet().stream()
                        .filter(entry -> entry.getKey().equals(moduleId))
                        .map(Map.Entry::getValue)
                        .findFirst();
                if (provided.isEmpty()) {
                    continue;
                }
                version = provided.get();
            }
            put(result, moduleId, version, scope);
        }
    }

    private void addBuildDependencies(Map<String, Declaration> result) {
        String jekaVersion = properties.apply("jeka.version");
        if (jekaVersion != null && !jekaVersion.isBlank() && !jekaVersion.contains("${")) {
            JkModuleId moduleId = JkModuleId.of("dev.jeka:jeka-core");
            result.put(key(moduleId, jekaVersion), new Declaration(moduleId, JkVersion.of(jekaVersion.trim()),
                    "build", findPropertyLine("jeka.version", jekaVersion.trim())));
        }
        String classpath = properties.apply("jeka.classpath");
        if (classpath != null) {
            for (String item : classpath.split("[,\\s]+")) {
                parseCoordinate(item).ifPresent(coordinate -> result.putIfAbsent(
                        key(coordinate.getModuleId(), coordinate.getVersion().getValue()),
                        new Declaration(coordinate.getModuleId(), coordinate.getVersion(), "build",
                                findPropertyLine("jeka.classpath", coordinate.getVersion().getValue()))));
            }
        }
        for (Declaration declaration : jekaSrcDependencies()) {
            result.putIfAbsent(key(declaration.moduleId(), declaration.version().getValue()), declaration);
        }
    }

    // The literal, versioned coordinates of @JkDep annotations in jeka-src
    List<Declaration> jekaSrcDependencies() {
        Path jekaSrc = baseDir.resolve(JkLocator.JEKA_SRC_DIR);
        if (!Files.isDirectory(jekaSrc)) {
            return List.of();
        }
        List<Declaration> result = new ArrayList<>();
        try (Stream<Path> files = Files.walk(jekaSrc)) {
            for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
                List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
                for (int i = 0; i < lines.size(); i++) {
                    Matcher matcher = JK_DEP.matcher(lines.get(i));
                    while (matcher.find()) {
                        int lineNumber = i + 1;
                        parseCoordinate(matcher.group(1)).ifPresent(coordinate -> result.add(new Declaration(
                                coordinate.getModuleId(), coordinate.getVersion(), "build",
                                new Location(file, lineNumber, coordinate.getVersion().getValue(), null))));
                    }
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return result;
    }

    private void put(Map<String, Declaration> result, JkModuleId moduleId, JkVersion version, String scope) {
        if (version == null || version.isUnspecified()) {
            return;
        }
        result.putIfAbsent(key(moduleId, version.getValue()),
                new Declaration(moduleId, version, scope, locate(moduleId, version.getValue())));
    }

    /*
     * Finds the line of jeka.project.deps declaring the version of the module: its own line when it has a version,
     * or a line of the [version] section. A version written as '${property}' is located in jeka.properties.
     */
    Location locate(JkModuleId moduleId, String version) {
        Path depsFile = baseDir.resolve(JkProject.PROJECT_DEPENDENCIES_FILE);
        if (!Files.isRegularFile(depsFile)) {
            return Location.CODE;
        }
        List<String> lines = readLines(depsFile);
        for (int i = 0; i < lines.size(); i++) {
            String token = firstToken(lines.get(i));
            if (token == null || !token.startsWith(moduleId + ":")) {
                continue;
            }
            String[] parts = token.split(":");
            if (parts.length < 3) {
                continue;  // no version on this line: the [version] section or a BOM gives it
            }
            String versionText = stripTypeSuffix(parts[parts.length - 1]);
            Matcher propertyRef = PROPERTY_REF.matcher(versionText);
            if (propertyRef.matches()) {
                Location propertyLocation = findPropertyLine(propertyRef.group(1), version);
                return propertyLocation.isInFile()
                        ? new Location(propertyLocation.file(), propertyLocation.line(), version,
                                propertyRef.group(1))
                        : Location.CODE;
            }
            if (versionText.equals(version)) {
                return new Location(depsFile, i + 1, versionText, null);
            }
        }
        return Location.CODE;
    }

    // The line of the jeka.properties file, in the base dir or a parent one, holding the property and the value
    Location findPropertyLine(String property, String value) {
        Path dir = baseDir.toAbsolutePath().normalize();
        while (dir != null) {
            Path file = dir.resolve(JkLocator.PROPERTIES_FILE);
            if (Files.isRegularFile(file)) {
                List<String> lines = readLines(file);
                for (int i = 0; i < lines.size(); i++) {
                    String line = lines.get(i).trim();
                    if (line.startsWith(property) && line.substring(property.length()).trim().startsWith("=")
                            && line.contains(value)) {
                        return new Location(file, i + 1, value, property);
                    }
                }
            }
            dir = dir.getParent();
        }
        return Location.CODE;
    }

    private static Optional<JkCoordinate> parseCoordinate(String text) {
        String[] parts = text.trim().split(":");
        if (parts.length < 3 || parts[0].isBlank() || parts[1].isBlank()) {
            return Optional.empty();
        }
        String version = stripTypeSuffix(parts[parts.length - 1]);
        if (version.isBlank() || version.contains("${") || version.contains("*") || version.contains("+")
                || version.contains("[") || version.contains("(")) {
            return Optional.empty();
        }
        return Optional.of(JkCoordinate.of(parts[0] + ":" + parts[1] + ":" + version));
    }

    // '1.0@pom' -> '1.0'
    private static String stripTypeSuffix(String version) {
        int index = version.indexOf('@');
        return index < 0 ? version : version.substring(0, index);
    }

    private static String firstToken(String line) {
        String content = line.contains("#") ? line.substring(0, line.indexOf('#')) : line;
        content = content.trim();
        if (content.isEmpty() || content.startsWith("[")) {
            return null;
        }
        return content.split("\\s+")[0];
    }

    private static List<String> readLines(Path file) {
        try {
            return Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String key(JkModuleId moduleId, String version) {
        return moduleId + ":" + version;
    }

}
