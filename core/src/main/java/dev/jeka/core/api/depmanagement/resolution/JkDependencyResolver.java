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

import dev.jeka.core.internal.depmanagement.engine.DependencyResolver;
import dev.jeka.core.api.depmanagement.*;
import dev.jeka.core.api.file.JkPathFile;
import dev.jeka.core.api.file.JkPathSequence;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.system.JkAnsi;
import dev.jeka.core.api.system.JkInfo;
import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.system.JkProperties;
import dev.jeka.core.internal.utils.AssertUtils;
import dev.jeka.core.internal.utils.PathUtils;
import dev.jeka.core.internal.utils.StringUtils;
import dev.jeka.core.internal.utils.SystemUtils;

import java.lang.ref.SoftReference;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.function.UnaryOperator;

import static dev.jeka.core.internal.utils.StringUtils.pluralize;

/**
 * Resolves dependencies to files or to a dependency tree, from binary repositories. The local repository
 * (see {@link JkRepo#ofLocal()}) is always looked up, after the configured ones.<p>
 *
 * Results can be cached at 2 levels, both disabled by default:
 * <ul>
 *     <li>In memory: stores the complete result tree, so the same dependencies are not resolved twice in a run with
 *     the same parameters.</li>
 *     <li>On the file system: stores the resolved files, so they persist from one run to another
 *     (only for the <code>resolveFiles</code> methods).</li>
 * </ul>
 *
 * @author Jerome Angibaud
 * <p>
 * Mutable: a build-structure object, configured in place with its <code>set…</code> and <code>add…</code> methods,
 * which return this object (see {@linkplain dev.jeka.core.api the rule of the API}).
 */
public final class JkDependencyResolver  {

    /**
     * The default resolution parameters, used when none is specified.
     */
    public final JkResolutionParameters parameters;

    // Not necessary, but may help the dependency engine to cache resolutions
    private JkCoordinate moduleHolder;

    private JkRepoSet repos = JkRepoSet.of();

    private final Map<CacheKey, SoftReference<JkResolveResult>> cachedResults = new HashMap<>();

    private boolean useInMemoryCache;

    private boolean useFileSystemCache;

    private Path fileSystemCacheDir = Paths.get(JkLocator.JEKA_WORK_PATH).resolve("dep-cache");


    private JkDependencyResolver() {
        parameters = JkResolutionParameters.of();
    }

    /**
     * Creates a dependency resolver with no repository.
     */
    public static JkDependencyResolver of() {
        return new JkDependencyResolver();
    }

    /**
     * Creates a dependency resolver on the specified repositories.
     */
    public static JkDependencyResolver of(JkRepoSet repos) {
        return of().setRepos(repos);
    }

