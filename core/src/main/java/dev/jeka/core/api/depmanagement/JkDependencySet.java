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

import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.utils.JkUtilsIterable;
import dev.jeka.core.api.utils.JkUtilsPath;
import dev.jeka.core.api.utils.JkUtilsString;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * An ordered list of {@link JkDependency}, generally standing for a given purpose (compile, test, runtime) in a
 * project build. <p>
 * A {@link JkDependencySet} also holds a {@link JkVersionProvider}, giving versions to dependencies that don't
 * specify one, and a set of global {@link JkDependencyExclusion}s.<p>
 * Instances are immutable: methods return a modified copy.
 *
 * @author Jerome Angibaud.
 */
public class JkDependencySet {

    private final List<JkDependency> entries;

    private final LinkedHashSet<JkDependencyExclusion> globalExclusions;

    private final JkVersionProvider versionProvider;

    private JkDependencySet(List<? extends JkDependency> dependencies, LinkedHashSet<JkDependencyExclusion> exclusions,
                            JkVersionProvider explicitVersions) {
        super();
        this.entries = Collections.unmodifiableList(dependencies);
        this.globalExclusions = exclusions;
        this.versionProvider = explicitVersions;
    }

    /**
     * Creates a {@link JkDependencySet} holding a single dependency.
     *
     * @param coordinateOrFile A coordinate (e.g. <i>group:name:version</i>) or, if it is not one, a file path.
     */
    public static JkDependencySet of(String coordinateOrFile) {
        final JkDependency dependency;
        if (JkCoordinate.isCoordinateDescription(coordinateOrFile)) {
            dependency = JkCoordinateDependency.of(coordinateOrFile);
        } else {
            dependency = JkFileSystemDependency.of(Paths.get(coordinateOrFile));
        }
        return of(List.of(dependency));
    }

    /**
     * Creates an empty {@link JkDependencySet}.
     */
    public static JkDependencySet of() {
        return of(Collections.emptyList());
    }

    /**
     * Creates a {@link JkDependencySet} holding the specified dependencies.
     */
    public static JkDependencySet of(List<? extends JkDependency> dependencies) {
        return new JkDependencySet(dependencies, new LinkedHashSet<>(), JkVersionProvider.of());
    }

    /**
     * Creates a {@link JkDependencySet} holding the specified dependency.
     */
    public static JkDependencySet of(JkDependency dependency) {
        return of(List.of(dependency));
    }

    /**
     * Returns the unmodifiable list of dependencies of this set.
     */
    public List<JkDependency> getEntries() {
        return this.entries;
    }

    /**
     * Returns a copy of this object plus the dependencies of the specified set, inserted at the place and under the
     * condition given by the hint. If the condition is <code>false</code>, this object is returned unchanged.
     *
     * @param hint Where and whether to insert the dependencies. <code>null</code> or {@link Hint#NONE} appends them
     *             at the end.
     * @throws IllegalArgumentException if the hint refers to a dependency absent from this set.
     */
    public JkDependencySet and(Hint hint, JkDependencySet other) {
        List<JkDependency> others = other.entries;
        JkDependencySet proto = this.and(other);
        final List<JkDependency> result = new LinkedList<>(this.entries);
        if (hint == null || hint == Hint.NONE) {
            result.addAll(others);
            return new JkDependencySet(result, proto.globalExclusions, proto.versionProvider);
        }
        if (!hint.condition) {
            return this;
        }
        if (hint.first) {
            result.addAll(0, others);
            return new JkDependencySet(result, proto.globalExclusions, proto.versionProvider);
        }
        if (hint.before == null) {
            result.addAll(others);
            return new JkDependencySet(result, proto.globalExclusions, proto.versionProvider);
        }
        int index = firstIndexMatching(hint.before);
        if (index == -1) {
            throw new IllegalArgumentException("No dependency " + hint.before + " found on " + result);
        }
        result.addAll(index, others);
        return new JkDependencySet(result, proto.globalExclusions, proto.versionProvider);
    }

    /**
     * Same as {@link #and(Hint, JkDependencySet)} but taking a list of dependencies.
     */
    public JkDependencySet and(Hint hint, List<? extends JkDependency> others) {
        return and(hint, JkDependencySet.of(others));
    }

    private int firstIndexMatching(JkDependency dependency) {
        int i = 0;
        for (JkDependency dep : entries) {
            if (dep.matches(dependency)) {
                return i;
            }
            i++;
        }
        return -1;
    }

    /**
     * Returns a copy of this object plus the specified dependencies appended at the end.
     */
    public JkDependencySet and(List<? extends JkDependency> others) {
        return and(Hint.NONE, others);
    }

