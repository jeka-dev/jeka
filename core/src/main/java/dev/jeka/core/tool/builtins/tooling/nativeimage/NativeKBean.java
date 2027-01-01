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

package dev.jeka.core.tool.builtins.tooling.nativeimage;

import dev.jeka.core.api.depmanagement.JkCoordinate;
import dev.jeka.core.api.depmanagement.JkDepSuggest;
import dev.jeka.core.api.depmanagement.resolution.JkResolveResult;
import dev.jeka.core.api.project.JkBuildable;
import dev.jeka.core.api.system.JkException;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.tooling.nativeimage.JkNativeCompilation;
import dev.jeka.core.internal.tooling.RunnableJar;
import dev.jeka.core.internal.utils.StringUtils;
import dev.jeka.core.tool.*;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

@JkDoc("""
        Creates native executables.

        A native image is an executable file created from Java bytecode.
        This KBean allows creating native images from executable jars generated from the project.
        """)
@JkDocUrl("https://jeka-dev.github.io/jeka/reference/kbeans-native/")
public class NativeKBean extends KBean {

    private Supplier<List<Path>> aotAssetDirs = Collections::emptyList;

    private Supplier<String> defaultMetadataRepoVersion = () -> null;

    private Path wrappedOutputDir;

    @JkDoc("Extra arguments to pass to native-image compiler.")
    public String args;

    @JkDoc("Specifies whether the generated executable must be statically linked with native libs")
    public JkNativeCompilation.StaticLink staticLink = JkNativeCompilation.StaticLink.NONE;

    @JkDoc("Options of the GraalVM reachability metadata repository, as '@native.metadataRepo.version=1.1.20'.")
    public final MetadataRepoOptions metadataRepo = new MetadataRepoOptions();

    @JkDoc("If false, the main class won't be specified in command line arguments. " +
            "This means that it is expected to be mentioned in aot config files.")
    public boolean includeMainClassArg = true;

    @JkDoc("If true, all resources will be included in the native image.")
    public boolean includeAllResources;

    @JkRequire
    private static Class<? extends KBean> requireBuildable(JkRunbase runbase) {
        return runbase.getBuildableKBeanClass();
    }

    @JkDoc("Creates a native image from the project's compiled classes and runtime dependencies." +
            "\nCompiles the classes first if needed." +
            "\nAfter 'maven: wrapPackage' or 'gradle: wrapPackage', compiles the jar they produced instead: the Maven or " +
            "Gradle build needs no native configuration.")
    public void compile() {
        if (wrappedOutputDir != null) {
            buildWrappedJar();
            return;
        }
        JkBuildable buildable = getRunbase().getBuildable();
        buildable.compileIfNeeded();
        build(buildable);
    }

    @JkDoc("Displays the version of the GraalVM reachability metadata repository and the folders it provides for " +
            "the runtime dependencies, as 'compile' applies them. Use it to compare with the GraalVM Maven and " +
            "Gradle plugins (--verbose shows the folder picked per dependency).")
    public void info() {
        JkBuildable buildable = getRunbase().getBuildable();
        if (!metadataRepo.enable) {
            JkLog.info("The reachability metadata repository is not used (metadataRepo.enable=false).");
            return;
        }
        JkNativeCompilation nativeCompilation;
        if (wrappedOutputDir != null) {
            nativeCompilation = createNativeCompilationOfJar(findWrappedJar());
        } else {
            JkResolveResult resolveResult = buildable.resolveRuntimeDependencies();
            nativeCompilation = JkNativeCompilation.ofClasspath(resolveResult.getFiles().toList());
            configureReachabilityMetadata(nativeCompilation, buildable,
                    resolveResult.getDependencyTree().getDescendantModuleCoordinates());
        }
        Path extractDir = nativeCompilation.reachabilityMetadata.getExtractDir();
        List<Path> folders = nativeCompilation.getAotMetadataRepoPaths();
        StringBuilder sb = new StringBuilder();
        sb.append("Reachability metadata repository: ")
                .append(nativeCompilation.reachabilityMetadata.getRepoVersion()).append("\n");
        sb.append("Metadata folders (group/artifact/metadata-version):");
        if (folders.isEmpty()) {
            sb.append(" none");
        }
        folders.forEach(folder -> sb.append("\n  ")
                .append(extractDir.relativize(folder).toString().replace('\\', '/')));
        JkLog.info(sb.toString());
    }

