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

package dev.jeka.core.api.tooling.intellij;

import dev.jeka.core.internal.tooling.intellij.IntellijModulesXml;
import dev.jeka.core.api.depmanagement.JkCoordinateDependency;
import dev.jeka.core.api.depmanagement.JkDependencySet;
import dev.jeka.core.api.depmanagement.JkQualifiedDependencySet;
import dev.jeka.core.api.depmanagement.resolution.JkDependencyResolver;
import dev.jeka.core.api.depmanagement.resolution.JkResolutionParameters;
import dev.jeka.core.api.depmanagement.resolution.JkResolveResult;
import dev.jeka.core.api.depmanagement.resolution.JkResolvedDependencyNode;
import dev.jeka.core.api.file.JkPathSequence;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.project.JkIdeSupport;
import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.internal.utils.StringUtils;
import dev.jeka.core.tool.JkConstants;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Generates the IntelliJ module (.iml) model of a project or a base dir: source folders, dependencies resolved as
 * module libraries or module references, and the jeka-src classpath.
 */
public final class JkIntellijImlGenerator {

    private JkPathSequence jekaSrcClasspath = JkPathSequence.of();

    // These are the dependencies for the runbase.
    // This is used only to download sources, as for bin jar, we relieve on runbase classpath.
    private JkDependencySet runbaseDependencies = JkDependencySet.of();

    /* When true, paths in the JeKa cache are written with $JEKA_CACHE_DIR$ instead of an explicit absolute path. */
    private boolean useVarPath = true;

    private Supplier<JkIdeSupport> ideSupportSupplier;

    private JkIdeSupport ideSupportCache;

    // Only used if ideSupport is <code>null</code>
    private Path baseDir;

    private boolean excludeJekaLib;

    private Consumer<JkIntellijIml> imlConfigurer = jkIml -> {};

    private boolean failOnDepsResolutionError = true;

    private boolean downloadSources = true;

    private JkIntellijImlGenerator() {
    }

    /**
     * Creates an unconfigured generator. Set an IDE support or a base dir before computing the iml.
     */
    public static JkIntellijImlGenerator of() {
        return new JkIntellijImlGenerator();
    }

    /**
     * Returns the .iml file path of the module located at the specified root dir: an existing .iml file found in
     * the dir or in its <code>.idea</code> subdir, or <code>.idea/&lt;dir name&gt;.iml</code> otherwise.
     *
     * @param moduleRootDir The root dir of the module.
     */
    public static Path getImlFilePath(Path moduleRootDir) {
        JkLog.debug("Getting iml file path for module root dir " + moduleRootDir);
        String fileName = moduleRootDir.getFileName().toString().equals("")
                ? moduleRootDir.toAbsolutePath().getFileName().toString()
                : moduleRootDir.getFileName().toString();
        return JkIntellijImlGenerator.findExistingImlFile(moduleRootDir)
                .orElse(moduleRootDir.resolve(".idea").resolve(fileName + ".iml"));
    }

    /**
     * Sets whether paths located in the JeKa cache are written relative to an IntelliJ path variable instead of
     * absolute paths. Default is <code>true</code>.
     */
    public JkIntellijImlGenerator setUseVarPath(boolean useVarPath) {
        this.useVarPath = useVarPath;
        return this;
    }

    /**
     * Sets whether the source jars of the dependencies are downloaded. Default is <code>true</code>.
     */
    public JkIntellijImlGenerator setDownloadSources(boolean downloadSources) {
        this.downloadSources = downloadSources;
        return this;
    }

    /**
     * Sets the classpath of the jeka-src code, added to the module with the test scope.
     */
    public JkIntellijImlGenerator setJekaSrcClasspath(JkPathSequence jekaSrcClasspath) {
        this.jekaSrcClasspath = jekaSrcClasspath;
        return this;
    }

    /**
     * Sets the dependencies of the jeka-src code. They are only used to download their sources, as the binaries
     * come from {@link #setJekaSrcClasspath(JkPathSequence)}.
     */
    public JkIntellijImlGenerator setRunbaseDependencies(JkDependencySet runbaseDependencies) {
        this.runbaseDependencies = runbaseDependencies;
        return this;
    }

