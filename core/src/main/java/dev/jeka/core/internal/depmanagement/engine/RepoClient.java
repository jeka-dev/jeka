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

import dev.jeka.core.api.depmanagement.JkRepo;
import dev.jeka.core.api.depmanagement.JkRepoSet;
import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.system.JkProperties;
import org.w3c.dom.Element;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ProxySelector;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.channels.ClosedByInterruptException;
import java.nio.channels.ClosedChannelException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.channels.UnresolvedAddressException;
import java.nio.file.*;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/**
 * Fetches files from Maven repositories and stores the remote ones in a dedicated cache, using the Maven
 * repository layout. File-system repositories are read in place and are looked up before the remote ones.
 */
final class RepoClient {

    private static final String NOT_FOUND = " : not found";
    private static final String SOURCE_EXT = ".source";
    private static final String PART_EXT = ".part";
    private static final String SHA_1 = "SHA-1";
    private static final String HTTP_PREFIX = "HTTP ";

    private static final AtomicBoolean HTTP_CLIENT_CREATED = new AtomicBoolean();

    /*
     * Holds the HTTP client, built at the first request only. Most runs find all their files in the cache and send
     * no request, while building the client takes about 80 ms and starts a selector thread. That thread sits in
     * native code: unless the client is shut down, the JVM waits 300 ms for it when exiting.
     */
    static final class HttpClientHolder {

        private static final HttpClient CLIENT = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofSeconds(20))
                .proxy(ProxySelector.getDefault())
                .build();

        // Stops the selector thread when the JVM exits
        static final Thread SHUTDOWN_HOOK = new Thread(CLIENT::shutdownNow, "jeka-http-client-shutdown");

        static {
            HTTP_CLIENT_CREATED.set(true);
            try {
                Runtime.getRuntime().addShutdownHook(SHUTDOWN_HOOK);
            } catch (IllegalStateException e) {
                // The JVM is already shutting down
            }
        }

