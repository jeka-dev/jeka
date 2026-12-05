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

import dev.jeka.core.api.depmanagement.*;
import dev.jeka.core.api.depmanagement.resolution.JkDependencyResolver;
import dev.jeka.core.api.file.JkPathFile;
import dev.jeka.core.api.java.JkJavaVersion;
import dev.jeka.core.api.system.JkInfo;
import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.utils.*;
import dev.jeka.core.tool.JkConstants;

import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.file.*;
import java.util.*;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

/**
 * Object that process scaffolding.
 */
public abstract class JkScaffold {

    public static final String UNSPECIFIED_JEKA_VERSION = "NO";

    private static final String JEKA_WORK_IGNORE = "/.jeka-work";

    private static final String JEKA_OUTPUT_IGNORE = "/jeka-output";

    private static final String LAST_VERSION_OF_TOKEN = "${lastVersionOf:";

    @JkDepSuggest(versionOnly = true, hint = "org.junit:junit-bom")
    public static final String JUNIT_VERSION = "6.1.3";

    protected final Path baseDir;

    private final JkRepoSet downloadRepos;

    public final List<JkFileEntry> fileEntries = new LinkedList<>();

    private String jekaVersion;

    private String jekaDistribRepo;

    private String jekaDistribLocation;

    private String jekaPropsContent = "";

    // Properties explicitly requested by the user, to add to jeka.properties even if it already exists
    private final List<String> requestedJekaProps = new LinkedList<>();

    // If not null, we take this file content as is and ignore other settings
    private Path rawJekaPropsPath;

    private UnaryOperator<String> jekaPropCustomizer = s -> s;

    protected JkScaffold(Path baseDir, JkRepoSet downloadRepos) {
        super();
        this.baseDir= baseDir;
        this.downloadRepos = downloadRepos;
    }

    protected JkScaffold(Path baseDir) {
        this(baseDir, JkRepoProperties.ofGlobalProperties().getDownloadRepos());
    }

    public JkScaffold addJekaPropsContent(String extraContent) {
        if (JkUtilsString.isBlank(extraContent)) {
            return this;
        }
        this.jekaPropsContent += extraContent;
        return this;
    }

    /**
     * Adds a property to scaffolded jeka.properties by specifying a string with format "prop.name=prop.value".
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

    public JkScaffold setJekaVersion(String jekaVersion) {
        this.jekaVersion = jekaVersion;
        return this;
    }

    /**
     * Sets the path of a file that will be copied to jeka.properties.
     * <p>
     * If such a path is set, all other settings related to jeka.properties generation
     * are ignored and the content of jeka.properties will be exactly the same as
     * the specified file.
     *
     */
    public JkScaffold setRawJekaPropsPath(Path rawJekaPropsPath) {
        this.rawJekaPropsPath = rawJekaPropsPath;
        return this;
    }

    public JkScaffold setJekaDistribRepo(String jekaDistribRepo) {
        this.jekaDistribRepo = jekaDistribRepo;
        return this;
    }

    public JkScaffold setJekaDistribLocation(String jekaDistribLocation) {
        this.jekaDistribLocation = jekaDistribLocation;
        return this;
    }

    /**
     * Finds the latest version for a given module coordinate. If the latest version cannot be found or an exception occurs,
     * the method returns the default version.
     *
     * @param moduleCoordinate the coordinate of the module for which to find the latest version
     * @param defaultVersion the default version to be returned if the latest version cannot be found
     */
    public String findLatestStableVersion(String moduleCoordinate, String defaultVersion) {
        try {
            List<String> versions = downloadRepos.findVersionsOf(moduleCoordinate);
            return versions.stream()
                    .filter(version -> !version.contains("-"))
                    .findFirst().orElse(defaultVersion);
        } catch (Exception e) {
            JkLog.warn(e.getMessage());
            JkLog.warn("Cannot find latest version for '%s, choose default : %s ", moduleCoordinate, defaultVersion);
            return defaultVersion;
        }
    }

    protected List<String> getJUnitDeps() {
        String jupiterModuleId = "org.junit.jupiter:junit-jupiter";
        return Collections.singletonList(jupiterModuleId);
    }

    protected String getJekaVersion() {
        return jekaVersion;
    }

