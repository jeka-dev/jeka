/*
 * Copyright 2014-2026  the original author or authors.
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

package dev.jeka.core.api.depmanagement.engine;

import dev.jeka.core.api.crypto.gpg.JkGpgSigner;
import dev.jeka.core.api.crypto.gpg.JkGpgVerifier;
import dev.jeka.core.api.depmanagement.*;
import dev.jeka.core.api.depmanagement.artifact.JkArtifactId;
import dev.jeka.core.api.depmanagement.artifact.JkArtifactLocator;
import dev.jeka.core.api.depmanagement.publication.JkInternalPublisher;
import dev.jeka.core.api.depmanagement.publication.JkMavenMetadata;
import dev.jeka.core.api.depmanagement.publication.JkMavenPublication;
import dev.jeka.core.api.depmanagement.resolution.JkInternalDependencyResolver;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Checks the native publisher against the Ivy one: each case publishes the same module with both engines, into
 * two file repositories, and compares them.
 */
class NativeMavenPublisherTest {

    private static final String MODULE = "org.example:lib";

    // The module maven-metadata.xml of releases, that only the native publisher writes, as Maven does
    private static final String MODULE_METADATA = "org/example/lib/maven-metadata.xml";

    @TempDir
    Path tempDir;

    @Test
    void release_sameFilesAsIvy_plusModuleMetadata() {
        Path ivyRepo = publish("ivy", "1.0", false);
        Path nativeRepo = publish("native", "1.0", false);

        Map<String, String> ivyFiles = contents(ivyRepo);
        Map<String, String> nativeFiles = contents(nativeRepo);
        assertTrue(nativeFiles.containsKey(MODULE_METADATA), nativeFiles.keySet().toString());
        nativeFiles.keySet().removeIf(path -> path.startsWith(MODULE_METADATA));
        assertEquals(ivyFiles, nativeFiles);
        assertChecksumsMatch(nativeRepo);
    }

    @Test
    void uniqueSnapshot_sameFilesAsIvy() {
        Path ivyRepo = publish("ivy", "1.0-SNAPSHOT", true);
        Path nativeRepo = publish("native", "1.0-SNAPSHOT", true);

        assertEquals(contents(ivyRepo), contents(nativeRepo));
        assertChecksumsMatch(nativeRepo);
    }

    @Test
    void uniqueSnapshot_publishedAgain_buildNumberIncrements() {
        Path repo = tempDir.resolve("repo");

        // Starts from a snapshot published by Ivy, to check that the native publisher carries on its numbering
        withEngine("ivy", () -> publication("1.0-SNAPSHOT", repo(repo, true)).publish());
        withEngine("native", () -> publication("1.0-SNAPSHOT", repo(repo, true)).publish());
        withEngine("native", () -> publication("1.0-SNAPSHOT", repo(repo, true)).publish());

        Path versionDir = repo.resolve("org/example/lib/1.0-SNAPSHOT");
        JkMavenMetadata metadata = readMetadata(versionDir.resolve("maven-metadata.xml"));
        assertEquals(3, metadata.currentBuildNumber());
        String timestamp = metadata.currentSnapshot().timestamp;
        for (String file : new String[] {"lib-1.0-" + timestamp + "-3.jar", "lib-1.0-" + timestamp + "-3.pom",
                "lib-1.0-" + timestamp + "-3-sources.jar"}) {
            assertTrue(Files.exists(versionDir.resolve(file)), file);
        }
        assertEquals(3, countSnapshotVersions(versionDir),
                "jar, sources, pom:\n" + read(versionDir.resolve("maven-metadata.xml")));
    }

