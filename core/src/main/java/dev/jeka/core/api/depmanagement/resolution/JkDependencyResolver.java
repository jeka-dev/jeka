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

package dev.jeka.core.api.depmanagement.resolution;

import dev.jeka.core.api.depmanagement.*;
import dev.jeka.core.api.file.JkPathFile;
import dev.jeka.core.api.file.JkPathSequence;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.system.JkAnsi;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.utils.JkUtilsAssert;
import dev.jeka.core.api.utils.JkUtilsPath;
import dev.jeka.core.api.utils.JkUtilsString;
import dev.jeka.core.tool.JkConstants;

import java.lang.ref.SoftReference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.function.UnaryOperator;

import static dev.jeka.core.api.utils.JkUtilsString.pluralize;

/**
 * Class to resolve dependencies to files or dependency tree. Resolution is made upon binary repositories.<p>
 *
 * This cache results at 2 levels
 * <ul>
 *     <li>In Memory: stores the complete result tree in memory to not compute twice the same dependencies in a run.</li>
 *     <li>On Filesystem: stores the path sequence result on file system and persist to one run to another.</li>
 * </ul>
 *
 * @author Jerome Angibaud
 */
public final class JkDependencyResolver  {

    public final JkResolutionParameters parameters;

    // Not necessary but may help Ivy to do some caching ???
    private JkCoordinate moduleHolder;

    private JkRepoSet repos = JkRepoSet.of();

    private final Map<JkQualifiedDependencySet, SoftReference<JkResolveResult>> cachedResults = new HashMap<>();

    private boolean useInMemoryCache;

    private boolean useFileSystemCache;

    private Path fileSystemCacheDir = Paths.get(JkConstants.JEKA_WORK_PATH).resolve("dep-cache");


    private JkDependencyResolver() {
        parameters = JkResolutionParameters.of();
    }

    /**
     * Creates an empty (without repo) dependency resolver fetching module dependencies.
     */
    public static JkDependencyResolver of() {
        return new JkDependencyResolver();
    }

    /**
     * Creates a JkDependencyResolver using the specified JkRepoSet.
     */
    public static JkDependencyResolver of(JkRepoSet repos) {
        return of().setRepos(repos);
    }

    /**
     * Creates a JkDependencyResolver using the specified JkRepo.
     */
    public static JkDependencyResolver of(JkRepo repo) {
        return of().setRepos(repo.toSet());
    }

    /**
     * Returns the repositories the resolution is made on.
     */
    public JkRepoSet getRepos() {
        return this.repos;
    }

    /**
     * Sets the repositories for the dependency resolver.
     */
    public JkDependencyResolver  setRepos(JkRepoSet repos) {
        JkUtilsAssert.argument(repos != null, "repos cannot be null");
        this.repos = repos;
        this.cachedResults.clear();
        return this;
    }

    /**
     * Adds the given repositories to the dependency resolver.
     */
    public JkDependencyResolver  addRepos(JkRepoSet repos) {
        return setRepos(this.repos.and(repos));
    }

    /**
     * Adds the given repositories to the dependency resolver.
     */
    public JkDependencyResolver  addRepos(JkRepo... repos) {
        return addRepos(JkRepoSet.of(Arrays.asList(repos)));
    }

    /**
     * Sets whether to use an in-memory cache for dependency resolution.
     */
    public JkDependencyResolver setUseInMemoryCache(boolean useInMemoryCache) {
        this.useInMemoryCache = useInMemoryCache;
        return this;
    }

    /**
     * Sets whether to use a file system cache for this dependency resolver.
     */
    public JkDependencyResolver setUseFileSystemCache(boolean useFileSystemCache) {
        this.useFileSystemCache = useFileSystemCache;
        return this;
    }

    /**
     * Sets the file system cache directory for this dependency resolver.
     */
    public JkDependencyResolver setFileSystemCacheDir(Path cacheDir) {
        this.fileSystemCacheDir = cacheDir;
        return this;
    }

    /**
     * Returns whether the in-memory cache is used.se.
     */
    public boolean isUseInMemoryCache() {
        return this.useInMemoryCache;
    }

    /**
     * Returns a boolean indicating whether the file system cache is used by the dependency resolver.
     */
    public boolean isUseFileSystemCache() {
        return useFileSystemCache;
    }

    /**
     * Removes all cached results and deletes the contents of the file system cache directory, if it exists.
     */
    public JkDependencyResolver cleanCache() {
        this.cachedResults.clear();
        if (Files.exists(fileSystemCacheDir)) {
            JkPathTree.of(fileSystemCacheDir).deleteContent();
        }
        return this;
    }

