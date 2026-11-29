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

import com.sun.net.httpserver.HttpServer;
import dev.jeka.core.api.depmanagement.JkRepo;
import dev.jeka.core.api.file.JkPathTree;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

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

    private record Response(int status, byte[] body) {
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
            exchange.sendResponseHeaders(response.status(), response.body().length == 0 ? -1
                    : response.body().length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(response.body());
            }
        });
        server.start();
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
        JkPathTree.of(cacheDir).createIfNotExist().deleteRoot();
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
        assertTrue(fetch.failureReport().contains("3 attempts"), fetch.failureReport());
        assertEquals(3, requests(path()));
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
    void fetch_persistentServerError_failsAfterRetries() {
        serve(path(), status(502));

        RepoClient.Fetch fetch = client().fetch(ref);

        assertFalse(fetch.found());
        assertTrue(fetch.failureReport().contains("HTTP 502 (3 attempts)"), fetch.failureReport());
        assertEquals(3, requests(path()));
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

    private RepoClient client() {
        String url = "http://localhost:" + server.getAddress().getPort() + "/repo/";
        RepoClient client = new RepoClient(JkRepo.of(url).toSet(), cacheDir);
        client.retryDelay = Duration.ofMillis(1);
        return client;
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

}
