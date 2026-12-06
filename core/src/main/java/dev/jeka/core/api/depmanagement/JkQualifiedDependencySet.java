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

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.stream.Collectors;

/**
 * A list of dependencies, each associated with a qualifier (a Maven scope, or an Ivy configuration mapping such as
 * <i>compile -&gt; default</i>), plus global exclusions and a version provider. It is used to describe published
 * dependencies and dependencies exported to IDEs.<p>
 * Instances are immutable.
 */
public class JkQualifiedDependencySet {

    /** The <i>compile</i> scope of published dependencies. */
    public static final String COMPILE_SCOPE = "compile";

    /** The <i>runtime</i> scope of published dependencies. */
    public static final String RUNTIME_SCOPE = "runtime";

    /** The <i>provided</i> scope of published dependencies. */
    public static final String PROVIDED_SCOPE = "provided";

    /** The <i>test</i> scope of published dependencies. */
    public static final String TEST_SCOPE = "test";

    /** The Maven <i>import</i> scope, used for BOMs. */
    public static final String IMPORT_SCOPE = "import";

    /** Ivy target configuration holding the artifacts of a module, without its dependencies. */
    public static final String MASTER_TARGET_CONF = "archives(master)";

    /** Ivy target configuration for compile dependencies, falling back to <i>default</i>. */
    public static final String COMPILE_TARGET_CONF = "compile(default)";

    /** Ivy target configuration for runtime dependencies, falling back to <i>default</i>. */
    public static final String RUNTIME_TARGET_CONF = "runtime(default)";

    /** Ivy target configuration for test dependencies, falling back to <i>default</i>. */
    public static final String TEST_TARGET_CONF = "test(default)";

    private static final Map<JkTransitivity, String> TRANSITIVITY_TARGET_CONF_MAP = new HashMap<>();

    static {
        TRANSITIVITY_TARGET_CONF_MAP.put(JkTransitivity.NONE, MASTER_TARGET_CONF);
        TRANSITIVITY_TARGET_CONF_MAP.put(JkTransitivity.COMPILE, MASTER_TARGET_CONF + ", " + COMPILE_TARGET_CONF);
        TRANSITIVITY_TARGET_CONF_MAP.put(JkTransitivity.RUNTIME, MASTER_TARGET_CONF + ", " + COMPILE_TARGET_CONF
                + ", " + RUNTIME_TARGET_CONF);
    }

    private final List<JkQualifiedDependency> entries;

    // Transitive dependencies globally excluded
    private final LinkedHashSet<JkDependencyExclusion> globalExclusions;

    private final JkVersionProvider versionProvider;

    private JkQualifiedDependencySet(List<JkQualifiedDependency> qualifiedDependencies,
                                     LinkedHashSet<JkDependencyExclusion>
            globalExclusions, JkVersionProvider versionProvider) {
        this.entries = Collections.unmodifiableList(qualifiedDependencies);
        this.globalExclusions = globalExclusions;
        this.versionProvider = versionProvider;
    }

    /**
     * Creates an empty {@link JkQualifiedDependencySet}.
     */
    public static JkQualifiedDependencySet of() {
        return new JkQualifiedDependencySet(Collections.emptyList(), new LinkedHashSet<>(), JkVersionProvider.of());
    }

    /**
     * Creates a {@link JkQualifiedDependencySet} holding the specified dependencies, with a <code>null</code>
     * qualifier.
     */
    public static JkQualifiedDependencySet ofDependencies(List<JkDependency> dependencies) {
        return of(dependencies.stream().map(dep -> JkQualifiedDependency.of(null, dep)).collect(Collectors.toList()));
    }

    /**
     * Creates a {@link JkQualifiedDependencySet} holding the specified qualified dependencies.
     */
    public static JkQualifiedDependencySet of(List<JkQualifiedDependency> qualifiedDependencies) {
        return new JkQualifiedDependencySet(qualifiedDependencies,new LinkedHashSet<>(), JkVersionProvider.of());
    }

