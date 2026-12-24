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

package dev.jeka.core.api.scaffold;

import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.internal.scaffold.ShellScripts;
import dev.jeka.core.api.depmanagement.*;
import dev.jeka.core.api.file.JkPathFile;
import dev.jeka.core.api.java.JkJavaVersion;
import dev.jeka.core.api.system.JkInfo;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.internal.utils.*;

import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.file.*;
import java.util.*;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.stream.Collectors;

/**
 * Base class for scaffolding: creates the <i>jeka-src</i> folder, <i>jeka.properties</i>, <i>.gitignore</i>,
 * shell scripts and the registered file entries. Existing files are kept untouched.
 */
public abstract class JkScaffold {

    private static final String JEKA_PS1 = "jeka.ps1";

    /**
     * Value of the JeKa version meaning that no <code>jeka.version</code> property is written.
     */
    public static final String UNSPECIFIED_JEKA_VERSION = "NO";

    private static final String JEKA_WORK_IGNORE = "/.jeka-work";

    private static final String JEKA_OUTPUT_IGNORE = "/jeka-output";

    // Local, uncommitted values: jeka.local.properties
    private static final String LOCAL_PROPERTIES_IGNORE = "*.local.properties";

    private static final List<String> MAVEN_GRADLE_FILES = List.of("pom.xml", "build.gradle", "build.gradle.kts",
            "settings.gradle", "settings.gradle.kts");

    private static final String LAST_VERSION_OF_TOKEN = "${lastVersionOf:";

    /**
     * Version of JUnit used in scaffolded projects.
     */
    @JkDepSuggest(versionOnly = true, hint = "org.junit:junit-bom")
    public static final String JUNIT_VERSION = "6.1.3";

    /**
     * The folder where files are generated.
     */
    protected final Path baseDir;

    // Resolved on first use: reading the repositories may fail or warn, which only scaffolding must do
    private final Supplier<JkRepoSet> downloadReposSupplier;

    private JkRepoSet downloadRepos;

    /**
     * The files to generate, in addition to the standard ones.
     */
    public final List<JkFileEntry> fileEntries = new LinkedList<>();

    private String jekaVersion;

    private String jekaDistribRepo;

    private String jekaDistribLocation;

    private String javaVersion = JkJavaVersion.LAST_LTS.toString();

    private String jekaPropsContent = "";

    // Properties explicitly requested by the user, to add to jeka.properties even if it already exists
    private final List<String> requestedJekaProps = new LinkedList<>();

    // If not null, we take this file content as is and ignore other settings
    private Path rawJekaPropsPath;

    private UnaryOperator<String> jekaPropCustomizer = s -> s;

    // Files written by this scaffold, relative to the base dir
    private final Set<String> createdFiles = new TreeSet<>();

    /**
     * Creates a scaffold generating files in the specified folder, and looking up versions in the specified
     * repositories.
     */
    protected JkScaffold(Path baseDir, JkRepoSet downloadRepos) {
        this(baseDir, () -> downloadRepos);
    }

    /**
     * Creates a scaffold generating files in the specified folder, and looking up versions in the repositories
     * given by the specified supplier. It is called only when the scaffold needs them.
     */
    protected JkScaffold(Path baseDir, Supplier<JkRepoSet> downloadRepos) {
        super();
        this.baseDir= baseDir;
        this.downloadReposSupplier = downloadRepos;
    }

    /**
     * Creates a scaffold generating files in the specified folder, and looking up versions in the download
     * repositories configured in the global properties.
     */
    protected JkScaffold(Path baseDir) {
        this(baseDir, () -> JkRepoProperties.ofGlobalProperties().getDownloadRepos());
    }

    private JkRepoSet downloadRepos() {
        if (downloadRepos == null) {
            downloadRepos = downloadReposSupplier.get();
        }
        return downloadRepos;
    }

    /**
     * Appends the specified content to the generated <i>jeka.properties</i>. Does nothing if the content is blank.
     */
    public JkScaffold addJekaPropsContent(String extraContent) {
        if (StringUtils.isBlank(extraContent)) {
            return this;
        }
        this.jekaPropsContent += extraContent;
        return this;
    }

    /**
     * Adds a property to the generated <i>jeka.properties</i>, formatted as "prop.name=prop.value".
     */
    public JkScaffold addJekaPropValue(String propValue) {
        return addJekaPropsContent(propValue.trim() + "\n");
    }

