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
import dev.jeka.core.api.utils.JkUtilsString;
import dev.jeka.core.tool.JkConstants;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Provides method to generate and read Eclipse metadata files.
 */
public final class JkIntelliJImlGenerator {

    private JkPathSequence jekaSrcClasspath = JkPathSequence.of();

    // These are the dependencies for the runbase.
    // This is used only to download sources, as for bin jar, we relieve on runbase classpath.
    private JkDependencySet runbaseDependencies = JkDependencySet.of();

    /* When true, the path will be mentioned with $JEKA_HOME$ and $JEKA_REPO$ instead of an explicit absolute path. */
    private boolean useVarPath = true;

    private Supplier<JkIdeSupport> ideSupportSupplier;

    private JkIdeSupport ideSupportCache;

    // Only used if ideSupport is <code>null</code>
    private Path baseDir;

    private boolean excludeJekaLib;

    private Consumer<JkIntellijIml> imlConfigurer = jkIml -> {};

    private boolean failOnDepsResolutionError = true;

    private boolean downloadSources = true;

    private JkIntelliJImlGenerator() {
    }

    public static JkIntelliJImlGenerator of() {
        return new JkIntelliJImlGenerator();
    }

    /**
     * Returns the .iml file path for a module located at the specified root dir.
     * @param moduleRootDir The path of module root dir
     */
    public static Path getImlFilePath(Path moduleRootDir) {
        JkLog.debug("Getting iml file path for module root dir " + moduleRootDir);
        String fileName = moduleRootDir.getFileName().toString().equals("")
                ? moduleRootDir.toAbsolutePath().getFileName().toString()
                : moduleRootDir.getFileName().toString();
        return JkIntelliJImlGenerator.findExistingImlFile(moduleRootDir)
                .orElse(moduleRootDir.resolve(".idea").resolve(fileName + ".iml"));
    }

    public JkIntelliJImlGenerator setUseVarPath(boolean useVarPath) {
        this.useVarPath = useVarPath;
        return this;
    }

    public JkIntelliJImlGenerator setDownloadSources(boolean downloadSources) {
        this.downloadSources = downloadSources;
        return this;
    }

    public JkIntelliJImlGenerator setJekaSrcClasspath(JkPathSequence jekaSrcClasspath) {
        this.jekaSrcClasspath = jekaSrcClasspath;
        return this;
    }

    /**
     * Only needed to download sources declared od jeka-src dependencies
     */
    public JkIntelliJImlGenerator setRunbaseDependencies(JkDependencySet runbaseDependencies) {
        this.runbaseDependencies = runbaseDependencies;
        return this;
    }

    public JkIntelliJImlGenerator setBaseDir(Path baseDir) {
        this.baseDir = baseDir;
        return this;
    }

    public JkIntelliJImlGenerator configureIml(Consumer<JkIntellijIml> imlConfigurer) {
        this.imlConfigurer = this.imlConfigurer.andThen(imlConfigurer);
        return this;
    }

    public JkIntelliJImlGenerator setIdeSupport(Supplier<JkIdeSupport> ideSupportSupplier) {
        this.ideSupportSupplier = ideSupportSupplier;
        return this;
    }

    public JkIntelliJImlGenerator setIdeSupport(JkIdeSupport ideSupport) {
        this.ideSupportSupplier = () -> ideSupport;
        return this;
    }

    public JkIntelliJImlGenerator setExcludeJekaLib(boolean excludeJekaLib) {
        this.excludeJekaLib = excludeJekaLib;
        return this;
    }

    public JkIntelliJImlGenerator setFailOnDepsResolutionError(boolean failOnDepsResolutionError) {
        this.failOnDepsResolutionError = failOnDepsResolutionError;
        return this;
    }

    public JkIntellijIml computeIml() {
        return computeIml(false);
    }