    /**
     * Sets the module base dir. If not set, the base dir of the IDE support is used.
     */
    public JkIntellijImlGenerator setBaseDir(Path baseDir) {
        this.baseDir = baseDir;
        return this;
    }

    /**
     * Adds a configurer applied to the computed iml model, after the previously added ones.
     */
    public JkIntellijImlGenerator configureIml(Consumer<JkIntellijIml> imlConfigurer) {
        this.imlConfigurer = this.imlConfigurer.andThen(imlConfigurer);
        return this;
    }

    /**
     * Sets the supplier of the IDE support describing the project layout and dependencies. The supplier is
     * invoked at most once, when needed.
     */
    public JkIntellijImlGenerator setIdeSupport(Supplier<JkIdeSupport> ideSupportSupplier) {
        this.ideSupportSupplier = ideSupportSupplier;
        return this;
    }

    /**
     * Sets the IDE support describing the project layout and dependencies.
     */
    public JkIntellijImlGenerator setIdeSupport(JkIdeSupport ideSupport) {
        this.ideSupportSupplier = () -> ideSupport;
        return this;
    }

    /**
     * Sets whether the JeKa jar is left out of the jeka-src classpath entries.
     */
    public JkIntellijImlGenerator setExcludeJekaLib(boolean excludeJekaLib) {
        this.excludeJekaLib = excludeJekaLib;
        return this;
    }

    /**
     * Sets whether a dependency resolution error makes the generation fail. Default is <code>true</code>.
     * Otherwise, errors are logged as warnings.
     */
    public JkIntellijImlGenerator setFailOnDepsResolutionError(boolean failOnDepsResolutionError) {
        this.failOnDepsResolutionError = failOnDepsResolutionError;
        return this;
    }

    /**
     * Same as {@link #computeIml(boolean)} for a module that is not a jeka-src module.
     */
    public JkIntellijIml computeIml() {
        return computeIml(false);
    }

    /**
     * Computes the iml model: JeKa standard folders, source and resource folders and dependencies of the IDE
     * support (if any), then the jeka-src classpath. The configurers are applied last.
     *
     * @param isForJekaSrc <code>true</code> if the module is the jeka-src module of a base dir; the
     *                     <code>.idea</code> folder is then excluded.
     */
    public JkIntellijIml computeIml(boolean isForJekaSrc) {
        JkIdeSupport ideSupport = ideSupport();
        Path dir = ideSupport == null ? baseDir() : ideSupport.getProdLayout().getBaseDir();
        JkIntellijIml iml = JkIntellijIml.of().setModuleDir(dir);
        iml.setIsModuleBaseJekaSrc(isForJekaSrc);

        JkLog.verbose("Compute iml jeka-src classpath:%n%s", jekaSrcClasspath.toPathMultiLine("  "));
        if (this.useVarPath) {
            iml.pathUrlResolver.setPathSubstitute(JkLocator.getCacheDir());
        }
        JkIntellijIml.Content content =  iml.component.getContent();
        content.addJekaStandards();
        IntellijModulesXml modulesXml = IntellijModulesXml.find(baseDir());
        if (ideSupport != null) {
            List<Path> sourcePaths = ideSupport.getProdLayout().resolveSources().getRootDirsOrZipFiles();

            sourcePaths
                    .forEach(path -> content.addSourceFolder(path, false, null));

            ideSupport.getProdLayout().resolveResources().getRootDirsOrZipFiles().stream()
                    .filter(path -> !sourcePaths.contains(path))
                    .forEach(path -> content.addSourceFolder(path, false, "java-resource"));

            List<Path> testSourcePaths = ideSupport.getTestLayout().resolveSources().getRootDirsOrZipFiles();

            testSourcePaths
                    .forEach(path -> content.addSourceFolder(path, true, null));

            ideSupport.getTestLayout().resolveResources().getRootDirsOrZipFiles().stream()
                    .filter(path -> !testSourcePaths.contains(path))
                    .forEach(path -> content.addSourceFolder(path, false, "java-test-resource"));

            JkDependencyResolver depResolver = ideSupport.getDependencyResolver();

            JkResolutionParameters resolutionParameters = depResolver.getDefaultParams().copy()
                    .setFailOnDependencyResolutionError(failOnDepsResolutionError);

            JkResolveResult resolveResult = depResolver.resolve(ideSupport.getDependencies(), resolutionParameters);
            JkResolvedDependencyNode tree = resolveResult.getDependencyTree();
            if (resolveResult.getErrorReport().hasErrors()) {
                JkLog.warn("Problem resolving dependency nodes: " + resolveResult.getErrorReport());
            }
            if (downloadSources) {
                downloadSources(depResolver, resolveResult);
            }

            JkLog.verbose("Dependencies resolved");
            iml.component.getOrderEntries().addAll(projectOrderEntries(modulesXml, tree));  // too slow
            for (Path path : ideSupport.getGeneratedSourceDirs()) {
                content.addSourceFolder(path, false, null);
            }
        }
        if (isForJekaSrc) {
            content.excludePattern =".idea";
        }
        iml.component.getOrderEntries().addAll(jekaSrcOrderEntries(modulesXml));
        imlConfigurer.accept(iml);
        return iml;
    }

