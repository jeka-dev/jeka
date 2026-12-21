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

package dev.jeka.core;

import dev.jeka.core.api.depmanagement.artifact.JkArtifactId;
import dev.jeka.core.api.file.JkPathFile;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.file.JkZipTree;
import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.system.JkProcess;
import dev.jeka.core.api.testing.JkTestSelection;
import dev.jeka.core.api.tooling.git.JkGit;
import dev.jeka.core.internal.utils.AssertUtils;
import dev.jeka.core.internal.utils.PathUtils;
import dev.jeka.core.internal.utils.SystemUtils;
import dev.jeka.core.tool.JkDoc;
import dev.jeka.core.tool.JkPostInit;
import dev.jeka.core.tool.KBean;
import dev.jeka.core.tool.builtins.jekasrc.JekasrcKBean;
import dev.jeka.core.tool.builtins.project.ProjectKBean;
import dev.jeka.core.tool.builtins.tooling.ide.IntellijKBean;
import dev.jeka.core.tool.builtins.tooling.maven.MavenKBean;
import org.apache.commons.compress.archivers.zip.UnixStat;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream;
import org.apache.commons.compress.archivers.zip.ZipFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Collections;
import java.util.SortedSet;
import java.util.TreeSet;

/**
 * Defines build for <i>core</i> module..
 */
public class CoreCustom extends KBean {

    private static final JkArtifactId DISTRIB_FILE_ID = JkArtifactId.of("distrib", "zip");

    private static final JkArtifactId SDKMAN_FILE_ID = JkArtifactId.of("sdkman", "zip");

    // Read by dev.jeka.core.tool.LlmsGuide, relative to the distribution root
    private static final String LLMS_GUIDE_PATH = "doc/llms-full.txt";

    @JkDoc("If true, Integration tests, including some Docker tests will be included in junit tests.")
    public boolean runIT = true;

    @JkDoc("Creates and publishes Jeka Docker image on Dockerhub")
    public void publishDockerImage() {
        DockerImageMaker.createImage();
        String version = load(ProjectKBean.class).project.getVersion().getValue();
        DockerImageMaker.pushImage(version, System.getenv("DOCKER_HUB_TOKEN"));
    }

    @JkPostInit(required = true)
    private void postInit(ProjectKBean projectKBean) {
        JkProject project = projectKBean.project;
        project.pack.actions
                    .append("include-embedded-jar", this::doPackWithEmbeddedJar)
                    .append("create-distrib", this::doDistrib)
                    .appendIf(!SystemUtils.IS_WINDOWS, "create-sdkman-distrib", this::doSdkmanDistrib);
        project.test.selection.addExcludePatternsIf(!runIT, JkTestSelection.IT_PATTERN);
        project.e2eTest.setupBasic();
    }

    @JkPostInit
    private void postInit(MavenKBean mavenKBean) {
        mavenKBean.getPublication()
                .putArtifact(DISTRIB_FILE_ID)
                .putArtifactIf(!SystemUtils.IS_WINDOWS, SDKMAN_FILE_ID);
    }

    @JkPostInit
    private void postInit(IntellijKBean intellijKBean) {
        intellijKBean.excludeJekaLib();
    }

    // Call from GitHub actions
    @JkDoc("Publish javadoc on the Github page")
    public void addJavadocToGhPages() {
        String gitUrl = "https://github.com/jeka-dev/jeka.git";
        String ghPageBranch = "gh-pages";

        Path ghPageDir = load(ProjectKBean.class).project.getOutputDir().resolve("gh-pages");
        JkPathTree.of(ghPageDir).deleteContent();
        PathUtils.createDirectories(ghPageDir);

        Path javadocPath = getOutputDir().resolve("javadoc");
        JkGit git = JkGit.of(ghPageDir).setFailOnError(true).setLogCommand(true);
        git.execCmdLine("clone --depth 1 --branch %s %s .", ghPageBranch, gitUrl);
        JkPathTree.of(ghPageDir.resolve("javadoc")).importDir(javadocPath, StandardCopyOption.REPLACE_EXISTING);
    }

