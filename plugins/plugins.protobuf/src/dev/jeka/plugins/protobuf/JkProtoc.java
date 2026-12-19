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

package dev.jeka.plugins.protobuf;

import dev.jeka.core.api.depmanagement.*;
import dev.jeka.core.api.file.JkPathFile;
import dev.jeka.core.api.file.JkPathTreeSet;
import dev.jeka.core.api.file.JkZipTree;
import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.system.JkProcResult;
import dev.jeka.core.api.system.JkProcess;
import dev.jeka.core.internal.utils.AssertUtils;
import dev.jeka.core.internal.utils.PathUtils;
import dev.jeka.core.internal.utils.StringUtils;
import dev.jeka.core.api.system.JkException;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A wrapper over the protoc compiler. <p>
 *
 * Runs the official <code>protoc</code> executable, published on Maven Central as
 * <code>com.google.protobuf:protoc:&lt;version&gt;:&lt;platform&gt;@exe</code>. The executable matching the
 * running OS and architecture is downloaded from the repositories, and cached.
 */
public class JkProtoc {

    /**
     * Module coordinate that should be included in the project as a compile-time dependency in order
     * to use the generated classes.
     */
    public static final JkModuleId PROTOBUF_MODULE = JkModuleId.of("com.google.protobuf:protobuf-java");

    /**
     * Module of the protoc executables, published with one classifier per platform.
     */
    public static final JkModuleId PROTOC_MODULE = JkModuleId.of("com.google.protobuf:protoc");

    /**
     * Default version of protoc, and of protobuf-java. Maven Central publishes both with the same version
     * (e.g. <code>4.36.2</code>, for which <code>protoc --version</code> prints <code>libprotoc 36.2</code>).
     */
    public static final String DEFAULT_VERSION = "4.36.2";

    /**
     * @deprecated protoc-jar is no longer used: protoc is now the official executable of
     * {@link #PROTOC_MODULE}. Use {@link #DEFAULT_VERSION}.
     */
    @Deprecated
    public static final String PROTOC_JAR_VERSION = "3.11.4";

    // Platforms for which protoc executables are published on Maven Central, as of 4.36.2
    static final List<String> SUPPORTED_CLASSIFIERS = Collections.unmodifiableList(Arrays.asList(
            "linux-x86_64", "linux-aarch_64", "linux-x86_32", "linux-ppcle_64", "linux-s390_64",
            "osx-x86_64", "osx-aarch_64",
            "windows-x86_64", "windows-x86_32"));

    // protoc-jar option selecting the protoc version, e.g. '-v3.11.4'
    private static final Pattern PROTOC_JAR_VERSION_OPTION = Pattern.compile("-v(\\d.*)");

    // protoc-jar option adding the well-known types (google/protobuf/*.proto) to the proto path
    private static final String PROTOC_JAR_STD_TYPES_OPTION = "--include_std_types";

    // GitHub release version of protoc, as '36.2', that Maven Central publishes as '4.36.2'
    private static final Pattern GITHUB_VERSION = Pattern.compile("(\\d+)\\.(\\d+)");

    // options to be passed to the protoc compiler. see https://protobuf.dev/reference/
    private final List<String> protocOptions = new LinkedList<>();

    private String protocVersion = DEFAULT_VERSION;

    private boolean logCommand = true;

    private boolean logOutput;

    private JkRepoSet repos = JkRepo.ofMavenCentral().toSet();

    // For tests: the protoc executable to run, instead of the downloaded one
    private Path protocExecutable;

    private JkProtoc() {
    }

    /**
     * Creates a {@link JkProtoc} without option. An output option, as {@link #setJavaOutputDir(Path)}, must be set
     * before compiling.
     */
    public static JkProtoc of() {
        return new JkProtoc();
    }

    /**
     * Creates a {@link JkProtoc} generating Java sources into the specified directory.
     */
    public static JkProtoc ofJava(Path outputPath) {
        return of().setJavaOutputDir(outputPath);
    }

