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
 * Checks the publication of modules to file repositories.
 */
class NativeMavenPublisherTest {

    private static final String MODULE = "org.example:lib";

    // The module maven-metadata.xml, listing the published versions
    private static final String MODULE_METADATA = "org/example/lib/maven-metadata.xml";

    @TempDir
    Path tempDir;

    @Test
    void release_artifactsPomAndModuleMetadataPublished() {
        Path repo = publish("1.0", false);

        Map<String, String> files = contents(repo);
        assertEquals(withChecksums("org/example/lib/1.0/lib-1.0.jar", "org/example/lib/1.0/lib-1.0.pom",
                "org/example/lib/1.0/lib-1.0-sources.jar", MODULE_METADATA), files.keySet());
        assertEquals("main jar", files.get("org/example/lib/1.0/lib-1.0.jar"));
        assertEquals("sources jar", files.get("org/example/lib/1.0/lib-1.0-sources.jar"));
        String pom = files.get("org/example/lib/1.0/lib-1.0.pom");
        assertTrue(pom.contains("/project/dependencies/dependency/artifactId = gson"), pom);
        assertTrue(pom.contains("/project/dependencies/dependency/artifactId = postgresql"), pom);
        assertTrue(pom.contains("/project/dependencyManagement/dependencies/dependency/artifactId = slf4j-api"), pom);
        assertChecksumsMatch(repo);
    }

    @Test
    void uniqueSnapshot_timestampedArtifactsAndVersionMetadataPublished() {
        Path repo = publish("1.0-SNAPSHOT", true);

        Map<String, String> files = contents(repo);
        String dir = "org/example/lib/1.0-SNAPSHOT/";
        assertEquals(withChecksums(dir + "lib-1.0-T-1.jar", dir + "lib-1.0-T-1.pom",
                dir + "lib-1.0-T-1-sources.jar", dir + "maven-metadata.xml", MODULE_METADATA), files.keySet());
        assertEquals("main jar", files.get(dir + "lib-1.0-T-1.jar"));
        assertChecksumsMatch(repo);
    }

    @Test
    void uniqueSnapshot_publishedAgain_buildNumberIncrements() {
        Path repo = tempDir.resolve("repo");

        publication("1.0-SNAPSHOT", repo(repo, true)).publish();
        publication("1.0-SNAPSHOT", repo(repo, true)).publish();
        publication("1.0-SNAPSHOT", repo(repo, true)).publish();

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
    void mainArtifactOtherThanJar_givesThePomPackaging() {
        Path artifactDir = tempDir.resolve("aar-artifacts");
        JkArtifactLocator locator = JkArtifactLocator.of(() -> artifactDir, () -> "lib", () -> "aar");
        write(locator.getMainArtifactPath(), "main aar");
        Path repo = tempDir.resolve("repo");
        JkMavenPublication.of(locator)
                .setModuleId(MODULE)
                .setVersion("1.0")
                .putArtifact(locator.getMainArtifactId())
                .setRepos(repo(repo, false).toSet())
                .publish();

        Path versionDir = repo.resolve("org/example/lib/1.0");
        assertTrue(Files.exists(versionDir.resolve("lib-1.0.aar")), "aar not published");
        assertTrue(read(versionDir.resolve("lib-1.0.pom")).contains("<packaging>aar</packaging>"),
                read(versionDir.resolve("lib-1.0.pom")));
    }

    @Test
    void release_publishedTwice_refused() {
        Path repo = tempDir.resolve("repo");
        publication("1.0", repo(repo, false)).publish();

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> publication("1.0", repo(repo, false)).publish());
        assertTrue(e.getMessage().contains("already exist"), e.getMessage());
    }

    @Test
    void releases_moduleMetadataListsThem() {
        Path repo = tempDir.resolve("repo");
        publication("1.0", repo(repo, false)).publish();
        publication("1.1", repo(repo, false)).publish();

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
        publication("1.0", repo).publish();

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
    void of_returnsNativePublisher() {
        JkRepoSet repos = JkRepo.of(tempDir).toSet();

        assertEquals(NativeMavenPublisher.class, JkInternalPublisher.of(repos, null).getClass());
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

    private Path publish(String version, boolean uniqueSnapshot) {
        Path repoDir = tempDir.resolve("repo");
        publication(version, repo(repoDir, uniqueSnapshot)).publish();
        return repoDir;
    }

    private static java.util.Set<String> withChecksums(String... paths) {
        java.util.Set<String> result = new java.util.TreeSet<>();
        for (String path : paths) {
            result.add(path);
            result.add(path + ".md5");
            result.add(path + ".sha1");
        }
        return result;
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