    /**
     * Runs the scaffolding, meaning folder structure, build class, props file and .gitignore.
     * <p>
     * Existing files are kept untouched, except .gitignore and jeka.properties, which may only be appended to.
     */
    protected void run() {
        // Create 'jeka-src' dir
        final Path jekaSrc = baseDir.resolve(JkConstants.JEKA_SRC_DIR);
        JkLog.verbose("Create %s", jekaSrc);

        JkUtilsPath.createDirectories(jekaSrc);
        createJekaProps();  // Create 'jeka.properties' file
        createOrUpdateGitIgnore();  // Create .gitignore
        createShellScripts(baseDir, false);   // Shell scripts
        fileEntries.forEach(extraEntry -> extraEntry.write(baseDir));
    }

    /**
     * Writes the specified content to <i>AGENTS.md</i>, holding the build commands and conventions for coding agents
     * and humans, and a minimal <i>README.md</i>, titled with the name of the base dir, pointing to <i>AGENTS.md</i>.
     * Existing files are kept untouched.
     */
    protected void writeAgentsAndReadme(String agentsContent) {
        writeIfAbsent(baseDir.resolve("AGENTS.md"), agentsContent);
        Path dirName = baseDir.toAbsolutePath().normalize().getFileName();
        String projectName = dirName == null ? "" : dirName.toString();
        String readme = readResource(JkScaffold.class, "README.md").replace("${projectName}", projectName);
        writeIfAbsent(baseDir.resolve("README.md"), readme);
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
        // Resources read with JkUtilsIO.read lose their final newline
        String endedContent = content.isEmpty() || content.endsWith("\n") ? content : content + "\n";
        JkPathFile.of(file).createIfNotExist().write(endedContent);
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
     * Returns the last version of the Jeka module.
     * <p>
     * This method searches for versions of the Jeka module in the specified download repositories.
     * It filters out any snapshot versions and returns the last non-snapshot version found.
     * If no versions are found, it logs a warning message and returns the current Jeka version.
     *
     * @return the last version of the Jeka module
     */
    public final String lastJekaVersion() {
        List<String> versions = downloadRepos.findVersionsOf(JkInfo.JEKA_MODULE_ID).stream()
                    .filter(version -> !JkVersion.of(version).isSnapshot())
                    .collect(Collectors.toList());
        if (versions.isEmpty()) {
            JkLog.warn("Didn't find any version of " + JkInfo.JEKA_MODULE_ID + " in " + downloadRepos);
            JkLog.warn("Will use current one : " + JkInfo.getJekaVersion());
            return JkInfo.getJekaVersion();
        }
        return versions.get(versions.size() -1);
    }

    /**
     * Gives a chance to override the final jeka.properties file
     */
    public JkScaffold setJekaPropsCustomizer(UnaryOperator<String> customizer) {
        this.jekaPropCustomizer = customizer;
        return this;
    }

    /**
     * Adds a file entry to the list of file entries in the scaffold.
     * The file entry consists of a relative path and its content.
     * The file entry will be created when the scaffold is run, unless the file already exists.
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
     * Removes a file entry from the list of file entries. This gives a chance to plugins
     * to remove the non-necessary files.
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
     * Returns the content of a resource file as a string.
     */
    public static String readResource(Class<?> clazz, String resourceName) {
        return JkUtilsIO.read(clazz.getResource(resourceName));
    }

    /**
     * Creates or replaces shell scripts in the specified base directory, meaning jeka.ps1 and jeka bash scripts.
     * @param baseDir the base directory where the shell scripts will be created or replaced.
     */
    public static void createShellScripts(Path baseDir) {
        createShellScripts(baseDir, true);
    }

    private static void createShellScripts(Path baseDir, boolean replaceExisting) {
        final Path jekaBat = JkLocator.getJekaHomeDir().resolve("jeka.ps1");
        if (Files.exists(jekaBat) && (replaceExisting || !keepExisting(baseDir.resolve("jeka.ps1")))) {
            JkLog.verbose("Create jeka.ps1 file");
            JkUtilsPath.copy(jekaBat, baseDir.resolve("jeka.ps1"), StandardCopyOption.REPLACE_EXISTING);
        }
        Path jekaShell = JkLocator.getJekaHomeDir().resolve("jeka");
        if (Files.isDirectory(jekaShell)) {
            JkLog.warn("%s directory is still present. Cannot create jeka shell file in base directory.", jekaShell);
        } else if (Files.exists(jekaShell) && (replaceExisting || !keepExisting(baseDir.resolve("jeka")))) {
            JkLog.verbose("Create jeka shell file");
            JkUtilsPath.copy(jekaShell, baseDir.resolve("jeka"),
                    StandardCopyOption.COPY_ATTRIBUTES, StandardCopyOption.REPLACE_EXISTING);
            JkPathFile.of(jekaShell).setPosixExecPermissions(true, true, true);
        }
    }

    private void createJekaProps() {
        final String fileContent;

        if (rawJekaPropsPath != null) {
            fileContent = JkPathFile.of(rawJekaPropsPath).readAsString();
        } else {
            StringBuilder sb = new StringBuilder();
            String propJekaVersion = this.jekaVersion;
            if (JkUtilsString.isBlank(propJekaVersion)) {
                propJekaVersion = this.getLastJekaVersionSafely();
            }
            if (!UNSPECIFIED_JEKA_VERSION.equals(propJekaVersion) && !JkUtilsString.isBlank(propJekaVersion)) {
                sb.append("jeka.version=").append(propJekaVersion).append("\n");
            }
            if (!JkUtilsString.isBlank(jekaDistribLocation)) {
                sb.append("jeka.distrib.location=").append(jekaDistribLocation).append("\n");
            }

            if (!JkUtilsString.isBlank(this.jekaDistribRepo)) {
                sb.append("jeka.distrib.repo=").append(jekaDistribRepo).append("\n");
            }
            sb.append("jeka.java.version=").append(JkJavaVersion.LAST_LTS).append("\n");

            if (!JkUtilsString.isBlank(this.jekaPropsContent)) {
                String content = jekaPropsContent.replace("\\n", "\n");
                sb.append(content).append("\n");
            }
            String partialContent = sb.toString();
            fileContent = jekaPropCustomizer.apply(partialContent);
        }
        String interpolated = interpolateLastVersionOf(fileContent, 0, this.downloadRepos);

        Path jekaPropsFile = baseDir.resolve(JkConstants.PROPERTIES_FILE);
        if (!writeIfAbsent(jekaPropsFile, interpolated)) {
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
            List<String> added = new LinkedList<>();
            for (String propValue : requestedJekaProps) {
                String content = interpolateLastVersionOf(propValue.replace("\\n", "\n"), 0, this.downloadRepos);
                for (String line : content.split("\n")) {
                    if (parseProps(line).stringPropertyNames().stream().anyMatch(existingKeys::add)) {
                        added.add(line);
                    }
                }
            }
            if (!added.isEmpty()) {
                String prefix = existingContent.isEmpty() || existingContent.endsWith("\n") ? "" : "\n";
                file.write(prefix + String.join("\n", added) + "\n", StandardOpenOption.APPEND);
                JkLog.info("Properties added to %s:\n%s", JkConstants.PROPERTIES_FILE, String.join("\n", added));
            }
        }

        Properties generated = parseProps(generatedContent);
        List<String> missing = generated.stringPropertyNames().stream()
                .filter(key -> !existingKeys.contains(key))
                .sorted()
                .map(key -> key + "=" + generated.getProperty(key))
                .collect(Collectors.toList());
        warnMissingLines(jekaPropsFile, missing);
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
        file.createIfNotExist();
        String content = file.readAsString();
        List<String> lines = file.readAsLines();
        StringBuilder missing = new StringBuilder();
        for (String ignore : List.of(JEKA_OUTPUT_IGNORE, JEKA_WORK_IGNORE)) {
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

    public static class JkFileEntry {

        public final Path relativePath;

        public final String content;

        private JkFileEntry(Path relativePath, String content) {
            JkUtilsAssert.argument(!relativePath.isAbsolute(), "%s should be relative.", relativePath);
            JkUtilsAssert.argument(!relativePath.toString().isEmpty(), "Relative path %s should not be empty", relativePath);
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
        JkVersion version = getLastJekaVersionSafely(this.downloadRepos);
        return version != null ? version.toString() : null;
    }

    private static JkVersion getLastJekaVersionSafely(JkRepoSet repoSet) {
        return repoSet.findVersionsOf("dev.jeka:jeka-core").stream()
                .map(JkVersion::of)
                .findFirst().orElse(null);

    }


}