    /**
     * Same as {@link #addJekaPropValue(String)} but, if a jeka.properties file already exists, the property
     * is appended to it, unless the file already declares it.
     */
    public JkScaffold addRequestedJekaPropValue(String propValue) {
        requestedJekaProps.add(propValue.trim());
        return addJekaPropValue(propValue);
    }

    /**
     * Sets the JeKa version written in <i>jeka.properties</i>. If not set, the latest version found in the
     * repositories is written.
     *
     * @see #UNSPECIFIED_JEKA_VERSION
     */
    public JkScaffold setJekaVersion(String jekaVersion) {
        this.jekaVersion = jekaVersion;
        return this;
    }

    /**
     * Sets the Java version, written as <code>jeka.java.version</code>. Initial value is the last LTS version. A blank
     * version is ignored.
     */
    public JkScaffold setJavaVersion(String javaVersion) {
        if (!StringUtils.isBlank(javaVersion)) {
            this.javaVersion = javaVersion.trim();
        }
        return this;
    }

    /**
     * Sets the path of a file whose content is copied to <i>jeka.properties</i>.
     * <p>
     * If such a path is set, the other settings of the <i>jeka.properties</i> generation are ignored.
     */
    public JkScaffold setRawJekaPropsPath(Path rawJekaPropsPath) {
        this.rawJekaPropsPath = rawJekaPropsPath;
        return this;
    }

    /**
     * Sets the repository, written as <code>jeka.distrib.repo</code>, to download the JeKa distribution from.
     */
    public JkScaffold setJekaDistribRepo(String jekaDistribRepo) {
        this.jekaDistribRepo = jekaDistribRepo;
        return this;
    }

    /**
     * Sets the location, written as <code>jeka.distrib.location</code>, of the JeKa distribution.
     */
    public JkScaffold setJekaDistribLocation(String jekaDistribLocation) {
        this.jekaDistribLocation = jekaDistribLocation;
        return this;
    }

    /**
     * Returns the latest version of the specified module not containing '-' (so excluding snapshots,
     * release candidates...), or the default version if none is found or the lookup fails.
     *
     * @param moduleCoordinate the module, formatted as group:name
     * @param defaultVersion the version returned if no version is found
     */
    public String findLatestStableVersion(String moduleCoordinate, String defaultVersion) {
        try {
            List<String> versions = downloadRepos().findVersionsOf(moduleCoordinate);
            return versions.stream()
                    .filter(version -> !version.contains("-"))
                    .findFirst().orElse(defaultVersion);
        } catch (Exception e) {
            JkLog.warn(e.getMessage());
            JkLog.warn("Cannot find latest version for '%s, choose default : %s ", moduleCoordinate, defaultVersion);
            return defaultVersion;
        }
    }

    /**
     * Returns the JUnit dependencies to write in the generated dependencies.
     */
    protected List<String> getJUnitDeps() {
        String jupiterModuleId = "org.junit.jupiter:junit-jupiter";
        return Collections.singletonList(jupiterModuleId);
    }

    /**
     * Returns the JeKa version set with {@link #setJekaVersion(String)}, possibly <code>null</code>.
     */
    protected String getJekaVersion() {
        return jekaVersion;
    }

    /**
     * Runs the scaffolding: <i>jeka-src</i> folder, <i>jeka.properties</i>, <i>.gitignore</i>, shell scripts
     * and file entries.
     * <p>
     * Existing files are kept untouched, except .gitignore and jeka.properties, which may only be appended to.
     */
    protected void run() {
        // Create 'jeka-src' dir
        final Path jekaSrc = baseDir.resolve(JkLocator.JEKA_SRC_DIR);
        JkLog.verbose("Create %s", jekaSrc);

        PathUtils.createDirectories(jekaSrc);
        createJekaProps();  // Create 'jeka.properties' file
        trackCreation(baseDir.resolve(".gitignore"), this::createOrUpdateGitIgnore);  // Create .gitignore
        trackCreation(baseDir.resolve("jeka"), () ->
                trackCreation(baseDir.resolve("jeka.ps1"), () -> ShellScripts.copy(baseDir, false)));  // Shell scripts
        fileEntries.forEach(extraEntry ->
                trackCreation(baseDir.resolve(extraEntry.relativePath), () -> extraEntry.write(baseDir)));
    }

    /**
     * Writes the specified file as {@link #writeIfAbsent(Path, String)}, and adds it to the files listed by
     * {@link #logCreatedFiles()}.
     *
     * @return <code>true</code> if the file has been written.
     */
    protected final boolean generate(Path file, String content) {
        trackCreation(file, () -> writeIfAbsent(file, content));
        return createdFiles.contains(relativePath(file));
    }