    /**
     * Creates a {@link JkQualifiedDependencySet} from the specified dependency set: dependencies get a
     * <code>null</code> qualifier, and the global exclusions and version provider are kept.
     */
    public static JkQualifiedDependencySet of(JkDependencySet dependencySet) {
        return ofDependencies(dependencySet.getEntries())
                .withGlobalExclusions(dependencySet.getGlobalExclusions())
                .withVersionProvider(dependencySet.getVersionProvider());
    }

    /**
     * Returns the qualified dependencies.
     */
    public List<JkQualifiedDependency> getEntries() {
        return entries;
    }

    /**
     * Returns the dependencies, without their qualifiers.
     */
    public List<JkDependency> getDependencies() {
        return entries.stream()
                .map(JkQualifiedDependency::getDependency)
                .collect(Collectors.toList());
    }

    /**
     * Returns the {@link JkCoordinateDependency}s, without their qualifiers.
     */
    public List<JkCoordinateDependency> getCoordinateDependencies() {
        return entries.stream()
                .map(JkQualifiedDependency::getDependency)
                .filter(JkCoordinateDependency.class::isInstance)
                .map(JkCoordinateDependency.class::cast)
                .collect(Collectors.toList());
    }

    /**
     * Returns the global exclusions.
     * They only apply to transitive dependencies, not to the dependencies declared here.
     */
    public Set<JkDependencyExclusion> getGlobalExclusions() {
        return globalExclusions;
    }

    /**
     * Returns the version provider associated with this {@link JkQualifiedDependencySet}.
     */
    public JkVersionProvider getVersionProvider() {
        return versionProvider;
    }

    /**
     * Returns the qualified dependencies on the specified module.
     *
     * @param moduleId The module, as <i>group:name</i>.
     */
    public List<JkQualifiedDependency> findByCoordinateGroupId(String moduleId) {
        return this.entries.stream()
                .filter(qDep -> qDep.getDependency() instanceof JkCoordinateDependency)
                .filter(qDep -> qDep.getCoordinateDependency().getCoordinate().getModuleId().toColonNotation()
                        .equals(moduleId))
                .collect(Collectors.toList());
    }

    /**
     * Returns the version explicitly declared by a dependency on the specified module.
     * The version provider is not taken into account.
     *
     * @param moduleId the module ID for which the explicitly declared version is to be retrieved.
     * @return the explicitly declared version of the dependency, or an unspecified version if none is found.
     */
    public JkVersion findExplicitDeclaredVersion(JkModuleId moduleId) {
        return this.entries.stream()
                .filter(qDep -> qDep.getDependency() instanceof JkCoordinateDependency)
                .filter(qDep -> moduleId.equals(qDep.getCoordinateDependency().getCoordinate().getModuleId()))
                .map(qDep -> qDep.getCoordinateDependency().getCoordinate().getVersion())
                .filter(version -> !version.isUnspecified())
                .findFirst().orElse(JkVersion.UNSPECIFIED);
    }



    /**
     * Returns a copy of this object without the entries on the specified dependency, whatever their qualifier.
     */
    public JkQualifiedDependencySet remove(JkDependency dependency) {
        List<JkQualifiedDependency> dependencies = entries.stream()
                .filter(qDep -> !dependency.equals(qDep.getDependency()))
                .collect(Collectors.toList());
        return new JkQualifiedDependencySet(dependencies, globalExclusions, versionProvider);
    }

    /**
     * Returns a copy of this object without the specified qualified dependency.
     */
    public JkQualifiedDependencySet remove(JkQualifiedDependency dependency) {
        List<JkQualifiedDependency> dependencies = entries.stream()
                .filter(qDep -> !qDep.equals(dependency))
                .collect(Collectors.toList());
        return new JkQualifiedDependencySet(dependencies, globalExclusions, versionProvider);
    }