    /**
     * Returns the default resolution parameters for this dependency resolver.
     */
    public JkResolutionParameters getDefaultParams() {
        return this.parameters;
    }



    /**
     * The underlying dependency manager can cache the resolution on file system
     * for faster result. To make this caching possible, you must set the
     * module+version for which the resolution is made. This is only relevant
     * for of dependencies and have no effect for of dependencies.
     */
    public JkDependencyResolver setModuleHolder(JkCoordinate versionedModule) {
        this.moduleHolder = versionedModule;
        return this;
    }

    /**
     * Resolves the specified JkCoordinateDependency by calling the resolve method with it,
     * using the default resolution parameters of this dependency resolver.
     */
    public JkResolveResult resolve(JkCoordinateDependency coordinateDependency) {
        return resolve(coordinateDependency, parameters);
    }

    /**
     * Resolves the specified dependency by converting it
     * to JkCoordinateDependency and calling the resolve method with it.
     */
    public JkResolveResult resolve(@JkDepSuggest String coordinate) {
        return resolve(JkCoordinateDependency.of(coordinate));
    }

    /**
     * Resolves the specified coordinate dependency using the given resolution parameters.
     * @param purpose Label for logging.
     */
    public JkResolveResult resolve(String purpose,
                                   JkCoordinateDependency coordinateDependency,
                                   JkResolutionParameters params) {
        return resolve(purpose, JkDependencySet.of(coordinateDependency), params);
    }

    /**
     * Resolves the specified coordinate dependency using the given resolution parameters.
     */
    public JkResolveResult resolve(JkCoordinateDependency coordinateDependency, JkResolutionParameters params) {
        return resolve(null, coordinateDependency, params);
    }

    /**
     * Resolves the specified dependencies and returns the resolve result with default params.
     *
     * @param purpose Label for logging.
     */
    public JkResolveResult resolve(String purpose, JkDependencySet dependencies) {
        return resolve(purpose, dependencies, parameters);
    }

    /**
     * Resolves the specified dependencies and returns the resolve result with default params.
     */
    public JkResolveResult resolve(JkDependencySet dependencies) {
        return resolve(null, dependencies, parameters);
    }

    /**
     * Resolves the specified dependencies and returns the resolve result with default params.
     *
     * @param purpose Label for logging
     */
    public JkResolveResult resolve(String purpose, JkDependencySet dependencies, JkResolutionParameters params) {
        JkDependencySet normalizedDeps = dependencies.normalised(JkCoordinate.ConflictStrategy.FAIL);
        JkDependencySet mergedDeps = normalizedDeps.mergeLocalProjectExportedDependencies();
        return resolve(purpose, JkQualifiedDependencySet.of(mergedDeps), params);
    }

    /**
     * Resolves the specified dependencies with specified resolution params.
     */
    public JkResolveResult resolve(JkDependencySet dependencies, JkResolutionParameters params) {
        return resolve(null, JkQualifiedDependencySet.of(dependencies), params);
    }

    /**
     * Resolves the specified qualified dependencies. The qualification stands for dependency 'scope' or 'configuration'.
     *
     * @param qualifiedDependencies the dependencies to resolve
     * @return a result consisting in a dependency tree for modules and a set of files for non-module.
     */
    public JkResolveResult resolve(
            JkQualifiedDependencySet qualifiedDependencies,
            JkResolutionParameters params) {
        return resolve(null, qualifiedDependencies, params);
    }


    private JkResolveResult resolve(String purpose, JkQualifiedDependencySet qualifiedDependencies, JkResolutionParameters params) {
        if (qualifiedDependencies.getEntries().isEmpty()) {
            return JkResolveResult.ofRoot(moduleHolder);
        }
        JkResolveResult resolveResult = cachedResult(qualifiedDependencies);
        if (resolveResult == null) {
            String msgSuffix = JkUtilsString.isBlank(purpose) ? "" : " for " + purpose;
            JkLog.info("Resolving dependencies%s...", msgSuffix);
            resolveResult = doResolve(qualifiedDependencies, params);

            // Erase the last line
            JkAnsi.moveCursorUp(1);
            JkAnsi.eraseAllLine();

            // Cached under the requested dependencies, the key read above, and before customization
            if (useInMemoryCache) {
                this.cachedResults.put(qualifiedDependencies, new SoftReference<>(resolveResult));
            }
        }

        // Customize resolution according customizers
        for (UnaryOperator<JkResolveResult> customizer : params.getResolveResultCustomizers()) {
            resolveResult = customizer.apply(resolveResult);
        }
        return resolveResult;
    }

    private JkResolveResult cachedResult(JkQualifiedDependencySet qualifiedDependencies) {
        if (!useInMemoryCache) {
            return null;
        }
        SoftReference<JkResolveResult> reference = cachedResults.get(qualifiedDependencies);
        return reference == null ? null : reference.get();
    }