    /**
     * Tells the user, or the coding agent, which files this scaffold has created: no need to look for them.
     */
    protected final void logCreatedFiles() {
        if (!createdFiles.isEmpty()) {
            JkLog.info("Created files:\n  %s", String.join("\n  ", createdFiles));
        }
    }

    /**
     * Displays the content of the specified file if this scaffold has created it: the user, or the coding agent, sees
     * what to change without opening it.
     */
    protected final void logContentIfCreated(Path file) {
        if (createdFiles.contains(relativePath(file))) {
            String content = JkPathFile.of(file).readAsString().strip().replace("\r\n", "\n");
            JkLog.info("%s:\n  %s", relativePath(file), content.replace("\n", "\n  "));
        }
    }

    private void trackCreation(Path file, Runnable creation) {
        boolean absent = !Files.exists(file, LinkOption.NOFOLLOW_LINKS);
        creation.run();
        if (absent && Files.exists(file)) {
            createdFiles.add(relativePath(file));
        }
    }

    private String relativePath(Path file) {
        return baseDir.toAbsolutePath().normalize().relativize(file.toAbsolutePath().normalize()).toString()
                .replace('\\', '/');
    }

    /**
     * Writes the specified content to <i>AGENTS.md</i>, holding the build commands and conventions for coding agents
     * and humans, and a minimal <i>README.md</i>, titled with the name of the base dir, pointing to <i>AGENTS.md</i>.
     * Existing files are kept untouched.
     */
    protected void writeAgentsAndReadme(String agentsContent) {
        List<String> buildFiles = mavenOrGradleFiles();
        if (!buildFiles.isEmpty()) {
            String fileList = buildFiles.stream().map(name -> "`" + name + "`").collect(Collectors.joining(", "));
            agentsContent = agentsContent.replaceFirst(
                    ", not with Maven or Gradle: there is no `pom\\.xml` nor\\s+`build\\.gradle`\\. ",
                    Matcher.quoteReplacement(". The Maven or Gradle files (" + fileList
                            + ") are kept, but\nJeKa doesn't read them: change the build in the JeKa files.\n"));
        }
        generate(baseDir.resolve("AGENTS.md"), agentsContent);
        Path dirName = baseDir.toAbsolutePath().normalize().getFileName();
        String projectName = dirName == null ? "" : dirName.toString();
        String readme = readResource(JkScaffold.class, "README.md").replace("${projectName}", projectName);
        generate(baseDir.resolve("README.md"), readme);
    }

    /**
     * Returns the names of the Maven or Gradle build files present in the base folder, as when scaffolding
     * an existing Maven or Gradle project.
     */
    protected List<String> mavenOrGradleFiles() {
        return MAVEN_GRADLE_FILES.stream().filter(name -> Files.exists(baseDir.resolve(name))).toList();
    }

    /**
     * Writes the specified content to the specified file, unless the file already exists.
     * In this case, the file is kept untouched and the user is told about it.
     * A non-empty content is ended with a newline, if it does not end with one.
     *
     * @return <code>true</code> if the file has been written.
     */
    protected static boolean writeIfAbsent(Path file, String content) {
        if (keepExisting(file)) {
            return false;
        }
        // Resources read with IOUtils.read lose their final newline
        String endedContent = content.isEmpty() || content.endsWith("\n") ? content : content + "\n";
        JkPathFile.of(file).createIfNotExists().write(endedContent);
        return true;
    }

