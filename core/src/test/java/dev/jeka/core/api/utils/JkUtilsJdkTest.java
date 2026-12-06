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

package dev.jeka.core.api.utils;

import dev.jeka.core.api.system.JkLog;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;

class JkUtilsJdkTest {

    @Test
    @Disabled
    public void testGetJdk() {
        JkLog.setDecorator(JkLog.Style.INDENT);
        Path path = JkUtilsJdk.getJdk("graalvm", "22");
        Assertions.assertTrue(Files.exists(path.resolve("bin")));
        JkUtilsPath.deleteQuietly(path, false);
        JkUtilsJdk.getJdk("graalvm", "22");
        Assertions.assertTrue(Files.exists(path.resolve("bin")));
    }

    @Test
    void jdkDownloadUrlUnix_latestAvailable() {
        String url = JkUtilsJdk.jdkDownloadUrlUnix("temurin", "libc", "8", "mac", "x64");
        Assertions.assertTrue(url.endsWith("&architecture=x64&latest=available"), url);
    }

    @Test
    void parsePackageInfo_readsUrlAndChecksum() {
        String sha256 = "48067f2b7c958ed104a9d8a5749be7d25220b0a356b4d2d1bcfaab3e16ad0b14";
        String json = "{ \"result\":[ {\n \"filename\":\"jdk.tar.gz\",\n"
                + " \"direct_download_uri\":\"https://example.com/jdk.tar.gz\",\n"
                + " \"checksum_uri\":\"https://example.com/jdk.tar.gz.sha256.txt\",\n"
                + " \"checksum\":\"%s\",\n \"checksum_type\":\"%s\"\n } ], \"message\":\"\" }";

        JkUtilsJdk.JdkPackage jdkPackage = JkUtilsJdk.parsePackageInfo(String.format(json, sha256.toUpperCase(), "sha256"));
        Assertions.assertEquals("https://example.com/jdk.tar.gz", jdkPackage.url);
        Assertions.assertEquals(sha256, jdkPackage.checksum);
        Assertions.assertEquals("sha256", jdkPackage.checksumType);

        String sha1 = "e2a189572aabab4b1f88a50d4b4060c92c865ec7";
        Assertions.assertEquals(sha1, JkUtilsJdk.parsePackageInfo(String.format(json, sha1, "sha1")).checksum);

        // No checksum, a checksum that doesn't fit its type, an unknown type, or a url that is not https
        Assertions.assertNull(JkUtilsJdk.parsePackageInfo(String.format(json, "", "sha256")));
        Assertions.assertNull(JkUtilsJdk.parsePackageInfo(String.format(json, "", "")));
        Assertions.assertNull(JkUtilsJdk.parsePackageInfo(String.format(json, sha1, "sha256")));
        Assertions.assertNull(JkUtilsJdk.parsePackageInfo(String.format(json, sha256, "md5")));
        Assertions.assertNull(JkUtilsJdk.parsePackageInfo(
                String.format(json, sha256, "sha256").replace("https://example.com/jdk.tar.gz\"", "http://example.com/jdk\"")));
        Assertions.assertNull(JkUtilsJdk.parsePackageInfo("{\"result\":[],\"message\":\"\"}"));
    }

    @Test
    void parsePackageInfo_readsChecksumFileOfTheVendor() {
        String sha256 = "b048069aaa3a99b84f5b957b162cc181a32a4330cbc35402766363c5be76ae48";
        String json = "{ \"result\":[ {\n"
                + " \"direct_download_uri\":\"https://github.com/graalvm/jdk.tar.gz\",\n"
                + " \"checksum_uri\":\"%s\",\n"
                + " \"checksum\":\"\",\n \"checksum_type\":\"sha256\"\n } ], \"message\":\"\" }";
        java.util.List<String> read = new java.util.ArrayList<>();
        java.util.function.UnaryOperator<String> reader = uri -> {
            read.add(uri);
            return sha256.toUpperCase() + "  jdk.tar.gz\n";
        };

        JkUtilsJdk.JdkPackage jdkPackage = JkUtilsJdk.parsePackageInfo(
                String.format(json, "https://github.com/graalvm/jdk.tar.gz.sha256"), reader);
        Assertions.assertEquals(sha256, jdkPackage.checksum);
        Assertions.assertEquals(java.util.List.of("https://github.com/graalvm/jdk.tar.gz.sha256"), read);

        // Not read from another host, nor over http
        read.clear();
        Assertions.assertNull(JkUtilsJdk.parsePackageInfo(
                String.format(json, "https://evil.example/jdk.tar.gz.sha256"), reader));
        Assertions.assertNull(JkUtilsJdk.parsePackageInfo(
                String.format(json, "http://github.com/graalvm/jdk.tar.gz.sha256"), reader));
        Assertions.assertTrue(read.isEmpty());

        // A file that does not hold a checksum
        Assertions.assertNull(JkUtilsJdk.parsePackageInfo(
                String.format(json, "https://github.com/graalvm/jdk.tar.gz.sha256"), uri -> "<html>Not found</html>"));
        Assertions.assertNull(JkUtilsJdk.parsePackageInfo(
                String.format(json, "https://github.com/graalvm/jdk.tar.gz.sha256"), uri -> null));
    }

