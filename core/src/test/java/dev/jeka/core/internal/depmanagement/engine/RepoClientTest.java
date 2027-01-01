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

import com.sun.net.httpserver.HttpServer;
import dev.jeka.core.api.depmanagement.JkRepo;
import dev.jeka.core.api.file.JkPathTree;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Checks checksum verification and retries of {@link RepoClient}, against a local HTTP server.
 */
class RepoClientTest {

    private static final byte[] CONTENT = "the jar content".getBytes(StandardCharsets.UTF_8);

    private HttpServer server;

    private Path cacheDir;

    // Responses to serve per path, consumed in order. The last one is served again once the others are consumed.
    private final Map<String, Deque<Response>> responses = new ConcurrentHashMap<>();

    private final Map<String, AtomicInteger> requestCounts = new ConcurrentHashMap<>();

    // Unique per test, since RepoClient remembers missing URLs for the JVM
    private final String group = "org.example.r" + System.nanoTime();

    private final ArtifactRef ref = new ArtifactRef(group, "lib", "1.0", null, "jar");

    private static final String STALL = "X-Stall";

    private final CountDownLatch stalled = new CountDownLatch(1);

    private record Response(int status, byte[] body, long delayMillis, Map<String, String> headers) {

        Response(int status, byte[] body) {
            this(status, body, 0, Map.of());
        }

        Response(int status, byte[] body, long delayMillis) {
            this(status, body, delayMillis, Map.of());
        }
    }