    /**
     * Returns a copy of this object plus the dependencies of the specified set appended at the end. The global
     * exclusions and version providers of both sets are merged.
     */
    public JkDependencySet and(JkDependencySet other) {
        final List<JkDependency> deps = JkUtilsIterable.concatLists(this.entries, other.entries);
        LinkedHashSet<JkDependencyExclusion> newGlobalExcludes = new LinkedHashSet<>(this.globalExclusions);
        newGlobalExcludes.addAll(other.globalExclusions);
        JkVersionProvider newVersionProvider = this.versionProvider.and(other.versionProvider);
        return new JkDependencySet(deps, newGlobalExcludes, newVersionProvider);
    }

    /**
     * Same as {@link #and(Hint, JkDependencySet)} but taking dependencies as varargs.
     */
    public JkDependencySet and(Hint hint, JkDependency... others) {
        return and(hint, Arrays.asList(others));
    }

    /**
     * Returns a copy of this object plus the specified dependencies appended at the end.
     */
    public JkDependencySet and(JkDependency... others) {
        return and((Hint.NONE), others);
    }

    /**
     * Returns a copy of this object plus a dependency on the specified coordinate, inserted according to the hint.
     *
     * @param coordinate The coordinate, as <i>group:name:version</i>. It can contain <code>%s</code> placeholders
     *                   replaced by <code>tokens</code>.
     * @param tokens The values replacing the <code>%s</code> placeholders of the coordinate.
     */
    public JkDependencySet and(Hint hint, @JkDepSuggest String coordinate, Object ...tokens) {
        return and(hint, JkCoordinate.of(coordinate, tokens));
    }

    /**
     * Returns a copy of this object plus a dependency on the specified module, with no version, inserted according
     * to the hint.
     */
    public JkDependencySet and(Hint hint, JkModuleId jkModuleId) {
        return and(hint, jkModuleId.toString());
    }

    /**
     * Returns a copy of this object plus a dependency on the specified coordinate, inserted according to the hint.
     */
    public JkDependencySet and(Hint hint, JkCoordinate coordinate) {
        return and(hint, JkCoordinateDependency.of(coordinate));
    }

    /**
     * Returns a copy of this object plus a dependency on the specified coordinate, appended at the end.
     */
    public JkDependencySet and(JkCoordinate coordinate) {
        return and(Hint.NONE, coordinate);
    }

    /**
     * Returns a copy of this object plus a dependency on the specified module, with no version, appended at the end.
     */
    public JkDependencySet and(JkModuleId jkModuleId) {
        return and(jkModuleId.toCoordinate());
    }

    /**
     * Returns a copy of this object plus a dependency on the specified coordinate, appended at the end.
     *
     * @see #and(Hint, String, Object...)
     */
    public JkDependencySet and(@JkDepSuggest String coordinate, Object... tokens) {
        return and(null, coordinate, tokens);
    }

    /**
     * Returns a copy of this object plus a dependency on the specified coordinate, with the specified transitivity,
     * inserted according to the hint.
     */
    public JkDependencySet and(Hint hint, @JkDepSuggest String coordinate, JkTransitivity transitivity, Object ...tokens) {
        return and(hint, JkCoordinateDependency.of(coordinate, tokens).withTransitivity(transitivity));
    }

    /**
     * Returns a copy of this object plus a dependency on the specified coordinate, with the specified transitivity,
     * appended at the end.
     */
    public JkDependencySet and(@JkDepSuggest String coordinate, JkTransitivity transitivity, Object ...tokens) {
        return and(null, coordinate, transitivity, tokens);
    }

    /**
     * Returns a copy of this object plus a file dependency for each of the specified paths, inserted according to
     * the hint. Returns this object if <code>paths</code> is empty.
     */
    public JkDependencySet andFiles(Hint hint, Iterable<Path> paths) {
        List<Path> effectivePaths = JkUtilsPath.disambiguate(paths);
        if (JkUtilsPath.disambiguate(paths).isEmpty()) {
            return this;
        }
        List<JkFileSystemDependency> fileSystemDeps = effectivePaths.stream()
                .map(JkFileSystemDependency::of)
                .collect(Collectors.toList());
        return and(hint, fileSystemDeps);
    }

    /**
     * Returns a copy of this object plus a file dependency for each of the specified paths, appended at the end.
     */
    public JkDependencySet andFiles(Iterable<Path> paths) {
        return andFiles(Hint.NONE, paths);
    }

    /**
     * Same as {@link #andFiles(Hint, Iterable)} but taking paths as strings.
     */
    public JkDependencySet andFiles(Hint hint, String... paths) {
        return andFiles(hint, Stream.of(paths).map(Paths::get).collect(Collectors.toList()));
    }

