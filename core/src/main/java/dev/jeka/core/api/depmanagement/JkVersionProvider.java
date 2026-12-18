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

import dev.jeka.core.internal.tooling.maven.Pom;
import dev.jeka.core.internal.utils.AssertUtils;
import dev.jeka.core.internal.utils.StringUtils;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Provides versions for modules, to be used for dependencies that don't declare a version, and to override the
 * versions of transitive dependencies. Versions can be given explicitly, module by module, or come from BOMs.<p>
 * A module name ending with '*' (e.g. <i>org.springframework:spring-*</i>) acts as a wildcard.<p>
 * Instances are immutable.
 *
 * @author Jerome Angibaud
 */
public final class JkVersionProvider {

    private final LinkedHashMap<JkModuleId, JkVersion> map;

    private final LinkedHashSet<JkCoordinate> boms;

    private JkVersionProvider(LinkedHashMap<JkModuleId, JkVersion> map, LinkedHashSet<JkCoordinate> boms) {
        super();
        this.map = map;
        this.boms = boms;
    }

    /**
     * Creates a {@link JkVersionProvider} holding a single version.
     *
     * @param moduleId The module, as <i>group:name</i>.
     * @see #of(JkModuleId, JkVersion)
     */
    public static JkVersionProvider of(String moduleId, String version) {
        return of(JkModuleId.of(moduleId), version);
    }

    /**
     * Creates a {@link JkVersionProvider} holding a single version.
     *
     * @see #of(JkModuleId, JkVersion)
     */
    public static JkVersionProvider of(JkModuleId jkModuleId, String version) {
        return of(jkModuleId, JkVersion.of(version));
    }

    /**
     * Creates a {@link JkVersionProvider} holding a single version.
     */
    public static JkVersionProvider of(JkModuleId jkModuleId, JkVersion version) {
        final LinkedHashMap<JkModuleId, JkVersion> result = new LinkedHashMap<>();
        result.put(jkModuleId, version);
        return new JkVersionProvider(result, new LinkedHashSet<>());
    }

    /**
     * Creates an empty version provider.
     */
    public static JkVersionProvider of() {
        return new JkVersionProvider(new LinkedHashMap<>(), new LinkedHashSet<>());
    }

    /**
     * Creates a version provider giving the version of each of the specified coordinates to its module.
     */
    public static JkVersionProvider of(Iterable<JkCoordinate> coordinates) {
        final LinkedHashMap<JkModuleId, JkVersion> result = new LinkedHashMap<>();
        for (final JkCoordinate coordinate : coordinates) {
            result.put(coordinate.getModuleId(), coordinate.getVersion());
        }
        return new JkVersionProvider(result, new LinkedHashSet<>());
    }

    /**
     * Returns the version to use for the specified module, or an empty optional if this object provides none.
     * Wildcard entries are looked up when no exact entry matches. BOMs are not looked up until resolved
     * (see {@link #withResolvedBoms(JkRepoSet)}).
     */
    public Optional<JkVersion> findVersionOf(JkModuleId moduleId) {
        return Optional.ofNullable(versionOfOrNull(moduleId));
    }

    private JkVersion versionOfOrNull(JkModuleId moduleId) {
        JkVersion result = this.map.get(moduleId);
        if (result != null) {
            return result;
        }

        // look in wildcards
        String moduleIdAsString = moduleId.toString();
        return this.map.entrySet().stream()
                .filter(entry -> entry.getKey().getName().endsWith("*"))
                .filter(entry -> moduleIdAsString.startsWith(StringUtils
                        .substringBeforeFirst(entry.getKey().toString(), "*")))
                .map(Map.Entry::getValue)
                .findFirst()
                .orElse(null);
    }

    /**
     * Same as {@link #findVersionOf(JkModuleId)} but returns {@link JkVersion#UNSPECIFIED} when this object
     * provides no version.
     */
    public JkVersion getVersionOfOrUnspecified(JkModuleId moduleId) {
        return findVersionOf(moduleId).orElse(JkVersion.UNSPECIFIED);
    }