    /**
     * Computes the iml model, choosing what it includes. Unlike {@link #computeIml(boolean)}, the module dir is the
     * base dir.
     *
     * @param includeJekaSrc Whether the JeKa standard folders and the jeka-src classpath are included.
     * @param includeProject Whether the folders and dependencies of the IDE support are included.
     */
    public JkIntellijIml computeIml(boolean includeJekaSrc, boolean includeProject) {
        JkIdeSupport ideSupport = ideSupport();
        JkIntellijIml iml = JkIntellijIml.of().setModuleDir(baseDir());

        if (this.useVarPath) {
            iml.pathUrlResolver.setPathSubstitute(JkLocator.getCacheDir());
        }
        JkIntellijIml.Content content =  iml.component.getContent();
        if (includeJekaSrc) {
            content.addJekaStandards();
        }
        IntellijModulesXml modulesXml = IntellijModulesXml.find(baseDir());
        if (includeProject && ideSupport != null) {
            List<Path> sourcePaths = ideSupport.getProdLayout().resolveSources().getRootDirsOrZipFiles();

            sourcePaths
                    .forEach(path -> content.addSourceFolder(path, false, null));

            ideSupport.getProdLayout().resolveResources().getRootDirsOrZipFiles().stream()
                    .filter(path -> !sourcePaths.contains(path))
                    .forEach(path -> content.addSourceFolder(path, false, "java-resource"));

            List<Path> testSourcePaths = ideSupport.getTestLayout().resolveSources().getRootDirsOrZipFiles();

            testSourcePaths
                    .forEach(path -> content.addSourceFolder(path, true, null));

            ideSupport.getTestLayout().resolveResources().getRootDirsOrZipFiles().stream()
                    .filter(path -> !testSourcePaths.contains(path))
                    .forEach(path -> content.addSourceFolder(path, false, "java-test-resource"));

            JkDependencyResolver depResolver = ideSupport.getDependencyResolver();

            JkResolutionParameters resolutionParameters = depResolver.getDefaultParams().copy()
                    .setFailOnDependencyResolutionError(failOnDepsResolutionError);

            JkResolveResult resolveResult = depResolver.resolve(ideSupport.getDependencies(), resolutionParameters);
            JkResolvedDependencyNode tree = resolveResult.getDependencyTree();
            if (resolveResult.getErrorReport().hasErrors()) {
                JkLog.warn("Problem resolving dependency nodes: " + resolveResult.getErrorReport());
            }
            if (downloadSources) {
                downloadSources(depResolver, resolveResult);
            }

            JkLog.verbose("Dependencies resolved");
            iml.component.getOrderEntries().addAll(projectOrderEntries(modulesXml, tree));  // too slow
            for (Path path : ideSupport.getGeneratedSourceDirs()) {
                content.addSourceFolder(path, false, null);
            }
        }
        if (includeJekaSrc) {
            iml.component.getOrderEntries().addAll(jekaSrcOrderEntries(modulesXml));
        }
        imlConfigurer.accept(iml);
        return iml;
    }

