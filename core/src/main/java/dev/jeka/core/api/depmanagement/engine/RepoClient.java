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

import dev.jeka.core.api.depmanagement.JkRepo;
import dev.jeka.core.api.depmanagement.JkRepoSet;
import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.api.system.JkLog;
import org.w3c.dom.Element;

import java.io.IOException;
import java.io.InputStream;
import java.net.ProxySelector;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.channels.UnresolvedAddressException;
import java.nio.file.*;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;

/**
 * Fetches files from Maven repositories and stores the remote ones in a dedicated cache, using the Maven
 * repository layout. File-system repositories are read in place and are looked up before the remote ones.
 */
final class RepoClient {

    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(20))
            .proxy(ProxySelector.getDefault())
            .build();

    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(60);

    // Remote files that are known missing, for this JVM. Avoids requesting them again.
    private static final Set<String> MISSING_URLS = ConcurrentHashMap.newKeySet();

    // Snapshot files already refreshed for this JVM.
    private static final Set<Path> REFRESHED_SNAPSHOTS = ConcurrentHashMap.newKeySet();

    private static final Set<JkRepo> WARNED_IVY_REPOS = ConcurrentHashMap.newKeySet();

    // One lock per cached file, so that a file fetched by several threads is downloaded once
    private static final Map<Path, Object> FETCH_LOCKS = new ConcurrentHashMap<>();

    private static final int MAX_ATTEMPTS = 3;

    // Delay before the first retry, doubled at each retry. Not final, so that tests can shorten it.
    Duration retryDelay = Duration.ofMillis(500);

    private final List<JkRepo> fileRepos = new ArrayList<>();

    private final List<JkRepo> remoteRepos = new ArrayList<>();

    private final Path cacheDir;

    /**
     * Result of a fetch: the file, or <code>null</code> along with the reason of each failed attempt.
     */
    record Fetch(Path file, List<String> failures) {

        boolean found() {
            return file != null;
        }

        String failureReport() {
            return String.join("\n", failures);
        }
    }

    RepoClient(JkRepoSet repoSet, Path cacheDir) {
        this.cacheDir = cacheDir;
        for (JkRepo repo : repoSet.getRepos()) {
            if (repo.isIvyRepo()) {
                if (WARNED_IVY_REPOS.add(repo)) {
                    JkLog.warn("Native dependency engine ignores Ivy repository %s.", repo.getUrl());
                }
                continue;
            }
            if ("file".equals(repo.getUrl().getProtocol())) {
                fileRepos.add(repo);
            } else {
                remoteRepos.add(repo);
            }
        }
    }

    static Path defaultCacheDir() {
        return JkLocator.getCacheDir().resolve("maven-repo");
    }

    /**
     * Thread-safe: concurrent fetches of the same file wait for each other, so that it is downloaded once.
     */
    Fetch fetch(ArtifactRef ref) {
        Object lock = FETCH_LOCKS.computeIfAbsent(cacheDir.resolve(ref.path()), path -> new Object());
        synchronized (lock) {
            return doFetch(ref);
        }
    }

    private Fetch doFetch(ArtifactRef ref) {
        List<String> failures = new ArrayList<>();
        for (JkRepo repo : fileRepos) {
            Path file = fileRepoDir(repo).resolve(ref.path());
            if (Files.isRegularFile(file)) {
                return new Fetch(file, failures);
            }
            failures.add("  " + file + " : not found");
        }
        Path cachedFile = cacheDir.resolve(ref.path());
        if (ref.isSnapshot()) {
            return fetchRemoteSnapshot(ref, cachedFile, failures);
        }
        if (Files.isRegularFile(cachedFile)) {
            return new Fetch(cachedFile, List.of());
        }
        for (JkRepo repo : remoteRepos) {
            if (download(repo, ref.path(), cachedFile, true, failures)) {
                return new Fetch(cachedFile, failures);
            }
        }
        return new Fetch(null, failures);
    }

    /**
     * Returns the versions of the specified module, as listed in the <code>maven-metadata.xml</code> files of
     * all repositories.
     */
    Set<String> listVersions(String groupId, String artifactId) {
        String moduleDir = groupId.replace('.', '/') + "/" + artifactId;
        Set<String> result = new LinkedHashSet<>();
        for (JkRepo repo : fileRepos) {
            Path dir = fileRepoDir(repo).resolve(moduleDir);
            Path metadata = dir.resolve("maven-metadata.xml");
            if (Files.isRegularFile(metadata)) {
                result.addAll(versionsOf(metadata));
            } else if (Files.isDirectory(dir)) {
                try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, Files::isDirectory)) {
                    stream.forEach(path -> result.add(path.getFileName().toString()));
                } catch (IOException e) {
                    JkLog.verbose("Cannot list %s: %s", dir, e.getMessage());
                }
            }
        }
        for (JkRepo repo : remoteRepos) {
            Path target = cacheDir.resolve(moduleDir).resolve("maven-metadata-" + repoId(repo) + ".xml");
            List<String> failures = new ArrayList<>();
            if (download(repo, moduleDir + "/maven-metadata.xml", target, false, failures)) {
                result.addAll(versionsOf(target));
            } else if (Files.isRegularFile(target)) {
                result.addAll(versionsOf(target));  // Keep the last known metadata if the repo does not answer
            }
        }
        return result;
    }

    private Fetch fetchRemoteSnapshot(ArtifactRef ref, Path cachedFile, List<String> failures) {
        if (REFRESHED_SNAPSHOTS.contains(cachedFile) && Files.isRegularFile(cachedFile)) {
            return new Fetch(cachedFile, List.of());
        }
        for (JkRepo repo : remoteRepos) {
            Path metadataFile = cacheDir.resolve(ref.versionDirPath())
                    .resolve("maven-metadata-" + repoId(repo) + ".xml");
            List<String> metadataFailures = new ArrayList<>();
            String fileName = ref.fileName();
            if (download(repo, ref.versionDirPath() + "/maven-metadata.xml", metadataFile, false,
                    metadataFailures)) {
                String timestamped = timestampedVersion(metadataFile, ref);
                if (timestamped != null) {
                    fileName = ref.fileName(timestamped);
                }
            }
            if (download(repo, ref.versionDirPath() + "/" + fileName, cachedFile, true, failures)) {
                REFRESHED_SNAPSHOTS.add(cachedFile);
                return new Fetch(cachedFile, failures);
            }
        }
        if (Files.isRegularFile(cachedFile)) {
            JkLog.verbose("Cannot refresh %s. Using the cached file.", ref);
            return new Fetch(cachedFile, failures);
        }
        return new Fetch(null, failures);
    }

    /**
     * Downloads the file into <code>target</code>, retrying on transient failures. When <code>verifyChecksum</code>
     * is set, the file is checked against the SHA-1 (or MD5) checksum published next to it, and is never written to
     * <code>target</code> if it does not match. A file published without checksum is accepted.
     */
    private boolean download(JkRepo repo, String relativePath, Path target, boolean verifyChecksum,
                             List<String> failures) {
        String url = baseUrl(repo) + relativePath;
        if (MISSING_URLS.contains(url)) {
            failures.add("  " + url + " : not found");
            return false;
        }
        Duration delay = retryDelay;
        for (int attempt = 1; ; attempt++) {
            long start = System.nanoTime();
            Outcome outcome = tryDownload(repo, url, target, verifyChecksum);
            switch (outcome.status()) {
                case OK -> {
                    JkLog.verbose("Downloaded %s in %s ms", url, (System.nanoTime() - start) / 1_000_000);
                    return true;
                }
                case MISSING -> {
                    MISSING_URLS.add(url);
                    failures.add("  " + url + " : not found");
                    return false;
                }
                case FAILED -> {
                    failures.add("  " + url + " : " + outcome.message());
                    return false;
                }
                case RETRYABLE -> {
                    if (attempt >= MAX_ATTEMPTS) {
                        failures.add("  " + url + " : " + outcome.message() + " (" + attempt + " attempts)");
                        return false;
                    }
                    JkLog.verbose("Downloading %s failed: %s. Retrying in %s ms.", url, outcome.message(),
                            delay.toMillis());
                    try {
                        Thread.sleep(delay.toMillis());
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        failures.add("  " + url + " : interrupted");
                        return false;
                    }
                    delay = delay.multipliedBy(2);
                }
            }
        }
    }

    private enum Status { OK, MISSING, FAILED, RETRYABLE }

    private record Outcome(Status status, String message) {

        static final Outcome OK = new Outcome(Status.OK, null);

        static final Outcome MISSING = new Outcome(Status.MISSING, "not found");

        static Outcome failed(String message) {
            return new Outcome(Status.FAILED, message);
        }

        static Outcome retryable(String message) {
            return new Outcome(Status.RETRYABLE, message);
        }
    }

    private Outcome tryDownload(JkRepo repo, String url, Path target, boolean verifyChecksum) {
        // The checksum is requested along with the file, so that verifying adds no latency
        CompletableFuture<Checksum> sha1 = verifyChecksum ? requestChecksum(repo, url, "SHA-1") : null;
        Path temp = null;
        try {
            HttpResponse<InputStream> response = HTTP_CLIENT.send(request(repo, url),
                    HttpResponse.BodyHandlers.ofInputStream());
            MessageDigest sha1Digest = MessageDigest.getInstance("SHA-1");
            MessageDigest md5Digest = MessageDigest.getInstance("MD5");
            try (InputStream body = response.body()) {
                int status = response.statusCode();
                if (status == 404 || status == 410) {
                    return Outcome.MISSING;
                }
                if (status == 429 || status >= 500) {
                    return Outcome.retryable("HTTP " + status);
                }
                if (status != 200) {
                    return Outcome.failed("HTTP " + status);
                }
                Files.createDirectories(target.getParent());
                temp = Files.createTempFile(target.getParent(), target.getFileName().toString(), ".part");
                Files.copy(new DigestInputStream(new DigestInputStream(body, sha1Digest), md5Digest), temp,
                        StandardCopyOption.REPLACE_EXISTING);
            }
            if (verifyChecksum) {
                Outcome checksumOutcome = verifyChecksum(repo, url, sha1, sha1Digest, md5Digest);
                if (checksumOutcome != Outcome.OK) {
                    return checksumOutcome;
                }
            }
            moveInPlace(temp, target);
            return Outcome.OK;
        } catch (IOException e) {
            return isUnknownHost(e) ? Outcome.failed("unknown host") : Outcome.retryable(e.toString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Outcome.failed("interrupted");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        } finally {
            if (sha1 != null) {
                sha1.cancel(true);
            }
            if (temp != null) {
                try {
                    Files.deleteIfExists(temp);
                } catch (IOException e) {
                    JkLog.verbose("Cannot delete %s: %s", temp, e.getMessage());
                }
            }
        }
    }

    private Outcome verifyChecksum(JkRepo repo, String url, CompletableFuture<Checksum> sha1Request,
                                   MessageDigest sha1Digest, MessageDigest md5Digest) throws InterruptedException {
        Checksum checksum = join(sha1Request);
        MessageDigest digest = sha1Digest;
        if (checksum.absent()) {
            checksum = join(requestChecksum(repo, url, "MD5"));
            digest = md5Digest;
        }
        if (checksum.error() != null) {
            return Outcome.retryable("cannot fetch checksum: " + checksum.error());
        }
        if (checksum.absent()) {
            JkLog.verbose("No checksum published for %s.", url);
            return Outcome.OK;
        }
        String actual = HexFormat.of().formatHex(digest.digest());
        if (!actual.equalsIgnoreCase(checksum.value())) {
            JkLog.warn("Checksum mismatch for %s: expected %s %s, got %s.", url, digest.getAlgorithm(),
                    checksum.value(), actual);
            return Outcome.retryable(digest.getAlgorithm() + " checksum mismatch, expected " + checksum.value()
                    + " but got " + actual);
        }
        return Outcome.OK;
    }

    /**
     * A published checksum: its value, or absent when the repository has none, or the error met fetching it.
     */
    private record Checksum(String value, String error) {

        static final Checksum ABSENT = new Checksum(null, null);

        boolean absent() {
            return value == null && error == null;
        }
    }

    private static CompletableFuture<Checksum> requestChecksum(JkRepo repo, String url, String algorithm) {
        String extension = algorithm.equals("SHA-1") ? ".sha1" : ".md5";
        int hexLength = algorithm.equals("SHA-1") ? 40 : 32;
        return HTTP_CLIENT.sendAsync(request(repo, url + extension), HttpResponse.BodyHandlers.ofString())
                .thenApply(response -> {
                    int status = response.statusCode();
                    if (status == 404 || status == 410) {
                        return Checksum.ABSENT;
                    }
                    if (status != 200) {
                        return new Checksum(null, "HTTP " + status);
                    }
                    // Content is the hex value, possibly followed by the file name
                    String value = response.body().trim().split("\\s+")[0];
                    if (value.length() != hexLength || !value.chars().allMatch(c -> Character.digit(c, 16) >= 0)) {
                        JkLog.verbose("Ignoring malformed checksum %s%s : %s", url, extension, response.body());
                        return Checksum.ABSENT;
                    }
                    return new Checksum(value, null);
                })
                .exceptionally(e -> new Checksum(null, String.valueOf(e.getCause() == null ? e : e.getCause())));
    }

    private static Checksum join(CompletableFuture<Checksum> future) throws InterruptedException {
        try {
            return future.get();
        } catch (ExecutionException | CancellationException e) {
            return new Checksum(null, e.toString());
        }
    }

    private static HttpRequest request(JkRepo repo, String url) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url)).timeout(REQUEST_TIMEOUT).GET();
        JkRepo.JkRepoCredentials credentials = repo.getCredentials();
        if (credentials != null && credentials.toAuthorizationHeader() != null) {
            builder.header("Authorization", credentials.toAuthorizationHeader());
        }
        repo.getHttpHeaders().forEach(builder::header);
        return builder.build();
    }

    private static boolean isUnknownHost(Throwable e) {
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof UnknownHostException || cause instanceof UnresolvedAddressException) {
                return true;
            }
        }
        return false;
    }

    private static void moveInPlace(Path temp, Path target) throws IOException {
        try {
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (AccessDeniedException e) {
            // On Windows, another process may hold the target open: keep its copy
            if (!Files.exists(target)) {
                throw e;
            }
        }
    }

    private static String timestampedVersion(Path metadataFile, ArtifactRef ref) {
        Element versioning = Xml.child(Xml.parse(metadataFile), "versioning");
        String extension = ref.extension();
        String classifier = ref.classifier() == null ? "" : ref.classifier();
        for (Element snapshotVersion : Xml.children(Xml.child(versioning, "snapshotVersions"), "snapshotVersion")) {
            String candidateClassifier = Objects.requireNonNullElse(Xml.text(snapshotVersion, "classifier"), "");
            if (extension.equals(Xml.text(snapshotVersion, "extension"))
                    && classifier.equals(candidateClassifier)) {
                return Xml.text(snapshotVersion, "value");
            }
        }
        String timestamp = Xml.text(versioning, "snapshot", "timestamp");
        String buildNumber = Xml.text(versioning, "snapshot", "buildNumber");
        if (timestamp != null && buildNumber != null) {
            return ref.version().replace("SNAPSHOT", timestamp + "-" + buildNumber);
        }
        return null;
    }

    private static List<String> versionsOf(Path metadataFile) {
        try {
            Element versions = Xml.child(Xml.child(Xml.parse(metadataFile), "versioning"), "versions");
            return Xml.children(versions, "version").stream()
                    .map(element -> element.getTextContent().trim())
                    .filter(version -> !version.isEmpty())
                    .toList();
        } catch (IllegalStateException e) {
            JkLog.verbose(e.getMessage());
            return List.of();
        }
    }

    private static String baseUrl(JkRepo repo) {
        String url = repo.getUrl().toString();
        return url.endsWith("/") ? url : url + "/";
    }

    private static Path fileRepoDir(JkRepo repo) {
        try {
            return Paths.get(repo.getUrl().toURI());
        } catch (URISyntaxException e) {
            return Paths.get(repo.getUrl().getPath());
        }
    }

    private static String repoId(JkRepo repo) {
        return Integer.toHexString(baseUrl(repo).hashCode());
    }

}