    /**
     * Same as {@link #andFiles(Iterable)} but taking paths as strings.
     */
    public JkDependencySet andFiles(String... paths) {
        return andFiles(Hint.NONE, paths);
    }

    /**
     * Returns a copy of this object without the dependencies matching the specified ones
     * (see {@link JkDependency#matches(JkDependency)}).
     */
    public JkDependencySet minus(List<JkDependency> dependencies) {
        List<JkDependency> result = new LinkedList<>(this.getEntries());
        for (JkDependency dependency : dependencies) {
            JkDependency matchingDependency = this.getMatching(dependency);
            if (matchingDependency != null) {
                result.remove(matchingDependency);
            }
        }
        return new JkDependencySet(result, this.globalExclusions, this.versionProvider);
    }

    /**
     * Returns a copy of this object without the dependency matching the specified one.
     */
    public JkDependencySet minus(JkDependency dependency) {
        List<JkDependency> list = List.of(dependency);
        return minus(list);
    }

    /**
     * Returns a copy of this object without the file dependency on the specified path.
     */
    public JkDependencySet minus(Path path) {
        return minus(JkFileSystemDependency.of(path));
    }

    /**
     * Returns a copy of this object without the dependency on the specified module.
     */
    public JkDependencySet minus(JkModuleId jkModuleId) {
        return minus(JkCoordinateDependency.of(JkCoordinate.of(jkModuleId)));
    }

    /**
     * Returns a copy of this object without the dependency on the specified module.
     *
     * @param moduleId The module, as <i>group:name</i>.
     */
    public JkDependencySet minus(@JkDepSuggest String moduleId) {
        return minus(JkModuleId.of(moduleId));
    }

    /**
     * Returns a copy of this object where the dependency on the specified module is moved to the place given by
     * the hint.
     *
     * @param moduleId The module to move, as <i>group:name</i>.
     */
    public JkDependencySet withMoving(@JkDepSuggest String moduleId, Hint hint) {
        JkDependency dependency = getMatching(JkCoordinateDependency.of(moduleId));
        return minus(dependency).and(hint, dependency);
    }

    /**
     * Returns a copy of this object where the coordinate dependencies having <code>formerTransitivity</code> get
     * <code>newTransitivity</code> instead.
     */
    public JkDependencySet withGlobalTransitivityReplacement(JkTransitivity formerTransitivity, JkTransitivity newTransitivity) {
        final List<JkDependency> list = new LinkedList<>();
        for (JkDependency dep : this.entries) {
            if (dep instanceof JkCoordinateDependency) {
                JkCoordinateDependency coordinateDependency = (JkCoordinateDependency) dep;
                if (Objects.equals(coordinateDependency.getTransitivity(), formerTransitivity)) {
                    dep = coordinateDependency.withTransitivity(newTransitivity);
                }
            }
            list.add(dep);
        }
        return new JkDependencySet(list, this.globalExclusions, this.versionProvider);
    }

    /**
     * Returns a copy of this object where the dependency on the specified module gets the specified transitivity.
     *
     * @param moduleId The module, as <i>group:name</i>.
     */
    public JkDependencySet withTransitivity(@JkDepSuggest String moduleId, JkTransitivity newTransitivity) {
        final List<JkDependency> list = new LinkedList<>();
        for (JkDependency dep : this.entries) {
            if (dep instanceof JkCoordinateDependency) {
                JkCoordinateDependency coordinateDependency = (JkCoordinateDependency) dep;
                if (JkModuleId.of(moduleId).equals(coordinateDependency.getCoordinate().getModuleId())) {
                    dep = coordinateDependency.withTransitivity(newTransitivity);
                }
            }
            list.add(dep);
        }
        return new JkDependencySet(list, this.globalExclusions, this.versionProvider);
    }

    /**
     * Returns a copy of this object where the dependency on the specified module excludes the specified modules
     * from its transitive dependencies.
     *
     * @param moduleId The module whose dependency gets the exclusions, as <i>group:name</i>.
     * @param excludedModules The modules to exclude from its transitive dependencies.
     */
    public JkDependencySet withLocalExclusionsOn(@JkDepSuggest String moduleId,
                                                 @JkDepSuggest String ... excludedModules) {

        final List<JkDependency> list = new LinkedList<>();
        for (JkDependency dep : this.entries) {
            if (dep instanceof JkCoordinateDependency) {
                JkCoordinateDependency coordinateDependency = (JkCoordinateDependency) dep;
                if (JkModuleId.of(moduleId).equals(coordinateDependency.getCoordinate().getModuleId())) {
                    dep = ((JkCoordinateDependency) dep).andExclusions(excludedModules);
                }
            }
            list.add(dep);
        }
        return new JkDependencySet(list, this.globalExclusions, this.versionProvider);
    }