    public JkIntellijIml computeIml(boolean isForJekaSrc) {
        JkIdeSupport ideSupport = ideSupport();
        Path dir = ideSupport == null ? baseDir : ideSupport.getProdLayout().getBaseDir();
        JkIntellijIml iml = JkIntellijIml.of().setModuleDir(dir);
        iml.setIsModuleBaseJekaSrc(isForJekaSrc);

        JkLog.verbose("Compute iml jeka-src classpath:%n%s", jekaSrcClasspath.toPathMultiLine("  "));
        if (this.useVarPath) {
            iml.pathUrlResolver.setPathSubstitute(JkLocator.getCacheDir());
        }
        JkIntellijIml.Content content =  iml.component.getContent();
        content.addJekaStandards();
        JkIntellijModulesXml modulesXml = JkIntellijModulesXml.find(baseDir());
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
        iml.component.getOrderEntries().addAll(jekaSrcOrderEntries(dir, modulesXml));
        imlConfigurer.accept(iml);
        return iml;
    }

    public JkIntellijIml computeIml2(boolean includeJekaSrc, boolean includeProject) {
        JkIdeSupport ideSupport = ideSupport();
        JkIntellijIml iml = JkIntellijIml.of().setModuleDir(baseDir());

        if (this.useVarPath) {
            iml.pathUrlResolver.setPathSubstitute(JkLocator.getCacheDir());
        }
        JkIntellijIml.Content content =  iml.component.getContent();
        if (includeJekaSrc) {
            content.addJekaStandards();
        }
        JkIntellijModulesXml modulesXml = JkIntellijModulesXml.find(baseDir());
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
            iml.component.getOrderEntries().addAll(jekaSrcOrderEntries(baseDir(), modulesXml));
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
                .map(jkCoordinate -> jkCoordinate.withClassifiers("sources"))
                .map(JkCoordinateDependency::of)
                .collect(Collectors.toList());
        return JkDependencySet.of(deps);
    }

    private Path baseDir() {
        return baseDir != null ? baseDir : ideSupport().getProdLayout().getBaseDir();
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
    private List<JkIntellijIml.OrderEntry> jekaSrcOrderEntries(Path dir, JkIntellijModulesXml modulesXml) {
        OrderEntries orderEntries = new OrderEntries();
        jekaSrcClasspath.toList().stream()
                .filter(path -> !excludeJekaLib || !JkLocator.getJekaJarPath().equals(path))
                .filter(path -> !path.equals(baseDir().resolve(JkConstants.JEKA_SRC_CLASSES_DIR)))  // does not include the work jeka-src classes of this project
                .forEach(path -> orderEntries.add(modulesXml, path, JkIntellijIml.Scope.TEST));
        return new LinkedList<>(orderEntries.orderEntries);
    }

    private class OrderEntries {

        private final LinkedHashSet<JkIntellijIml.OrderEntry> orderEntries = new LinkedHashSet<>();

        private final Map<Path, JkIntellijIml.ModuleLibraryOrderEntry> cache = new HashMap<>();

        void add(JkIntellijModulesXml modulesXml, Path entry, JkIntellijIml.Scope scope) {
            JkIntellijIml.OrderEntry orderEntry;
            if (Files.isDirectory(entry)) {
                orderEntry = dirAsOrderEntry(modulesXml, entry, scope);
            } else {
                orderEntry = cache.computeIfAbsent(entry, JkIntelliJImlGenerator::libAsOrderEntry)
                        .copy()
                        .setScope(scope)
                        .setExported(true);
            }
            orderEntries.add(orderEntry);
        }
    }

    private JkIntellijIml.OrderEntry dirAsOrderEntry(JkIntellijModulesXml modulesXml, Path dir, JkIntellijIml.Scope scope) {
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
        final String nameWithoutExt = JkUtilsString.substringBeforeLast(name, ".");
        final String ext = JkUtilsString.substringAfterLast(name, ".");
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
        final String nameWithoutExt = JkUtilsString.substringBeforeLast(name, ".");
        final String ext = JkUtilsString.substringAfterLast(name, ".");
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

    private List<JkIntellijIml.OrderEntry> projectOrderEntries(JkIntellijModulesXml modulesXml, JkResolvedDependencyNode tree) {
        long t0 = System.currentTimeMillis();
        OrderEntries orderEntries = new OrderEntries();;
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
        return new LinkedList(orderEntries.orderEntries);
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