    @BeforeEach
    void setUp() throws IOException {
        cacheDir = Files.createTempDirectory("jeka-repo-client-test");
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            requestCounts.computeIfAbsent(path, key -> new AtomicInteger()).incrementAndGet();
            Deque<Response> queue = responses.get(path);
            Response response = queue == null ? new Response(404, new byte[0])
                    : queue.size() > 1 ? queue.poll() : queue.peek();
            if (response.delayMillis() > 0) {
                try {
                    Thread.sleep(response.delayMillis());  // NOSONAR: simulates a slow server
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            response.headers().forEach((k, v) -> exchange.getResponseHeaders().set(k, v));
            exchange.sendResponseHeaders(response.status(), response.body().length == 0 ? -1
                    : response.body().length);
            try (OutputStream out = exchange.getResponseBody()) {
                if (response.headers().containsKey(STALL)) {  // Half of the file, then nothing
                    out.write(response.body(), 0, response.body().length / 2);
                    out.flush();
                    stalled.await();
                }
                out.write(response.body());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        server.setExecutor(Executors.newCachedThreadPool());  // Serves concurrent requests concurrently
        server.start();
    }

    @AfterEach
    void tearDown() {
        stalled.countDown();
        server.stop(0);
        RepoClient.forgetJvmChecks();  // The next test may get the same port
        RepoClient.closeCacheLock(cacheDir);
        JkPathTree.of(cacheDir).createIfNotExists().deleteRoot();
    }

    @Test
    void fetch_sameFileFromSeveralProcesses_downloadedOnce() throws Exception {
        serve(path(), new Response(200, CONTENT, 2000));  // Slow, so that the processes overlap
        serve(path() + ".sha1", ok(hex("SHA-1", CONTENT)));
        List<Process> processes = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            processes.add(new ProcessBuilder(javaExecutable(), "-cp", testClasspath(),
                    RepoClientFetchMain.class.getName(),
                    repoUrl(), cacheDir.toString(), group, "lib", "1.0")
                    .redirectErrorStream(true)
                    .start());
        }
        for (Process process : processes) {
            assertTrue(process.waitFor(60, TimeUnit.SECONDS), "process timed out");
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertEquals(0, process.exitValue(), output);
        }

        assertEquals(1, requests(path()), "the file was downloaded by several processes");
        assertArrayEquals(CONTENT, Files.readAllBytes(cacheDir.resolve(ref.path())));
    }

    // The system locks of a file belong to the process, not to the thread. A thread of this JVM waiting for a stripe
    // held by another process, which itself waits for a stripe held by another thread of this JVM, closes a cycle
    // between the two processes: the system reports a deadlock (EDEADLK on macOS and Linux), though none of the
    // threads is deadlocked. The lock must still be taken, not dropped.
    @Test
    @DisabledOnOs(value = OS.WINDOWS, disabledReason = "Windows locks report no deadlock (EDEADLK)")
    void cacheLock_deadlockSeenBetweenProcesses_stillLocks() throws Exception {
        try (CrossedLocks crossedLocks = new CrossedLocks()) {
            Future<Boolean> waiterForB = crossedLocks.executor.submit(() ->
                    crossedLocks.cacheLock.call(CrossedLocks.KEY_B, () -> Files.exists(crossedLocks.marker)));
            Thread.sleep(500);  // NOSONAR: lets the system report the deadlock
            crossedLocks.releaseA.countDown();

            assertTrue(waiterForB.get(30, TimeUnit.SECONDS),
                    "stripe B was entered while the other process held it");
            crossedLocks.holderOfA.get(30, TimeUnit.SECONDS);
            assertTrue(crossedLocks.process.waitFor(30, TimeUnit.SECONDS), "process timed out");
            assertEquals(0, crossedLocks.process.exitValue());
        }
    }

    // An interrupted thread stops waiting, as when interrupted in the system call: its work is about to be dropped
    @Test
    @DisabledOnOs(value = OS.WINDOWS, disabledReason = "Windows locks report no deadlock (EDEADLK)")
    void cacheLock_interruptedWhileWaitingAfterDeadlockSeen_stopsWaiting() throws Exception {
        try (CrossedLocks crossedLocks = new CrossedLocks()) {
            CompletableFuture<Boolean> interrupted = new CompletableFuture<>();
            Thread waiterForB = new Thread(() -> crossedLocks.cacheLock.call(CrossedLocks.KEY_B,
                    () -> interrupted.complete(Thread.currentThread().isInterrupted())));
            waiterForB.start();
            Thread.sleep(500);  // NOSONAR: lets the system report the deadlock
            waiterForB.interrupt();

            assertTrue(interrupted.get(30, TimeUnit.SECONDS), "the interruption was not kept");
            assertFalse(Files.exists(crossedLocks.marker));  // The other process still holds B
        }
    }

    // Stripe A held by a thread of this JVM, stripe B held by another process waiting for A, until closed
    private final class CrossedLocks implements AutoCloseable {

        static final String KEY_A = "org/example/a";

        static final String KEY_B = "org/example/b";

        final RepoClient.CacheLock cacheLock = new RepoClient.CacheLock(cacheDir);

        final Path marker = cacheDir.resolve("released-by-other-process");

        final CountDownLatch releaseA = new CountDownLatch(1);

        final ExecutorService executor = Executors.newFixedThreadPool(2);

        final Future<?> holderOfA;

        final Process process;

        CrossedLocks() throws Exception {
            int stripeA = Math.floorMod(KEY_A.hashCode(), RepoClient.CacheLock.STRIPES);
            int stripeB = Math.floorMod(KEY_B.hashCode(), RepoClient.CacheLock.STRIPES);
            assertNotEquals(stripeA, stripeB);
            CountDownLatch aHeld = new CountDownLatch(1);
            holderOfA = executor.submit(() -> cacheLock.call(KEY_A, () -> {
                aHeld.countDown();
                try {
                    return releaseA.await(60, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
            }));
            assertTrue(aHeld.await(30, TimeUnit.SECONDS));
            process = new ProcessBuilder(javaExecutable(), "-cp", testClasspath(),
                    RepoClientLockHolderMain.class.getName(),
                    cacheDir.resolve(RepoClient.CacheLock.LOCK_FILE_NAME).toString(),
                    Integer.toString(stripeB), Integer.toString(stripeA), marker.toString())
                    .redirectErrorStream(true)
                    .start();
            BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(),
                    StandardCharsets.UTF_8));
            assertEquals("held", firstLineOfProgram(reader));
            Thread.sleep(500);  // NOSONAR: lets the other process wait for A
        }

        @Override
        public void close() {
            releaseA.countDown();
            executor.shutdownNow();
            process.destroyForcibly();
            cacheLock.close();
        }
    }

    // Building the HTTP client takes time and starts a thread delaying the exit of the JVM: not for a cache hit.
    // In its own JVM, as the client is static.
    // A file repository holding a snapshot published with unique (timestamped) file names
    @Test
    void fetch_uniqueSnapshotInFileRepo_foundThroughItsMetadata() throws Exception {
        Path repoDir = Files.createTempDirectory("jeka-file-repo");
        try {
            ArtifactRef appSnapshot = new ArtifactRef(group, "app", "1.0-SNAPSHOT", null, "jar");
            Path versionDir = repoDir.resolve(appSnapshot.versionDirPath());
            Files.createDirectories(versionDir);
            Files.writeString(versionDir.resolve("maven-metadata.xml"), """
                    <metadata><versioning>
                      <snapshot><timestamp>20261215.190826</timestamp><buildNumber>1</buildNumber></snapshot>
                      <snapshotVersions>
                        <snapshotVersion><extension>jar</extension><value>1.0-20261215.190826-1</value></snapshotVersion>
                      </snapshotVersions>
                    </versioning></metadata>
                    """);
            Path jar = Files.write(versionDir.resolve("app-1.0-20261215.190826-1.jar"), CONTENT);
            RepoClient client = new RepoClient(JkRepo.of(repoDir).toSet(), cacheDir);

            assertEquals(jar, client.fetch(appSnapshot).file());
        } finally {
            JkPathTree.of(repoDir).deleteRoot();
        }
    }

    @Test
    void fetch_cachedFile_createsNoHttpClient() throws Exception {
        Path cached = cacheDir.resolve(ref.path());
        Files.createDirectories(cached.getParent());
        Files.write(cached, CONTENT);

        String output = runHttpClientMain();

        assertEquals(0, totalRequests());
        assertTrue(output.contains("created=false"), output);
        assertTrue(output.contains("selectorThreads=0"), output);
    }

    // The JVM waits 300 ms at exit for the selector thread of the client, unless the client is shut down.
    @Test
    void fetch_downloadedFile_httpClientIsShutDownAtJvmExit() throws Exception {
        serve(path(), ok(CONTENT));
        serve(path() + ".sha1", ok(hex("SHA-1", CONTENT)));

        String output = runHttpClientMain();

        assertEquals(1, requests(path()));
        assertTrue(output.contains("created=true"), output);
        assertTrue(output.contains("selectorThreads=1"), output);
        assertTrue(output.contains("shutdownHookRegistered=true"), output);
        assertTrue(output.contains("selectorThreadsAfterShutdownHook=0"), output);
    }

    private String runHttpClientMain() throws Exception {
        Process process = new ProcessBuilder(javaExecutable(), "-cp", testClasspath(),
                RepoClientHttpClientMain.class.getName(), repoUrl(), cacheDir.toString(), group, "lib", "1.0")
                .redirectErrorStream(true)
                .start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(process.waitFor(60, TimeUnit.SECONDS), "process timed out");
        assertEquals(0, process.exitValue(), output);
        return output;
    }

    @Test
    void fetch_sameFileFromSeveralThreads_downloadedOnce() throws Exception {
        serve(path(), new Response(200, CONTENT, 300));
        serve(path() + ".sha1", ok(hex("SHA-1", CONTENT)));
        RepoClient client = client();
        ExecutorService executor = Executors.newFixedThreadPool(8);
        try {
            List<Future<RepoClient.Fetch>> futures = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                futures.add(executor.submit(() -> client.fetch(ref)));
            }
            for (Future<RepoClient.Fetch> future : futures) {
                assertTrue(future.get().found(), future.get().failureReport());
            }
        } finally {
            executor.shutdownNow();
        }

        assertEquals(1, requests(path()));
    }

    @Test
    void fetch_leftTempFilesOfTarget_areDeleted() throws Exception {
        serve(path(), ok(CONTENT));
        Path versionDir = cacheDir.resolve(ref.versionDirPath());
        Files.createDirectories(versionDir);
        Path stale = Files.writeString(versionDir.resolve("lib-1.0.jar4242.part"), "partial");
        Path otherTarget = Files.writeString(versionDir.resolve("lib-1.0.pom4242.part"), "partial");

        assertTrue(client().fetch(ref).found());

        assertFalse(Files.exists(stale));
        assertTrue(Files.exists(otherTarget), "temp file of another target must be kept");
    }

    @Test
    void fetch_cachedRelease_isReadWithoutLockFile() throws Exception {
        Path cached = cacheDir.resolve(ref.path());
        Files.createDirectories(cached.getParent());
        Files.write(cached, CONTENT);

        assertEquals(cached, client().fetch(ref).file());

        assertEquals(0, requests(path()));
        assertFalse(Files.exists(cacheDir.resolve(RepoClient.CacheLock.LOCK_FILE_NAME)));
    }

    @Test
    void fetch_matchingSha1_downloadsAndCaches() throws Exception {
        serve(path(), ok(CONTENT));
        serve(path() + ".sha1", ok(hex("SHA-1", CONTENT) + "  lib-1.0.jar"));

        RepoClient.Fetch fetch = client().fetch(ref);

        assertTrue(fetch.found(), fetch.failureReport());
        assertArrayEquals(CONTENT, Files.readAllBytes(fetch.file()));
        assertEquals(1, requests(path()));
    }

    @Test
    void fetch_sha1Mismatch_failsAfterRetriesAndCachesNothing() throws Exception {
        serve(path(), ok(CONTENT));
        serve(path() + ".sha1", ok(hex("SHA-1", "other content".getBytes(StandardCharsets.UTF_8))));

        RepoClient.Fetch fetch = client().fetch(ref);

        assertFalse(fetch.found());
        assertTrue(fetch.failureReport().contains("SHA-1 checksum mismatch"), fetch.failureReport());
        assertTrue(fetch.failureReport().contains("5 attempts"), fetch.failureReport());
        assertEquals(5, requests(path()));
        assertFalse(Files.exists(cacheDir.resolve(ref.path())));
        try (var files = Files.walk(cacheDir)) {
            assertTrue(files.noneMatch(file -> file.toString().endsWith(".part")), "temp file left");
        }
    }

    @Test
    void fetch_corruptedOnce_succeedsOnRetry() throws Exception {
        serve(path(), ok("truncat".getBytes(StandardCharsets.UTF_8)), ok(CONTENT));
        serve(path() + ".sha1", ok(hex("SHA-1", CONTENT)));

        RepoClient.Fetch fetch = client().fetch(ref);

        assertTrue(fetch.found(), fetch.failureReport());
        assertArrayEquals(CONTENT, Files.readAllBytes(fetch.file()));
        assertEquals(2, requests(path()));
    }

    @Test
    void fetch_serverErrorThenOk_succeedsOnRetry() throws Exception {
        serve(path(), status(503), status(429), ok(CONTENT));
        serve(path() + ".sha1", ok(hex("SHA-1", CONTENT)));

        RepoClient.Fetch fetch = client().fetch(ref);

        assertTrue(fetch.found(), fetch.failureReport());
        assertEquals(3, requests(path()));
    }

    @Test
    @Timeout(20)
    void fetch_serverStopsInTheMiddleOfTheFile_succeedsOnRetry() throws Exception {
        serve(path(), new Response(200, CONTENT, 0, Map.of(STALL, "true")), ok(CONTENT));
        serve(path() + ".sha1", ok(hex("SHA-1", CONTENT)));
        RepoClient client = client();
        client.idleTimeout = Duration.ofMillis(300);

        RepoClient.Fetch fetch = client.fetch(ref);

        assertTrue(fetch.found(), fetch.failureReport());
        assertArrayEquals(CONTENT, Files.readAllBytes(fetch.file()));
        assertEquals(2, requests(path()));
    }

    @Test
    void fetch_persistent429_failsAfterMoreRetries() {
        serve(path(), status(429));

        RepoClient.Fetch fetch = client().fetch(ref);

        assertFalse(fetch.found());
        assertTrue(fetch.failureReport().contains("HTTP 429 (8 attempts)"), fetch.failureReport());
        assertTrue(fetch.failureReport().contains("rate-limiting"), fetch.failureReport());
        assertEquals(8, requests(path()));
    }

    @Test
    void fetch_hostThrottledThroughAWholeRetryCycle_nextFilesAreNotRetried() {
        serve(path(), status(429));
        serve(pathOf("sources"), status(429));
        assertFalse(client().fetch(ref).found());

        // Another client, as a new resolution of the same JVM: the host is known throttled
        RepoClient.Fetch fetch = client().fetch(new ArtifactRef(group, "sources", "1.0", null, "jar"));

        assertFalse(fetch.found());
        assertTrue(fetch.failureReport().contains("rate-limiting"), fetch.failureReport());
        assertEquals(1, requests(pathOf("sources")), "a host known throttled must not be retried again");
    }

    @Test
    void fetch_throttledHostAnsweringAgain_isRetriedAgain() throws Exception {
        serve(path(), status(429));
        serve(pathOf("other"), ok(CONTENT));
        serve(pathOf("later"), status(429), ok(CONTENT));
        RepoClient client = client();
        assertFalse(client.fetch(ref).found());
        assertTrue(client.fetch(new ArtifactRef(group, "other", "1.0", null, "jar")).found());

        RepoClient.Fetch fetch = client.fetch(new ArtifactRef(group, "later", "1.0", null, "jar"));

        assertTrue(fetch.found(), fetch.failureReport());
        assertEquals(2, requests(pathOf("later")));
    }

    @Test
    void fetch_throttledWithRetryAfter_honorsHeader() throws Exception {
        // Server says retry after 1 second; client must wait at least that long before retrying
        serve(path(), new Response(429, new byte[0], 0, Map.of("Retry-After", "1")), ok(CONTENT));
        serve(path() + ".sha1", ok(hex("SHA-1", CONTENT)));
        RepoClient client = client();
        long start = System.currentTimeMillis();

        RepoClient.Fetch fetch = client.fetch(ref);

        assertTrue(fetch.found(), fetch.failureReport());
        long elapsed = System.currentTimeMillis() - start;
        assertTrue(elapsed >= 1000, "should have waited at least 1 s for Retry-After, but only waited " + elapsed + " ms");
        assertEquals(2, requests(path()));
    }

    // Waiting would freeze the build for an hour
    @Test
    @Timeout(20)
    void fetch_throttledWithALongRetryAfter_failsAtOnce() throws Exception {
        serve(path(), new Response(429, new byte[0], 0, Map.of("Retry-After", "3600")), ok(CONTENT));

        RepoClient.Fetch fetch = client().fetch(ref);

        assertFalse(fetch.found());
        assertTrue(fetch.failureReport().contains("asks to wait for 3600 s"), fetch.failureReport());
        assertEquals(1, requests(path()));
    }

    @Test
    void fetch_persistentServerError_failsAfterRetries() {
        serve(path(), status(502));

        RepoClient.Fetch fetch = client().fetch(ref);

        assertFalse(fetch.found());
        assertTrue(fetch.failureReport().contains("HTTP 502 (5 attempts)"), fetch.failureReport());
        assertEquals(5, requests(path()));
    }

    @Test
    void fetch_notFound_isNotRetried() {
        RepoClient.Fetch fetch = client().fetch(ref);

        assertFalse(fetch.found());
        assertTrue(fetch.failureReport().contains("not found"), fetch.failureReport());
        assertEquals(1, requests(path()));
    }

    @Test
    void fetch_forbidden_isNotRetried() {
        serve(path(), status(403));

        RepoClient.Fetch fetch = client().fetch(ref);

        assertFalse(fetch.found());
        assertTrue(fetch.failureReport().contains("HTTP 403"), fetch.failureReport());
        assertEquals(1, requests(path()));
    }

    @Test
    void fetch_noChecksumPublished_isAccepted() throws Exception {
        serve(path(), ok(CONTENT));

        RepoClient.Fetch fetch = client().fetch(ref);

        assertTrue(fetch.found(), fetch.failureReport());
        assertEquals(1, requests(path() + ".md5"));
    }

    @Test
    void fetch_onlyMd5Published_isVerifiedWithMd5() throws Exception {
        serve(path(), ok(CONTENT));
        serve(path() + ".md5", ok(hex("MD5", CONTENT)));

        assertTrue(client().fetch(ref).found());

        serve(pathOf("lib2"), ok(CONTENT));
        serve(pathOf("lib2") + ".md5", ok(hex("MD5", "other".getBytes(StandardCharsets.UTF_8))));
        RepoClient.Fetch fetch = client().fetch(new ArtifactRef(group, "lib2", "1.0", null, "jar"));
        assertFalse(fetch.found());
        assertTrue(fetch.failureReport().contains("MD5 checksum mismatch"), fetch.failureReport());
    }

    @Test
    void fetch_checksumServerError_isRetried() throws Exception {
        serve(path(), ok(CONTENT));
        serve(path() + ".sha1", status(500), ok(hex("SHA-1", CONTENT)));

        RepoClient.Fetch fetch = client().fetch(ref);

        assertTrue(fetch.found(), fetch.failureReport());
        assertEquals(2, requests(path() + ".sha1"));
    }

    @Test
    void fetch_unknownHost_isNotRetried() {
        RepoClient client = new RepoClient(JkRepo.of("http://unknown-host.invalid/repo/").toSet(), cacheDir);
        client.retryDelay = Duration.ofSeconds(30);  // the test would time out if it retried

        RepoClient.Fetch fetch = client.fetch(ref);

        assertFalse(fetch.found());
        assertTrue(fetch.failureReport().contains("unknown host"), fetch.failureReport());
    }

    @Test
    void offline_cachedRelease_isFoundWithoutRequest() throws Exception {
        Path cached = cacheDir.resolve(ref.path());
        Files.createDirectories(cached.getParent());
        Files.write(cached, CONTENT);

        assertEquals(cached, offlineClient().fetch(ref).file());
        assertEquals(0, totalRequests());
    }

    @Test
    void offline_fileNotInCache_failsWithoutRequest() {
        serve(path(), ok(CONTENT));

        RepoClient.Fetch fetch = offlineClient().fetch(ref);

        assertFalse(fetch.found());
        assertTrue(fetch.failureReport().contains("not in cache, and offline mode is on (jeka.dep.offline=true)"),
                fetch.failureReport());
        assertEquals(0, totalRequests());
    }

    @Test
    void offline_cachedSnapshot_isUsedWithoutRefresh() throws Exception {
        ArtifactRef snapshotRef = new ArtifactRef(group, "lib", "1.0-SNAPSHOT", null, "jar");
        Path cached = cacheDir.resolve(snapshotRef.path());
        Files.createDirectories(cached.getParent());
        Files.write(cached, CONTENT);
        serve("/repo/" + snapshotRef.path(), ok("newer".getBytes(StandardCharsets.UTF_8)));

        RepoClient.Fetch fetch = offlineClient().fetch(snapshotRef);

        assertEquals(cached, fetch.file());
        assertArrayEquals(CONTENT, Files.readAllBytes(cached));
        assertEquals(0, totalRequests());
    }

    @Test
    void offline_listVersions_usesListSavedWhenOnline() {
        String metadataPath = "/repo/" + group.replace('.', '/') + "/lib/maven-metadata.xml";
        serve(metadataPath, ok(metadata("1.0", "1.1")));
        assertEquals(Set.of("1.0", "1.1"), client().listVersions(group, "lib"));

        serve(metadataPath, ok(metadata("1.0", "1.1", "1.2")));
        assertEquals(Set.of("1.0", "1.1"), offlineClient().listVersions(group, "lib"));
        assertEquals(1, requests(metadataPath));
    }

    @Test
    void isOffline_readsProperty() {
        String previous = System.getProperty(DependencyResolver.OFFLINE_PROPERTY);
        try {
            System.clearProperty(DependencyResolver.OFFLINE_PROPERTY);
            assertFalse(DependencyResolver.isOffline());
            System.setProperty(DependencyResolver.OFFLINE_PROPERTY, "true");
            assertTrue(DependencyResolver.isOffline());
            System.setProperty(DependencyResolver.OFFLINE_PROPERTY, "false");
            assertFalse(DependencyResolver.isOffline());
            System.setProperty(DependencyResolver.OFFLINE_PROPERTY, "yes");
            assertThrows(IllegalArgumentException.class, DependencyResolver::isOffline);
        } finally {
            if (previous == null) {
                System.clearProperty(DependencyResolver.OFFLINE_PROPERTY);
            } else {
                System.setProperty(DependencyResolver.OFFLINE_PROPERTY, previous);
            }
        }
    }

    // ---- Update policy

    private static final String TIMESTAMP_1 = "20261129.101010-1";

    private static final String TIMESTAMP_2 = "20261130.090000-2";

    private final ArtifactRef snapshot = new ArtifactRef(group, "lib", "1.0-SNAPSHOT", null, "jar");

    @Test
    void snapshot_daily_notCheckedAgainTheSameDay() throws Exception {
        publishSnapshot(TIMESTAMP_1, CONTENT);
        assertTrue(client(UpdatePolicy.DEFAULT).fetch(snapshot).found());

        RepoClient.forgetJvmChecks();  // A new build
        RepoClient.Fetch fetch = client(UpdatePolicy.DEFAULT).fetch(snapshot);

        assertArrayEquals(CONTENT, Files.readAllBytes(fetch.file()));
        assertEquals(1, requests(snapshotMetadataPath()));
        assertEquals(1, requests(snapshotFilePath(TIMESTAMP_1)));
    }

    @Test
    void snapshot_daily_checkedTheNextDay_butNotDownloadedAgainIfUnchanged() throws Exception {
        publishSnapshot(TIMESTAMP_1, CONTENT);
        assertTrue(client(UpdatePolicy.DEFAULT).fetch(snapshot).found());

        RepoClient.forgetJvmChecks();
        RepoClient tomorrow = client(UpdatePolicy.DEFAULT);
        tomorrow.clock = () -> Instant.now().plus(Duration.ofDays(1));
        assertTrue(tomorrow.fetch(snapshot).found());

        assertEquals(2, requests(snapshotMetadataPath()));
        assertEquals(1, requests(snapshotFilePath(TIMESTAMP_1)));
    }

    @Test
    void snapshot_daily_downloadedAgainTheNextDayIfChanged() throws Exception {
        publishSnapshot(TIMESTAMP_1, CONTENT);
        assertTrue(client(UpdatePolicy.DEFAULT).fetch(snapshot).found());

        byte[] newContent = "new snapshot content".getBytes(StandardCharsets.UTF_8);
        publishSnapshot(TIMESTAMP_2, newContent);
        RepoClient.forgetJvmChecks();
        RepoClient tomorrow = client(UpdatePolicy.DEFAULT);
        tomorrow.clock = () -> Instant.now().plus(Duration.ofDays(1));
        RepoClient.Fetch fetch = tomorrow.fetch(snapshot);

        assertArrayEquals(newContent, Files.readAllBytes(fetch.file()));
        assertEquals(1, requests(snapshotFilePath(TIMESTAMP_2)));
    }

    @Test
    void snapshot_always_checkedAtEachBuild() throws Exception {
        UpdatePolicy always = UpdatePolicy.parse("always", "test");
        publishSnapshot(TIMESTAMP_1, CONTENT);
        assertTrue(client(always).fetch(snapshot).found());
        assertTrue(client(always).fetch(snapshot).found());  // Same build: not checked again
        assertEquals(1, requests(snapshotMetadataPath()));

        RepoClient.forgetJvmChecks();
        assertTrue(client(always).fetch(snapshot).found());

        assertEquals(2, requests(snapshotMetadataPath()));
        assertEquals(1, requests(snapshotFilePath(TIMESTAMP_1)));
    }

    @Test
    void snapshot_never_notCheckedOnceCached() throws Exception {
        UpdatePolicy never = UpdatePolicy.parse("never", "test");
        publishSnapshot(TIMESTAMP_1, CONTENT);
        assertTrue(client(never).fetch(snapshot).found());

        publishSnapshot(TIMESTAMP_2, "new".getBytes(StandardCharsets.UTF_8));
        RepoClient.forgetJvmChecks();
        RepoClient later = client(never);
        later.clock = () -> Instant.now().plus(Duration.ofDays(30));
        RepoClient.Fetch fetch = later.fetch(snapshot);

        assertArrayEquals(CONTENT, Files.readAllBytes(fetch.file()));
        assertEquals(1, requests(snapshotMetadataPath()));
    }

    @Test
    void versionList_daily_checkedAgainTheNextDayOnly() {
        String metadataPath = "/repo/" + group.replace('.', '/') + "/lib/maven-metadata.xml";
        serve(metadataPath, ok(metadata("1.0")));
        assertEquals(Set.of("1.0"), client(UpdatePolicy.DEFAULT).listVersions(group, "lib"));

        serve(metadataPath, ok(metadata("1.0", "1.1")));
        RepoClient.forgetJvmChecks();
        assertEquals(Set.of("1.0"), client(UpdatePolicy.DEFAULT).listVersions(group, "lib"));
        assertEquals(1, requests(metadataPath));

        RepoClient.forgetJvmChecks();
        RepoClient tomorrow = client(UpdatePolicy.DEFAULT);
        tomorrow.clock = () -> Instant.now().plus(Duration.ofDays(1));
        assertEquals(Set.of("1.0", "1.1"), tomorrow.listVersions(group, "lib"));
        assertEquals(2, requests(metadataPath));
    }

    private void publishSnapshot(String timestamp, byte[] content) {
        String[] items = timestamp.split("-");
        serve(snapshotMetadataPath(), ok("<metadata><versioning><snapshot><timestamp>" + items[0]
                + "</timestamp><buildNumber>" + items[1] + "</buildNumber></snapshot></versioning></metadata>"));
        serve(snapshotFilePath(timestamp), ok(content));
    }

    private String snapshotMetadataPath() {
        return "/repo/" + snapshot.versionDirPath() + "/maven-metadata.xml";
    }

    private String snapshotFilePath(String timestamp) {
        return "/repo/" + snapshot.versionDirPath() + "/lib-1.0-" + timestamp + ".jar";
    }

    // Class path to run the main classes of the tests in another JVM
    private static String testClasspath() {
        return Stream.of(RepoClient.class, RepoClientFetchMain.class)
                .map(type -> {
                    try {
                        return Paths.get(type.getProtectionDomain().getCodeSource().getLocation().toURI())
                                .toString();
                    } catch (URISyntaxException e) {
                        throw new IllegalStateException(e);
                    }
                })
                .distinct()
                .collect(Collectors.joining(File.pathSeparator));
    }

    private static String javaExecutable() {
        return Paths.get(System.getProperty("java.home"), "bin", "java").toString();
    }

    private RepoClient client(UpdatePolicy updatePolicy) {
        RepoClient client = new RepoClient(JkRepo.of(repoUrl()).toSet(), cacheDir, false, updatePolicy);
        client.retryDelay = Duration.ofMillis(1);
        return client;
    }

    private RepoClient offlineClient() {
        return new RepoClient(JkRepo.of(repoUrl()).toSet(), cacheDir, true, UpdatePolicy.DEFAULT);
    }

    private int totalRequests() {
        return requestCounts.values().stream().mapToInt(AtomicInteger::get).sum();
    }

    private static String metadata(String... versions) {
        StringBuilder result = new StringBuilder("<metadata><versioning><versions>");
        for (String version : versions) {
            result.append("<version>").append(version).append("</version>");
        }
        return result.append("</versions></versioning></metadata>").toString();
    }

    private String repoUrl() {
        return "http://localhost:" + server.getAddress().getPort() + "/repo/";
    }

    private RepoClient client() {
        return client(UpdatePolicy.DEFAULT);
    }

    private String path() {
        return pathOf("lib");
    }

    private String pathOf(String artifactId) {
        return "/repo/" + group.replace('.', '/') + "/" + artifactId + "/1.0/" + artifactId + "-1.0.jar";
    }

    private void serve(String path, Response... served) {
        responses.put(path, new ArrayDeque<>(List.of(served)));
    }

    private int requests(String path) {
        AtomicInteger count = requestCounts.get(path);
        return count == null ? 0 : count.get();
    }

    private static Response ok(byte[] body) {
        return new Response(200, body);
    }

    private static Response ok(String body) {
        return ok(body.getBytes(StandardCharsets.UTF_8));
    }

    private static Response status(int status) {
        return new Response(status, new byte[0]);
    }

    private static String hex(String algorithm, byte[] content) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance(algorithm).digest(content));
    }


    // The first line printed by the program, after the notices of the JVM such as 'Picked up JAVA_TOOL_OPTIONS'
    private static String firstLineOfProgram(BufferedReader reader) throws IOException {
        String line = reader.readLine();
        while (line != null && line.startsWith("Picked up ")) {
            line = reader.readLine();
        }
        return line;
    }

}