    /**
     * Returns a copy of this dependency set where the local project dependencies are replaced with the
     * coordinate of the artifact they publish, as expected in published dependencies.
     * Local project dependencies without coordinate are removed, with a warning.
     */
    public JkDependencySet replaceLocalProjectDependenciesByCoordinates() {
        List<JkDependency> result = new LinkedList<>();
        for (JkDependency dependency : entries) {
            if (dependency instanceof JkLocalProjectDependency) {
                JkLocalProjectDependency localProjectDependency = (JkLocalProjectDependency) dependency;
                JkCoordinate coordinate = localProjectDependency.getCoordinate();
                if (coordinate == null) {
                    JkLog.warn("%s has no module ID: it is not included in the published dependencies.",
                            localProjectDependency);
                    continue;
                }
                result.add(JkCoordinateDependency.of(coordinate)
                        .withTransitivity(localProjectDependency.getTransitivity()));
            } else {
                result.add(dependency);
            }
        }
        return new JkDependencySet(result, this.globalExclusions, this.versionProvider);
    }

    /**
     * Returns a copy of this dependency set where the dependencies exported by local project dependencies are
     * added, recursively, unless already present. The local project dependencies are kept, without their exported
     * dependencies, and their version providers are merged into the one of the result.
     * <p>
     * The added module dependencies are flagged as exported ({@link JkCoordinateDependency#isExported()}): they are
     * transitive dependencies for the resolution. The version provider of this set overrides their version, and of
     * a module exported by several local projects, the greatest version is kept.
     */
    public JkDependencySet mergeLocalProjectExportedDependencies() {
        List<JkDependency> result = new LinkedList<>();
        JkVersionProvider mergedVersionProvider = this.versionProvider;
        for (JkDependency dependency : entries) {
            if (dependency instanceof JkLocalProjectDependency) {
                JkLocalProjectDependency localProjectDependency = (JkLocalProjectDependency) dependency;
                result.add(localProjectDependency.withoutExportedDependencies());
                JkDependencySet exportedDependencies = localProjectDependency.getExportedDependencies();
                JkDependencySet recursiveExportedDependencies =
                        exportedDependencies.mergeLocalProjectExportedDependencies();
                mergedVersionProvider = recursiveExportedDependencies.versionProvider.and(mergedVersionProvider);
                for (JkDependency exportedDependency : recursiveExportedDependencies.entries) {
                    JkDependency matchedDependency = getMatching(exportedDependency);
                    if (matchedDependency == null) {
                        addExported(result, exported(exportedDependency));
                    }
                }
            } else {
                result.add(dependency);
            }
        }
        return new JkDependencySet(result, this.globalExclusions, mergedVersionProvider);
    }

    // A module dependency exported by a local project, with the version given by the version provider of this set
    private JkDependency exported(JkDependency dependency) {
        if (!(dependency instanceof JkCoordinateDependency coordinateDependency)) {
            return dependency;
        }
        JkCoordinateDependency result = coordinateDependency.withExported(true);
        JkVersion providedVersion = versionProvider.getVersionOf(result.getCoordinate().getModuleId());
        return providedVersion == null ? result : result.withVersion(providedVersion);
    }

    // Of a module exported by several local projects, keeps the greatest version, at the place of the first one
    private static void addExported(List<JkDependency> result, JkDependency exported) {
        if (exported instanceof JkCoordinateDependency exportedCoordinate) {
            for (ListIterator<JkDependency> it = result.listIterator(); it.hasNext(); ) {
                if (it.next() instanceof JkCoordinateDependency existing && existing.isExported()
                        && existing.matches(exportedCoordinate)) {
                    JkVersion existingVersion = existing.getCoordinate().getVersion();
                    JkVersion exportedVersion = exportedCoordinate.getCoordinate().getVersion();
                    if (!existingVersion.isUnspecified() && !exportedVersion.isUnspecified()
                            && exportedVersion.compareTo(existingVersion) > 0) {
                        it.set(exportedCoordinate);
                    }
                    return;
                }
            }
        }
        result.add(exported);
    }

    /**
     * Returns a copy of this object using the specified version provider to override
     * versions of transitive dependencies. The current version provider is replaced
     * by the specified one, not merged with it.
     */
    public JkDependencySet withVersionProvider(JkVersionProvider versionProvider) {
        return new JkDependencySet(this.entries, this.getGlobalExclusions(), versionProvider);
    }