    @Test
    void release_publishedTwice_refused() {
        Path repo = tempDir.resolve("repo");
        withEngine("native", () -> publication("1.0", repo(repo, false)).publish());

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> withEngine("native", () -> publication("1.0", repo(repo, false)).publish()));
        assertTrue(e.getMessage().contains("already exist"), e.getMessage());
    }

    @Test
    void releases_moduleMetadataListsThem() {
        Path repo = tempDir.resolve("repo");
        withEngine("native", () -> publication("1.0", repo(repo, false)).publish());
        withEngine("native", () -> publication("1.1", repo(repo, false)).publish());

        String metadata = XmlElements.of(read(repo.resolve(MODULE_METADATA)));
        assertTrue(metadata.contains("/metadata/versioning/versions/version = 1.0\n"
                + "/metadata/versioning/versions/version = 1.1"), metadata);
        assertTrue(metadata.contains("/metadata/versioning/release = 1.1"), metadata);
    }

    @Test
    void signer_everyFileSignedAndVerified() throws Exception {
        Path repoDir = tempDir.resolve("repo");
        JkRepo repo = repo(repoDir, false);
        repo.publishConfig.setSigner(JkGpgSigner.ofSecretRing(gpgFile("secring.gpg"), "jerkar", ""))
                .setSignatureRequired(true);
        withEngine("native", () -> publication("1.0", repo).publish());

        JkGpgVerifier verifier = JkGpgVerifier.of(gpgFile("pubring.gpg"));
        try (Stream<Path> files = Files.walk(repoDir)) {
            java.util.List<Path> published = files.filter(Files::isRegularFile)
                    .filter(file -> !file.toString().matches(".*\\.(md5|sha1|asc)$"))
                    .toList();
            assertEquals(4, published.size(), "jar, sources, pom, module metadata: " + published);
            for (Path file : published) {
                Path signature = file.resolveSibling(file.getFileName() + ".asc");
                assertTrue(Files.exists(signature), signature.toString());
                assertTrue(verifier.verify(file, signature), file.toString());
            }
        }
    }

    @Test
    void of_nativeEngine_returnsNativePublisher() {
        JkRepoSet repos = JkRepo.of(tempDir).toSet();

        assertEquals(NativeMavenPublisher.class,
                withEngine("native", () -> JkInternalPublisher.of(repos, null)).getClass());
        assertNotEquals(NativeMavenPublisher.class,
                withEngine("ivy", () -> JkInternalPublisher.of(repos, null)).getClass());
    }

    @Test
    void checksum_unknownAlgorithm_refused() throws IOException {
        Path file = Files.writeString(tempDir.resolve("file.txt"), "content");

        assertEquals("9a0364b9e99bb480dd25e1f0284c8555", NativeMavenPublisher.checksum(file, "md5"));
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> NativeMavenPublisher.checksum(file, "crc32"));
        assertTrue(e.getMessage().contains("crc32"), e.getMessage());
    }

    // ------------------------------------------------------------------------------------------------------

    /**
     * Runs the action with the specified dependency engine, then restores the previous one.
     */
    static <T> T withEngine(String engine, java.util.function.Supplier<T> action) {
        String previous = System.getProperty(JkInternalDependencyResolver.ENGINE_PROPERTY);
        System.setProperty(JkInternalDependencyResolver.ENGINE_PROPERTY, engine);
        try {
            return action.get();
        } finally {
            if (previous == null) {
                System.clearProperty(JkInternalDependencyResolver.ENGINE_PROPERTY);
            } else {
                System.setProperty(JkInternalDependencyResolver.ENGINE_PROPERTY, previous);
            }
        }
    }

    static void withEngine(String engine, Runnable action) {
        withEngine(engine, () -> {
            action.run();
            return null;
        });
    }

    private Path publish(String engine, String version, boolean uniqueSnapshot) {
        Path repoDir = tempDir.resolve(engine + "-repo");
        withEngine(engine, () -> publication(version, repo(repoDir, uniqueSnapshot)).publish());
        return repoDir;
    }

    private JkMavenPublication publication(String version, JkRepo repo) {
        Path artifactDir = tempDir.resolve("artifacts");
        JkArtifactLocator locator = JkArtifactLocator.of(artifactDir, "lib");
        write(locator.getArtifactPath(JkArtifactId.MAIN_JAR_ARTIFACT_ID), "main jar");
        write(locator.getArtifactPath(JkArtifactId.SOURCES_ARTIFACT_ID), "sources jar");
        JkMavenPublication publication = JkMavenPublication.of(locator)
                .setModuleId(MODULE)
                .setVersion(version)
                .putArtifact(JkArtifactId.MAIN_JAR_ARTIFACT_ID)
                .putArtifact(JkArtifactId.SOURCES_ARTIFACT_ID)
                .customizeDependencies(deps -> JkDependencySet.of()
                        .and("com.google.code.gson:gson:2.11.0", JkTransitivity.COMPILE)
                        .and("org.postgresql:postgresql:42.7.4", JkTransitivity.RUNTIME))
                .addManagedDependenciesInPom("org.slf4j:slf4j-api", "2.0.16")
                .setRepos(repo.toSet());
        publication.pomMetadata.setProjectName("Lib").addApache2License();
        return publication;
    }

    private static JkRepo repo(Path dir, boolean uniqueSnapshot) {
        JkRepo repo = JkRepo.of(dir);
        repo.publishConfig.setChecksumAlgos("md5", "sha1").setUniqueSnapshot(uniqueSnapshot);
        return repo;
    }

    /*
     * Published files by path, with timestamps replaced by 'T'. POMs and metadata are compared by content,
     * checksums are checked against their file instead: a POM checksum differs with its header comment.
     */
    private static Map<String, String> contents(Path repo) {
        try (Stream<Path> files = Files.walk(repo)) {
            return files.filter(Files::isRegularFile)
                    .collect(Collectors.toMap(
                            file -> timestampFree(repo.relativize(file).toString().replace('\\', '/')),
                            file -> {
                                String name = file.getFileName().toString();
                                if (name.endsWith(".md5") || name.endsWith(".sha1")) {
                                    return "checksum";
                                }
                                if (name.endsWith(".pom") || name.endsWith(".xml")) {
                                    return timestampFree(XmlElements.of(read(file)));
                                }
                                return read(file);
                            },
                            (a, b) -> a, TreeMap::new));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void assertChecksumsMatch(Path repo) {
        try (Stream<Path> files = Files.walk(repo)) {
            files.filter(file -> file.toString().endsWith(".md5") || file.toString().endsWith(".sha1"))
                    .forEach(checksumFile -> {
                        String name = checksumFile.getFileName().toString();
                        String algo = name.substring(name.lastIndexOf('.') + 1);
                        Path file = checksumFile.resolveSibling(name.substring(0, name.lastIndexOf('.')));
                        assertEquals(NativeMavenPublisher.checksum(file, algo), read(checksumFile).trim(),
                                checksumFile.toString());
                    });
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String timestampFree(String text) {
        return text.replaceAll("\\d{8}\\.?\\d{6}", "T");
    }

    private static int countSnapshotVersions(Path versionDir) {
        String metadata = XmlElements.of(read(versionDir.resolve("maven-metadata.xml")));
        return (int) metadata.lines().filter(line -> line.contains("snapshotVersion/value")).count();
    }

    private static JkMavenMetadata readMetadata(Path file) {
        try (InputStream in = Files.newInputStream(file)) {
            return JkMavenMetadata.of(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Path gpgFile(String name) throws URISyntaxException {
        return Paths.get(JkGpgSigner.class.getResource("/dev/jeka/core/api/crypto/gpg/" + name).toURI());
    }

    private static void write(Path file, String content) {
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, content);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String read(Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

}