    @Test
    void assertChecksum_mismatch_failsAndDeletesTheFile() throws Exception {
        String sha256OfHello = "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824";
        Path file = Files.createTempFile("jk-jdk-checksum", ".bin");
        Files.writeString(file, "hello");
        JkUtilsJdk.assertChecksum(file, new JkUtilsJdk.JdkPackage("https://example.com/jdk", sha256OfHello, "sha256"),
                "https://example.com/jdk");
        Assertions.assertTrue(Files.exists(file));

        JkUtilsJdk.JdkPackage other = new JkUtilsJdk.JdkPackage("https://example.com/jdk",
                "0".repeat(40), "sha1");
        IllegalStateException e = Assertions.assertThrows(IllegalStateException.class,
                () -> JkUtilsJdk.assertChecksum(file, other, "https://example.com/jdk"));
        Assertions.assertTrue(e.getMessage().contains("Checksum mismatch"), e.getMessage());
        Assertions.assertFalse(Files.exists(file));
    }

    @Test
    void findPackage_asksThePackageThenItsInfo() throws Exception {
        String sha256 = "48067f2b7c958ed104a9d8a5749be7d25220b0a356b4d2d1bcfaab3e16ad0b14";
        AtomicReference<String> packages = new AtomicReference<>(
                "{\"result\":[{\"id\":\"a41b74af86b4\",\"archive_type\":\"tar.gz\"}],\"message\":\"\"}");
        AtomicReference<String> info = new AtomicReference<>("{\"result\":[{"
                + "\"direct_download_uri\":\"https://example.com/jdk.tar.gz\","
                + "\"checksum\":\"" + sha256 + "\",\"checksum_type\":\"sha256\"}]}");
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/packages", exchange -> respond(exchange, 200, packages.get()));
        server.createContext("/ids/a41b74af86b4", exchange -> respond(exchange, 200, info.get()));
        server.createContext("/ids/", exchange -> respond(exchange, 404, "{}"));
        server.createContext("/failing", exchange -> respond(exchange, 500, "{}"));
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            String packagesUrl = base + "/packages?distro=temurin";
            String infoEndpoint = base + "/ids/";

            JkUtilsJdk.JdkPackage jdkPackage = JkUtilsJdk.findPackage(packagesUrl, infoEndpoint);
            Assertions.assertEquals("https://example.com/jdk.tar.gz", jdkPackage.url);
            Assertions.assertEquals(sha256, jdkPackage.checksum);
            Assertions.assertEquals("sha256", jdkPackage.checksumType);

            // The package has no checksum
            info.set("{\"result\":[{\"direct_download_uri\":\"https://example.com/jdk.tar.gz\","
                    + "\"checksum\":\"\",\"checksum_type\":\"\"}]}");
            Assertions.assertNull(JkUtilsJdk.findPackage(packagesUrl, infoEndpoint));

            // The info of the package is not found
            packages.set("{\"result\":[{\"id\":\"0123456789ab\"}]}");
            Assertions.assertNull(JkUtilsJdk.findPackage(packagesUrl, infoEndpoint));

            // No package, an id that is not one, an error, or a server that is not reachable
            packages.set("{\"result\":[],\"message\":\"0 package(s) found\"}");
            Assertions.assertNull(JkUtilsJdk.findPackage(packagesUrl, infoEndpoint));
            packages.set("{\"result\":[{\"id\":\"../other\"}]}");
            Assertions.assertNull(JkUtilsJdk.findPackage(packagesUrl, infoEndpoint));
            Assertions.assertNull(JkUtilsJdk.findPackage(base + "/failing", infoEndpoint));
        } finally {
            server.stop(0);
        }
        Assertions.assertNull(JkUtilsJdk.findPackage("http://127.0.0.1:9/packages", "http://127.0.0.1:9/ids/"));
    }

    private static void respond(com.sun.net.httpserver.HttpExchange exchange, int status, String body)
            throws java.io.IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