    private JkResolveResult doResolve(JkQualifiedDependencySet qualifiedDependencies, JkResolutionParameters params) {

        // Resolve dependency versions against BOMs and version provider
        JkQualifiedDependencySet bomResolvedDependencies = replacePomDependencyByVersionProvider(qualifiedDependencies);

        // Translate dependencies to qualified-dependencies
        JkQualifiedDependencySet moduleQualifiedDependencies = bomResolvedDependencies
                .withCoordinateDependenciesOnly()
                .withResolvedBoms(effectiveRepos())
                //.assertNoUnspecifiedVersion()
                .toResolvedModuleVersions();

        if (params.isFailOnDependencyResolutionError()) {
            moduleQualifiedDependencies.assertNoUnspecifiedVersion();
        }

        // Warn if no dependency is present
        boolean hasModule = !moduleQualifiedDependencies.getDependencies().isEmpty();
        if (effectiveRepos().getRepos().isEmpty() && hasModule) {
            JkLog.warn("You are trying to resolve dependencies on zero repository. Won't be possible to resolve modules.");
        }

        // // Log dependency resolution details in a clear and concise way
        JkLog.verboseStartTask("resolve-dependencies");
        int dependencyCount = bomResolvedDependencies.getDependencies().size();
        if (dependencyCount == 1) {
            JkLog.verbose("Unique dependency %s to resolve.", bomResolvedDependencies.getDependencies().getFirst());
        } else {
            JkLog.verbose("%s dependencies to resolve:", dependencyCount);
            bomResolvedDependencies.toResolvedModuleVersions().getEntries().forEach(
                    dependency -> JkLog.verbose("   %s", dependency));;
        }

        // Actually resolve dependencies
        JkInternalDependencyResolver internalDepResolver = JkInternalDependencyResolver.of(effectiveRepos());
        JkResolveResult resolveResult;
        if (hasModule) {
            JkUtilsAssert.state(!effectiveRepos().getRepos().isEmpty(), "Cannot resolve module dependency cause no " +
                    "repos has defined on resolver " + this);
            resolveResult = internalDepResolver.resolve(moduleHolder, moduleQualifiedDependencies, params);
        } else {
            resolveResult = JkResolveResult.ofRoot(moduleHolder);
        }
        final JkResolvedDependencyNode mergedNode = resolveResult.getDependencyTree().mergeNonModules(
                bomResolvedDependencies.getEntries());
        resolveResult = JkResolveResult.of(mergedNode, resolveResult.getErrorReport());

        // Logs result readably
        if (JkLog.isVerbose()) {
            int moduleCount = resolveResult.getInvolvedCoordinates().size();
            int fileCount = resolveResult.getFiles().toList().size();
            JkLog.verbose("->  Resolved to %s, resulting in %s.",
                    pluralize(moduleCount, "coordinate"),
                    pluralize(fileCount, "file"));

            if (JkLog.isDebug()) {
                resolveResult.getFiles().forEach(path -> JkLog.debug("  " + path.toString()));
            }
        }

        // Handle resolution errors
        JkResolveResult.JkErrorReport report = resolveResult.getErrorReport();
        if (report.hasErrors()) {
            if (params.isFailOnDependencyResolutionError()) {
                String msg = report + " \nRepositories = " + effectiveRepos();
                throw new IllegalStateException(msg);
            }
            JkLog.warn(report.toString());
        }
        JkLog.verboseEndTask();
        return resolveResult;
    }