    /**
     * Returns a copy of this object where the BOMs are resolved. The dependencies on a <i>pom</i> artifact are
     * removed and handled as BOMs of the version provider, then the versions declared by all the BOMs of the
     * version provider are fetched from the specified repositories.
     */
    public JkDependencySet withResolvedBoms(JkRepoSet repos) {
        JkDependencySet result = this;
        for (JkDependency dependency : entries) {
            if (dependency instanceof JkCoordinateDependency) {
                JkCoordinateDependency coordinateDependency = (JkCoordinateDependency) dependency;
                JkCoordinate coordinate = coordinateDependency.getCoordinate();
                JkCoordinate.JkArtifactSpecification spec = coordinate.getArtifactSpecification();
                if ("pom".equals(spec.getType())) {
                    result = result
                            .minus(dependency)
                            .andVersionProvider(JkVersionProvider.of().andBom(coordinate));
                }
            }
        }
        return result.withVersionProvider(result.versionProvider.withResolvedBoms(repos));
    }

    /**
     * Returns a copy of this object where the specified version provider is merged into the current one
     * (see {@link JkVersionProvider#and(JkVersionProvider)}).
     */
    public JkDependencySet andVersionProvider(JkVersionProvider versionProvider) {
        return new JkDependencySet(this.entries, this.getGlobalExclusions(), this.versionProvider.and(versionProvider));
    }

    /**
     * Returns <code>true</code> if this object contains at least one {@link JkCoordinateDependency}.
     */
    public boolean hasModules() {
        return entries.stream().anyMatch(JkCoordinateDependency.class::isInstance);
    }

    /**
     * Returns the version provider, giving versions to transitive dependencies and to direct dependencies that don't
     * specify one. <p>
     * Its versions override those found in transitive dependencies. Versions explicitly declared in direct
     * dependencies are not overridden.
     */
    public JkVersionProvider getVersionProvider() {
        return this.versionProvider;
    }

    @Override
    public String toString() {
        return entries.toString();
    }

    /**
     * Returns the dependency declared on the specified module, or <code>null</code> if this object has none.
     *
     * @param moduleId The module, as <i>group:name</i>.
     */
    public JkCoordinateDependency get(@JkDepSuggest String moduleId) {
        return moduleDeps()
                .filter(dep -> dep.getCoordinate().getModuleId().toString().equals(moduleId))
                .findFirst().orElse(null);
    }

    /**
     * Returns the first dependency of this set matching the specified one (see
     * {@link JkDependency#matches(JkDependency)}), or <code>null</code> if none does.
     */
    public <T extends JkDependency> T getMatching(T dependency) {
        return (T) this.entries.stream()
                .filter(dep -> dep.matches(dependency))
                .findFirst().orElse(null);
    }

    /**
     * Returns the {@link JkCoordinateDependency}s of this set, as declared (versions are not resolved from the
     * version provider).
     */
    public List<JkCoordinateDependency> getCoordinateDependencies() {
        return moduleDeps().collect(Collectors.toList());
    }

    private Stream<JkCoordinateDependency> moduleDeps() {
        return this.entries.stream()
                .filter(JkCoordinateDependency.class::isInstance)
                .map(JkCoordinateDependency.class::cast);
    }

    /**
     * Returns <code>true</code> if this object contains a dependency on a module
     * with a dynamic version. It can be either a dynamic version as
     * "1.3.+", "[1.0, 2.0[", ... or a Maven snapshot version (as
     * "1.0-SNAPSHOT").
     */
    public boolean hasDynamicVersions() {
        return moduleDeps().anyMatch(dep -> dep.getCoordinate().getVersion().isDynamic());
    }

    /**
     * Returns <code>true</code> if this object contains a dependency on a module
     * with a dynamic version that is resolvable (Maven snapshot
     * versions are dynamic but not resolvable). It only stands for dynamic
     * versions as "1.3.+", "[1.0, 2.0[", ... When resolving, such
     * versions are replaced by fixed ones.
     */
    public boolean hasDynamicAndResolvableVersions() {
        return moduleDeps().anyMatch(dep -> dep.getCoordinate().getVersion().isDynamicAndResolvable());
    }



    /**
     * Returns a copy of this object where every dependency is attached to the specified IDE project directory.
     *
     * @see JkDependency#withIdeProjectDir(Path)
     */
    public JkDependencySet withIdeProjectDir(Path ideProjectDir) {
        List<JkDependency> result = new LinkedList<>();
        for (JkDependency dependency : this.entries) {
            result.add(dependency.withIdeProjectDir(ideProjectDir));
        }
        return new JkDependencySet(result, globalExclusions, versionProvider);
    }

