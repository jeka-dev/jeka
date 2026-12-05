/*
 * Copyright 2014-2025  the original author or authors.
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

package dev.jeka.core.api.depmanagement;

import com.sun.net.httpserver.HttpServer;
import dev.jeka.core.api.system.JkLog;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class JkRepoTest {

    private static final String METADATA = "<metadata><versioning><versions><version>1.0</version>"
            + "<version>2.0</version></versions></versioning></metadata>";

    private static final String AUTHORIZATION = "Basic "
            + Base64.getEncoder().encodeToString("user:pwd".getBytes(StandardCharsets.UTF_8));

    private HttpServer server;

    // Status answered to requests having the expected Authorization header, the others getting 401
    private final AtomicInteger status = new AtomicInteger(200);

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            boolean authorized = AUTHORIZATION.equals(exchange.getRequestHeaders().getFirst("Authorization"));
            int code = authorized ? status.get() : 401;
            byte[] body = code == 200 ? METADATA.getBytes(StandardCharsets.UTF_8) : new byte[0];
            exchange.sendResponseHeaders(code, body.length == 0 ? -1 : body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    @Test
    void findVersionsOf_repoWithCredentials_sendsThem() {
        List<String> versions = securedRepo().findVersionsOf("org.example:lib");

        assertEquals(List.of("2.0", "1.0"), versions);
    }

    @Test
    void findVersionsOf_errorOtherThanNotFound_warns() {
        status.set(429);
        String log = logOf(() -> assertTrue(securedRepo().findVersionsOf("org.example:lib").isEmpty()));
        assertTrue(log.contains("HTTP 429"), log);

        String unauthorizedLog = logOf(() -> assertTrue(JkRepo.of(repoUrl()).findVersionsOf("org.example:lib")
                .isEmpty()));
        assertTrue(unauthorizedLog.contains("HTTP 401"), unauthorizedLog);
    }

    @Test
    void findVersionsOf_moduleNotFound_doesNotWarn() {
        status.set(404);

        String log = logOf(() -> assertTrue(securedRepo().findVersionsOf("org.example:lib").isEmpty()));

        assertFalse(log.contains("HTTP"), log);
    }

    private JkRepo securedRepo() {
        return JkRepo.of(repoUrl()).setCredentials(JkRepo.JkRepoCredentials.of("user", "pwd"));
    }

    private String repoUrl() {
        return "http://localhost:" + server.getAddress().getPort() + "/repo";
    }

    private static String logOf(Runnable runnable) {
        ByteArrayOutputStream log = new ByteArrayOutputStream();
        // Run alone, the test JVM has the no-op decorator of JkLog, which logs nothing even when redirected
        JkLog.JkState.save();
        PrintStream systemOut = System.out;
        PrintStream systemErr = System.err;
        JkLog.setDecorator(JkLog.Style.INDENT);
        PrintStream initialOut = JkLog.getOutPrintStream();
        PrintStream initialErr = JkLog.getErrPrintStream();
        PrintStream stream = new PrintStream(log, true, StandardCharsets.UTF_8);
        JkLog.redirect(stream, stream);
        try {
            runnable.run();
        } finally {
            JkLog.redirect(initialOut, initialErr);
            JkLog.JkState.restore();
            System.setOut(systemOut);
            System.setErr(systemErr);
        }
        return log.toString(StandardCharsets.UTF_8);
    }

    @Test
    void findVersionsOf() throws Throwable {
        MavenCentralTestSupport.runOrSkipIfCentralDown(() -> {
            List<String> jekaVersions = JkRepo.ofMavenCentral().findVersionsOf("dev.jeka:jeka-core");
            assertFalse(jekaVersions.isEmpty());
        });
    }
}