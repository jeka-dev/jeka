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

package dev.jeka.core.internal.depmanagement.engine;

import dev.jeka.core.api.depmanagement.JkDependencySet;
import dev.jeka.core.api.depmanagement.JkRepo;
import dev.jeka.core.api.depmanagement.JkRepoProperties;
import dev.jeka.core.api.depmanagement.JkTransitivity;
import dev.jeka.core.api.depmanagement.artifact.JkArtifactId;
import dev.jeka.core.api.depmanagement.artifact.JkArtifactLocator;
import dev.jeka.core.api.depmanagement.publication.JkMavenPublication;
import dev.jeka.core.api.system.JkProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Checks the native publication to HTTP repositories, against a local server.
 */
class HttpPublishTest {

    private static final String MODULE = "org.example:lib";

    @TempDir
    Path tempDir;

    private FakeHttpRepo nativeServer;

    @BeforeEach
    void setUp() throws IOException {
        nativeServer = new FakeHttpRepo("native");
    }

    @AfterEach
    void tearDown() {
        nativeServer.close();
    }

    @Test
    void release_sameFilesAsFileRepo() {
        publication("1.0", repo(nativeServer)).publish();

        Map<String, String> httpFiles = contents(nativeServer.files);
        assertTrue(httpFiles.containsKey("org/example/lib/maven-metadata.xml"), httpFiles.keySet().toString());
        assertEquals(contents(publishToFileRepo("1.0")), httpFiles);
    }

    @Test
    void uniqueSnapshot_sameFilesAsFileRepo() {
        publication("1.0-SNAPSHOT", repo(nativeServer)).publish();

        assertEquals(contents(publishToFileRepo("1.0-SNAPSHOT")), contents(nativeServer.files));
    }

    @Test
    void uniqueSnapshot_publishedAgain_buildNumberIncrements() {
        publication("1.0-SNAPSHOT", repo(nativeServer)).publish();
        publication("1.0-SNAPSHOT", repo(nativeServer)).publish();

        String metadata = new String(nativeServer.files.get("org/example/lib/1.0-SNAPSHOT/maven-metadata.xml"),
                StandardCharsets.UTF_8);
        assertTrue(metadata.contains("<buildNumber>2</buildNumber>"), metadata);
        assertTrue(nativeServer.files.keySet().stream().anyMatch(path -> path.matches(
                "org/example/lib/1.0-SNAPSHOT/lib-1.0-\\d{8}\\.\\d{6}-2\\.jar")), nativeServer.files.keySet().toString());
    }

    @Test
    void credentialsAndHeaders_sentWithEveryRequest() {
        JkRepo repo = repo(nativeServer).setCredentials("user", "pass").setHttpHeaders("X-Token", "abc");
        publication("1.0", repo).publish();

        assertFalse(nativeServer.requests.isEmpty());
        for (FakeHttpRepo.Request request : nativeServer.requests) {
            assertEquals("Basic dXNlcjpwYXNz", request.headers().get("Authorization"), request.toString());
            assertEquals("abc", request.headers().get("X-Token"), request.toString());
        }
    }

    @Test
    void repoFromUrlProperty_authorizationHeaderSentOnce() {
        String property = "jeka.repos.publish";
        JkRepo repo = JkRepoProperties.of(JkProperties.ofMap(Map.of(
                property, nativeServer.url(), property + ".username", "user", property + ".password", "pass")))
                .getPublishRepository().getRepos().get(0);

        assertEquals(List.of("Basic dXNlcjpwYXNz"), authorizationHeaders(repo));
    }

    @Test
    void authorizationHeaderOfRepo_replacesCredentials() {
        JkRepo repo = repo(nativeServer).setCredentials("user", "pass").setHttpHeaders("Authorization", "Bearer abc");

        assertEquals(List.of("Bearer abc"), authorizationHeaders(repo));
    }

    private static List<String> authorizationHeaders(JkRepo repo) {
        return RepoClient.newRequest(repo, repo.getUrl() + "/a.txt").GET().build().headers().allValues("Authorization");
    }

