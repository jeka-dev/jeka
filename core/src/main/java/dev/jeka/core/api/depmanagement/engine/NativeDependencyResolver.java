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

package dev.jeka.core.api.depmanagement.engine;

import dev.jeka.core.api.depmanagement.JkCoordinate;
import dev.jeka.core.api.depmanagement.JkModuleId;
import dev.jeka.core.api.depmanagement.JkQualifiedDependencySet;
import dev.jeka.core.api.depmanagement.JkRepoSet;
import dev.jeka.core.api.depmanagement.resolution.JkInternalDependencyResolver;
import dev.jeka.core.api.depmanagement.resolution.JkResolutionParameters;
import dev.jeka.core.api.depmanagement.resolution.JkResolveResult;
import dev.jeka.core.api.system.JkLog;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Dependency resolver relying on the JDK only. It resolves as Maven does, except for version conflicts, which
 * are resolved according to the conflict resolver of the resolution parameters.
 */
final class NativeDependencyResolver implements JkInternalDependencyResolver {

    private final RepoClient repoClient;

    private final PomLoader pomLoader;

    private NativeDependencyResolver(JkRepoSet repos, Path cacheDir) {
        this.repoClient = new RepoClient(repos, cacheDir);
        this.pomLoader = new PomLoader(repoClient);
    }

    static NativeDependencyResolver of(JkRepoSet repos) {
        return new NativeDependencyResolver(repos, RepoClient.defaultCacheDir());
    }

    static NativeDependencyResolver of(JkRepoSet repos, Path cacheDir) {
        return new NativeDependencyResolver(repos, cacheDir);
    }

    @Override
    public JkResolveResult resolve(JkCoordinate coordinate, JkQualifiedDependencySet deps,
                                   JkResolutionParameters parameters) {
        JkResolutionParameters.JkConflictResolver conflictResolver = parameters == null ? null
                : parameters.getConflictResolver();
        List<String> kotlinPlatforms = parameters == null ? List.of(JkResolutionParameters.KOTLIN_PLATFORM_JVM)
                : parameters.getKotlinPlatforms();
        List<String> preferredPackagings = parameters == null ? List.of() : parameters.getPreferredPackagings();
        return resolve(coordinate, deps, conflictResolver, false, kotlinPlatforms, preferredPackagings);
    }

    /**
     * Resolves the conflicts as Maven does (the nearest version wins), whatever the conflict resolver.
     * The public API cannot select this: it is used to compare resolved trees with Maven ones.
     */
    JkResolveResult resolveAsMaven(JkCoordinate coordinate, JkQualifiedDependencySet deps) {
        return resolve(coordinate, deps, null, true, List.of(JkResolutionParameters.KOTLIN_PLATFORM_JVM), List.of());
    }

    private JkResolveResult resolve(JkCoordinate coordinate, JkQualifiedDependencySet deps,
                                    JkResolutionParameters.JkConflictResolver conflictResolver,
                                    boolean nearestWins, List<String> kotlinPlatforms,
                                    List<String> preferredPackagings) {
        long start = System.nanoTime();
        JkResolveResult result = new GraphBuilder(repoClient, pomLoader, deps, conflictResolver, nearestWins,
                kotlinPlatforms, preferredPackagings).resolve(coordinate, deps);
        JkLog.verbose("Native engine resolved dependencies in %s ms.", (System.nanoTime() - start) / 1_000_000);
        return result;
    }

    @Override
    public File get(JkCoordinate coordinate) {
        JkCoordinate.JkArtifactSpecification spec = coordinate.getArtifactSpecification();
        String[] extensionAndClassifier = ArtifactTypes.extensionAndClassifier(spec.getType(), spec.getClassifier());
        String version = coordinate.getVersion().getValue();
        VersionConstraint constraint = VersionConstraint.parse(version);
        JkModuleId moduleId = coordinate.getModuleId();
        if (constraint.isDynamic()) {
            Optional<String> selected = constraint.select(
                    repoClient.listVersions(moduleId.getGroup(), moduleId.getName()));
            if (selected.isEmpty()) {
                return null;
            }
            version = selected.get();
        }
        ArtifactRef ref = new ArtifactRef(moduleId.getGroup(), moduleId.getName(), version,
                extensionAndClassifier[1], extensionAndClassifier[0]);
        RepoClient.Fetch fetch = repoClient.fetch(ref);
        if (!fetch.found()) {
            JkLog.verbose("%s not found. Tried:\n%s", ref, fetch.failureReport());
            return null;
        }
        return fetch.file().toFile();
    }

    @Override
    public List<String> searchGroups() {
        JkLog.warn("Native dependency engine cannot list groups of Maven repositories.");
        return List.of();
    }

    @Override
    public List<String> searchModules(String groupId) {
        JkLog.warn("Native dependency engine cannot list modules of Maven repositories.");
        return List.of();
    }

    @Override
    public List<String> searchVersions(JkModuleId moduleId) {
        return repoClient.listVersions(moduleId.getGroup(), moduleId.getName()).stream()
                .sorted(dev.jeka.core.api.depmanagement.JkVersion.VERSION_COMPARATOR)
                .toList();
    }

    @Override
    public List<String> search(String groupCriteria, String moduleNameCriteria, String versionCriteria) {
        if (groupCriteria == null || moduleNameCriteria == null || groupCriteria.contains("*")
                || moduleNameCriteria.contains("*")) {
            JkLog.warn("Native dependency engine can only search versions of a fully specified module.");
            return List.of();
        }
        String versionRegex = versionCriteria == null ? ".*"
                : versionCriteria.replace(".", "\\.").replace("*", ".*");
        List<String> result = new ArrayList<>();
        for (String version : searchVersions(JkModuleId.of(groupCriteria, moduleNameCriteria))) {
            if (version.matches(versionRegex)) {
                result.add(groupCriteria + ":" + moduleNameCriteria + ":" + version);
            }
        }
        return result;
    }

}