    private void doDistrib() {
        JkProject project = load(ProjectKBean.class).project;
        Path distribFile = project.artifactLocator.getArtifactPath(DISTRIB_FILE_ID);
        project.pack.createSourceJar(); // Sources should be included in distrib

        final JkPathTree distrib = JkPathTree.of(distribFolder());
        distrib.deleteContent();

        distrib
            .importFiles(getBaseDir().toAbsolutePath().normalize().getParent().resolve("LICENSE"));
        Path binDir = distribFolder().resolve("bin");

        JkPathTree.of(binDir)
            .importDir(getBaseDir().resolve("src/main/shell"))
            .importFiles(project.artifactLocator.getArtifactPath(JkArtifactId.MAIN_JAR_ARTIFACT_ID))
            .importFiles(project.artifactLocator.getArtifactPath(JkArtifactId.SOURCES_ARTIFACT_ID));

        // Guide for AI agents, printed by 'jeka --llms': readable offline, for this version (#677)
        new LlmsGuideMaker(getBaseDir().toAbsolutePath().normalize().getParent(), project.getVersion().getValue())
                .write(distribFolder().resolve(LLMS_GUIDE_PATH));

        JkPathFile.of(binDir.resolve("jeka")).setPosixExecPermissions();
        JkPathFile.of(binDir.resolve("jeka-update")).setPosixExecPermissions();
        JkLog.info("Distribution created in " + distrib.getRoot());
        zipDistrib(distrib.getRoot(), distribFile);
        checkZipModes(distribFile);
        JkLog.info("Distribution zipped in " + distribFile);
    }

    // We create a specific archive for sdkman to conform to the constraints
    // that the zip must have a root entry having the same name than the archive.
    private void doSdkmanDistrib() {
        JkProject project = load(ProjectKBean.class).project;
        final JkPathTree distrib = JkPathTree.of(distribFolder());
        String entryName = "jeka-core-" + project.getVersion() + "-sdkman";
        Path sdkmanDistribDir = getOutputDir().resolve(entryName);

        // Files of a previous pack must not stay in the archive
        JkPathTree.of(sdkmanDistribDir).deleteContent();
        distrib.copyTo(sdkmanDistribDir);

        // Zipping with Java does npt preserve permissions.
        // We need to use native unix tool.
        Path zipFile = project.artifactLocator.getArtifactPath("sdkman", "zip");
        PathUtils.deleteIfExists(zipFile);  // 'zip' adds to an existing archive
        JkProcess.of("zip", "-r", zipFile.getFileName().toString(), entryName)
                .setWorkingDir(getOutputDir())
                .exec();
    }

    private Path distribFolder() {
        return load(ProjectKBean.class).project.getOutputDir().resolve("distrib");
    }