    @Test
    void release_alreadyPublished_refusedWithoutUpload() {
        nativeServer.files.put("org/example/lib/1.0/lib-1.0.pom", new byte[0]);

        assertThrows(IllegalArgumentException.class, () -> publication("1.0", repo(nativeServer)).publish());
        assertTrue(nativeServer.requests("PUT").isEmpty());
    }

    @Test
    void put_serverErrorThenCreated_retried() throws IOException {
        Path file = Files.writeString(tempDir.resolve("a.txt"), "content");
        nativeServer.failNext("PUT", "a/a.txt", 503, 502);

        target(nativeServer).put(file, "a/a.txt", true);

        assertEquals(3, nativeServer.requests("PUT").size());
        assertArrayEquals("content".getBytes(StandardCharsets.UTF_8), nativeServer.files.get("a/a.txt"));
    }

    @Test
    void put_unauthorized_failsAtOnceWithHint() throws IOException {
        Path file = Files.writeString(tempDir.resolve("a.txt"), "content");
        nativeServer.failNext("PUT", "a/a.txt", 401);

        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> target(nativeServer).put(file, "a/a.txt", true));

        assertTrue(e.getMessage().contains("HTTP 401") && e.getMessage().contains("credentials"), e.getMessage());
        assertEquals(1, nativeServer.requests("PUT").size());
    }

    @Test
    void put_conflict_failsAtOnceWithHint() throws IOException {
        Path file = Files.writeString(tempDir.resolve("a.txt"), "content");
        nativeServer.failNext("PUT", "a/a.txt", 409);

        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> target(nativeServer).put(file, "a/a.txt", true));

        assertTrue(e.getMessage().contains("HTTP 409") && e.getMessage().contains("unique-snapshot"), e.getMessage());
        assertEquals(1, nativeServer.requests("PUT").size());
    }

    @Test
    void put_persistentServerError_failsAfterRetries() throws IOException {
        Path file = Files.writeString(tempDir.resolve("a.txt"), "content");
        nativeServer.failNext("PUT", "a/a.txt", 500, 500, 500);

        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> target(nativeServer).put(file, "a/a.txt", true));

        assertTrue(e.getMessage().contains("HTTP 500"), e.getMessage());
        assertEquals(3, nativeServer.requests("PUT").size());
    }

    @Test
    void put_throttledSeveralTimesThenCreated_retriedLonger() throws IOException {
        Path file = Files.writeString(tempDir.resolve("a.txt"), "content");
        nativeServer.failNext("PUT", "a/a.txt", 429, 429, 429, 429, 429, 429, 429);

        target(nativeServer).put(file, "a/a.txt", true);

        assertEquals(8, nativeServer.requests("PUT").size());
        assertArrayEquals("content".getBytes(StandardCharsets.UTF_8), nativeServer.files.get("a/a.txt"));
    }

    @Test
    void put_persistentThrottling_failsWithHint() throws IOException {
        Path file = Files.writeString(tempDir.resolve("a.txt"), "content");
        nativeServer.failNext("PUT", "a/a.txt", 429, 429, 429, 429, 429, 429, 429, 429);

        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> target(nativeServer).put(file, "a/a.txt", true));

        assertTrue(e.getMessage().contains("HTTP 429") && e.getMessage().contains("rate-limiting"), e.getMessage());
        assertEquals(8, nativeServer.requests("PUT").size());
    }

    @Test
    void exists_headNotAllowed_fallsBackToGet() {
        nativeServer.files.put("a/a.txt", "content".getBytes(StandardCharsets.UTF_8));
        nativeServer.failNext("HEAD", "a/a.txt", 405);

        assertTrue(target(nativeServer).exists("a/a.txt"));
        assertEquals(1, nativeServer.requests("GET").size());
    }

    @Test
    void openIfExists_missing_returnsNull() throws IOException {
        nativeServer.files.put("a/a.txt", "content".getBytes(StandardCharsets.UTF_8));

        assertNull(target(nativeServer).openIfExists("a/missing.txt"));
        try (InputStream in = target(nativeServer).openIfExists("a/a.txt")) {
            assertEquals("content", new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void authorizationHeader_isBase64Encoded() {
        assertEquals("Basic dXNlcjpwYXNz",
                JkRepo.JkRepoCredentials.of("user", "pass").toAuthorizationHeader());
    }

    // ------------------------------------------------------------------------------------------------------

    private static HttpPublishTarget target(FakeHttpRepo server) {
        HttpPublishTarget target = new HttpPublishTarget(JkRepo.of(server.url()));
        target.retryDelay = Duration.ofMillis(1);
        return target;
    }

    private static JkRepo repo(FakeHttpRepo server) {
        JkRepo repo = JkRepo.of(server.url());
        repo.publishConfig.setChecksumAlgos("md5", "sha1").setUniqueSnapshot(true);
        return repo;
    }

    private JkMavenPublication publication(String version, JkRepo repo) {
        JkArtifactLocator locator = JkArtifactLocator.of(tempDir.resolve("artifacts"), "lib");
        write(locator.getArtifactPath(JkArtifactId.MAIN_JAR_ARTIFACT_ID), "main jar");
        write(locator.getArtifactPath(JkArtifactId.SOURCES_ARTIFACT_ID), "sources jar");
        return JkMavenPublication.of(locator)
                .setModuleId(MODULE)
                .setVersion(version)
                .putArtifact(JkArtifactId.MAIN_JAR_ARTIFACT_ID)
                .putArtifact(JkArtifactId.SOURCES_ARTIFACT_ID)
                .customizeDependencies(deps -> JkDependencySet.of()
                        .and("com.google.code.gson:gson:2.11.0", JkTransitivity.COMPILE))
                .setRepos(repo.toSet());
    }

    // Stored files by path, timestamps replaced; POMs and metadata by content, checksums checked against their file
    // Publishes to a file repository configured as the HTTP one, and returns its files by relative path
    private Map<String, byte[]> publishToFileRepo(String version) {
        Path dir = tempDir.resolve("file-repo");
        JkRepo repo = JkRepo.of(dir);
        repo.publishConfig.setChecksumAlgos("md5", "sha1").setUniqueSnapshot(true);
        publication(version, repo).publish();
        Map<String, byte[]> result = new TreeMap<>();
        try (java.util.stream.Stream<Path> files = Files.walk(dir)) {
            for (Path file : files.filter(Files::isRegularFile).toList()) {
                result.put(dir.relativize(file).toString().replace('\\', '/'), Files.readAllBytes(file));
            }
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        return result;
    }

    private Map<String, String> contents(Map<String, byte[]> files) {
        Map<String, String> result = new TreeMap<>();
        files.forEach((path, bytes) -> {
            String content = new String(bytes, StandardCharsets.UTF_8);
            String key = path.replaceAll("\\d{8}\\.?\\d{6}", "T");
            if (path.endsWith(".md5") || path.endsWith(".sha1")) {
                String algo = path.substring(path.lastIndexOf('.') + 1);
                byte[] file = files.get(path.substring(0, path.lastIndexOf('.')));
                assertNotNull(file, "checksum without file: " + path);
                assertEquals(checksum(file, algo), content.trim(), path);
                result.put(key, "checksum");
            } else if (path.endsWith(".pom") || path.endsWith(".xml")) {
                result.put(key, XmlElements.of(content).replaceAll("\\d{8}\\.?\\d{6}", "T"));
            } else {
                result.put(key, content);
            }
        });
        return result;
    }

    private String checksum(byte[] content, String algo) {
        try {
            Path file = Files.createTempFile(tempDir, "checksum", ".bin");
            Files.write(file, content);
            return NativeMavenPublisher.checksum(file, algo);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void write(Path file, String content) {
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, content);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

}
