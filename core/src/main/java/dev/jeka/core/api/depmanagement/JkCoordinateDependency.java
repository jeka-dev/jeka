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

package dev.jeka.core.api.depmanagement;

import dev.jeka.core.api.utils.JkUtilsAssert;
import dev.jeka.core.api.utils.JkUtilsIterable;

import java.nio.file.Path;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * A dependency on a module located in a binary repository. <p>
 * The version or version range identifies which versions are compatible with the project to build.<br/>
 * For example, both <code>org.hibernate:hibernate-core:3.0.+</code> and
 * <code>org.hibernate:hibernate-core:3.0.1</code> are legal module dependencies.
 * <p>
 * You can also define exclusions on module dependencies, so that some artifacts or entire
 * modules are not fetched transitively.
 *
 * @author Jerome Angibaud
 */
public final class JkCoordinateDependency implements JkTransitivityDependency {

    private final JkCoordinate coordinate;

    private final JkTransitivity transitivity;

    private final List<JkDependencyExclusion> exclusions;

    private final Path ideProjectDir;

    private JkCoordinateDependency(JkCoordinate coordinate,
                                   JkTransitivity transitivity, List<JkDependencyExclusion> exclusions,
                                   Path ideProjectDir) {
        JkUtilsAssert.argument(coordinate != null, "coordinate cannot be null.");
        JkUtilsAssert.argument(exclusions != null, exclusions + " module dependency can't be instantiated with null excludes, use empty list instead");
        this.coordinate = coordinate;
        this.transitivity = transitivity;
        this.exclusions = exclusions;
        this.ideProjectDir = ideProjectDir;
    }

    /**
     * Creates a {@link JkCoordinateDependency} on the specified {@link JkCoordinate}.
     */
    @SuppressWarnings("unchecked")
    public static JkCoordinateDependency of(JkCoordinate coordinate) {
        return new JkCoordinateDependency(coordinate, null, Collections.emptyList(),  null);
    }

    /**
     * Creates a {@link JkCoordinateDependency} on the specified module, with an unspecified version.
     */
    public static JkCoordinateDependency of(JkModuleId jkModuleId) {
        return of(jkModuleId.toCoordinate(JkVersion.UNSPECIFIED));
    }

    /**
     * Creates a {@link JkCoordinateDependency} on the specified module and version.
     *
     * @param moduleId The module, as <i>group:name</i>.
     */
    public static JkCoordinateDependency of(String moduleId, String version) {
        return of(JkModuleId.of(moduleId).toCoordinate(version));
    }

    /**
     * Creates a {@link JkCoordinateDependency} from its coordinate notation.
     *
     * @see JkCoordinate#of(String, Object...)
     */
    public static JkCoordinateDependency of(@JkDepSuggest String coordinate, Object ...tokens) {
        return of(JkCoordinate.of(coordinate, tokens));
    }

    /**
     * Returns the transitivity of this dependency, telling which of its transitive dependencies are fetched,
     * or <code>null</code> to use the default one.
     */
    public JkTransitivity getTransitivity() {
        return transitivity;
    }

    /**
     * Returns the coordinate of this dependency.
     */
    public JkCoordinate getCoordinate() {
        return coordinate;
    }

    /**
     * Returns a copy of this dependency with the specified transitivity.
     */
    public JkCoordinateDependency withTransitivity(JkTransitivity transitivity) {
        return new JkCoordinateDependency(coordinate, transitivity, exclusions, ideProjectDir);
    }


    /**
     * Returns a copy of this dependency with the specified exclusions added.
     */
    public JkCoordinateDependency andExclusions(JkDependencyExclusion... depExcludes) {
        return andExclusions(Arrays.asList(depExcludes));
    }

    /**
     * Returns a copy of this dependency with an exclusion of the specified module added.
     *
     * @param moduleId The module to exclude, as <i>group:name</i>.
     */
    public JkCoordinateDependency andExclusion(@JkDepSuggest String moduleId) {
        return andExclusions(JkDependencyExclusion.of(moduleId));
    }


    /**
     * Returns a copy of this dependency with exclusions of the specified modules added.
     *
     * @param moduleIds The modules to exclude, as <i>group:name</i>.
     */
    public JkCoordinateDependency andExclusions(@JkDepSuggest String...  moduleIds) {
        List<JkDependencyExclusion> exclusions = Stream.of(moduleIds)
                .map(JkDependencyExclusion::of)
                .collect(Collectors.toList());
        return andExclusions(exclusions);
    }

    /**
     * Returns a copy of this dependency with the specified exclusions added.
     */
    public JkCoordinateDependency andExclusions(Iterable<JkDependencyExclusion> depExcludes) {
        final List<JkDependencyExclusion> list = new LinkedList<>(exclusions);
        list.addAll(JkUtilsIterable.listOf(depExcludes));
        return new JkCoordinateDependency(this.coordinate, transitivity,
                Collections.unmodifiableList(list), ideProjectDir);
    }

    /**
     * Returns the exclusions applied to the transitive dependencies of this dependency.
     */
    public List<JkDependencyExclusion> getExclusions() {
        return exclusions;
    }

    @Override
    public String toString() {
        StringBuilder result = new StringBuilder(coordinate.toString());
        if (transitivity != null) {
            result.append(" transitivity:" + transitivity);
        }
        return result.toString();
    }

    @Override
    public Path getIdeProjectDir() {
        return ideProjectDir;
    }

    @Override
    public JkCoordinateDependency withIdeProjectDir(Path path) {
        return new JkCoordinateDependency(coordinate, transitivity, exclusions, path);
    }

    /**
     * Returns a copy of this dependency with the specified version. Returns an identical copy if the version is
     * <code>null</code>.
     */
    public JkCoordinateDependency withVersion(JkVersion version) {
        return new JkCoordinateDependency(coordinate.withVersion(version), transitivity, exclusions, ideProjectDir);
    }

    private static boolean equalsOrOneIsNull(Object first, Object second) {
        if (first == null || second == null) {
            return true;
        }
        return first.equals(second);
    }

    private static boolean equalsOrOneIsUnspecified(JkVersion first, JkVersion second) {
        if (first == null || second == null) {
            return true;
        }
        if (first.isUnspecified() || second.isUnspecified()) {
            return true;
        }
        return first.equals(second);
    }


    @Override
    public boolean matches(JkDependency other) {
        if (other instanceof JkCoordinateDependency) {
            JkCoordinateDependency moduleDependency = (JkCoordinateDependency) other;
            return this.coordinate.getModuleId().equals(moduleDependency.coordinate.getModuleId());
        }
        return false;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;

        JkCoordinateDependency that = (JkCoordinateDependency) o;

        if (!coordinate.equals(that.coordinate)) return false;
        if (!Objects.equals(transitivity, that.transitivity)) return false;
        if (!exclusions.equals(that.exclusions)) return false;
        return Objects.equals(ideProjectDir, that.ideProjectDir);
    }

    @Override
    public int hashCode() {
        int result = coordinate.hashCode();
        result = 31 * result + (transitivity != null ? transitivity.hashCode() : 0);
        result = 31 * result + exclusions.hashCode();
        result = 31 * result + (ideProjectDir != null ? ideProjectDir.hashCode() : 0);
        return result;
    }




}