        private HttpClientHolder() {
        }
    }

    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(60);

    // Remote files that are known missing, for this JVM. Avoids requesting them again.
    private static final Set<String> MISSING_URLS = ConcurrentHashMap.newKeySet();

    // Snapshot files already refreshed for this JVM.
    private static final Set<Path> REFRESHED_SNAPSHOTS = ConcurrentHashMap.newKeySet();

    // Hosts that kept answering HTTP 429 through a whole retry cycle, for this JVM. Their next downloads are not
    // retried on a 429, until one of them gets an answer: otherwise each download would wait as long again.
    private static final Set<String> THROTTLED_HOSTS = ConcurrentHashMap.newKeySet();

    private static final Map<Path, CacheLock> CACHE_LOCKS = new ConcurrentHashMap<>();

    private static final int MAX_ATTEMPTS = 5;

    // Throttling (HTTP 429) may last over a minute on a shared CI machine. From the 0.5 s first delay, doubled at each
    // retry, 8 attempts wait about a minute in all; uploads use it too.
    static final int MAX_THROTTLED_ATTEMPTS = 8;

    // A server may ask to wait for an hour: failing, with the reason, is better than a build that seems frozen
    static final Duration MAX_RETRY_AFTER = Duration.ofMinutes(2);

    // Waiting longer than this is told on the console
    private static final Duration SILENT_WAIT = Duration.ofSeconds(5);

    // Delay before the first retry, doubled at each retry. Not final, so that tests can shorten it.
    Duration retryDelay = Duration.ofMillis(500);

    // The timeout of a request ends with the headers of its response. This one applies to its body: how long the server may
    // send nothing. Not final, so that tests can shorten it.
    Duration idleTimeout = REQUEST_TIMEOUT;

    private final List<JkRepo> fileRepos = new ArrayList<>();

    private final List<JkRepo> remoteRepos = new ArrayList<>();

    private final Path cacheDir;

    private final boolean offline;

    private final UpdatePolicy updatePolicy;

    // Not final, so that tests can move time
    Supplier<Instant> clock = Instant::now;

    // Version lists already checked for this JVM
    private static final Set<Path> CHECKED_VERSION_LISTS = ConcurrentHashMap.newKeySet();

    private static final AtomicBoolean OFFLINE_LOGGED = new AtomicBoolean();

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
        this(repoSet, cacheDir, DependencyResolver.isOffline(),
                UpdatePolicy.parse(JkProperties.ofStandardProperties()
                        .get(DependencyResolver.UPDATE_POLICY_PROPERTY),
                        DependencyResolver.UPDATE_POLICY_PROPERTY));
    }

    /**
     * @param offline      if <code>true</code>, remote repositories are never contacted: their files are taken from
     *                     the cache only, snapshots and version lists included.
     * @param updatePolicy how often cached snapshots and version lists are checked against remote repositories
     */
    RepoClient(JkRepoSet repoSet, Path cacheDir, boolean offline, UpdatePolicy updatePolicy) {
        this.cacheDir = cacheDir;
        this.offline = offline;
        this.updatePolicy = updatePolicy;
        if (offline && OFFLINE_LOGGED.compareAndSet(false, true)) {
            JkLog.verbose("Offline mode: dependencies are resolved from %s only.", cacheDir);
        }
        for (JkRepo repo : repoSet.getRepos()) {
            if ("file".equals(repo.getUrl().getProtocol())) {
                fileRepos.add(repo);
            } else {
                remoteRepos.add(repo);
            }
        }
    }

    static Path defaultCacheDir() {
        return JkLocator.getJekaRepositoryCacheDir();
    }

    /**
     * Thread-safe and process-safe: concurrent fetches of the same file, from this JVM or from another one sharing
     * the cache, wait for each other, so that it is downloaded once.
     */
    Fetch fetch(ArtifactRef ref) {
        List<String> failures = new ArrayList<>();
        for (JkRepo repo : fileRepos) {
            Path file = fileRepoDir(repo).resolve(ref.path());
            if (Files.isRegularFile(file)) {
                return new Fetch(file, failures);
            }
            failures.add("  " + file + NOT_FOUND);
            Path uniqueSnapshotFile = uniqueSnapshotFile(fileRepoDir(repo), ref);
            if (uniqueSnapshotFile != null) {
                if (Files.isRegularFile(uniqueSnapshotFile)) {
                    return new Fetch(uniqueSnapshotFile, failures);
                }
                failures.add("  " + uniqueSnapshotFile + NOT_FOUND);
            }
        }
        Path cachedFile = cacheDir.resolve(ref.path());

        // Cached files are written atomically, so a release found in the cache can be read without locking
        if (!ref.isSnapshot() && Files.isRegularFile(cachedFile)) {
            return new Fetch(cachedFile, List.of());
        }
        if (remoteRepos.isEmpty()) {
            return new Fetch(Files.isRegularFile(cachedFile) ? cachedFile : null, failures);
        }
        if (offline) {
            return fetchOffline(cachedFile, failures);
        }

        // A snapshot shares its metadata file with the other files of its version, so they share a lock
        if (ref.isSnapshot()) {
            return cacheLock().call(ref.versionDirPath(), () -> fetchRemoteSnapshot(ref, cachedFile, failures));
        }
        return cacheLock().call(ref.path(), () -> fetchRemoteRelease(ref, cachedFile, failures));
    }

    private static Fetch fetchOffline(Path cachedFile, List<String> failures) {
        if (Files.isRegularFile(cachedFile)) {  // A snapshot, not refreshed
            return new Fetch(cachedFile, List.of());
        }
        failures.add("  " + cachedFile + " : not in cache, and offline mode is on ("
                + DependencyResolver.OFFLINE_PROPERTY + "=true)");
        return new Fetch(null, failures);
    }

    private Fetch fetchRemoteRelease(ArtifactRef ref, Path cachedFile, List<String> failures) {
        if (Files.isRegularFile(cachedFile)) {  // Downloaded by another process while waiting for the lock
            return new Fetch(cachedFile, List.of());
        }
        for (JkRepo repo : remoteRepos) {
            if (download(repo, ref.path(), cachedFile, true, failures)) {
                return new Fetch(cachedFile, failures);
            }
        }
        return new Fetch(null, failures);
    }

    private CacheLock cacheLock() {
        return CACHE_LOCKS.computeIfAbsent(cacheDir.toAbsolutePath().normalize(), CacheLock::new);
    }

    /**
     * Forgets what this JVM already checked or found missing, as a new build would. For tests.
     */
    static void forgetJvmChecks() {
        MISSING_URLS.clear();
        REFRESHED_SNAPSHOTS.clear();
        CHECKED_VERSION_LISTS.clear();
        THROTTLED_HOSTS.clear();
    }

    /**
     * Releases the lock file of the specified cache, so that it can be deleted. For tests.
     */
    static void closeCacheLock(Path cacheDir) {
        CacheLock lock = CACHE_LOCKS.remove(cacheDir.toAbsolutePath().normalize());
        if (lock != null) {
            lock.close();
        }
    }

    /**
     * Returns the versions of the specified module, as listed in the <code>maven-metadata.xml</code> files of
     * all repositories.
     */
    Set<String> listVersions(String groupId, String artifactId) {
        String moduleDir = groupId.replace('.', '/') + "/" + artifactId;
        Set<String> result = new LinkedHashSet<>();
        for (JkRepo repo : fileRepos) {
            result.addAll(fileRepoVersions(fileRepoDir(repo).resolve(moduleDir)));
        }
        for (JkRepo repo : remoteRepos) {
            result.addAll(remoteRepoVersions(repo, moduleDir));
        }
        return result;
    }

    private static Collection<String> fileRepoVersions(Path dir) {
        Path metadata = dir.resolve("maven-metadata.xml");
        if (Files.isRegularFile(metadata)) {
            return versionsOf(metadata);
        }
        Set<String> result = new LinkedHashSet<>();
        if (Files.isDirectory(dir)) {
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, Files::isDirectory)) {
                stream.forEach(path -> result.add(path.getFileName().toString()));
            } catch (IOException e) {
                JkLog.verbose("Cannot list %s: %s", dir, e.getMessage());
            }
        }
        return result;
    }

    private Collection<String> remoteRepoVersions(JkRepo repo, String moduleDir) {
        String fileName = "maven-metadata-" + repoId(repo) + ".xml";
        Path target = cacheDir.resolve(moduleDir).resolve(fileName);
        boolean cached = Files.isRegularFile(target);
        if (offline) {
            return cached ? versionsOf(target) : List.of();  // The list saved when last online
        }
        if (cached && (CHECKED_VERSION_LISTS.contains(target)
                || !updatePolicy.isCheckDue(ResolverStatus.load(target.getParent()).lastChecked(fileName),
                clock.get()))) {
            return versionsOf(target);
        }
        List<String> failures = new ArrayList<>();

        // The status file of the module directory is shared by all repositories: one lock for the module
        boolean downloaded = cacheLock().call(moduleDir, () -> {
            if (!download(repo, moduleDir + "/maven-metadata.xml", target, false, failures)) {
                return false;
            }
            ResolverStatus.load(target.getParent()).checked(fileName, clock.get(), null).save();
            return true;
        });
        if (downloaded) {
            CHECKED_VERSION_LISTS.add(target);
            return versionsOf(target);
        }
        if (Files.isRegularFile(target)) {
            return versionsOf(target);  // Keep the last known metadata if the repo does not answer
        }
        return List.of();
    }

    /*
     * Called under the lock of the version directory, which holds the status file.
     */
    private Fetch fetchRemoteSnapshot(ArtifactRef ref, Path cachedFile, List<String> failures) {
        boolean cached = Files.isRegularFile(cachedFile);
        if (cached && REFRESHED_SNAPSHOTS.contains(cachedFile)) {
            return new Fetch(cachedFile, List.of());
        }
        String cachedName = cachedFile.getFileName().toString();
        ResolverStatus status = ResolverStatus.load(cachedFile.getParent());
        if (cached && !updatePolicy.isCheckDue(status.lastChecked(cachedName), clock.get())) {
            REFRESHED_SNAPSHOTS.add(cachedFile);
            return new Fetch(cachedFile, List.of());
        }
        for (JkRepo repo : remoteRepos) {
            Path metadataFile = cacheDir.resolve(ref.versionDirPath())
                    .resolve("maven-metadata-" + repoId(repo) + ".xml");
            String timestamped = remoteTimestampedVersion(repo, ref, metadataFile);
            String fileName = timestamped == null ? ref.fileName() : ref.fileName(timestamped);
            // Identifies the published file, to avoid downloading it again while it does not change
            String source = timestamped == null ? null : repoId(repo) + ":" + timestamped;
            if (cached && source != null && source.equals(status.source(cachedName))) {
                JkLog.verbose("%s is up to date.", ref);
                status.checked(cachedName, clock.get(), source).save();
                REFRESHED_SNAPSHOTS.add(cachedFile);
                return new Fetch(cachedFile, List.of());
            }
            if (download(repo, ref.versionDirPath() + "/" + fileName, cachedFile, true, failures)) {
                status.checked(cachedName, clock.get(), source).save();
                REFRESHED_SNAPSHOTS.add(cachedFile);
                return new Fetch(cachedFile, failures);
            }
        }
        if (cached) {
            JkLog.verbose("Cannot refresh %s. Using the cached file.", ref);
            return new Fetch(cachedFile, failures);
        }
        return new Fetch(null, failures);
    }

    // Returns null if the metadata can't be downloaded or doesn't give the timestamped version
    private String remoteTimestampedVersion(JkRepo repo, ArtifactRef ref, Path metadataFile) {
        List<String> metadataFailures = new ArrayList<>();
        if (download(repo, ref.versionDirPath() + "/maven-metadata.xml", metadataFile, false, metadataFailures)) {
            return timestampedVersion(metadataFile, ref);
        }
        return null;
    }

    /**
     * When the files of a cache directory were last checked against the remote repositories, and which published
     * file each one comes from. Stored in a properties file of the directory, read and written under its lock.
     */
    static final class ResolverStatus {

        static final String FILE_NAME = ".jeka-resolver-status.properties";

        private final Path file;

        private final Properties properties = new Properties();

        private ResolverStatus(Path file) {
            this.file = file;
        }

        static ResolverStatus load(Path dir) {
            ResolverStatus status = new ResolverStatus(dir.resolve(FILE_NAME));
            if (Files.isRegularFile(status.file)) {
                try (InputStream in = Files.newInputStream(status.file)) {
                    status.properties.load(in);
                } catch (IOException | IllegalArgumentException e) {
                    JkLog.verbose("Cannot read %s: %s", status.file, e.getMessage());
                }
            }
            return status;
        }

        Instant lastChecked(String fileName) {
            String value = properties.getProperty(fileName + ".lastChecked");
            try {
                return value == null ? null : Instant.ofEpochMilli(Long.parseLong(value.trim()));
            } catch (NumberFormatException e) {
                return null;
            }
        }

        String source(String fileName) {
            return properties.getProperty(fileName + SOURCE_EXT);
        }

        ResolverStatus checked(String fileName, Instant time, String source) {
            properties.setProperty(fileName + ".lastChecked", Long.toString(time.toEpochMilli()));
            if (source == null) {
                properties.remove(fileName + SOURCE_EXT);
            } else {
                properties.setProperty(fileName + SOURCE_EXT, source);
            }
            return this;
        }

        void save() {
            try {
                Files.createDirectories(file.getParent());
                Path temp = Files.createTempFile(file.getParent(), FILE_NAME, PART_EXT);
                try {
                    try (OutputStream out = Files.newOutputStream(temp)) {
                        properties.store(out, "Written by the JeKa native dependency engine");
                    }
                    moveInPlace(temp, file);
                } finally {
                    Files.deleteIfExists(temp);
                }
            } catch (IOException e) {
                JkLog.verbose("Cannot write %s: %s", file, e.getMessage());
            }
        }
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
            failures.add("  " + url + NOT_FOUND);
            return false;
        }
        deleteStaleTempFiles(target);
        String host = hostOf(url);
        Duration delay = retryDelay;
        for (int attempt = 1; ; attempt++) {
            long start = System.nanoTime();
            Outcome outcome = tryDownload(repo, url, target, verifyChecksum);
            switch (outcome.status()) {
                case OK -> {
                    THROTTLED_HOSTS.remove(host);
                    JkLog.verbose("Downloaded %s in %s ms", url, (System.nanoTime() - start) / 1_000_000);
                    return true;
                }
                case MISSING -> {
                    THROTTLED_HOSTS.remove(host);
                    MISSING_URLS.add(url);
                    failures.add("  " + url + NOT_FOUND);
                    return false;
                }
                case FAILED -> {
                    failures.add("  " + url + " : " + outcome.message());
                    return false;
                }
                case RETRYABLE -> {
                    String failMsg = lastAttemptFailure(outcome, attempt, host);
                    if (failMsg != null) {
                        failures.add("  " + url + " : " + failMsg);
                        return false;
                    }
                    Duration sleep = (outcome.retryAfter() != null && outcome.retryAfter().compareTo(delay) > 0)
                            ? outcome.retryAfter() : delay;
                    if (sleep.compareTo(SILENT_WAIT) > 0) {
                        JkLog.info("%s: %s. Retrying in %s s.", url, outcome.message(), sleep.toSeconds());
                    } else {
                        JkLog.verbose("Downloading %s failed: %s. Retrying in %s ms.", url, outcome.message(),
                                sleep.toMillis());
                    }
                    if (!sleep(sleep)) {
                        failures.add("  " + url + " : interrupted");
                        return false;
                    }
                    delay = delay.multipliedBy(2);
                }
            }
        }
    }

    // Returns the failure message if the attempt of a retryable outcome is the last one, null otherwise.
    // A host rate-limiting requests (HTTP 429) is not retried anymore in this run.
    private static String lastAttemptFailure(Outcome outcome, int attempt, String host) {
        boolean throttled = outcome.message().startsWith("HTTP 429");
        boolean hostThrottled = throttled && THROTTLED_HOSTS.contains(host);
        int maxAttempts = MAX_ATTEMPTS;
        if (throttled) {
            maxAttempts = hostThrottled ? 1 : MAX_THROTTLED_ATTEMPTS;
        }
        boolean waitTooLong = outcome.retryAfter() != null && outcome.retryAfter().compareTo(MAX_RETRY_AFTER) > 0;
        if (attempt < maxAttempts && !waitTooLong) {
            return null;
        }
        String failMsg = outcome.message() + " (" + attempt + (attempt == 1 ? " attempt" : " attempts") + ")";
        if (!throttled) {
            return failMsg;
        }
        THROTTLED_HOSTS.add(host);
        if (waitTooLong) {
            return failMsg + "; the server is rate-limiting requests and asks to wait for "
                    + outcome.retryAfter().toSeconds() + " s, re-run the build later";
        }
        return failMsg + (hostThrottled ? "; the server has been rate-limiting requests in this run, "
                + "not retried, re-run the build to retry"
                : "; the server is rate-limiting requests, re-run the build to retry");
    }

    // Returns false if interrupted
    private static boolean sleep(Duration duration) {
        try {
            Thread.sleep(duration.toMillis());
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private enum Status { OK, MISSING, FAILED, RETRYABLE }

    private record Outcome(Status status, String message, Duration retryAfter) {

        static final Outcome OK = new Outcome(Status.OK, null, null);

        static final Outcome MISSING = new Outcome(Status.MISSING, "not found", null);

        static Outcome failed(String message) {
            return new Outcome(Status.FAILED, message, null);
        }

        static Outcome retryable(String message) {
            return new Outcome(Status.RETRYABLE, message, null);
        }

        static Outcome retryable(String message, Duration retryAfter) {
            return new Outcome(Status.RETRYABLE, message, retryAfter);
        }
    }

    /*
     * SHA-1 and MD5 are the checksums Maven repositories publish for every file. They detect corrupted or truncated
     * downloads: this is not a security use, as file authenticity is the role of signatures.
     */
    @SuppressWarnings("java:S4790")
    private static MessageDigest checksumDigest(String algorithm) throws NoSuchAlgorithmException {
        return MessageDigest.getInstance(algorithm);
    }

    private Outcome tryDownload(JkRepo repo, String url, Path target, boolean verifyChecksum) {
        // The checksum is requested along with the file, so that verifying adds no latency
        CompletableFuture<Checksum> sha1 = verifyChecksum ? requestChecksum(repo, url, SHA_1) : null;
        Path temp = null;
        try {
            HttpResponse<InputStream> response = httpClient().send(request(repo, url),
                    HttpResponse.BodyHandlers.ofInputStream());
            MessageDigest sha1Digest = checksumDigest(SHA_1);
            MessageDigest md5Digest = checksumDigest("MD5");
            try (InputStream body = new IdleTimeoutInputStream(response.body(), idleTimeout)) {
                Outcome statusOutcome = outcomeOfStatus(response);
                if (statusOutcome != null) {
                    return statusOutcome;
                }
                Files.createDirectories(target.getParent());
                temp = Files.createTempFile(target.getParent(), target.getFileName().toString(), PART_EXT);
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
            deleteQuietly(temp);
        }
    }

    /**
     * The body of a response, whose read fails when nothing comes for a given time. Otherwise, a connection lost without being
     * closed, or a server that stops in the middle of a file, would block the build forever.
     */
    private static final class IdleTimeoutInputStream extends FilterInputStream {

        private final Duration timeout;

        private volatile long lastRead = System.nanoTime();

        private volatile boolean closed;

        private volatile boolean timedOut;

        IdleTimeoutInputStream(InputStream body, Duration timeout) {
            super(body);
            this.timeout = timeout;
            watch(timeout);
        }

        private void watch(Duration delay) {
            CompletableFuture.delayedExecutor(delay.toMillis() + 1, TimeUnit.MILLISECONDS).execute(this::check);
        }

        // Closing the body, from this other thread, ends the pending read
        private void check() {
            if (closed) {
                return;
            }
            Duration left = timeout.minusNanos(System.nanoTime() - lastRead);
            if (left.isPositive()) {
                watch(left);
                return;
            }
            timedOut = true;
            try {
                in.close();
            } catch (IOException e) {
                JkLog.verbose("Cannot close a response: %s", e.getMessage());
            }
        }

        @Override
        public int read() throws IOException {
            byte[] single = new byte[1];
            return read(single, 0, 1) == -1 ? -1 : single[0] & 0xFF;
        }

        @Override
        public int read(byte[] bytes, int offset, int length) throws IOException {
            int count;
            try {
                count = in.read(bytes, offset, length);
            } catch (IOException e) {
                failIfTimedOut();
                throw e;
            }
            failIfTimedOut();
            lastRead = System.nanoTime();
            return count;
        }

        private void failIfTimedOut() throws HttpTimeoutException {
            if (timedOut) {
                throw new HttpTimeoutException("nothing received for " + timeout.toSeconds() + " s");
            }
        }

        @Override
        public void close() throws IOException {
            closed = true;
            super.close();
        }
    }

    // Returns null for a successful status
    private static Outcome outcomeOfStatus(HttpResponse<?> response) {
        int status = response.statusCode();
        if (status == 404 || status == 410) {
            return Outcome.MISSING;
        }
        if (status == 429) {
            Duration retryAfter = parseRetryAfter(response.headers().firstValue("Retry-After").orElse(null));
            return Outcome.retryable("HTTP 429", retryAfter);
        }
        if (status >= 500) {
            return Outcome.retryable(HTTP_PREFIX + status);
        }
        if (status != 200) {
            return Outcome.failed(HTTP_PREFIX + status);
        }
        return null;
    }

    private static void deleteQuietly(Path file) {
        if (file == null) {
            return;
        }
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            JkLog.verbose("Cannot delete %s: %s", file, e.getMessage());
        }
    }

    private Outcome verifyChecksum(JkRepo repo, String url, CompletableFuture<Checksum> sha1Request,
                                   MessageDigest sha1Digest, MessageDigest md5Digest) throws InterruptedException {
        Checksum checksum = join(sha1Request, REQUEST_TIMEOUT.plus(idleTimeout));
        MessageDigest digest = sha1Digest;
        if (checksum.isAbsent()) {
            checksum = join(requestChecksum(repo, url, "MD5"), REQUEST_TIMEOUT.plus(idleTimeout));
            digest = md5Digest;
        }
        if (checksum.error() != null) {
            return Outcome.retryable("cannot fetch checksum: " + checksum.error());
        }
        if (checksum.isAbsent()) {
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

        boolean isAbsent() {
            return value == null && error == null;
        }
    }

    private static CompletableFuture<Checksum> requestChecksum(JkRepo repo, String url, String algorithm) {
        String extension = algorithm.equals(SHA_1) ? ".sha1" : ".md5";
        int hexLength = algorithm.equals(SHA_1) ? 40 : 32;
        return httpClient().sendAsync(request(repo, url + extension), HttpResponse.BodyHandlers.ofString())
                .thenApply(response -> {
                    int status = response.statusCode();
                    if (status == 404 || status == 410) {
                        return Checksum.ABSENT;
                    }
                    if (status != 200) {
                        return new Checksum(null, HTTP_PREFIX + status);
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

    private static Checksum join(CompletableFuture<Checksum> future, Duration timeout) throws InterruptedException {
        try {
            return future.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            return new Checksum(null, "timeout");
        } catch (ExecutionException | CancellationException e) {
            return new Checksum(null, e.toString());
        }
    }

    private static HttpRequest request(JkRepo repo, String url) {
        return newRequest(repo, url).GET().build();
    }

    /**
     * Returns a request to the repository, with its credentials and headers, the method left to set.
     * Shared with the publisher, so that downloads and uploads authenticate the same way.
     */
    static HttpRequest.Builder newRequest(JkRepo repo, String url) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url)).timeout(REQUEST_TIMEOUT);
        JkRepo.JkRepoCredentials credentials = repo.getCredentials();
        if (credentials != null && credentials.toAuthorizationHeader() != null) {
            builder.setHeader("Authorization", credentials.toAuthorizationHeader());
        }
        // Not 'header', which adds a value: some servers answer HTTP 400 to two Authorization headers
        repo.getHttpHeaders().forEach(builder::setHeader);
        return builder;
    }

    static HttpClient httpClient() {
        return HttpClientHolder.CLIENT;
    }

    // Does not create it
    static boolean isHttpClientCreated() {
        return HTTP_CLIENT_CREATED.get();
    }

    private static Duration parseRetryAfter(String value) {
        if (value == null) {
            return null;
        }
        try {
            long seconds = Long.parseLong(value.trim());
            return seconds > 0 ? Duration.ofSeconds(seconds) : null;
        } catch (NumberFormatException e) {
            return null;  // HTTP-date format, not supported
        }
    }

    private static boolean isUnknownHost(Throwable e) {
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof UnknownHostException || cause instanceof UnresolvedAddressException) {
                return true;
            }
        }
        return false;
    }

    /*
     * Deletes the temp files left by a process killed while downloading the target. Called under the target lock, so
     * no other process is writing them.
     */
    private static void deleteStaleTempFiles(Path target) {
        Path dir = target.getParent();
        if (!Files.isDirectory(dir)) {
            return;
        }
        String prefix = target.getFileName().toString();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, path -> isTempFileOf(path, prefix))) {
            for (Path stale : stream) {
                JkLog.verbose("Deleting stale temp file %s", stale);
                Files.deleteIfExists(stale);
            }
        } catch (IOException e) {
            JkLog.verbose("Cannot delete stale temp files of %s: %s", target, e.getMessage());
        }
    }

    // Temp files are named <target file name><random digits>.part
    private static boolean isTempFileOf(Path path, String targetFileName) {
        String name = path.getFileName().toString();
        if (!name.startsWith(targetFileName) || !name.endsWith(PART_EXT)) {
            return false;
        }
        String middle = name.substring(targetFileName.length(), name.length() - PART_EXT.length());
        return !middle.isEmpty() && middle.chars().allMatch(Character::isDigit);
    }

    /**
     * Locks guarding the downloads to a cache directory, against the other threads of this JVM and against the other
     * processes sharing the cache.
     * <p>
     * Keys are spread over {@value #STRIPES} stripes. Each stripe is a lock of this JVM, paired with a lock on one
     * byte of a single lock file, so the cache holds no lock file per artifact. The lock file channel stays open for
     * the life of the JVM: closing a channel releases all the locks the process holds on the file.
     * If the lock file cannot be used (read-only cache, unsupported file system), only the JVM locks apply.
     */
    static final class CacheLock {

        static final int STRIPES = 1024;

        static final String LOCK_FILE_NAME = ".jeka-resolver.lock";

        private static final long MAX_POLL_DELAY_MILLIS = 100;

        private final Path lockFile;

        private final ReentrantLock[] jvmLocks = new ReentrantLock[STRIPES];

        private FileChannel channel;  // guarded by this

        private boolean fileLockUnavailable;  // guarded by this

        CacheLock(Path cacheDir) {
            this.lockFile = cacheDir.resolve(LOCK_FILE_NAME);
            for (int i = 0; i < STRIPES; i++) {
                jvmLocks[i] = new ReentrantLock();
            }
        }

        <T> T call(String key, Supplier<T> action) {
            int stripe = Math.floorMod(key.hashCode(), STRIPES);  // String#hashCode is the same in every JVM
            ReentrantLock jvmLock = jvmLocks[stripe];
            jvmLock.lock();
            try {
                FileLock fileLock = lockFile(stripe);
                try {
                    return action.get();
                } finally {
                    release(fileLock);
                }
            } finally {
                jvmLock.unlock();
            }
        }

        private FileLock lockFile(int stripe) {
            boolean polling = false;
            for (int attempt = 0; attempt < 3; attempt++) {
                FileChannel fileChannel = channel();
                if (fileChannel == null) {
                    return null;
                }
                try {
                    return polling ? pollLock(fileChannel, stripe) : fileChannel.lock(stripe, 1, false);
                } catch (ClosedByInterruptException | OverlappingFileLockException e) {
                    // This thread is interrupted, its work is about to be dropped anyway,
                    // or the lock is already held by this thread, through a nested call
                    return null;
                } catch (ClosedChannelException e) {
                    // Closed by the interruption of another thread: open it again
                } catch (IOException e) {
                    if (polling) {
                        disableFileLock(e);
                        return null;
                    }
                    // System locks belong to the process: when another process waits for a stripe held by another
                    // thread of this JVM, the system may report a deadlock (EDEADLK), though no thread is deadlocked.
                    // Waiting without blocking in the system avoids it. Trying fails too if locks are not supported.
                    polling = true;
                }
            }
            return null;
        }

        // Returns null if this thread is interrupted
        private static FileLock pollLock(FileChannel fileChannel, int stripe) throws IOException {
            long delayMillis = 1;
            FileLock fileLock = fileChannel.tryLock(stripe, 1, false);
            while (fileLock == null) {
                try {
                    Thread.sleep(delayMillis);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return null;
                }
                delayMillis = Math.min(delayMillis * 2, MAX_POLL_DELAY_MILLIS);
                fileLock = fileChannel.tryLock(stripe, 1, false);
            }
            return fileLock;
        }

        private synchronized FileChannel channel() {
            if (fileLockUnavailable) {
                return null;
            }
            if (channel == null || !channel.isOpen()) {
                try {
                    Files.createDirectories(lockFile.getParent());
                    channel = FileChannel.open(lockFile, StandardOpenOption.CREATE, StandardOpenOption.READ,
                            StandardOpenOption.WRITE);
                } catch (IOException e) {
                    disableFileLock(e);
                    return null;
                }
            }
            return channel;
        }

        private synchronized void disableFileLock(IOException e) {
            if (!fileLockUnavailable) {
                fileLockUnavailable = true;
                JkLog.warn("Cannot lock %s (%s): the cache is not protected against concurrent builds.",
                        lockFile, e.getMessage());
            }
        }

        private static void release(FileLock fileLock) {
            if (fileLock == null || !fileLock.isValid()) {
                return;
            }
            try {
                fileLock.release();
            } catch (IOException e) {
                JkLog.verbose("Cannot release %s: %s", fileLock, e.getMessage());
            }
        }

        synchronized void close() {
            if (channel != null) {
                try {
                    channel.close();
                } catch (IOException e) {
                    JkLog.verbose("Cannot close %s: %s", lockFile, e.getMessage());
                }
            }
        }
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

    // A snapshot published with unique (timestamped) file names: its file is named by the metadata of its version
    private static Path uniqueSnapshotFile(Path repoDir, ArtifactRef ref) {
        if (!ref.isSnapshot()) {
            return null;
        }
        Path versionDir = repoDir.resolve(ref.versionDirPath());
        Path metadataFile = versionDir.resolve("maven-metadata.xml");
        if (!Files.isRegularFile(metadataFile)) {
            return null;
        }
        String timestamped = timestampedVersion(metadataFile, ref);
        return timestamped == null ? null : versionDir.resolve(ref.fileName(timestamped));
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

    private static String hostOf(String url) {
        URI uri = URI.create(url);
        return uri.getScheme() + "://" + uri.getRawAuthority();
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