    /**
     * Sets the directories containing ahead-of-time compilation assets for the native image.
     * They are placed first in the classpath passed to native-image.
     *
     * @param aotAssetDirs A supplier providing the paths of the AOT asset directories.
     */
    public NativeKBean setAotAssetDirs(Supplier<List<Path>> aotAssetDirs) {
        this.aotAssetDirs = aotAssetDirs;
        return this;
    }

    /**
     * Sets the version of the reachability metadata repository used when <code>metadataRepo.version</code> is not set.
     * Lets another KBean provide it. If the supplier returns <code>null</code>,
     * {@value JkNativeCompilation#DEFAULT_REPO_VERSION} is used.
     */
    public NativeKBean setDefaultMetadataRepoVersion(Supplier<String> defaultMetadataRepoVersion) {
        this.defaultMetadataRepoVersion = defaultMetadataRepoVersion;
        return this;
    }

    /**
     * Makes {@link #compile()} compile the runnable jar of the specified directory, instead of the classes and
     * dependencies of this base. For KBeans that delegate the build to another tool, as Maven or Gradle.
     */
    public NativeKBean setWrappedOutputDir(Path wrappedOutputDir) {
        this.wrappedOutputDir = wrappedOutputDir;
        return this;
    }

    /**
     * Returns the version of the reachability metadata repository to use: <code>metadataRepo.version</code> if set,
     * otherwise the one of {@link #setDefaultMetadataRepoVersion(Supplier)}, otherwise
     * {@value JkNativeCompilation#DEFAULT_REPO_VERSION}.
     */
    public String getEffectiveMetadataRepoVersion() {
        if (!StringUtils.isBlank(metadataRepo.version)) {
            return metadataRepo.version.trim();
        }
        String version = defaultMetadataRepoVersion.get();
        return StringUtils.isBlank(version) ? JkNativeCompilation.DEFAULT_REPO_VERSION : version.trim();
    }

    /**
     * Creates a native compilation for the specified buildable, configured with the options of this KBean.
     * The classpath is made of the AOT asset dirs, the class dir and the runtime dependencies.
     * <p>
     * This method triggers dependency resolution if the metadata repository is used.
     */
    public JkNativeCompilation createNativeCompilation(JkBuildable buildable) {
        List<Path> classpath = new LinkedList<>();
        classpath.add(buildable.getClassDir());
        final List<Path> depsAsFiles;
        final Set<JkCoordinate> depsAsCoordinates;
        if (this.metadataRepo.enable) {
            JkResolveResult resolveResult = buildable.resolveRuntimeDependencies();
            depsAsFiles = resolveResult.getFiles().toList();
            depsAsCoordinates = resolveResult.getDependencyTree().getDescendantModuleCoordinates();
        } else {
            depsAsFiles = buildable.getRuntimeDependenciesAsFiles();
            depsAsCoordinates = null;
        }
        classpath.addAll(depsAsFiles);
        classpath.addAll(0, this.aotAssetDirs.get());
        JkNativeCompilation nativeCompilation = JkNativeCompilation.ofClasspath(classpath);
        configureOptions(nativeCompilation, buildable::getMainClass);
        configureReachabilityMetadata(nativeCompilation, buildable, depsAsCoordinates);
        return nativeCompilation;
    }

    private void configureOptions(JkNativeCompilation nativeCompilation, Supplier<String> mainClass) {
        if (!StringUtils.isBlank(this.args)) {
            nativeCompilation.addExtraParams(StringUtils.parseCommandline(this.args));
        }
        if (this.includeMainClassArg) {
            nativeCompilation.setMainClass(mainClass.get());
        }
        nativeCompilation.setIncludeAllResources(this.includeAllResources);
        nativeCompilation.setStaticLinkage(staticLink);
    }