    /**
     * Returns a copy of this object with the specified qualified dependency appended.
     */
    public JkQualifiedDependencySet and(JkQualifiedDependency qualifiedDependency) {
        List<JkQualifiedDependency> result = new LinkedList<>(this.entries);
        result.add(qualifiedDependency);
        return new JkQualifiedDependencySet(result, globalExclusions, versionProvider);
    }

    /**
     * Returns a copy of this object with the specified dependency appended, with the specified qualifier.
     */
    public JkQualifiedDependencySet and(String qualifier, JkDependency dependency) {
        return and(JkQualifiedDependency.of(qualifier, dependency));
    }

    /**
     * Returns a copy of this object with a dependency on the specified coordinate appended, with the specified
     * qualifier.
     */
    public JkQualifiedDependencySet and(String qualifier, @JkDepSuggest String moduleDependencyDescriptor) {
        return and(qualifier, JkCoordinateDependency.of(moduleDependencyDescriptor));
    }

    /**
     * Returns a copy of this object without the entries on the specified coordinate dependency.
     */
    public JkQualifiedDependencySet remove(String dep) {
        return remove(JkCoordinateDependency.of(dep));
    }

    /**
     * Returns a copy of this object where the entries on the specified dependency get the specified qualifier.
     */
    public JkQualifiedDependencySet replaceQualifier(JkDependency dependency, String qualifier) {
        List<JkQualifiedDependency> dependencies = entries.stream()
                .map(qDep -> qDep.getDependency().equals(dependency) ? qDep.withQualifier(qualifier) : qDep)
                .collect(Collectors.toList());
        return new JkQualifiedDependencySet(dependencies, globalExclusions, versionProvider);
    }

    /**
     * Same as {@link #replaceQualifier(JkDependency, String)} for a coordinate dependency.
     */
    public JkQualifiedDependencySet replaceQualifier(String dependency, String qualifier) {
        return replaceQualifier(JkCoordinateDependency.of(dependency), qualifier);
    }

    /**
     * Returns a copy of this object holding only the entries having one of the specified qualifiers.
     */
    public JkQualifiedDependencySet withQualifiersOnly(String ... qualifiers) {
        List<JkQualifiedDependency> dependencies = entries.stream()
                .filter(dep -> Arrays.asList(qualifiers).contains(dep.getQualifier()))
                .collect(Collectors.toList());
        return new JkQualifiedDependencySet(dependencies, globalExclusions, versionProvider);
    }

    /**
     * Returns a copy of this object holding only the entries on a {@link JkCoordinateDependency}.
     */
    public JkQualifiedDependencySet withCoordinateDependenciesOnly() {
        List<JkQualifiedDependency> dependencies = entries.stream()
                .filter(qDep -> qDep.getDependency() instanceof JkCoordinateDependency)
                .collect(Collectors.toList());
        return new JkQualifiedDependencySet(dependencies, globalExclusions, versionProvider);
    }

    /**
     * Returns a copy of this object with the specified global exclusions added to the current ones.
     * Global exclusions only apply to transitive dependencies, not to the dependencies declared here.
     */
    public JkQualifiedDependencySet withGlobalExclusions(Set<JkDependencyExclusion> exclusions) {
        Set<JkDependencyExclusion> newExclusions = new HashSet<>(this.globalExclusions);
        newExclusions.addAll(exclusions);
        return new JkQualifiedDependencySet(entries, new LinkedHashSet<>(newExclusions), versionProvider);
    }

    /**
     * Returns a copy of this object with the specified version provider merged into the current one.
     */
    public JkQualifiedDependencySet withVersionProvider(JkVersionProvider versionProvider) {
        return new JkQualifiedDependencySet(entries, globalExclusions, this.versionProvider
            .and(versionProvider));
    }