    /**
     * Returns the version to use for the specified module, or an empty optional if this object provides none.
     *
     * @param moduleId The module, as <i>group:name</i>.
     */
    public Optional<JkVersion> findVersionOf(String moduleId) {
        return findVersionOf(JkModuleId.of(moduleId));
    }

    /**
     * Returns the specified dependency with the version provided by this object if it is a coordinate dependency
     * without version. Returns the dependency unchanged otherwise.
     */
    public JkDependency applyTo(JkDependency dependency) {
        if (! (dependency instanceof JkCoordinateDependency)) {
            return dependency;
        }
        JkCoordinateDependency coordinateDependency = (JkCoordinateDependency) dependency;
        JkCoordinate coordinate = coordinateDependency.getCoordinate();
        JkVersion providedVersion = this.versionOfOrNull(coordinate.getModuleId());
        if (coordinate.getVersion().isUnspecified() && providedVersion != null) {
            return coordinateDependency.withVersion(providedVersion);
        }
        return coordinateDependency;
    }

    /**
     * Returns <code>true</code> if this provider holds no explicit version. BOMs are not taken into account.
     */
    public boolean isEmpty() {
        return this.map.isEmpty();
    }

    /**
     * Returns a {@link JkVersionProvider} that is the union of this provider and the specified one.
     * The versions of the specified one override those of this one.
     */
    public JkVersionProvider and(JkVersionProvider other) {
        return and(other, true);
    }

    /**
     * Returns a {@link JkVersionProvider} that is the union of this provider and the specified one.
     *
     * @param override If <code>true</code>, the versions of the specified provider override those of this one.
     *                 Otherwise, the versions of this one are kept.
     */
    public JkVersionProvider and(JkVersionProvider other, boolean override) {
        final LinkedHashMap<JkModuleId, JkVersion> newMap = new LinkedHashMap<>(this.map);
        for (Map.Entry<JkModuleId, JkVersion> entry : other.map.entrySet()) {
            if (override || !this.map.containsKey(entry.getKey())) {
                newMap.put(entry.getKey(), entry.getValue());
            }
        }
        LinkedHashSet<JkCoordinate> newBoms = new LinkedHashSet<>(this.boms);
        newBoms.addAll(other.boms);
        return new JkVersionProvider(newMap, newBoms);
    }



    /**
     * Returns a copy of this provider with the specified version for the specified module, replacing any
     * existing one.
     */
    public JkVersionProvider and(JkModuleId jkModuleId, JkVersion version) {
        final LinkedHashMap<JkModuleId, JkVersion> newMap = new LinkedHashMap<>(this.map);
        newMap.put(jkModuleId, version);
        return new JkVersionProvider(newMap, this.boms);
    }

    /**
     * Same as {@link #and(JkModuleId, JkVersion)} but taking the version as a string.
     */
    public JkVersionProvider and(JkModuleId jkModuleId, String version) {
        return and(jkModuleId, JkVersion.of(version));
    }

    /**
     * Returns a copy of this provider with the specified BOM added.
     *
     * @param dependencyDescription The BOM coordinate, as <i>group:name::pom:version</i>,
     *                              <i>group:name:version@pom</i> or <i>group:name:version</i>.
     * @throws IllegalArgumentException if the description matches none of these forms.
     */
    public JkVersionProvider andBom(String dependencyDescription) {
        String[] items = dependencyDescription.split(":");
        if (items.length == 3 && items[2].endsWith("@pom")) {
            items[2] = StringUtils.substringBeforeLast(items[2], "@pom");
        }
        final JkCoordinate coordinate;
        if (items.length == 5) {
            coordinate= JkCoordinate.of(dependencyDescription);
        } else if (items.length == 3) {
            JkModuleId jkModuleId = JkModuleId.of(items[0], items[1]);
            JkVersion version = JkVersion.of(items[2]);
            coordinate = JkCoordinate.of(jkModuleId, version).withClassifierAndType("", "pom");
        } else {
            throw new IllegalArgumentException("dependencyDescription must be expressed as 'group:name::pom:version' " +
                    ", 'group:name:version@pom' or 'group:name:version'. was " + dependencyDescription);
        }
        return andBom(coordinate);
    }