    /**
     * Returns a copy of this object without the coordinate dependencies attached to an IDE project directory.
     */
    public JkDependencySet minusModuleDependenciesHavingIdeProjectDir() {
        List<JkDependency> result = new LinkedList<>();
        for (JkDependency dependency : this.entries) {
            if (dependency.getIdeProjectDir() == null || !(dependency instanceof JkCoordinateDependency)) {
                result.add(dependency);
            }
        }
        return new JkDependencySet(result, globalExclusions, versionProvider);
    }

    /**
     * Returns the merge of this set with the specified one, which also tells the dependencies missing on each side.
     */
    public JkDependencySetMerge merge(JkDependencySet other) {
        return JkDependencySetMerge.of(this, other);
    }

    /**
     * Returns the IDE project directories the dependencies of this set are attached to.
     */
    public Set<Path> getIdePathDirs() {
        Set<Path> result = new LinkedHashSet<>();
        for (JkDependency dependency : this.entries) {
            if (dependency.getIdeProjectDir() != null) {
                result.add(dependency.getIdeProjectDir());
            }
        }
        return result;
    }

    /**
     * Returns a copy of this object where all the coordinate dependencies on a same module get the same version,
     * selected with the specified strategy when they declare distinct versions. Duplicates are not removed.
     */
    public JkDependencySet normalised(JkCoordinate.ConflictStrategy conflictStrategy) {
        Map<JkModuleId, JkVersion> moduleIdVersionMap = new HashMap<>();
        entries.stream()
                .filter(JkCoordinateDependency.class::isInstance)
                .map(JkCoordinateDependency.class::cast)
                .map(JkCoordinateDependency::getCoordinate)
                .forEach(coordinate -> {
                    moduleIdVersionMap.putIfAbsent(coordinate.getModuleId(), coordinate.getVersion());
                    moduleIdVersionMap.computeIfPresent(coordinate.getModuleId(),
                            (moduleId, version) -> moduleId.toCoordinate(version)
                                    .resolveConflict(coordinate.getVersion(), conflictStrategy).getVersion());
        });
        List<JkDependency> result = entries.stream()
                .map(dependency -> {
                    if (dependency instanceof JkCoordinateDependency) {
                        JkCoordinateDependency coordinateDependency = (JkCoordinateDependency) dependency;
                        JkCoordinate coordinate = coordinateDependency.getCoordinate();
                        JkVersion newVersion = moduleIdVersionMap.get(coordinate.getModuleId());
                        JkCoordinate newCoordinate = coordinate.withVersion(newVersion);
                        return JkCoordinateDependency.of(newCoordinate)
                                .andExclusions(coordinateDependency.getExclusions())
                                .withTransitivity(coordinateDependency.getTransitivity())
                                .withIdeProjectDir(coordinateDependency.getIdeProjectDir())
                                .withOptional(coordinateDependency.isOptional());
                    }
                    return dependency;
                })
                .collect(Collectors.toList());
        return new JkDependencySet(result, this.globalExclusions, this.versionProvider);
    }

    /**
     * Same as {@link #normalised(JkCoordinate.ConflictStrategy)} with the {@link JkCoordinate.ConflictStrategy#FAIL}
     * strategy.
     */
    public JkDependencySet normalised() {
        return normalised(JkCoordinate.ConflictStrategy.FAIL);
    }

    /**
     * Throws an <code>IllegalStateException</code> if a module dependency has no version, neither declared nor
     * provided by the version provider. Returns this object otherwise.
     */
    public JkDependencySet assertNoUnspecifiedVersion() {
        final List<JkCoordinateDependency> unspecifiedVersionModules = getCoordinateDependencies().stream()
                .filter(dep -> this.versionProvider.getVersionOfOrUnspecified(
                                    dep.getCoordinate().getModuleId()).isUnspecified())
                .filter(dep -> dep.getCoordinate().getVersion().isUnspecified())
                .collect(Collectors.toList());
        if (!unspecifiedVersionModules.isEmpty()) {
            StringBuilder message = new StringBuilder("Following modules do not specify version : ");
            unspecifiedVersionModules.forEach(moduleId -> message.append("\n  ").append(moduleId));
            throw new IllegalStateException(message.toString());
        }
        return this;
    }