    /**
     * Returns a copy of this object whose version provider has its BOMs resolved from the specified repositories.
     */
    public JkQualifiedDependencySet withResolvedBoms(JkRepoSet repos) {
        JkVersionProvider resolvedVersionProvider = versionProvider.withResolvedBoms(repos);
        return new JkQualifiedDependencySet(this.entries, globalExclusions, resolvedVersionProvider);
    }

    /**
     * Computes the dependencies to declare in an IDE from the compile, runtime and test dependencies of a project.
     * Each dependency is qualified with a Maven scope: <i>compile</i> if needed for both compiling and running,
     * <i>provided</i> if needed only for compiling, <i>runtime</i> if needed only for running, and <i>test</i>
     * otherwise.
     *
     * @param strategy How to select the version of a module declared with distinct versions.
     */
    public static JkQualifiedDependencySet computeIdeDependencies(
            JkDependencySet allCompileDeps,
            JkDependencySet allRuntimeDeps,
            JkDependencySet allTestDeps,
            JkCoordinate.ConflictStrategy strategy) {
        JkDependencySetMerge prodMerge = allCompileDeps.merge(allRuntimeDeps);
        JkDependencySetMerge testMerge = prodMerge.getResult().merge(allTestDeps);
        List<JkQualifiedDependency> result = new LinkedList<>();
        List<JkDependency> dependencies = testMerge.getResult()
                .normalised(strategy)
                //.assertNoUnspecifiedVersion()
                .getEntries();
        for (JkDependency dependency : dependencies) {
            final String scope;
            if (prodMerge.getResult().getEntries().contains(dependency)) {
                if (prodMerge.getAbsentDependenciesFromRight().contains(dependency)) {
                    scope = PROVIDED_SCOPE;
                } else if (prodMerge.getAbsentDependenciesFromLeft().contains(dependency)) {
                    scope = RUNTIME_SCOPE;
                } else {
                    scope = COMPILE_SCOPE;
                }
            } else {
                scope = TEST_SCOPE;
            }
            JkDependency versionedDependency = testMerge.getResult().getVersionProvider().version(dependency);
            result.add(JkQualifiedDependency.of(scope, versionedDependency));

        }
        return new JkQualifiedDependencySet(result, testMerge.getResult().getGlobalExclusions(),
                testMerge.getResult().getVersionProvider());
    }

    /**
     * Same as {@link #computeIdeDependencies(JkDependencySet, JkDependencySet, JkDependencySet, JkCoordinate.ConflictStrategy)}
     * with the {@link JkCoordinate.ConflictStrategy#FAIL} strategy.
     */
    public static JkQualifiedDependencySet computeIdeDependencies(
            JkDependencySet allCompileDeps,
            JkDependencySet allRuntimeDeps,
            JkDependencySet allTestDeps) {
        return computeIdeDependencies(allCompileDeps, allRuntimeDeps, allTestDeps, JkCoordinate.ConflictStrategy.FAIL);
    }