    private void downloadSources(JkDependencyResolver depResolver, JkResolveResult resolveResult) {
        JkLog.info("Download sources");

        JkResolutionParameters resolutionParameters = depResolver.getDefaultParams().copy()
                .setFailOnDependencyResolutionError(false);

        // resolve runbase dependencies
        JkDependencySet runbaseCSourceDeps = JkDependencySet.of();
        if (this.runbaseDependencies.hasModules()) {
            JkResolveResult runbaseResolve = depResolver.resolve("base", runbaseDependencies, resolutionParameters);
            runbaseCSourceDeps = collectSourceDeps(runbaseResolve);
        }

        JkDependencySet regularSourceDeps = collectSourceDeps(resolveResult);

        depResolver.resolve(runbaseCSourceDeps.and(regularSourceDeps), resolutionParameters);
    }

    private static JkDependencySet collectSourceDeps(JkResolveResult resolveResult) {
        List<JkCoordinateDependency> deps = resolveResult.getDependencyTree().getDescendantModuleCoordinates().stream()
                .map(jkCoordinate -> jkCoordinate.withClassifier("sources"))
                .map(JkCoordinateDependency::of)
                .collect(Collectors.toList());
        return JkDependencySet.of(deps);
    }

    private Path baseDir() {
        if (baseDir != null) {
            return baseDir;
        }
        JkIdeSupport ideSupport = ideSupport();
        if (ideSupport == null) {
            throw new IllegalStateException("Set an IDE support or a base dir before computing the iml.");
        }
        return ideSupport.getProdLayout().getBaseDir();
    }

    private JkIdeSupport ideSupport() {
        if (ideSupportCache == null) {
            if (ideSupportSupplier == null) {
                return null;
            }
            ideSupportCache = ideSupportSupplier.get();
        }
        return ideSupportCache;
    }

    // For jeka-src, we have computed classpath from runtime
    private List<JkIntellijIml.OrderEntry> jekaSrcOrderEntries(IntellijModulesXml modulesXml) {
        OrderEntries orderEntries = new OrderEntries();
        jekaSrcClasspath.toList().stream()
                .filter(path -> !excludeJekaLib || !JkLocator.getJekaJarPath().equals(path))
                .filter(path -> !path.equals(baseDir().resolve(JkConstants.JEKA_SRC_CLASSES_DIR)))  // does not include the work jeka-src classes of this project
                .forEach(path -> orderEntries.add(modulesXml, path, JkIntellijIml.Scope.TEST));
        return new LinkedList<>(orderEntries.entries);
    }

    private class OrderEntries {

        private final LinkedHashSet<JkIntellijIml.OrderEntry> entries = new LinkedHashSet<>();

        private final Map<Path, JkIntellijIml.ModuleLibraryOrderEntry> cache = new HashMap<>();

        void add(IntellijModulesXml modulesXml, Path entry, JkIntellijIml.Scope scope) {
            JkIntellijIml.OrderEntry orderEntry;
            if (Files.isDirectory(entry)) {
                orderEntry = dirAsOrderEntry(modulesXml, entry, scope);
            } else {
                orderEntry = cache.computeIfAbsent(entry, JkIntellijImlGenerator::libAsOrderEntry)
                        .copy()
                        .setScope(scope)
                        .setExported(true);
            }
            entries.add(orderEntry);
        }
    }

    private JkIntellijIml.OrderEntry dirAsOrderEntry(IntellijModulesXml modulesXml, Path dir, JkIntellijIml.Scope scope) {
        // Null when no modules.xml is found in the dir hierarchy: the dir is then a library, not a module
        String moduleName = modulesXml == null ? null : modulesXml.findModuleName(dir);
        if (moduleName != null) {
            return JkIntellijIml.ModuleOrderEntry.of()
                    .setModuleName(moduleName)
                    .setExported(true)
                    .setScope(scope);
        }

        return JkIntellijIml.ModuleLibraryOrderEntry.of().setClasses(dir).setScope(scope).setExported(true);
    }

    private static Optional<Path> findExistingImlFile(Path projectDir) {
        return JkPathTree.of(projectDir).andMatching(".idea/*.iml", "*.iml").stream().findFirst();
    }

    private static JkIntellijIml.ModuleLibraryOrderEntry libAsOrderEntry(Path libPath) {
        return JkIntellijIml.ModuleLibraryOrderEntry.of()
                .setClasses(libPath)
                .setSources(lookForSources(libPath))
                .setJavadoc(lookForJavadoc(libPath));
    }