    /**
     * Compiles the proto files of the specified tree set. The root of each tree is added to the proto path.
     * @param protoFiles The proto files to compile.
     * @param extraOptions Extra options to pass to the protoc compiler.
     */
    public void compile(JkPathTreeSet protoFiles, String ... extraOptions) {
        List<String> extraOps = new LinkedList<>(Arrays.asList(extraOptions));
        protoFiles.getRootDirsOrZipFiles().forEach(dir -> extraOps.add("--proto_path=" + dir));
        compile(protoFiles.getRelativeFiles(), extraOps.toArray(new String[0]));
    }

    /**
     * Compiles all the files of the specified directory, which is added to the proto path.
     * @param protoFileDir The directory containing the proto files to compile.
     * @param extraOptions Extra options to pass to the protoc compiler.
     */
    public void compile(Path protoFileDir, String ... extraOptions) {
        compile(JkPathTreeSet.ofRoots(protoFileDir), extraOptions);
    }

    /**
     * Compiles the specified proto files. The executable is downloaded on first use.
     * @param protoFiles The proto files to compile.
     * @param extraOptions Extra options to pass to the protoc compiler.
     * @throws IllegalStateException if no output directory option (<code>--java_out</code>,
     *                               <code>--python_out</code> or <code>--cpp_out</code>) is set.
     * @throws JkException if protoc exits with an error, or if no protoc executable exists for the platform.
     */
    public void compile(List<Path> protoFiles, String ...extraOptions) {
        List<Path> outDirs = outDirs();
        AssertUtils.state(!outDirs.isEmpty(), "No output directory has been specified.");
        if (protoFiles.isEmpty()) {
            JkLog.info("No proto file to compile.");
            return;
        }
        outDirs.forEach(PathUtils::createDirectories);

        // Options of protoc-jar, the former implementation, are translated
        List<String> allOptions = new LinkedList<>(protocOptions);
        allOptions.addAll(Arrays.asList(extraOptions));
        String version = this.protocVersion;
        boolean includeStdTypes = false;
        for (Iterator<String> it = allOptions.iterator(); it.hasNext(); ) {
            String option = it.next();
            Matcher matcher = PROTOC_JAR_VERSION_OPTION.matcher(option);
            if (matcher.matches()) {
                version = matcher.group(1);
                JkLog.warn("Protoc option '%s' is deprecated: set the protoc version instead " +
                        "(@protobuf.protocVersion=%s).", option, version);
                it.remove();
            } else if (PROTOC_JAR_STD_TYPES_OPTION.equals(option)) {
                includeStdTypes = true;
                it.remove();
            }
        }
        version = toMavenVersion(version);
        if (includeStdTypes) {
            allOptions.add("--proto_path=" + stdTypesDir(version));
        }

        Path exe = protocExecutable != null ? protocExecutable : downloadedExecutable(version);
        JkProcess process = JkProcess.of(exe.toString())
                .addParams(allOptions)
                .setLogCommand(logCommand)
                .setLogWithJekaDecorator(logOutput)
                .setCollectStdout(true)
                .setCollectStderr(true)
                .setFailOnError(false);
        for (Path file : protoFiles) {
            process.addParams(file.toString());
        }
        JkProcResult result = process.exec();
        if (result.getExitCode() != 0) {
            throw new JkException("Protoc %s exited with code %s:%n%s%s", version, result.getExitCode(),
                    result.getStdoutAsString(), result.getStderrAsString());
        }
        JkLog.info("Protocol buffer compiled " + protoFiles.size() + " files to " + outDirs + ".");
    }