    /**
     * Returns a copy of this object where the module dependencies without version get the version supplied by the
     * {@link JkVersionProvider}, if any.
     */
    public JkDependencySet toResolvedModuleVersions() {
        List<JkDependency> dependencies = entries.stream()
                .map(dep -> {
                    if (dep instanceof JkCoordinateDependency) {
                        JkCoordinateDependency coordinateDependency = (JkCoordinateDependency) dep;
                        JkCoordinate coordinate = coordinateDependency.getCoordinate();
                        JkVersion providedVersion = this.versionProvider
                                .getVersionOfOrUnspecified(coordinate.getModuleId());
                        if (coordinate.getVersion().isUnspecified() && !providedVersion.isUnspecified()) {
                            return coordinateDependency.withVersion(providedVersion);
                        }
                    }
                    return dep;
                })
                .collect(Collectors.toList());
        return new JkDependencySet(dependencies, this.globalExclusions, this.versionProvider);
    }

    /**
     * Returns all dependencies, adding <code>versionProvider</code> versions to module dependencies
     * that do not specify one.
     */
    public List<JkDependency> getVersionedDependencies() {
        return entries.stream()
                .map(versionProvider::version)
                .collect(Collectors.toList());
    }

    /**
     * Returns the {@link JkCoordinateDependency}s of this set, with versions taken from the version provider when
     * they don't specify one.
     */
    public List<JkCoordinateDependency> getVersionResolvedCoordinateDependencies() {
        return getVersionedDependencies().stream()
                .filter(JkCoordinateDependency.class::isInstance)
                .map(JkCoordinateDependency.class::cast)
                .collect(Collectors.toList());
    }

    /**
     * Returns a copy of this object holding only the {@link JkCoordinateDependency}s.
     */
    public JkDependencySet withModuleDependenciesOnly() {
        final List<JkDependency> result = moduleDeps().collect(Collectors.toList());
        return new JkDependencySet(result, globalExclusions, versionProvider);
    }

    /**
     * Returns a copy of this object where the last dependency gets the specified exclusions. Returns this object
     * if the last dependency is not a {@link JkCoordinateDependency}.
     */
    public JkDependencySet withLocalExclusions(JkDependencyExclusion... exclusions) {
        if (entries.isEmpty()) {
            return this;
        }
        final LinkedList<JkDependency> deps = new LinkedList<>(entries);
        final JkDependency last = deps.getLast();
        if (last instanceof JkCoordinateDependency) {
            JkCoordinateDependency coordinateDependency = (JkCoordinateDependency) last;
            for (JkDependencyExclusion exclusion : exclusions) {
                coordinateDependency = coordinateDependency.andExclusions(exclusion);
            }
            deps.removeLast();
            deps.add(coordinateDependency);
            return new JkDependencySet(deps, globalExclusions, versionProvider);
        }
        return this;
    }

    /**
     * Same as {@link #withLocalExclusions(JkDependencyExclusion...)} but taking module ids.
     *
     * @param moduleIds The modules to exclude (e.g. "a.group:a.name", "another.group:another.name", ...).
     */
    public JkDependencySet withLocalExclusions(@JkDepSuggest String... moduleIds) {
        JkDependencyExclusion[] excludes = Arrays.stream(moduleIds).map(JkDependencyExclusion::of)
                .toArray(JkDependencyExclusion[]::new);
        return withLocalExclusions(excludes);
    }

    /**
     * Returns the exclusions applied to the transitive dependencies of all the dependencies of this set.
     */
    public LinkedHashSet<JkDependencyExclusion> getGlobalExclusions() {
        return this.globalExclusions;
    }

    /**
     * Returns a copy of this object with the specified global exclusion added.
     */
    public JkDependencySet andGlobalExclusion(JkDependencyExclusion exclusion) {
        final LinkedHashSet<JkDependencyExclusion> depExclusion = new LinkedHashSet<>(this.globalExclusions);
        depExclusion.add(exclusion);
        return new JkDependencySet(this.entries, depExclusion, this.versionProvider);
    }

    /**
     * Returns a copy of this object with a global exclusion of the specified module added.
     *
     * @param moduleId The module to exclude, as <i>group:name</i>.
     */
    public JkDependencySet andGlobalExclusion(@JkDepSuggest String moduleId) {
        JkDependencyExclusion depExclusion = JkDependencyExclusion.of(moduleId);
        return andGlobalExclusion(depExclusion);
    }

    /**
     * Returns a copy of this object whose global exclusions are replaced with the specified ones.
     */
    public JkDependencySet withGlobalExclusions(List<JkDependencyExclusion> excludes) {
        final LinkedHashSet<JkDependencyExclusion> depExcludes = new LinkedHashSet<>(excludes);
        return new JkDependencySet(this.entries, depExcludes, this.versionProvider);
    }