    /**
     * Resolves the specified qualified dependencies and returns a sequence of resolved files.
     * <p>
     * This method can leverage of direct resolution caching, while <code>resolve</code> methods can not.
     */
    public List<Path> resolveFiles(
            String purpose,
            JkQualifiedDependencySet qualifiedDependencies,
            JkResolutionParameters params) {

        // If there's some resolution customizer, we cannot cache resolution.
        if (!useFileSystemCache || !params.getResolveResultCustomizers().isEmpty()) {
            return resolve(purpose, qualifiedDependencies, params).getFiles().toList();
        }

        Path cacheFile = this.fileSystemCacheDir.resolve(qualifiedDependencies.md5() + ".txt");
        if (Files.exists(cacheFile)) {
            if (JkLog.isDebug()) {
                JkLog.debug("Resolving Dependencies:%n%s", qualifiedDependencies.toStringMultiline("  "));
                JkLog.debug("Found cached resolve-classpath file %s", cacheFile);
            }
            JkPathSequence cachedPathSequence =
                    JkPathSequence.ofPathString(JkPathFile.of(cacheFile).readAsString());
            String cachedCpMsg = cachedPathSequence.toList().isEmpty() ? "[empty]" :
                    "\n" + cachedPathSequence.toPathMultiLine("  ");
            JkLog.debug("Cached resolved classpath :%s", cachedCpMsg);
            List<Path> missingEntries = cachedPathSequence.getNonExistingFiles();
            if (missingEntries.isEmpty()) {
                return cachedPathSequence.toList();
            } else {
                JkLog.debug(450, "Cached resolved-classpath %s has non existing entries %s on local file system" +
                        ": need resolving.", cacheFile, missingEntries);
            }
        } else {
            JkLog.debug(150, "Cached resolved-classpath %s not found : need resolving %s", cacheFile,
                    qualifiedDependencies);
        }
        JkPathSequence result = this.resolve(purpose, qualifiedDependencies, params).getFiles();
        JkLog.debug("Creating resolved-classpath %s for storing dep resolution.", cacheFile);
        JkUtilsPath.createFileSafely(cacheFile);  // On Jeka-ide JkPathFile.createifNotExist throw a "file already exist exception"
        JkPathFile.of(cacheFile).write(result.toPath().replace('\\', '/'));
        return result.toList();
    }

    /**
     * Resolves the specified qualified dependencies and returns a sequence of resolved files.
     * <p>
     * This method can leverage of direct resolution caching, while <code>resolve</code> methods can not.
     */
    public List<Path> resolveFiles(
            String purpose,
            JkDependencySet dependencies,
            JkResolutionParameters params) {
        if (dependencies.getEntries().isEmpty()) {
            return Collections.emptyList();
        }
        return resolveFiles(purpose, JkQualifiedDependencySet.of(
                dependencies.normalised(JkCoordinate.ConflictStrategy.FAIL)
                        .mergeLocalProjectExportedDependencies()), params);
    }

    public List<Path> resolveFiles(
            JkDependencySet dependencies,
            JkResolutionParameters params) {
        return resolveFiles(null, dependencies, params);
    }

    /**
     * Resolves the specified dependencies and returns a sequence of resolved files.
     */
    public List<Path> resolveFiles(String purpose, JkDependencySet dependencies) {
        return resolveFiles(purpose, dependencies, this.parameters);
    }

    /**
     * Resolves the specified dependencies and returns a sequence of resolved files.
     */
    public List<Path> resolveFiles(JkDependencySet dependencies) {
        return resolveFiles(dependencies, this.parameters);
    }

    /**
     * Resolves the specified coordinate and returns a sequence of resolved files.
     */
    public List<Path> resolveFiles(String coordinate) {
        return resolveFiles(JkDependencySet.of(coordinate), this.parameters);
    }

    /**
     * Returns an alphabetical sorted list of groupId present in these repositories
     */
    public List<String> searchGroups() {
        return JkInternalDependencyResolver.of(effectiveRepos()).searchGroups();
    }

    /**
     * Searches for dependencies based on the specified criteria.
     */
    public List<String> search(String groupCriteria, String moduleNameCriteria, String versionCriteria) {
        return JkInternalDependencyResolver.of(effectiveRepos()).search(groupCriteria, moduleNameCriteria, versionCriteria);
    }

    @Override
    public String toString() {
        if (repos == null) {
            return "No repo resolver";
        }
        return repos.toString();
    }

    private JkRepoSet effectiveRepos() {
        return repos.and(JkRepo.ofLocal().toReadonly());
    }

    private JkQualifiedDependencySet replacePomDependencyByVersionProvider(JkQualifiedDependencySet dependencySet) {
        List<JkQualifiedDependency> dependencies = dependencySet.getEntries();
        JkQualifiedDependencySet result = dependencySet;
        for (JkQualifiedDependency qualifiedDependency : dependencies) {
            JkDependency dependency = qualifiedDependency.getDependency();
            if (dependency instanceof JkCoordinateDependency coordinateDependency) {
                JkCoordinate coordinate = coordinateDependency.getCoordinate();
                JkCoordinate.JkArtifactSpecification spec = coordinate.getArtifactSpecification();

                // This is a dependency on a pom, meaning that we are supposed to use this as a BOM
                // Therefore, we transform the dependency to such an entry in version provider
                if (spec.getClassifier() == null && "pom".equals(spec.getType())) {
                    JkVersionProvider versionProvider = result.getVersionProvider().andBom(coordinate);
                    result = result.withVersionProvider(versionProvider);
                    result = result.remove(qualifiedDependency);
                }
            }
        }
        JkVersionProvider versionProvider = result.getVersionProvider();
        return result.withVersionProvider(versionProvider.withResolvedBoms(this.repos));
    }

}