    /**
     * Computes the dependencies to publish in an Ivy file, from the compile, runtime and test dependencies of a
     * project. Each dependency is qualified with an Ivy configuration mapping. Local project dependencies are
     * replaced with their coordinates, and dependencies needed only for compiling are left out.
     *
     * @throws IllegalStateException if a dependency has no version.
     */
    public static JkQualifiedDependencySet computeIvyPublishDependencies(
            JkDependencySet allCompileDeps,
            JkDependencySet allRuntimeDeps,
            JkDependencySet allTestDeps,
            JkCoordinate.ConflictStrategy strategy) {
        allCompileDeps = allCompileDeps.replaceLocalProjectDependenciesByCoordinates();
        allRuntimeDeps = allRuntimeDeps.replaceLocalProjectDependenciesByCoordinates();
        allTestDeps = allTestDeps.replaceLocalProjectDependenciesByCoordinates();
        JkDependencySetMerge mergeWithProd = allCompileDeps.merge(allRuntimeDeps);
        JkDependencySetMerge mergeWithTest = mergeWithProd.getResult().merge(allTestDeps);
        List<JkQualifiedDependency> result = new LinkedList<>();
        for (JkCoordinateDependency dependency : mergeWithTest.getResult().normalised(strategy)
                .assertNoUnspecifiedVersion().getVersionResolvedCoordinateDependencies()) {
            final String configurationSource;
            String configurationTarget;
            if (allRuntimeDeps.getMatching(dependency) != null) {
                if (allCompileDeps.getMatching(dependency) == null) {
                    configurationSource = RUNTIME_SCOPE;
                    configurationTarget = MASTER_TARGET_CONF + ", " + RUNTIME_TARGET_CONF;
                } else {
                    configurationSource = COMPILE_SCOPE + "," + RUNTIME_SCOPE;
                    configurationTarget = MASTER_TARGET_CONF + ", " + COMPILE_TARGET_CONF + ", " + RUNTIME_TARGET_CONF;
                }
            } else if (allTestDeps.getMatching(dependency) == null) {
                continue;  // compile-only dependency
            } else {
                configurationSource = TEST_SCOPE;
                configurationTarget = MASTER_TARGET_CONF + ", " + COMPILE_TARGET_CONF + ", "
                        + RUNTIME_TARGET_CONF + ", " + TEST_TARGET_CONF;
            }
            if (dependency.getTransitivity() != null) {
                configurationTarget = getIvyTargetConfigurations(dependency.getTransitivity());
            }
            String configuration = configurationSource + " -> " + configurationTarget;
            result.add(JkQualifiedDependency.of(configuration, dependency));
        }
        return new JkQualifiedDependencySet(result, mergeWithTest.getResult().getGlobalExclusions(),
                mergeWithTest.getResult().getVersionProvider());
    }

    /**
     * Returns the Ivy target configurations matching the specified transitivity.
     */
    public static String getIvyTargetConfigurations(JkTransitivity transitivity) {
        return TRANSITIVITY_TARGET_CONF_MAP.get(transitivity);
    }

    /**
     * Returns the dependencies having one of the specified qualifiers.
     */
    public List<JkDependency> getDependenciesHavingQualifier(String ... qualifiers) {
        List<String> list = Arrays.asList(qualifiers);
        return entries.stream()
                .filter(qDep -> list.contains(qDep.getQualifier()))
                .map(JkQualifiedDependency::getDependency)
                .collect(Collectors.toList());
    }