    /**
     * Creates a dependency resolver on the specified repository.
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
     * Sets the repositories the resolution is made on, and clears the in-memory cache.
     */
    public JkDependencyResolver  setRepos(JkRepoSet repos) {
        AssertUtils.argument(repos != null, "repos cannot be null");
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
     * Sets whether to cache resolution results in memory. <code>false</code> by default.
     */
    public JkDependencyResolver setUseInMemoryCache(boolean useInMemoryCache) {
        this.useInMemoryCache = useInMemoryCache;
        return this;
    }

    /**
     * Sets whether to cache resolved files on the file system, for the <code>resolveFiles</code> methods.
     * <code>false</code> by default.
     */
    public JkDependencyResolver setUseFileSystemCache(boolean useFileSystemCache) {
        this.useFileSystemCache = useFileSystemCache;
        return this;
    }

    /**
     * Sets the directory of the file system cache. It defaults to <i>.jeka-work/dep-cache</i>.
     */
    public JkDependencyResolver setFileSystemCacheDir(Path cacheDir) {
        this.fileSystemCacheDir = cacheDir;
        return this;
    }

    /**
     * Returns <code>true</code> if resolution results are cached in memory.
     */
    public boolean isUseInMemoryCache() {
        return this.useInMemoryCache;
    }

    /**
     * Returns <code>true</code> if resolved files are cached on the file system.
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
     * Returns the default resolution parameters of this dependency resolver.
     */
    public JkResolutionParameters getDefaultParams() {
        return this.parameters;
    }



    /**
     * Sets the module and version the resolution is made for. It is the root of the resolved dependency tree,
     * and the underlying dependency engine may use it to cache the resolution. Clears the in-memory cache.
     */
    public JkDependencyResolver setModuleHolder(JkCoordinate versionedModule) {
        this.moduleHolder = versionedModule;
        this.cachedResults.clear();
        return this;
    }

    /**
     * Resolves the specified coordinate dependency, using the default resolution parameters.
     */
    public JkResolveResult resolve(JkCoordinateDependency coordinateDependency) {
        return resolve(coordinateDependency, parameters);
    }

    /**
     * Resolves the dependency on the specified coordinate, using the default resolution parameters.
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
     * Resolves the specified dependencies, using the default resolution parameters.
     *
     * @param purpose Label for logging.
     */
    public JkResolveResult resolve(String purpose, JkDependencySet dependencies) {
        return resolve(purpose, dependencies, parameters);
    }

    /**
     * Resolves the specified dependencies, using the default resolution parameters.
     */
    public JkResolveResult resolve(JkDependencySet dependencies) {
        return resolve(null, dependencies, parameters);
    }

    /**
     * Resolves the specified dependencies with the specified resolution parameters. The dependencies exported
     * by local project dependencies are resolved too.
     *
     * @param purpose Label for logging.
     * @throws IllegalStateException if a module is declared with distinct versions.
     */
    public JkResolveResult resolve(String purpose, JkDependencySet dependencies, JkResolutionParameters params) {
        JkDependencySet normalizedDeps = dependencies.normalized(JkCoordinate.ConflictStrategy.FAIL);
        JkDependencySet mergedDeps = normalizedDeps.mergeLocalProjectExportedDependencies();
        return resolve(purpose, JkQualifiedDependencySet.of(mergedDeps), params);
    }

    /**
     * Resolves the specified dependencies with the specified resolution parameters.
     */
    public JkResolveResult resolve(JkDependencySet dependencies, JkResolutionParameters params) {
        return resolve(null, JkQualifiedDependencySet.of(dependencies), params);
    }

    /**
     * Resolves the specified qualified dependencies. The qualifier stands for the dependency 'scope' or
     * 'configuration'.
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
        CacheKey cacheKey = new CacheKey(qualifiedDependencies, resolutionSettings(params));
        JkResolveResult resolveResult = cachedResult(cacheKey);
        if (resolveResult == null) {
            String msgSuffix = StringUtils.isBlank(purpose) ? "" : " for " + purpose;
            // On a terminal, the line is erased once done. Elsewhere, as in a file or for an AI agent, nothing can be
            // erased: it would stay, once per resolution.
            boolean erasable = SystemUtils.CONSOLE != null;
            if (erasable) {
                JkLog.info("Resolving dependencies%s...", msgSuffix);
            } else {
                JkLog.verbose("Resolving dependencies%s...", msgSuffix);
            }
            resolveResult = doResolve(qualifiedDependencies, params);
            if (erasable) {
                System.out.print(JkAnsi.of().cursorUp(1));
                System.out.print(JkAnsi.of().eraseLine(JkAnsi.EraseKind.ALL));
            }

            // Cached under the requested dependencies and parameters, the key read above, and before customization
            if (useInMemoryCache) {
                this.cachedResults.put(cacheKey, new SoftReference<>(resolveResult));
            }
        }

        // Customize resolution according customizers
        for (UnaryOperator<JkResolveResult> customizer : params.getResolveResultCustomizers()) {
            resolveResult = customizer.apply(resolveResult);
        }
        return resolveResult;
    }

    private JkResolveResult cachedResult(CacheKey cacheKey) {
        if (!useInMemoryCache) {
            return null;
        }
        SoftReference<JkResolveResult> reference = cachedResults.get(cacheKey);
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
                    dependency -> JkLog.verbose("   %s", dependency));
        }

        // Actually resolve dependencies
        DependencyResolver internalDepResolver = DependencyResolver.of(effectiveRepos());
        JkResolveResult resolveResult;
        if (hasModule) {
            AssertUtils.state(!effectiveRepos().getRepos().isEmpty(), "%s", "Cannot resolve module dependency cause no " +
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
     * Resolves the specified qualified dependencies and returns the resolved files.
     * <p>
     * Unlike the <code>resolve</code> methods, this method can use the file system cache. It is not used when
     * the parameters have result customizers.
     *
     * @param purpose Label for logging.
     */
    public List<Path> resolveFiles(
            String purpose,
            JkQualifiedDependencySet qualifiedDependencies,
            JkResolutionParameters params) {

        // The files customized are cached only if the customizers declare it possible
        if (!useFileSystemCache
                || (!params.getResolveResultCustomizers().isEmpty() && !params.isCustomizedFilesCacheable())) {
            return resolve(purpose, qualifiedDependencies, params).getFiles().toList();
        }

        Path cacheFile = this.fileSystemCacheDir.resolve(fileSystemCacheKey(qualifiedDependencies, params) + ".txt");
        if (isUpdatePolicyAlways()) {
            JkLog.debug("Update policy 'always': cached resolved-classpath %s not used.", cacheFile);
        } else if (Files.exists(cacheFile)) {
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
        PathUtils.createFileSafely(cacheFile);  // On Jeka-ide JkPathFile.createifNotExist throw a "file already exist exception"
        JkPathFile.of(cacheFile).write(result.toPath().replace('\\', '/'));
        return result.toList();
    }

    /**
     * Resolves the specified dependencies and returns the resolved files.
     * <p>
     * Unlike the <code>resolve</code> methods, this method can use the file system cache.
     *
     * @param purpose Label for logging.
     */
    public List<Path> resolveFiles(
            String purpose,
            JkDependencySet dependencies,
            JkResolutionParameters params) {
        if (dependencies.getEntries().isEmpty()) {
            return Collections.emptyList();
        }
        return resolveFiles(purpose, JkQualifiedDependencySet.of(
                dependencies.normalized(JkCoordinate.ConflictStrategy.FAIL)
                        .mergeLocalProjectExportedDependencies()), params);
    }

    /**
     * Resolves the specified dependencies with the specified parameters and returns the resolved files.
     */
    public List<Path> resolveFiles(
            JkDependencySet dependencies,
            JkResolutionParameters params) {
        return resolveFiles(null, dependencies, params);
    }

    /**
     * Resolves the specified dependencies, with the default parameters, and returns the resolved files.
     *
     * @param purpose Label for logging.
     */
    public List<Path> resolveFiles(String purpose, JkDependencySet dependencies) {
        return resolveFiles(purpose, dependencies, this.parameters);
    }

    /**
     * Resolves the specified dependencies, with the default parameters, and returns the resolved files.
     */
    public List<Path> resolveFiles(JkDependencySet dependencies) {
        return resolveFiles(dependencies, this.parameters);
    }

    /**
     * Resolves the specified coordinate (or file path), with the default parameters, and returns the resolved files.
     */
    public List<Path> resolveFiles(String coordinate) {
        return resolveFiles(JkDependencySet.of(coordinate), this.parameters);
    }

    /**
     * Returns the group ids present in the repositories, sorted alphabetically.
     */
    public List<String> searchGroups() {
        return DependencyResolver.of(effectiveRepos()).searchGroups();
    }

    /**
     * Returns the coordinates matching the specified criteria.
     */
    public List<String> search(String groupCriteria, String moduleNameCriteria, String versionCriteria) {
        return DependencyResolver.of(effectiveRepos()).search(groupCriteria, moduleNameCriteria, versionCriteria);
    }

    @Override
    public String toString() {
        if (repos == null) {
            return "No repo resolver";
        }
        return repos.toString();
    }

    // With 'jeka.dep.updatePolicy=always' (as 'mvn -U'), snapshots and dynamic versions must be checked again
    private static boolean isUpdatePolicyAlways() {
        String policy = JkProperties.ofStandardProperties().get(DependencyResolver.UPDATE_POLICY_PROPERTY);
        return policy != null && policy.trim().equalsIgnoreCase("always");
    }

    // The resolved files depend on the repositories, the download cache, the parameters changing the resolution, and
    // the JeKa version too (a fix of the resolution must reach existing projects): a change of any resolves again
    private String fileSystemCacheKey(JkQualifiedDependencySet qualifiedDependencies, JkResolutionParameters params) {
        StringBuilder context = new StringBuilder(qualifiedDependencies.md5());
        effectiveRepos().getRepos().forEach(repo -> context.append('|').append(repo.getUrl()));
        context.append('|').append(JkLocator.getJekaRepositoryCacheDir().toAbsolutePath().normalize());
        resolutionSettings(params).forEach(setting -> context.append('|').append(setting));
        context.append('|').append(jekaBuildId());
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(context.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    // The parameters changing the result of a resolution, part of the key of both caches. Copied, as the parameters are
    // mutable. The customizers are not part of them: they apply to the results read from the in-memory cache too.
    private static List<Object> resolutionSettings(JkResolutionParameters params) {
        return List.of(params.getConflictResolver(), params.getKotlinPlatforms(), params.getPreferredPackagings(),
                params.isFailOnDependencyResolutionError());
    }

    // A snapshot version, as 'master-SNAPSHOT' for local builds, changes from one build to another: its jar date too
    private static String jekaBuildId() {
        String version = JkInfo.getJekaVersion();
        if (version == null || version.endsWith("SNAPSHOT")) {
            Path jekaJar = JkLocator.getJekaJarPath();
            long date = Files.exists(jekaJar) ? PathUtils.getLastModifiedTime(jekaJar).orElse(0L) : 0L;
            return version + "|" + jekaJar + "|" + date;
        }
        return version;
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
                    result = result.minus(qualifiedDependency);
                }
            }
        }
        JkVersionProvider versionProvider = result.getVersionProvider();
        return result.withVersionProvider(versionProvider.withResolvedBoms(this.repos));
    }

    private record CacheKey(JkQualifiedDependencySet dependencies, List<Object> resolutionSettings) {
    }

}
