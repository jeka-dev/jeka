/*
 * Copyright 2014-2024  the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package dev.jeka.core.internal.depmanagement;

import dev.jeka.core.api.depmanagement.JkCoordinate;
import dev.jeka.core.api.depmanagement.JkCoordinateDependency;
import dev.jeka.core.api.depmanagement.JkDependency;
import dev.jeka.core.api.depmanagement.JkDependencySetModifier;
import dev.jeka.core.api.depmanagement.JkTransitivity;

import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Renders dependencies as Java code or as <i>jeka.project.deps</i> lines, for scaffolding and migrations.
 */
public final class DependencyTexts {

    private DependencyTexts() {
        // Not meant to be instantiated
    }

    /**
     * Returns the Java code, applicable on a {@link JkDependencySetModifier}, for adding the specified coordinate
     * dependencies, or removing them if <code>and</code> is <code>false</code>. Other dependencies are ignored.
     *
     * @param indentCount The number of spaces prefixing each line.
     */
    public static String toJavaCode(int indentCount, List<JkDependency> dependencies, boolean and) {
        final String indent = " ".repeat(indentCount);
        final StringBuilder builder = new StringBuilder();
        for (final JkDependency dependency : dependencies) {
            if (dependency instanceof JkCoordinateDependency) {
                final JkCoordinateDependency coordinateDependency = (JkCoordinateDependency) dependency;
                builder.append(indent);
                if (and) {
                    builder.append(toAddJavaCode(coordinateDependency));
                } else {
                    builder.append(".remove(\"")
                            .append(coordinateDependency.getCoordinate().getModuleId().toColonNotation())
                            .append("\")");
                }
                builder.append("\n");
            }
        }
        return builder.toString();
    }

    private static String toAddJavaCode(JkCoordinateDependency dependency) {
        if (dependency.isOptional()) {
            return ".add(" + toDependencyJavaCode(dependency) + ".withOptional(true))";
        }
        String coordinate = '"' + toNotation(dependency.getCoordinate()) + '"';
        String transitivity = dependency.getTransitivity() == null ? null :
                "JkTransitivity." + dependency.getTransitivity();
        String exclusions = dependency.getExclusions().stream()
                .map(exclusion -> '"' + exclusion.getModuleId().toColonNotation() + '"')
                .collect(Collectors.joining(", "));
        if (exclusions.isEmpty()) {
            return ".add(" + coordinate + (transitivity == null ? "" : ", " + transitivity) + ")";
        }
        if (transitivity == null) {
            return ".addWithExclusions(" + coordinate + ", " + exclusions + ")";
        }
        return ".add(JkCoordinateDependency.of(" + coordinate + ").withTransitivity(" + transitivity
                + ").andExclusions(" + exclusions + "))";
    }

    private static String toDependencyJavaCode(JkCoordinateDependency dependency) {
        StringBuilder result = new StringBuilder("JkCoordinateDependency.of(\"")
                .append(toNotation(dependency.getCoordinate())).append("\")");
        if (dependency.getTransitivity() != null) {
            result.append(".withTransitivity(JkTransitivity.").append(dependency.getTransitivity()).append(")");
        }
        String exclusions = dependency.getExclusions().stream()
                .map(exclusion -> '"' + exclusion.getModuleId().toColonNotation() + '"')
                .collect(Collectors.joining(", "));
        if (!exclusions.isEmpty()) {
            result.append(".andExclusions(").append(exclusions).append(")");
        }
        return result.toString();
    }

    /**
     * Returns the lines declaring the specified coordinate dependencies in a <i>jeka.project.deps</i> file.
     * If <code>minus</code> is <code>true</code>, it returns the lines for removing them, according to the legacy
     * <i>dependencies.txt</i> format.
     */
    public static String toTxt(List<JkDependency> dependencies, boolean minus) {
        final StringBuilder builder = new StringBuilder();
        for (final JkDependency dependency : dependencies) {
            if (dependency instanceof JkCoordinateDependency) {
                final JkCoordinateDependency coordinateDependency = (JkCoordinateDependency) dependency;
                JkCoordinate coordinate = coordinateDependency.getCoordinate();
                if (minus) {
                    builder.append("- ").append(coordinate.getModuleId().toColonNotation()).append("\n");
                    continue;
                }
                builder.append(toNotation(coordinate));
                if (coordinateDependency.isOptional()) {
                    builder.append(" optional");
                }
                JkTransitivity transitivity = coordinateDependency.getTransitivity();
                if (!coordinate.isTransitiveByDefault() && transitivity != null && transitivity != JkTransitivity.NONE) {
                    builder.append("  # transitive dependencies are not included, declare them if needed");
                }
                builder.append("\n");
                coordinateDependency.getExclusions().forEach(exclusion ->
                        builder.append("    !").append(exclusion.getModuleId().toColonNotation()).append("\n"));
            }
        }
        return builder.toString();
    }

    /*
     * Returns the string notation of the specified coordinate, that can be parsed by JkCoordinate#of(String).
     */
    private static String toNotation(JkCoordinate coordinate) {
        String moduleId = coordinate.getModuleId().toColonNotation();
        String version = coordinate.hasUnspecifiedVersion() ? "" : coordinate.getVersion().getValue();
        JkCoordinate.JkArtifactSpecification spec = coordinate.getArtifactSpecification();
        if (JkCoordinate.JkArtifactSpecification.MAIN.equals(spec)) {
            return version.isEmpty() ? moduleId : moduleId + ":" + version;
        }
        String classifier = Objects.requireNonNullElse(spec.getClassifier(), "");
        String type = Objects.requireNonNullElse(spec.getType(), "");
        if (type.isEmpty() && !version.isEmpty()) {
            return moduleId + ":" + classifier + ":" + version;
        }
        if (coordinate.isBom() && classifier.isEmpty()) {
            return moduleId + ":" + version + "@pom";
        }
        return moduleId + ":" + classifier + ":" + type + ":" + version;
    }

}