    /**
     * Throws an <code>IllegalStateException</code> if a module dependency has no version, neither declared nor
     * provided by the version provider. Returns this object otherwise.
     */
    public JkQualifiedDependencySet assertNoUnspecifiedVersion() {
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
    public JkQualifiedDependencySet toResolvedModuleVersions() {
        List<JkQualifiedDependency> dependencies = entries.stream()
                .map(qDep -> {
                    if (qDep.getDependency() instanceof JkCoordinateDependency) {
                        JkCoordinateDependency coordinateDependency = (JkCoordinateDependency) qDep.getDependency();
                        JkVersion providedVersion = this.versionProvider
                                .getVersionOfOrUnspecified(coordinateDependency.getCoordinate().getModuleId());
                        if (coordinateDependency.getCoordinate().getVersion().isUnspecified()
                                && !providedVersion.isUnspecified()) {
                            return JkQualifiedDependency.of(qDep.getQualifier(),
                                    coordinateDependency.withVersion(providedVersion));
                        }
                    }
                    return qDep;
                })
                .collect(Collectors.toList());
        return new JkQualifiedDependencySet(dependencies, this.globalExclusions, this.versionProvider);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;

        JkQualifiedDependencySet that = (JkQualifiedDependencySet) o;

        if (!entries.equals(that.entries)) return false;
        if (!globalExclusions.equals(that.globalExclusions)) return false;
        return versionProvider.equals(that.versionProvider);
    }

    @Override
    public int hashCode() {
        int result = entries.hashCode();
        result = 31 * result + globalExclusions.hashCode();
        result = 31 * result + versionProvider.hashCode();
        return result;
    }

    @Override
    public String toString() {
        return "JkQualifiedDependencySet{" +
                "entries=" + entries +
                ", globalExclusions=" + globalExclusions +
                ", versionProvider=" + versionProvider +
                '}';
    }

    /**
     * Returns a multi-line description of the dependencies, exclusions and version provider, with each line prefixed
     * by the specified margin.
     */
    public String toStringMultiline(String margin) {
        StringBuilder sb = new StringBuilder();
        sb.append(margin).append("Coordinates     :\n");
        entries.forEach(dep -> sb.append(margin + "  " + dep + "\n"));
        sb.append(margin).append("Exclusions      :\n");
        globalExclusions.forEach(exclusion -> sb.append(margin + "  " + exclusion + "\n"));
        sb.append(margin).append("Version Provider:\n");
        versionProvider.toMap().entrySet()
                .forEach(entry -> sb.append(margin + "  " + entry.getKey() + " : " + entry.getValue() + "\n"));
        if (sb.charAt(sb.length() -1)  == '\n') {
            sb.deleteCharAt(sb.length() -1);
        }
        return sb.toString();
    }

    /**
     * Returns a hash of this object, Base64-encoded with '/' replaced by '-', to be used in a file name.
     * It is a SHA-256 digest of the content of the entries, exclusions and version provider: two sets resolving
     * differently get different hashes. Despite its name, this method does not use MD5.
     */
    public String md5() {
        try {
            final MessageDigest digest = MessageDigest.getInstance("SHA-256");
            update(digest, this.entries.size());
            this.entries.forEach(qualifiedDependency -> {
                update(digest, qualifiedDependency.getQualifier());
                updateWithDependency(digest, qualifiedDependency.getDependency());
            });
            updateWithExclusionsAndVersions(digest, this.globalExclusions, this.versionProvider);
            return Base64.getEncoder().encodeToString(digest.digest()).replace('/', '-');
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void updateWithDependency(MessageDigest digest, JkDependency dependency) {
        update(digest, dependency.getClass().getName());
        update(digest, dependency.getIdeProjectDir());
        if (dependency instanceof JkCoordinateDependency coordinateDependency) {
            update(digest, coordinateDependency.getCoordinate());
            update(digest, coordinateDependency.getTransitivity());
            update(digest, coordinateDependency.getExclusions().size());
            coordinateDependency.getExclusions().forEach(exclusion -> update(digest, exclusion));
        } else if (dependency instanceof JkComputedDependency computedDependency) {

            // The 'files' field, as getFiles() runs the computation
            List<Path> files = new LinkedList<>();
            computedDependency.files.forEach(files::add);
            update(digest, files);
            if (dependency instanceof JkLocalProjectDependency localProjectDependency) {
                update(digest, localProjectDependency.getTransitivity());
                JkDependencySet exported = localProjectDependency.getExportedDependencies();
                update(digest, exported.getEntries().size());
                exported.getEntries().forEach(exportedDependency -> updateWithDependency(digest, exportedDependency));
                updateWithExclusionsAndVersions(digest, exported.getGlobalExclusions(), exported.getVersionProvider());
            }
        } else if (dependency instanceof JkFileSystemDependency fileSystemDependency) {
            update(digest, fileSystemDependency.getFiles());
        } else {
            update(digest, dependency);
        }
    }

    private static void updateWithExclusionsAndVersions(MessageDigest digest,
                                                        Collection<JkDependencyExclusion> exclusions,
                                                        JkVersionProvider versionProvider) {
        update(digest, exclusions.size());
        exclusions.forEach(exclusion -> update(digest, exclusion));
        update(digest, versionProvider);
    }

    private static void update(MessageDigest digest, Object value) {
        digest.update(String.valueOf(value).getBytes(StandardCharsets.UTF_8));
        digest.update((byte) 0);
    }
}