    /*
     * Returns the path of the protoc executable of the specified version, for the running platform.
     * Downloads it from the repositories if it is not in the cache.
     */
    private Path downloadedExecutable(String version) {
        String classifier = platformClassifier(System.getProperty("os.name"), System.getProperty("os.arch"));
        String mavenVersion = toMavenVersion(version);
        boolean windows = classifier.startsWith("windows");
        Path result = JkLocator.getCacheDir().resolve("protoc").resolve(mavenVersion)
                .resolve("protoc-" + mavenVersion + "-" + classifier + (windows ? ".exe" : ""));
        if (Files.exists(result)) {
            return result;
        }
        JkCoordinate coordinate = JkCoordinate.of(PROTOC_MODULE, mavenVersion).withClassifierAndType(classifier, "exe");
        Path downloaded;
        try {
            downloaded = JkCoordinateFileProxy.of(repos, coordinate).get();
        } catch (IllegalStateException e) {
            throw new JkException("Cannot download protoc %s for platform '%s' (%s) from %s. Check that this " +
                    "version exists at https://repo1.maven.org/maven2/com/google/protobuf/protoc/%s/",
                    mavenVersion, classifier, e.getMessage(), repos, mavenVersion);
        }
        // Copied, so that the file of the repository cache stays as downloaded
        try {
            Files.createDirectories(result.getParent());
            Path temp = Files.createTempFile(result.getParent(), "protoc", ".tmp");
            Files.copy(downloaded, temp, StandardCopyOption.REPLACE_EXISTING);
            if (!windows) {
                JkPathFile.of(temp).setPosixExecPermissions(true, false, false);
            }
            Files.move(temp, result, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return result;
    }

    /**
     * Returns the classifier of the protoc executable for the specified OS and architecture, as given by
     * the <code>os.name</code> and <code>os.arch</code> system properties.
     * @throws JkException if no protoc executable is published for this platform.
     */
    static String platformClassifier(String osName, String osArch) {
        String os = osName == null ? "" : osName.toLowerCase(Locale.ROOT);
        String arch = osArch == null ? "" : osArch.toLowerCase(Locale.ROOT);
        final String osPart;
        if (os.startsWith("windows")) {
            osPart = "windows";
        } else if (os.startsWith("mac") || os.startsWith("darwin")) {
            osPart = "osx";
        } else if (os.startsWith("linux")) {
            osPart = "linux";
        } else {
            osPart = os;
        }
        final String archPart;
        switch (arch) {
            case "amd64": case "x86_64": case "x64":
                archPart = "x86_64"; break;
            case "aarch64": case "arm64":
                archPart = "aarch_64"; break;
            case "x86": case "i386": case "i486": case "i586": case "i686":
                archPart = "x86_32"; break;
            case "ppc64le":
                archPart = "ppcle_64"; break;
            case "s390x":
                archPart = "s390_64"; break;
            default:
                archPart = arch;
        }
        String classifier = osPart + "-" + archPart;
        if (!SUPPORTED_CLASSIFIERS.contains(classifier)) {
            throw new JkException("No protoc executable is published for this platform (os.name=%s, os.arch=%s). " +
                    "Supported platforms: %s.", osName, osArch, String.join(", ", SUPPORTED_CLASSIFIERS));
        }
        return classifier;
    }

    /**
     * Returns the version of <code>com.google.protobuf:protoc</code> for the specified version. A version of a
     * protoc GitHub release, as <code>36.2</code>, is translated to its Maven Central one,
     * as <code>4.36.2</code>.
     */
    static String toMavenVersion(String version) {
        AssertUtils.argument(!StringUtils.isBlank(version), "The protoc version cannot be blank.");
        String trimmed = version.trim();
        Matcher matcher = GITHUB_VERSION.matcher(trimmed);
        if (matcher.matches()) {
            int major = Integer.parseInt(matcher.group(1));
            if (major >= 26) {
                return "4." + trimmed;
            }
            if (major >= 22) {
                return "3." + trimmed;
            }
        }
        return trimmed;
    }

    // Extracts the well-known types (google/protobuf/*.proto) from protobuf-java
    private Path stdTypesDir(String version) {
        Path dir = JkLocator.getCacheDir().resolve("protoc").resolve(version).resolve("include");
        if (Files.exists(dir.resolve("google/protobuf/descriptor.proto"))) {
            return dir;
        }
        Path jar = JkCoordinateFileProxy.of(repos, JkCoordinate.of(PROTOBUF_MODULE, version)).get();
        try (JkZipTree zipTree = JkZipTree.of(jar)) {
            zipTree.andMatching("google/protobuf/*.proto").copyTo(dir, StandardCopyOption.REPLACE_EXISTING);
        }
        return dir;
    }

    /**
     * Sets the directory of the generated Java sources. Shortcut for option <code>--java_out=PATH</code>.
     */
    public JkProtoc setJavaOutputDir(Path path) {
        return addOptions("--java_out=" + path.normalize());
    }

    /**
     * Adds a directory where to search for imports. Shortcut for option <code>--proto_path=PATH</code>.
     */
    public JkProtoc addProtoPath(Path path) {
        return addOptions("--proto_path=" + path.normalize());
    }

    /**
     * Adds options to pass to the protoc compiler (see <code>protoc --help</code>).<p>
     * For compatibility with protoc-jar, the former implementation, <code>-v&lt;version&gt;</code> sets the protoc
     * version (deprecated), and <code>--include_std_types</code> adds the well-known types
     * (<code>google/protobuf/*.proto</code>) to the proto path.
     */
    public JkProtoc addOptions(String ...options) {
        this.protocOptions.addAll(Arrays.asList(options));
        return this;
    }

    /**
     * Sets the repositories to fetch the protoc executable from.
     * Default is Maven Central.
     */
    public JkProtoc setRepos(JkRepoSet repos) {
        this.repos = repos;
        return this;
    }

    /**
     * Sets the version of protoc, as a version of <code>com.google.protobuf:protoc</code> (e.g. <code>4.36.2</code>).
     * A version of a protoc GitHub release, as <code>36.2</code>, is accepted too.
     * Default is {@link #DEFAULT_VERSION}.
     */
    public JkProtoc setProtocVersion(
            @JkDepSuggest(versionOnly = true, hint = "com.google.protobuf:protoc:") String protocVersion) {
        this.protocVersion = protocVersion;
        return this;
    }

    /**
     * @deprecated protoc-jar is no longer used. Use {@link #setProtocVersion(String)}: protoc-jar versions
     * were the versions of protoc.
     */
    @Deprecated
    public JkProtoc setProtocJarVersion(String protocJarVersion) {
        return setProtocVersion(protocJarVersion);
    }

    /**
     * Sets whether the protoc command line is logged. Default is <code>true</code>.
     */
    public JkProtoc setLogCommand(boolean logCommand) {
        this.logCommand = logCommand;
        return this;
    }

    /**
     * Sets whether the output of protoc is logged as it runs. Default is <code>false</code>: the output is only
     * shown when protoc fails.
     */
    public JkProtoc setLogOutput(boolean logOutput) {
        this.logOutput = logOutput;
        return this;
    }

    // For tests
    JkProtoc setProtocExecutable(Path protocExecutable) {
        this.protocExecutable = protocExecutable;
        return this;
    }

    private Optional<String> getOptionValue(String prefix) {
        return protocOptions.stream()
                .filter(option -> option.startsWith(prefix))
                .map(option -> StringUtils.substringAfterFirst(option, prefix))
                .findFirst();
    }

    private List<Path> outDirs() {
        final List<Path> result = new LinkedList<>();
        getOptionValue("--java_out=").ifPresent(value -> result.add(Paths.get(value)));
        getOptionValue("--python_out=").ifPresent(value -> result.add(Paths.get(value)));
        getOptionValue("--cpp_out=").ifPresent(value -> result.add(Paths.get(value)));
        return result;
    }

}