    private Path findWrappedJar() {
        return RunnableJar.findIn(wrappedOutputDir).orElseThrow(() ->
                new JkException("No jar to compile to native found in %s.", wrappedOutputDir));
    }

    // Non-private for testing
    JkNativeCompilation createNativeCompilationOfJar(Path jar) {
        if (RunnableJar.hasNestedJars(jar)) {
            throw new JkException("%s holds its libraries as nested jars, as Spring Boot does: native-image can't read them. " +
                    "Use the native support of the Maven or Gradle build instead, declared in 'jeka.program.build.native'.", jar);
        }
        String mainClass = RunnableJar.mainClassOf(jar);
        if (includeMainClassArg && StringUtils.isBlank(mainClass)) {
            throw new JkException("%s has no Main-Class in its manifest: it can't be compiled to native. " +
                    "Make the Maven or Gradle build produce a runnable jar, including its libraries.", jar);
        }
        JkNativeCompilation nativeCompilation = JkNativeCompilation.ofClasspath(List.of(jar));
        configureOptions(nativeCompilation, () -> mainClass);
        configureReachabilityMetadata(nativeCompilation, getRunbase().getBuildable(),
                new LinkedHashSet<>(RunnableJar.mergedLibrariesOf(jar)));
        return nativeCompilation;
    }

    private void buildWrappedJar() {
        JkLog.startTask("compile-native");
        Path jar = findWrappedJar();
        make(createNativeCompilationOfJar(jar), jar);
        JkLog.endTask();
    }

    private static void make(JkNativeCompilation nativeCompilation, Path jar) {
        String pathString = StringUtils.substringBeforeLast(jar.toString(), ".jar");
        nativeCompilation.make(Paths.get(pathString.replace('\\', '/')));
    }

    private void configureReachabilityMetadata(JkNativeCompilation nativeCompilation, JkBuildable buildable,
                                               Set<JkCoordinate> depsAsCoordinates) {
        nativeCompilation.reachabilityMetadata
                .setUseRepo(metadataRepo.enable)
                .setRepoVersion(metadataRepo.enable ? getEffectiveMetadataRepoVersion() : null)
                .addExcludedModules(metadataRepo.excludedModules)
                .addModuleMetadataVersions(metadataRepo.moduleVersions)
                .setDependencies(depsAsCoordinates)
                .setDownloadRepos(buildable.getDependencyResolver().getRepos())
                .setExtractDir(buildable.getOutputDir().resolve("aot-discovery-metadata-repo"));
    }

    private void build(JkBuildable buildable) {
        JkLog.startTask("compile-native");  // For proper log rendering, task must start before native compilation creation, as this has a sub-task
        JkNativeCompilation nativeCompilation = createNativeCompilation(buildable);
        make(nativeCompilation, buildable.getMainJarPath());
        JkLog.endTask();
    }

    /**
     * Options of the GraalVM reachability metadata repository.
     */
    public static class MetadataRepoOptions {

        @JkDoc("If true, the GraalVM reachability metadata repository provides the native-image configuration of " +
                "the libraries, as the GraalVM Maven and Gradle plugins do.")
        public boolean enable = true;

        @JkDoc("Version of the GraalVM reachability metadata repository: the version of the whole repository zip, " +
                "applied to all modules (as <metadataRepository><version> in Maven, metadataRepository.version in " +
                "Gradle). If not set, a KBean may provide it (springboot: the Native Build Tools version of the Spring " +
                "Boot BOM), otherwise " + JkNativeCompilation.DEFAULT_REPO_VERSION + ".")
        @JkDepSuggest(versionOnly = true, hint = "org.graalvm.buildtools:graalvm-reachability-metadata")
        public String version;

        @JkDoc("Comma-separated modules (group:artifact) whose metadata of the repository is not applied, " +
                "e.g. when it breaks the native executable.")
        public String excludedModules;

        @JkDoc("Comma-separated metadata versions forced per module, as group:artifact:metadataVersion, instead of " +
                "the one picked from the version of the library (as <metadataVersion> in Maven, " +
                "moduleToConfigVersion in Gradle).")
        public String moduleVersions;

        private MetadataRepoOptions() {
        }
    }

}