    private static Path lookForSources(Path binary) {
        final String name = binary.getFileName().toString();
        final String nameWithoutExt = StringUtils.substringBeforeLast(name, ".");
        final String ext = StringUtils.substringAfterLast(name, ".");
        final String sourceName = nameWithoutExt + "-sources." + ext;
        final List<Path> folders = List.of(
                binary.resolve("..").normalize(),
                binary.resolve("../sources").normalize(),
                binary.resolve("../../sources").normalize());
        final List<String> names = List.of(sourceName, nameWithoutExt + "-sources.zip");
        return lookFileHere(folders, names);
    }

    private static Path lookForJavadoc(Path binary) {
        final String name = binary.getFileName().toString();
        final String nameWithoutExt = StringUtils.substringBeforeLast(name, ".");
        final String ext = StringUtils.substringAfterLast(name, ".");
        final String sourceName = nameWithoutExt + "-javadoc." + ext;
        final List<Path> folders = List.of(
                binary.resolve("..").normalize(),
                binary.resolve("../../../libs-javadoc").normalize(),
                binary.resolve("../../libs-javadoc").normalize(),
                binary.resolve("../libs-javadoc").normalize());
        final List<String> names = List.of(sourceName, nameWithoutExt + "-javadoc.zip");
        return lookFileHere(folders, names);
    }

    private static Path lookFileHere(Iterable<Path> folders, Iterable<String> names) {
        for (final Path folder : folders) {
            for (final String name : names) {
                final Path candidate = folder.resolve(name).normalize();
                if (Files.exists(candidate)) {
                    return candidate;
                }
            }
        }
        return null;
    }

    private List<JkIntellijIml.OrderEntry> projectOrderEntries(IntellijModulesXml modulesXml, JkResolvedDependencyNode tree) {
        long t0 = System.currentTimeMillis();
        OrderEntries orderEntries = new OrderEntries();
        for (final JkResolvedDependencyNode node : tree.toFlattenList()) {

            // Maven dependency
            if (node.isModuleNode()) {
                JkResolvedDependencyNode.JkModuleNodeInfo moduleNodeInfo = node.getModuleInfo();
                if (moduleNodeInfo.isEvicted()) {
                    continue;
                }
                JkIntellijIml.Scope scope = ideScope(moduleNodeInfo.getRootConfigurations());
                moduleNodeInfo.getFiles().forEach(path -> orderEntries.add(modulesXml, path, scope));

                // File dependencies (file system + computed)
            } else {
                final JkResolvedDependencyNode.JkFileNodeInfo fileNodeInfo = (JkResolvedDependencyNode.JkFileNodeInfo) node.getNodeInfo();
                JkIntellijIml.Scope scope = ideScope(fileNodeInfo.getDeclaredConfigurations());
                if (fileNodeInfo.isComputed()) {
                    final Path projectDir = fileNodeInfo.computationOrigin().getIdeProjectDir();
                    if (projectDir != null) {
                        orderEntries.add(modulesXml, projectDir, scope);
                    }
                } else {
                    fileNodeInfo.getFiles().forEach(path -> orderEntries.add(modulesXml, path, scope));
                }
            }
        }
        JkLog.verbose("projectOrderEntries() took '%s ms", System.currentTimeMillis() - t0);
        return new LinkedList(orderEntries.entries);
    }

    private static JkIntellijIml.Scope ideScope(Set<String> scopes) {
        if (scopes.contains(JkQualifiedDependencySet.COMPILE_SCOPE))  {
            return JkIntellijIml.Scope.COMPILE;
        } else if (scopes.contains(JkQualifiedDependencySet.RUNTIME_SCOPE)) {
            return JkIntellijIml.Scope.RUNTIME;
        } else if (scopes.contains(JkQualifiedDependencySet.PROVIDED_SCOPE)) {
            return JkIntellijIml.Scope.PROVIDED;
        } else if (scopes.contains(JkQualifiedDependencySet.TEST_SCOPE)) {
            return JkIntellijIml.Scope.TEST;
        } else {
            return JkIntellijIml.Scope.COMPILE;
        }
    }

}
