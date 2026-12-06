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

package dev.jeka.core.api.tooling.nativ;

import dev.jeka.core.api.depmanagement.*;
import dev.jeka.core.api.file.JkAbstractPathTree;
import dev.jeka.core.api.file.JkPathFile;
import dev.jeka.core.api.file.JkPathSequence;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.file.JkZipTree;
import dev.jeka.core.api.java.JkJavaProcess;
import dev.jeka.core.api.marshalling.json.JkJson;
import dev.jeka.core.api.system.JkAnsi;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.system.JkProcResult;
import dev.jeka.core.api.system.JkProcess;
import dev.jeka.core.api.utils.*;
import dev.jeka.core.tool.JkConstants;
import dev.jeka.core.tool.JkRunbase;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Compiles a classpath (jars and class dirs) into a native executable, with GraalVM <code>native-image</code>.
 *
 * <h2>Native Compilation Flow</h2>
 * <p>
 * The process of generating a native executable involves several steps:
 * </p>
 * <ol>
 *   <li>Fetch the AOT (Ahead Of Time) metadata repository.
 *       This provides additional metadata to help the compiler.</li>
 *   <li>Prepare the command-line arguments needed for the GraalVM
 *       <code>native-image</code> program.</li>
 *   <li>Verify the availability of GraalVM on the system.
 *       Download it if not already present.</li>
 *   <li>Use the GraalVM <code>native-image</code> program to compile
 *       the classpath into a native executable.</li>
 * </ol>
 *
 * <h2>Configuration Options</h2>
 * <p>
 * Users can configure the native compilation process via the following options:
 * </p>
 * <ul>
 *   <li>Static linking of the <code>libc</code> library.
 *       Levels: <code>NONE</code>, <code>MOSTLY</code>, and <code>MUSL</code>.</li>
 *   <li>Main class: Specify the main class to be executed in the
 *       resulting native executable.</li>
 *   <li>Resource inclusion: Decide whether to bundle all runtime resources into the executable.</li>
 *   <li>Raw parameters: Provide custom arguments to the GraalVM
 *       <i>native-image</i> command for advanced setup.</li>
 * </ul>
 *
 * <h2>GraalVM Setup</h2>
 * <p>
 * The GraalVM distribution used for native compilation is selected based on the following precedence:
 * </p>
 * <ul>
 *   <li>If the <code>JEKA_GRAALVM_HOME</code> environment variable is defined, its value is used as the GraalVM path.</li>
 *   <li>
 *     If this variable starts with <code>DOWNLOAD_</code> (e.g., <code>DOWNLOAD_21</code>),
 *     GraalVM of this version is downloaded from the internet if it is not already present in the JeKa cache.
 *   </li>
 *   <li>
 *     Otherwise, if the running Java is a GraalVM, its <code>native-image</code> is used.
 *   </li>
 *   <li>Otherwise, GraalVM {@value #DEFAULT_GRAALVM_VERSION} is downloaded from the internet.</li>
 * </ul>
 *
 * <h2>Using the Class</h2>
 * <p>
 * After configuring the compilation options, use the {@link #make(Path)} method
 * to start the compilation. The executable is produced at the specified path.
 * </p>
 */
public class JkNativeCompilation {

    // When changing this default version, don't forget to change the version mentioned in JkDockerNativeBuild as well.
    /**
     * The major version of GraalVM downloaded when no other GraalVM is available.
     */
    public static final String DEFAULT_GRAALVM_VERSION = "25";;

    /**
     * The default version of the GraalVM reachability metadata repository.
     */
    @JkDepSuggest(versionOnly = true, hint = "org.graalvm.buildtools:graalvm-reachability-metadata")
    public static final String DEFAULT_REPO_VERSION =  "1.1.20";

    private static final String JEKA_GRAALVM_HOME = "JEKA_GRAALVM_HOME";

    private static final String DOWNLOAD_ = "DOWNLOAD_";

    // Field of the index.json entries of the reachability metadata repository
    private static final String METADATA_VERSION = "metadata-version";

    /*
     * Folders of the reachability metadata repository that break native executables, as
     * 'group:artifact:metadata-version'. They are not applied.
     * - org.springdoc:springdoc-openapi-starter-webmvc-ui:3.0.3 (repo 1.1.x) registers the logging providers and
     *   service files of its test environment (SLF4J, Logback, Log4j). A Spring Boot executable built on macOS
     *   then stops at startup with 'NoClassDefFoundError: Could not initialize class org.slf4j.MarkerFactory'.
     */
    private static final Set<String> FAULTY_METADATA = Set.of(
            "org.springdoc:springdoc-openapi-starter-webmvc-ui:3.0.3");

    /**
     * Static linking mode of the native executable.
     */
    public enum StaticLink {

        /** No static linkage. **/
        NONE,

        /** Static-link everything except libc (<code>--static-nolibc</code>). **/
        MOSTLY,

        /** Static-link everything, using musl libc (<code>--static --libc=musl</code>). **/
        MUSL,
    }

    /**
     * Settings of the GraalVM reachability metadata repository, used to provide the native-image configuration
     * of the libraries.
     */
    public final ReachabilityMetadata reachabilityMetadata = new ReachabilityMetadata();

    private final List<Path> classpath;

    private StaticLink staticLink = StaticLink.NONE;

    private String mainClass;

    private final List<String> extraParams = new LinkedList<>();

    private boolean includesAllResources = false;

    private JkNativeCompilation(List<Path> classpath) {
        this.classpath = classpath;
    }

    /**
     * Creates a native compilation of the specified classpath. The first entry is expected to be the
     * main class dir or jar.
     */
    public static JkNativeCompilation ofClasspath(List<Path> classpath) {
        return new JkNativeCompilation(classpath);
    }

    /**
     * Sets the static linking mode. Default is {@link StaticLink#NONE}.
     */
    public JkNativeCompilation setStaticLinkage(StaticLink staticLink) {
        this.staticLink = staticLink;
        return this;
    }

    /**
     * Adds raw arguments to the <code>native-image</code> command.
     */
    public JkNativeCompilation addExtraParams(String... params) {
        this.extraParams.addAll(Arrays.asList(params));
        return this;
    }

    /**
     * Sets the main class of the executable.
     */
    public JkNativeCompilation setMainClass(String mainClass) {
        this.mainClass = mainClass;
        return this;
    }

    /**
     * Sets whether all the resources of the classpath are included in the executable. Default is
     * <code>false</code>.
     */
    public JkNativeCompilation setIncludesAllResources(boolean includesAllResources) {
        this.includesAllResources = includesAllResources;
        return this;
    }

    /**
     * Returns the classpath to compile.
     */
    public List<Path> getClasspath() {
        return classpath;
    }

    /**
     * Returns the static linking mode.
     */
    public StaticLink getStaticLinkage() {
        return staticLink;
    }

    /**
     * Returns the folders of the reachability metadata repository that apply to the classpath. The repository
     * is downloaded and extracted first.
     */
    public List<Path> getAotMetadataRepoPaths() {
        return reachabilityMetadata.repoDirsToInclude();
    }

    /**
     * Compiles the classpath into a native executable at the specified file location.
     */
    public void make(Path outputFile) {
        JkLog.startTask("compile-native-executable");

        String nativeImageExe = toolPath().toString();
        JkLog.verbose("Use native-image executable %s for compiling to native.", nativeImageExe);
        JkProcess process = JkProcess.of(nativeImageExe);
        List<String> params = getNativeImageParams(outputFile.toString(), JkPathSequence.of(classpath).toPath());

        if (!JkLog.isVerbose()) {
            JkLog.info("Invoking nativeImage tool. This can takes several minutes. Please be patient.");
            JkLog.info("Use the `%s` option to show progress during the build. Native compilation started at %s.",
                    JkAnsi.yellow("--verbose"),
                    JkUtilsTime.now("HH:mm:ss"));
        }
        JkLog.verbose(JkUtilsString.formatOptions(params));
        process = process
                .setInheritIO(false)
                .setLogWithJekaDecorator(JkLog.isVerbose())
                .setDestroyAtJvmShutdown(true);
        exec(process, params);
        JkLog.info("Native executable generated. Run with: %s", JkAnsi.yellow(outputFile.toString()));
        JkLog.endTask();
    }

    /**
     * Returns the arguments to pass to <code>native-image</code>.
     *
     * @param outputFile The path of the executable to produce.
     * @param classpathAsString The classpath, as a path string. Can be blank.
     */
    public List<String> getNativeImageParams(String outputFile, String classpathAsString) {
        List<String> params = new LinkedList<>();

        params.add("--no-fallback");
        params.add("-H:+UnlockExperimentalVMOptions");

        if (!JkUtilsString.isBlank(classpathAsString)) {
            params.add("-classpath");
            params.add(classpathAsString);
        }

        if (staticLink == StaticLink.MUSL) {
            params.add("--static");
            params.add("--libc=musl");
        } else if (staticLink == StaticLink.MOSTLY) {
            params.add("--static-nolibc");
        }
        if (JkLog.isDebug()) {
            params.add("--verbose");
        }
        if (!JkUtilsString.isBlank(mainClass)) {
            params.add("-H:Class=" + mainClass);
        }
        params.add("-o");
        params.add(outputFile);

        // Resource bundles
        boolean hasMessageBundle = false;
        final Path resourceBundle;
        if (!classpath.isEmpty()) {
            Path mainDir = classpath.get(0);
            JkPathTree pathTree = JkPathTree.of(mainDir);
            resourceBundle = pathTree.get("MessagesBundle.properties");
        } else {
            resourceBundle = null;
        }
        if (resourceBundle != null && Files.exists(resourceBundle)) {
            hasMessageBundle = true;
            JkLog.verbose("Found MessagesBundle to include in the native image.");
        }
        if (hasMessageBundle) {
            params.add("-H:IncludeResourceBundles=MessagesBundle");
        }

        // All resources
        if (includesAllResources) {
            String regexp = classpathResourcesRegex();
            if (!regexp.isEmpty()) {
                params.add("-H:IncludeResources=" + regexp);
            }
        }

        String reachabilityArg = reachabilityMetadata.repoDirsToIncludeAsString();
        if (!reachabilityArg.isEmpty()) {
            params.add("-H:ConfigurationFileDirectories="+reachabilityArg);
        }
        params.addAll(this.extraParams);
        return params;
    }

    /*
     * Runs the process with the specified params, passed in a temporary argument file when they are too long
     * for a command line. Non-private for testing.
     */
    static JkProcResult exec(JkProcess process, List<String> params) {
        if (String.join(" ", params).length() <= 2048) {  // error thrown when cmd line is too large
            return process.addParams(params).exec();
        }
        Path argFile = JkUtilsPath.createTempFile("jeka-native-image-cp", ".txt");
        try {
            JkPathFile.of(argFile).write(toArgFileContent(params));
            return process.addParams("@" + argFile).exec();
        } finally {
            JkUtilsPath.deleteIfExistsSafely(argFile);
        }
    }

    /**
     * Returns the specified native-image arguments as the content of an argument file, to pass as <code>@file</code>.
     * Each argument is quoted: in an argument file, whitespaces separate arguments and '#' starts a comment,
     * outside quotes. In quotes, '\' is an escape character.
     */
    public static String toArgFileContent(List<String> args) {
        return args.stream()
                .map(arg -> "\"" + arg.replace("\\", "\\\\").replace("\"", "\\\"") + "\"")
                .collect(Collectors.joining(" "));
    }

    /*
     * Matches the resources of the classpath by name. A regex matching any non-class name would also match the
     * resources of the JDK modules, which made executables of over 200 MB. Characters other than letters, digits,
     * '/', '_' and '-' are matched by '.': the regex then needs no escaping, in an argument file as on Docker.
     */
    String classpathResourcesRegex() {
        Set<String> names = new TreeSet<>();
        for (Path entry : classpath) {
            if (Files.isDirectory(entry)) {
                names.addAll(resourceNames(JkPathTree.of(entry)));
            } else if (Files.isRegularFile(entry)) {
                try (JkZipTree zipTree = JkZipTree.of(entry)) {
                    names.addAll(resourceNames(zipTree));
                }
            }
        }
        if (names.isEmpty()) {
            return "";
        }
        return names.stream()
                .map(name -> name.replaceAll("[^A-Za-z0-9/_-]", "."))
                .collect(Collectors.joining("|", "^(", ")$"));
    }

    private static List<String> resourceNames(JkAbstractPathTree<?> tree) {
        try (Stream<Path> paths = tree.stream().excludeDirectories().relativizeFromRoot()) {
            return paths
                    .map(path -> path.toString().replace(path.getFileSystem().getSeparator(), "/"))
                    .filter(name -> !name.endsWith(".class"))
                    .toList();
        }
    }

    private static Path toolPath() {
        String envValue = System.getenv("JEKA_GRAALVM_HOME");

        // Check if GraalVM home is explicitly specified
        if (!JkUtilsString.isBlank(envValue)) {

            // If defined as DOWNLOAD_XX, then download from internet
            if (envValue.startsWith(DOWNLOAD_)) {
                String version = envValue.substring(DOWNLOAD_.length());
                Path graalvmHome = JkUtilsJdk.getJdk("graalvm", version);
                JkLog.verbose("Honor environment variable %s=%s by downloading GraalVM from the internet, " +
                                "if not present in cache.", JEKA_GRAALVM_HOME, envValue);
                return toolPath(graalvmHome);
            }
            Path result = toolPath(Paths.get(envValue));
            JkUtilsAssert.state(Files.exists(result), "Can't find %s executable from %s. Fix the value of " +
                    "%s environment variable.", result.getFileName(), envValue, JEKA_GRAALVM_HOME);
            JkLog.verbose("Honor environment variable %s=%s by using GraalVM home: %s.", JEKA_GRAALVM_HOME, envValue,
                    envValue);
            return result;
        }

        // Check if current JDK is GRAALVM
        Path candidate = currentJavaHomeToolPath();
        if (Files.exists(candidate)) {
            JkLog.verbose("Use native-image tool present in the current java home.");
            return candidate;
        }

        // Download from internet in last resort
        JkLog.verbose("Use GraalVM default version %s.", DEFAULT_GRAALVM_VERSION);
        Path graalvmHome = JkUtilsJdk.getJdk("graalvm", DEFAULT_GRAALVM_VERSION);
        return toolPath(graalvmHome);
    }

    private static Path currentJavaHomeToolPath() {
        return toolPath(JkJavaProcess.CURRENT_JAVA_HOME);
    }

    private static Path toolPath(Path javaHome) {
        String execName = JkUtilsSystem.IS_WINDOWS ? "native-image.cmd" : "native-image";
        Path candidate = javaHome.resolve("bin").resolve(execName);
        if (!Files.exists(candidate)) {
            candidate = javaHome.getParent().resolve("bin").resolve(execName);
        }
        return candidate;
    }

    /*
     * Returns the name of the metadata folder, in the artifact dir of the reachability metadata repo, to use
     * for the specified version of the library, or null if none applies.
     * Follows the index.json of the artifact dir, as the GraalVM build tools do: the entry testing this version,
     * otherwise the one whose 'default-for' matches it, otherwise the 'latest' one. A pre-release is only picked
     * for a pre-release version.
     */
    static String findMetadataVersion(Path artifactDir, String version) {
        List<String> dirs;
        try (Stream<Path> allVersions = Files.list(artifactDir)){
            dirs = allVersions
                    .filter(Files::isDirectory)
                    .map(Path::getFileName)
                    .map(Path::toString)
                    .sorted(JkVersion.VERSION_COMPARATOR)
                    .collect(Collectors.toList());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (dirs.contains(version)) {
            return version;
        }
        boolean acceptPreRelease = isPreRelease(version);
        Path indexFile = artifactDir.resolve("index.json");
        if (Files.isRegularFile(indexFile)) {
            List<Map<String, Object>> entries = parseIndex(indexFile);
            List<String> candidates = new LinkedList<>();
            entries.stream()
                    .filter(entry -> entry.get("tested-versions") instanceof List
                            && ((List<?>) entry.get("tested-versions")).contains(version))
                    .map(entry -> (String) entry.get(METADATA_VERSION))
                    .forEach(candidates::add);
            entries.stream()
                    .filter(entry -> entry.get("default-for") instanceof String
                            && version.matches((String) entry.get("default-for")))
                    .map(entry -> (String) entry.get(METADATA_VERSION))
                    .forEach(candidates::add);
            entries.stream()
                    .filter(entry -> Boolean.TRUE.equals(entry.get("latest")))
                    .map(entry -> (String) entry.get(METADATA_VERSION))
                    .filter(metadataVersion -> acceptPreRelease || !isPreRelease(metadataVersion))
                    .forEach(candidates::add);
            Optional<String> result = candidates.stream()
                    .filter(Objects::nonNull)
                    .filter(dirs::contains)
                    .findFirst();
            if (result.isPresent()) {
                return result.get();
            }
        }
        for (int i = dirs.size() - 1; i >= 0; i--) {
            if (acceptPreRelease || !isPreRelease(dirs.get(i))) {
                return dirs.get(i);
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> parseIndex(Path indexFile) {
        try {
            List<Object> entries = JkJson.of().parse(JkPathFile.of(indexFile).readAsString(), List.class);
            return entries.stream()
                    .filter(Map.class::isInstance)
                    .map(entry -> (Map<String, Object>) entry)
                    .collect(Collectors.toList());
        } catch (RuntimeException e) {
            JkLog.warn("Cannot read %s: %s", indexFile, e.getMessage());
            return Collections.emptyList();
        }
    }

    // Alpha, beta, milestone, release candidate, preview, early access or snapshot.
    static boolean isPreRelease(String version) {
        String[] tokens = version.toLowerCase(Locale.ROOT)
                .split("[.\\-_+]|(?<=\\d)(?=\\D)|(?<=\\D)(?=\\d)");
        List<String> preReleaseQualifiers = Arrays.asList("alpha", "a", "beta", "b", "milestone", "m", "rc", "cr",
                "preview", "ea", "snapshot");
        return Arrays.stream(tokens).anyMatch(preReleaseQualifiers::contains);
    }

    /**
     * Settings of the GraalVM reachability metadata repository.
     */
    public class ReachabilityMetadata {

        private boolean useRepo = true;

        // The version of the metadata repo to download.
        private String repoVersion = DEFAULT_REPO_VERSION;

        // repos for downloading reachability metadata
        private JkRepoSet downloadRepos = JkRepo.ofMavenCentral().toSet();

        private Path extractDir = Paths.get(JkConstants.OUTPUT_PATH + "/graalvm-reachability-metadata-repo");

        // Dependencies for which looking for reachability metadata.
        // This should contain all transitive dependencies used at runtime
        private Collection<JkCoordinate> dependencies;

        // Modules whose metadata of the repository is not applied
        private final Set<JkModuleId> excludedModules = new LinkedHashSet<>();

        /**
         * Sets whether the reachability metadata repository is used. Default is <code>true</code>.
         */
        public ReachabilityMetadata setUseRepo(boolean useRepo) {
            this.useRepo = useRepo;
            return this;
        }

        /**
         * Sets the version of the reachability metadata repository to download. Default is
         * {@value JkNativeCompilation#DEFAULT_REPO_VERSION}.
         */
        public ReachabilityMetadata setRepoVersion(String repoVersion) {
            this.repoVersion = repoVersion;
            return this;
        }

        /**
         * Sets the directory where the metadata repository is extracted. Its content is deleted at each extraction.
         */
        public ReachabilityMetadata setExtractDir(Path extractDir) {
            this.extractDir = extractDir;
            return this;
        }

        /**
         * Sets the dependencies, including the transitive runtime ones, to look up metadata for. If not set, they are
         * inferred from the paths of the classpath jars in the JeKa cache.
         */
        public ReachabilityMetadata setDependencies(Collection<JkCoordinate> dependencies) {
            this.dependencies =  dependencies;
            return this;
        }

        /**
         * Sets the repositories to download the metadata repository from. Default is Maven Central.
         */
        public ReachabilityMetadata setDownloadRepos(JkRepoSet downloadRepos) {
            this.downloadRepos = downloadRepos;
            return this;
        }

        /**
         * Excludes the specified modules from the reachability metadata repository: their metadata is not applied,
         * whatever their version. Use it when the metadata of a library breaks the native executable, instead of
         * turning the whole repository off.
         *
         * @param moduleIds Modules as <code>group:artifact</code>, e.g.
         *                  <code>org.springdoc:springdoc-openapi-starter-webmvc-ui</code>. An argument can hold
         *                  several modules separated with commas. Null and blank arguments are ignored.
         */
        public ReachabilityMetadata addExcludedModules(String... moduleIds) {
            Arrays.stream(moduleIds)
                    .filter(Objects::nonNull)
                    .flatMap(moduleId -> Arrays.stream(moduleId.split(",")))
                    .map(String::trim)
                    .filter(moduleId -> !moduleId.isEmpty())
                    .map(JkModuleId::of)
                    .forEach(excludedModules::add);
            return this;
        }

        /**
         * Returns the modules excluded from the reachability metadata repository.
         */
        public Set<JkModuleId> getExcludedModules() {
            return Collections.unmodifiableSet(excludedModules);
        }

        private String repoDirsToIncludeAsString() {
            List<String> pathStrings = repoDirsToInclude().stream()
                    .map(Path::toString)
                    .collect(Collectors.toList());
            return String.join(",", pathStrings);
        }

        private List<Path> repoDirsToInclude() {
            if (!useRepo) {
                return Collections.emptyList();
            }
            extractReachabilityMetadata();
            Repo repo = new Repo(extractDir);
            if (dependencies != null) {
                JkLog.verbose("Extracting reachability metadata from resolved dependencies");
                return dependencies.stream()
                        .map(repo::metadataFolderFor)
                        .filter(Objects::nonNull)
                        .collect(Collectors.toList());
            } else if (classpath != null) {
                JkLog.verbose("Extracting reachability metadata from classpath");
                return classpath.stream()
                        .map(repo::inferCoordinateFromPath)
                        .filter(Objects::nonNull)
                        .map(repo::metadataFolderFor)
                        .filter(Objects::nonNull)
                        .collect(Collectors.toList());
            } else {
                JkLog.warn("No dependencies were supplied, and no classpath was declared. " +
                        "Unable to find any reachability metadata.");
                return Collections.emptyList();
            }
        }

        private void extractReachabilityMetadata() {
            Path zip = reachabilityMetadataZipRepoPath();

            // Otherwise, the folders of a previously extracted version would be used
            JkPathTree.of(extractDir).deleteRootIfExist();
            try (JkZipTree zipTree = JkZipTree.of(zip)) {
                zipTree.copyTo(extractDir, StandardCopyOption.REPLACE_EXISTING);
            }
        }

        private Path reachabilityMetadataZipRepoPath() {
            return JkCoordinateFileProxy.of(downloadRepos, reachabilityMetadataZipRepo(repoVersion)).get();
        }

        private JkCoordinate reachabilityMetadataZipRepo(String version) {
            return JkCoordinate.of("org.graalvm.buildtools:graalvm-reachability-metadata:repository:zip:%s", version);
        }


        private class Repo {

            private final Path repoRoot;

            private Repo(Path repoRoot) {
                this.repoRoot = repoRoot;
            }

            Path metadataFolderFor(JkCoordinate coordinate) {
                if (excludedModules.contains(coordinate.getModuleId())) {
                    JkLog.verbose("Reachability metadata of %s is excluded: not used.", coordinate.getModuleId());
                    return null;
                }
                String group = coordinate.getModuleId().getGroup();
                Path groupDir = repoRoot.resolve(group);
                if (!Files.exists(groupDir) || !Files.isDirectory(groupDir)) {
                    return null;
                }
                Path artifactDir = groupDir.resolve(coordinate.getModuleId().getName());
                if (!Files.exists(artifactDir) || !Files.isDirectory(artifactDir)) {
                    return null;
                }
                return findDirForVersion(artifactDir, coordinate);
            }

            private Path findDirForVersion(Path artifactDir, JkCoordinate coordinate) {
                String version = coordinate.getVersion().getValue();
                String metadataVersion = JkNativeCompilation.findMetadataVersion(artifactDir, version);
                if (metadataVersion == null) {
                    JkLog.debug("No Reachability metadata could be found for %s", coordinate.getModuleId());
                    return null;
                }
                if (FAULTY_METADATA.contains(coordinate.getModuleId().toColonNotation() + ":" + metadataVersion)) {
                    JkLog.verbose("Reachability metadata %s of %s is known to break native executables: not used.",
                            metadataVersion, coordinate.getModuleId());
                    return null;
                }
                if (!metadataVersion.equals(version)) {
                    JkLog.verbose("Reachability metadata could not find version for %s. Use version %s instead.",
                            coordinate, metadataVersion);
                }
                return artifactDir.resolve(metadataVersion);
            }

            private JkCoordinate inferCoordinateFromPath(Path jarFile) {
                String fileName = jarFile.getFileName().toString();
                String extensionLessName = JkUtilsString.substringBeforeLast(fileName, ".jar");
                if (extensionLessName.isEmpty()) {
                    return null;
                }
                Path parent = jarFile.getParent();
                if (parent == null || !"jars".equals(parent.getFileName().toString())) {
                    return null;
                }
                Path artifactDir = parent.getParent();
                if (artifactDir == null) {
                    return null;
                }
                Path groupDir = artifactDir.getParent();
                if (groupDir == null) {
                    return null;
                }
                // The file is named [artifact]-[version].jar, and the version may contain '-'
                String prefix = artifactDir.getFileName().toString() + "-";
                if (!extensionLessName.startsWith(prefix)) {
                    return null;
                }
                String version = extensionLessName.substring(prefix.length());
                if (version.isEmpty()) {
                    return null;
                }

                return JkCoordinate.of(
                        groupDir.getFileName().toString(),
                        artifactDir.getFileName().toString(),
                        version);
            }

        }
    }

}