    // see example here https://www.tabnine.com/code/java/methods/org.apache.commons.compress.archivers.zip.ZipArchiveEntry/setUnixMode
    private static void zipDistrib(Path distribDir, Path zipFile)  {
        try {
            ZipArchiveOutputStream out = new ZipArchiveOutputStream(zipFile);
            appendRecursively(distribDir, "", out);
            out.close();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // Extractors such as 'unzip' restore the stored modes as is, ignoring the umask
    private static void checkZipModes(Path zipFile) {
        try (ZipFile zip = new ZipFile(zipFile.toFile())) {
            Collections.list(zip.getEntries()).forEach(entry -> {
                int mode = entry.getUnixMode();
                AssertUtils.state(mode != 0 && (mode & 022) == 0,
                        "Entry %s of %s has mode %s: an explicit mode without group or others write is expected.",
                        entry.getName(), zipFile, Integer.toOctalString(mode));
            });
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void appendRecursively(final Path file, String relativeFile, final ZipArchiveOutputStream out) throws IOException {
        boolean isDirectory = Files.isDirectory(file);
        final ZipArchiveEntry entry = new ZipArchiveEntry(file, relativeFile);
        // Explicit modes, so that the extracted files don't depend on the modes of the build machine
        if (isDirectory) {
            entry.setUnixMode(UnixStat.DIR_FLAG | 0755);
        } else {
            entry.setUnixMode(UnixStat.FILE_FLAG | (Files.isExecutable(file) ? 0755 : 0644));
        }
        boolean isRoot = isDirectory && relativeFile.isEmpty();
        if (!isRoot) {
            out.putArchiveEntry(entry);
            if (!isDirectory) {
                Files.copy(file, out);
            }
            out.closeArchiveEntry();
        }
        if (entry.isDirectory()) {
            String prefix = relativeFile.isEmpty() ? "" : relativeFile + "/";
            for (final String filename : file.toFile().list()) {
                appendRecursively(file.resolve(filename), prefix + filename, out);
            }
        }
    }

    private void doPackWithEmbeddedJar() {
        JkProject project = load(ProjectKBean.class).project;
        Path targetJar = project.artifactLocator.getMainArtifactPath();

        // Main jar
        JkZipTree jarTree = JkZipTree.of(targetJar);

        // Create an embedded jar containing all 3rd party libs + embedded part code in jeka project
        Path embeddedJar = project.getOutputDir().resolve("embedded.jar");
        JkPathTree classTree = JkPathTree.of(project.compilation.layout.resolveClassDir());
        zipReproducibly(classTree.andMatching("**/embedded/**/*"), embeddedJar);

        // Name uniquely this embedded jar according its content
        String checksum = JkPathFile.of(embeddedJar).checksum("MD5");
        String embeddedFinalName = "jeka-embedded-" + checksum + ".jar";

        // Copy embedded jar into temp folder and remove embedded part code from jeka classes
        jarTree.goTo("META-INF").importFile(embeddedJar, embeddedFinalName);
        Path embeddedNaneFile = jarTree.get("META-INF/jeka-embedded-name");
        PathUtils.deleteIfExists(embeddedNaneFile);
        JkPathFile.of(embeddedNaneFile).write(embeddedFinalName.getBytes(StandardCharsets.UTF_8));
        jarTree.andMatching( "**/embedded/**").deleteContent();
        jarTree.close();

        // Cleanup
        PathUtils.deleteIfExists(embeddedJar);
    }

    // Sorted entries with a fixed time: the content of the jar, and the name derived from its checksum, only depend on
    // the classes, not on the build time
    private static void zipReproducibly(JkPathTree tree, Path zipFile) {
        Path root = tree.getRoot();
        SortedSet<String> entryNames = new TreeSet<>();
        for (Path file : tree.getFiles()) {
            Path relative = root.relativize(file);
            for (Path dir = relative.getParent(); dir != null; dir = dir.getParent()) {
                entryNames.add(zipName(dir) + "/");
            }
            entryNames.add(zipName(relative));
        }
        // DOS times are stored in local time: the same local time gives the same bytes on any machine
        long time = LocalDateTime.of(1980, 2, 1, 0, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        try (ZipArchiveOutputStream out = new ZipArchiveOutputStream(zipFile)) {
            for (String name : entryNames) {
                ZipArchiveEntry entry = new ZipArchiveEntry(name);
                entry.setTime(time);
                out.putArchiveEntry(entry);
                if (!name.endsWith("/")) {
                    Files.copy(root.resolve(name), out);
                }
                out.closeArchiveEntry();
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String zipName(Path relativePath) {
        return relativePath.toString().replace('\\', '/');
    }

    public void selfTest() {
        AssertUtils.state(!getRunbase().find(JekasrcKBean.class).isPresent(), "JekasrcKBean mistakenly present in runbase.");
    }

}