    /**
     * Returns a copy of this object whose global exclusions are replaced with exclusions of the specified modules.
     *
     * @param moduleIds The modules to exclude, as <i>group:name</i>.
     */
    public JkDependencySet withGlobalExclusions(@JkDepSuggest String ...moduleIds) {
        final List<JkDependencyExclusion> depExcludes = Arrays.stream(moduleIds)
                .map(JkModuleId::of)
                .map(JkDependencyExclusion::of)
                .collect(Collectors.toList());
        return withGlobalExclusions(depExcludes);
    }

    /**
     * Returns a copy of this object without duplicate dependencies (according to <code>equals</code>), keeping
     * the first occurrence.
     */
    public JkDependencySet withoutDuplicate() {
        List<JkDependency> deps = this.entries.stream().distinct().collect(Collectors.toList());
        return new JkDependencySet(deps, this.globalExclusions, this.versionProvider);
    }

    /**
     * Returns the Java code, applicable on a {@link JkDependencySetModifier}, for adding the specified coordinate
     * dependencies, or removing them if <code>and</code> is <code>false</code>. Other dependencies are ignored.
     *
     * @param indentCount The number of spaces prefixing each line.
     */
    public static String toJavaCode(int indentCount, List<JkDependency> dependencies, boolean and) {
        final String indent = JkUtilsString.repeat(" ", indentCount);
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
        String classifier = JkUtilsString.nullToEmpty(spec.getClassifier());
        String type = JkUtilsString.nullToEmpty(spec.getType());
        if (type.isEmpty() && !version.isEmpty()) {
            return moduleId + ":" + classifier + ":" + version;
        }
        if (coordinate.isBom() && classifier.isEmpty()) {
            return moduleId + ":" + version + "@pom";
        }
        return moduleId + ":" + classifier + ":" + type + ":" + version;
    }

    @Override
    public final boolean equals(Object o) {
        if (!(o instanceof JkDependencySet)) return false;

        JkDependencySet that = (JkDependencySet) o;
        return entries.equals(that.entries) && globalExclusions.equals(that.globalExclusions) && versionProvider.equals(that.versionProvider);
    }

    @Override
    public int hashCode() {
        int result = entries.hashCode();
        result = 31 * result + globalExclusions.hashCode();
        result = 31 * result + versionProvider.hashCode();
        return result;
    }

    /**
     * Tells where, and whether, dependencies are inserted when added to a {@link JkDependencySet}.
     */
    public static class Hint {

        /**
         * No hint: dependencies are appended at the end.
         */
        public static final Hint NONE =new Hint(null, false, false);

        private final JkDependency before;

        private final boolean condition;

        private final boolean first;

        private Hint(JkDependency before, boolean condition, boolean first) {
            this.before = before;
            this.condition = condition;
            this.first = first;
        }

        /**
         * Inserts dependencies before the one matching the specified dependency.
         */
        public static Hint before(JkDependency dependency) {
            return new Hint(dependency, true, false);
        }

        /**
         * Inserts dependencies before the specified one.
         * @param moduleIdCoordinate The dependency to insert before. Use only the module id, as
         *                           <i>my.group:my-module</i>.
         */
        public static Hint before(@JkDepSuggest String moduleIdCoordinate) {
            return before(JkCoordinateDependency.of(moduleIdCoordinate));
        }

        /**
         * Inserts dependencies at the start of the list, only if the specified condition is <code>true</code>.
         */
        public static Hint firstAndIf(boolean condition) {
            return new Hint(null, condition, true);
        }

        /**
         * Inserts dependencies at the start of the list.
         */
        public static Hint first() {
            return firstAndIf(true);
        }

        /**
         * Appends dependencies at the end of the list, only if the specified condition is <code>true</code>.
         */
        public static Hint lastAndIf(boolean condition) {
            return new Hint(null, condition, false);
        }

        /**
         * Inserts dependencies before the one matching the specified dependency, only if the specified condition is
         * <code>true</code>.
         */
        public static Hint beforeAndIf(JkDependency dependency, boolean condition) {
            return new Hint(dependency, condition, false);
        }

        /**
         * @see #before(String)
         */
        public static Hint beforeAndIf(String moduleIdCoordinate, boolean condition) {
            return beforeAndIf(JkCoordinateDependency.of(moduleIdCoordinate), condition);
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;

            Hint hint = (Hint) o;

            if (condition != hint.condition) return false;
            if (first != hint.first) return false;
            return Objects.equals(before, hint.before);
        }

        @Override
        public int hashCode() {
            int result = before != null ? before.hashCode() : 0;
            result = 31 * result + (condition ? 1 : 0);
            result = 31 * result + (first ? 1 : 0);
            return result;
        }
    }
}