    /**
     * Returns a copy of this provider with the specified BOM added. The coordinate is expected to have the
     * <i>pom</i> type.
     */
    public JkVersionProvider andBom(JkCoordinate coordinate) {
        LinkedHashSet<JkCoordinate> newBoms = new LinkedHashSet<>(this.boms);
        newBoms.add(coordinate);
        return new JkVersionProvider(this.map, newBoms);
    }

    /**
     * Returns a copy of this provider with the specified version for the specified module.
     *
     * @param versionedModule The module and version, as <i>group:name:version</i>.
     * @see JkVersionProvider#and(JkModuleId, JkVersion)
     */
    public JkVersionProvider and(String versionedModule) {
        AssertUtils.argument(versionedModule.split(":").length == 3,
                "versioned module should be expressed as 'group:name:version' was '%s'", versionedModule);
        String moduleId = StringUtils.substringBeforeLast(versionedModule, ":");
        String version = StringUtils.substringAfterLast(versionedModule, ":");
        return and(moduleId, version);
    }


    /**
     * Returns a copy of this provider with the specified version for the specified module.
     *
     * @param moduleId The module, as <i>group:name</i>.
     * @see JkVersionProvider#and(JkModuleId, JkVersion)
     */
    public JkVersionProvider and(String moduleId, String version) {
        return and(JkModuleId.of(moduleId), version);
    }

    /**
     * Returns the module ids this object explicitly provides a version for.
     */
    public Set<JkModuleId> getModuleIds() {
        return map.keySet();
    }

    @Override
    public String toString() {
        return this.map.toString() +  ", " + boms;
    }

    /**
     * Returns the explicit versions, by module id, as an unmodifiable map.
     */
    public Map<JkModuleId, JkVersion> toMap() {
        return Collections.unmodifiableMap(map);
    }

    /**
     * Returns the explicit versions as a list of coordinates.
     */
    public List<JkCoordinate> toList() {
        return map.entrySet().stream()
                .map(entry -> JkCoordinate.of(entry.getKey(), entry.getValue()))
                .collect(Collectors.toList());
    }

    /**
     * Returns the Java code creating a {@link JkVersionProvider} with the explicit versions of this one.
     *
     * @param margin The number of spaces indenting each <code>.and(...)</code> line.
     */
    public String toJavaCode(int margin) {
        final String indent = " ".repeat(margin);
        final StringBuilder builder = new StringBuilder();
        builder.append("JkVersionProvider.of()");
        for (final Map.Entry<JkModuleId, JkVersion> entry : map.entrySet()) {
            JkModuleId jkModuleId = entry.getKey();
            JkVersion version = entry.getValue();
            builder.append("\n").append(indent).append(".and(\"")
                    .append(jkModuleId).append("\", ")
                    .append("\"").append(version).append("\")");
        }
        return builder.toString();
    }


    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        JkVersionProvider that = (JkVersionProvider) o;
        // BOMs are compared as lists, as the first one wins over the next ones
        return map.equals(that.map) && new ArrayList<>(boms).equals(new ArrayList<>(that.boms));
    }

    @Override
    public int hashCode() {
        return 31 * map.hashCode() + new ArrayList<>(boms).hashCode();
    }

    /**
     * Returns a version provider without BOMs, holding the explicit versions of this one plus the versions declared
     * by its BOMs, fetched from the specified repositories. Explicit versions win over BOM versions, and the
     * first BOM wins over the next ones.
     */
    public JkVersionProvider withResolvedBoms(JkRepoSet repos) {
        JkVersionProvider provider = boms.stream()
                .distinct()
                .map(bom -> {
                    Pom pom = Pom.ofEffectivePom(bom, repos);
                    return pom.toVersionProvider(repos);
                })
                .reduce(this, (thisVersionProvider, otherVersionProvider)
                        -> thisVersionProvider.and(otherVersionProvider, false));
        return new JkVersionProvider(provider.map, new LinkedHashSet<>());
    }

    /**
     * Returns the BOMs of this provider.
     */
    public Set<JkCoordinate> getBoms() {
        return Collections.unmodifiableSet(boms);
    }


}
