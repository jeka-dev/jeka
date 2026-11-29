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
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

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
            if (download(repo, ref.path(), cachedFile, failures)) {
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
            if (download(repo, moduleDir + "/maven-metadata.xml", target, failures)) {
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
            if (download(repo, ref.versionDirPath() + "/maven-metadata.xml", metadataFile, metadataFailures)) {
                String timestamped = timestampedVersion(metadataFile, ref);
                if (timestamped != null) {
                    fileName = ref.fileName(timestamped);
                }
            }
            if (download(repo, ref.versionDirPath() + "/" + fileName, cachedFile, failures)) {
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

    private boolean download(JkRepo repo, String relativePath, Path target, List<String> failures) {
        String url = baseUrl(repo) + relativePath;
        if (MISSING_URLS.contains(url)) {
            failures.add("  " + url + " : not found");
            return false;
        }
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url)).timeout(REQUEST_TIMEOUT).GET();
        JkRepo.JkRepoCredentials credentials = repo.getCredentials();
        if (credentials != null && credentials.toAuthorizationHeader() != null) {
            builder.header("Authorization", credentials.toAuthorizationHeader());
        }
        repo.getHttpHeaders().forEach(builder::header);
        long start = System.nanoTime();
        try {
            HttpResponse<InputStream> response = HTTP_CLIENT.send(builder.build(),
                    HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream body = response.body()) {
                int status = response.statusCode();
                if (status == 404 || status == 410) {
                    MISSING_URLS.add(url);
                    failures.add("  " + url + " : not found");
                    return false;
                }
                if (status != 200) {
                    failures.add("  " + url + " : HTTP " + status);
                    return false;
                }
                writeAtomically(body, target);
            }
        } catch (IOException e) {
            failures.add("  " + url + " : " + e);
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            failures.add("  " + url + " : interrupted");
            return false;
        }
        JkLog.verbose("Downloaded %s in %s ms", url, (System.nanoTime() - start) / 1_000_000);
        return true;
    }

    private static void writeAtomically(InputStream content, Path target) throws IOException {
        Files.createDirectories(target.getParent());
        Path temp = Files.createTempFile(target.getParent(), target.getFileName().toString(), ".part");
        try {
            Files.copy(content, temp, StandardCopyOption.REPLACE_EXISTING);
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
        } finally {
            Files.deleteIfExists(temp);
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