    /**
     * Returns <code>true</code> if the specified file already exists, telling the user that it is kept untouched.
     */
    private static boolean keepExisting(Path file) {
        if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
            return false;
        }
        JkLog.info("Keep existing %s", file.toAbsolutePath().normalize());
        return true;
    }

    /**
     * Tells the user about the lines that would have been generated in a file, but are not part of the existing one.
     */
    protected static void warnMissingLines(Path existingFile, List<String> missingLines) {
        if (!missingLines.isEmpty()) {
            JkLog.warn("%s already exists, so these lines have not been added. Add them if needed:\n%s",
                    existingFile.getFileName(), String.join("\n", missingLines));
        }
    }

    /**
     * Returns the last non-snapshot version of JeKa listed by the download repositories or, if none is found,
     * the version of the running JeKa.
     */
    public final String lastJekaVersion() {
        List<String> versions = downloadRepos().findVersionsOf(JkInfo.JEKA_MODULE_ID).stream()
                    .filter(version -> !JkVersion.of(version).isSnapshot())
                    .collect(Collectors.toList());
        if (versions.isEmpty()) {
            JkLog.warn("Didn't find any version of " + JkInfo.JEKA_MODULE_ID + " in " + downloadRepos());
            JkLog.warn("Will use current one : " + JkInfo.getJekaVersion());
            return JkInfo.getJekaVersion();
        }
        return versions.stream().max(Comparator.comparing(JkVersion::of)).get();

    }

    /**
     * Sets a function transforming the generated content of <i>jeka.properties</i>, before it is written.
     */
    public JkScaffold setJekaPropsCustomizer(UnaryOperator<String> customizer) {
        this.jekaPropCustomizer = customizer;
        return this;
    }

    /**
     * Adds a file to generate, with its path relative to the base folder and its content.
     * The file is created when the scaffold runs, unless it already exists.
     */
    public final void addFileEntry(String relativePath, String content) {
        JkFileEntry fileEntry = JkFileEntry.of(Paths.get(relativePath), content);
        this.fileEntries.add(fileEntry);
    }

    /**
     * Removes the file entries that start with the specified path prefix.
     */
    public final void removeFileEntriesStartingWith(Path pathPrefix) {
        for (ListIterator<JkFileEntry> it = fileEntries.listIterator(); it.hasNext();) {
            JkFileEntry entry = it.next();
            if (entry.relativePath.startsWith(pathPrefix)) {
                it.remove();
            }
        }
    }

    /**
     * Removes the file entry of the specified path, so that plugins can remove files they don't need.
     *
     * @param relativePath the path, relative to base dir.
     */
    public void removeFileEntry(String relativePath) {
        ListIterator<JkFileEntry> it = fileEntries.listIterator();
        while (it.hasNext()) {
            JkFileEntry fileEntry = it.next();
            if (relativePath.equals(fileEntry.relativePath.toString())) {
                it.remove();
            }
        }
    }

    /**
     * Returns the content of the specified class path resource, relative to the specified class.
     */
    protected static String readResource(Class<?> clazz, String resourceName) {
        return IOUtils.read(clazz.getResource(resourceName));
    }

    private void createJekaProps() {
        final String fileContent;

        if (rawJekaPropsPath != null) {
            fileContent = JkPathFile.of(rawJekaPropsPath).readAsString();
        } else {
            StringBuilder sb = new StringBuilder();
            String propJekaVersion = this.jekaVersion;
            if (StringUtils.isBlank(propJekaVersion)) {
                propJekaVersion = this.getLastJekaVersionSafely();
            }
            if (!UNSPECIFIED_JEKA_VERSION.equals(propJekaVersion) && !StringUtils.isBlank(propJekaVersion)) {
                sb.append("jeka.version=").append(propJekaVersion).append("\n");
            }
            if (!StringUtils.isBlank(jekaDistribLocation)) {
                sb.append("jeka.distrib.location=").append(jekaDistribLocation).append("\n");
            }

            if (!StringUtils.isBlank(this.jekaDistribRepo)) {
                sb.append("jeka.distrib.repo=").append(jekaDistribRepo).append("\n");
            }
            sb.append("jeka.java.version=").append(javaVersion).append("\n");

            if (!StringUtils.isBlank(this.jekaPropsContent)) {
                String content = jekaPropsContent.replace("\\n", "\n");
                sb.append(content).append("\n");
            }
            String partialContent = sb.toString();
            fileContent = jekaPropCustomizer.apply(partialContent);
        }
        String interpolated = interpolateLastVersionOf(fileContent, 0, downloadRepos());

        Path jekaPropsFile = baseDir.resolve(JkLocator.PROPERTIES_FILE);
        if (!generate(jekaPropsFile, interpolated)) {
            completeJekaProps(jekaPropsFile, interpolated);
        }
    }

    /*
     * Appends the requested properties to the existing jeka.properties, and tells which other ones are missing.
     */
    private void completeJekaProps(Path jekaPropsFile, String generatedContent) {
        JkPathFile file = JkPathFile.of(jekaPropsFile);
        String existingContent = file.readAsString();
        Set<String> existingKeys = new HashSet<>(parseProps(existingContent).stringPropertyNames());

        if (rawJekaPropsPath == null) {
            appendRequestedProps(file, existingContent, existingKeys);
        }

        Properties generated = parseProps(generatedContent);
        List<String> missing = generated.stringPropertyNames().stream()
                .filter(key -> !existingKeys.contains(key))
                .sorted()
                .map(key -> key + "=" + generated.getProperty(key))
                .collect(Collectors.toList());
        warnMissingLines(jekaPropsFile, missing);
    }

    // Appends the requested properties whose keys are not in the file yet, and adds their keys to existingKeys
    private void appendRequestedProps(JkPathFile file, String existingContent, Set<String> existingKeys) {
        List<String> added = new LinkedList<>();
        for (String propValue : requestedJekaProps) {
            String content = interpolateLastVersionOf(propValue.replace("\\n", "\n"), 0, downloadRepos());
            for (String line : content.split("\n")) {
                if (parseProps(line).stringPropertyNames().stream().anyMatch(existingKeys::add)) {
                    added.add(line);
                }
            }
        }
        if (!added.isEmpty()) {
            String prefix = existingContent.isEmpty() || existingContent.endsWith("\n") ? "" : "\n";
            file.write(prefix + String.join("\n", added) + "\n", StandardOpenOption.APPEND);
            JkLog.info("Properties added to %s:\n%s", JkLocator.PROPERTIES_FILE, String.join("\n", added));
        }
    }

    private static Properties parseProps(String content) {
        Properties properties = new Properties();
        try {
            properties.load(new StringReader(content));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return properties;
    }

    private void createOrUpdateGitIgnore() {
        JkPathFile file = JkPathFile.of(baseDir.resolve(".gitignore"));
        file.createIfNotExists();
        String content = file.readAsString();
        List<String> lines = file.readAsLines();
        StringBuilder missing = new StringBuilder();
        for (String ignore : List.of(JEKA_OUTPUT_IGNORE, JEKA_WORK_IGNORE, LOCAL_PROPERTIES_IGNORE)) {
            if (lines.stream().noneMatch(line -> ignore.equals(line.trim()))) {
                missing.append(ignore).append("\n");
            }
        }
        if (missing.length() == 0) {
            return;
        }
        if (!content.isEmpty() && !content.endsWith("\n")) {
            missing.insert(0, "\n");
        }
        file.write(missing.toString(), StandardOpenOption.APPEND);
    }

    /**
     * A file to generate: its path, relative to the base folder, and its content.
     */
    public static class JkFileEntry {

        /**
         * Path of the file, relative to the base folder.
         */
        public final Path relativePath;

        /**
         * Content of the file.
         */
        public final String content;

        private JkFileEntry(Path relativePath, String content) {
            AssertUtils.argument(!relativePath.isAbsolute(), "%s should be relative.", relativePath);
            AssertUtils.argument(!relativePath.toString().isEmpty(), "Relative path %s should not be empty", relativePath);
            this.relativePath = relativePath;
            this.content = content;
        }

        private static JkFileEntry of(Path relativePath, String content) {
            return new JkFileEntry(relativePath, content);
        }

        void write(Path baseDir) {
            writeIfAbsent(baseDir.resolve(relativePath), content);
        }
    }

    static String interpolateLastVersionOf(String originalContent, int from, JkRepoSet repos) {
        int index = originalContent.indexOf(LAST_VERSION_OF_TOKEN);
        if (index == -1) {
            return originalContent;
        }
        if (from >= originalContent.length()) {
            return originalContent;
        }
        int indexTo = originalContent.indexOf("}", index);
        if (indexTo == -1) {
            return originalContent;
        }
        String coordinate = originalContent.substring(index + LAST_VERSION_OF_TOKEN.length(), indexTo);
        Optional<JkVersion> latest = repos.findVersionsOf(coordinate).stream()
                .map(JkVersion::of)
                .max(Comparator.naturalOrder());
        if (!latest.isPresent()) {
            throw new IllegalArgumentException("Cannot find versions for " + coordinate);
        }
        String wholeToken = LAST_VERSION_OF_TOKEN + coordinate + "}";
        String newContent = originalContent.replace(wholeToken, latest.get().toString());

        return interpolateLastVersionOf(newContent, 0, repos);
    }

    private String getLastJekaVersionSafely() {
        JkVersion version = getLastJekaVersionSafely(downloadRepos());
        return version != null ? version.toString() : null;
    }

    private static JkVersion getLastJekaVersionSafely(JkRepoSet repoSet) {
        return repoSet.findVersionsOf("dev.jeka:jeka-core").stream()
                .map(JkVersion::of)
                .findFirst().orElse(null);

    }


}
