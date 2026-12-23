package e2e;

import com.sun.net.httpserver.HttpServer;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.api.system.JkProcResult;
import dev.jeka.core.api.system.JkProcess;
import dev.jeka.core.internal.utils.SystemUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

class ShellDistribRepoTest {

    private final JekaCmdLineExecutor executor = new JekaCmdLineExecutor();

    @Test
    void distribRepo_set_usedToDownloadDistrib() throws Exception {

        // The PowerShell script does not print the download URL
        Assumptions.assumeFalse(SystemUtils.IS_WINDOWS);
        Path baseDir = Files.createTempDirectory("jk-shell-distrib-repo");

        // Nothing listens on port 9: the download fails, after the URL is printed
        Files.writeString(baseDir.resolve("jeka.properties"),
                "jeka.version=0.0.1-distrib-repo-test\njeka.distrib.repo=http://127.0.0.1:9/my-repo\n");

        // The executor sets the distrib location, which prevents any download
        JkProcResult result = executor.prepareJeka(false, baseDir, "--version")
                .addEnv("jeka.distrib.location", "")
                .setFailOnError(false)
                .setCollectStderr(true)
                .setCollectStdout(true)
                .exec();

        String output = result.getStdoutAsString() + result.getStderrAsString();
        Assertions.assertNotEquals(0, result.getExitCode());
        Assertions.assertTrue(output.contains("http://127.0.0.1:9/my-repo/dev/jeka/jeka-core/"), output);
        JkPathTree.of(baseDir).deleteRoot();
    }

    @Test
    void distribRepo_spacesAroundSeparator_readAsJekaDoes() throws Exception {

        // The PowerShell script does not print the download URL
        Assumptions.assumeFalse(SystemUtils.IS_WINDOWS);
        Path baseDir = Files.createTempDirectory("jk-shell-distrib-repo-spaces");

        // Nothing listens on port 9: the download fails, after the URL is printed
        Files.writeString(baseDir.resolve("jeka.properties"),
                "jeka.version = 0.0.1-distrib-repo-test\n  jeka.distrib.repo = http://127.0.0.1:9/my-repo\n");

        JkProcResult result = executor.prepareJeka(false, baseDir, "--version")
                .addEnv("jeka.distrib.location", "")
                .setFailOnError(false)
                .setCollectStderr(true)
                .setCollectStdout(true)
                .exec();

        String output = result.getStdoutAsString() + result.getStderrAsString();
        Assertions.assertNotEquals(0, result.getExitCode());
        Assertions.assertTrue(output.contains("http://127.0.0.1:9/my-repo/dev/jeka/jeka-core/0.0.1-distrib-repo-test/"),
                output);
        JkPathTree.of(baseDir).deleteRoot();
    }

    @Test
    void distribDownload_throttled_isRetried() throws Exception {

        // Not run with jeka.ps1: download_throttledWithPowerShell_isRetried covers its retries
        Assumptions.assumeFalse(SystemUtils.IS_WINDOWS);
        Path baseDir = Files.createTempDirectory("jk-shell-distrib-retry");
        String version = "0.0.1-retry-test-" + System.nanoTime();
        Path distribCacheDir = JkLocator.getCacheDir().resolve("distributions").resolve(version);

        // A distribution holding the JeKa jar under test
        Path coreJar = executor.getJekaShellPath().resolveSibling("dev.jeka.jeka-core.jar");
        ByteArrayOutputStream zip = new ByteArrayOutputStream();
        try (ZipOutputStream zipOut = new ZipOutputStream(zip)) {
            zipOut.putNextEntry(new ZipEntry("bin/dev.jeka.jeka-core.jar"));
            zipOut.write(Files.readAllBytes(coreJar));
            zipOut.closeEntry();
        }
        byte[] zipBytes = zip.toByteArray();

        // Answers 429 to the first request, as Maven Central does when it throttles
        AtomicInteger requestCount = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/my-repo/", exchange -> {
            if (requestCount.incrementAndGet() == 1) {
                exchange.sendResponseHeaders(429, -1);
            } else {
                exchange.sendResponseHeaders(200, zipBytes.length);
                exchange.getResponseBody().write(zipBytes);
            }
            exchange.close();
        });
        server.start();
        try {
            Files.writeString(baseDir.resolve("jeka.properties"), "jeka.version=" + version + "\n"
                    + "jeka.distrib.repo=http://127.0.0.1:" + server.getAddress().getPort() + "/my-repo\n");

            JkProcResult result = executor.prepareJeka(false, baseDir, "--version")
                    .addEnv("jeka.distrib.location", "")
                    .setFailOnError(false)
                    .setCollectStderr(true)
                    .setCollectStdout(true)
                    .exec();

            String output = result.getStdoutAsString() + result.getStderrAsString();
            Assertions.assertEquals(0, result.getExitCode(), output);
            Assertions.assertEquals(2, requestCount.get(), output);
        } finally {
            server.stop(0);
            JkPathTree.of(distribCacheDir).deleteRootIfExists();
            JkPathTree.of(baseDir).deleteRoot();
        }
    }

    @Test
    void distribDownload_snapshotWithTimestampedFiles_downloadsFileOfMetadata() throws Exception {
        String metadata = "<metadata>\n  <versioning>\n    <snapshot>\n      <timestamp>20261222.093000</timestamp>\n"
                + "      <buildNumber>7</buildNumber>\n    </snapshot>\n  </versioning>\n</metadata>\n";
        assertSnapshotFileDownloaded(metadata, "-20261222.093000-7");
    }

    @Test
    void distribDownload_snapshotWithoutMetadata_downloadsSnapshotFile() throws Exception {
        assertSnapshotFileDownloaded(null, "-SNAPSHOT");
    }

    // The server only holds the distribution under the expected file name
    private void assertSnapshotFileDownloaded(String metadata, String expectedSuffix) throws Exception {
        Path baseDir = Files.createTempDirectory("jk-shell-distrib-snapshot");
        String baseVersion = "0.0.1-snapshot-test-" + System.nanoTime();
        String version = baseVersion + "-SNAPSHOT";
        Path distribCacheDir = JkLocator.getCacheDir().resolve("distributions").resolve(version);

        // A distribution holding the JeKa jar under test
        Path coreJar = executor.getJekaShellPath().resolveSibling("dev.jeka.jeka-core.jar");
        ByteArrayOutputStream zip = new ByteArrayOutputStream();
        try (ZipOutputStream zipOut = new ZipOutputStream(zip)) {
            zipOut.putNextEntry(new ZipEntry("bin/dev.jeka.jeka-core.jar"));
            zipOut.write(Files.readAllBytes(coreJar));
            zipOut.closeEntry();
        }
        String dir = "/my-repo/dev/jeka/jeka-core/" + version + "/";
        String distribPath = dir + "jeka-core-" + baseVersion + expectedSuffix + "-distrib.zip";
        List<String> credentials = Collections.synchronizedList(new ArrayList<>());
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/my-repo/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            credentials.add(exchange.getRequestHeaders().getFirst("Authorization"));
            byte[] body = path.equals(distribPath) ? zip.toByteArray()
                    : metadata != null && path.equals(dir + "maven-metadata.xml") ? metadata.getBytes() : null;
            exchange.sendResponseHeaders(body == null ? 404 : 200, body == null ? -1 : body.length);
            if (body != null) {
                exchange.getResponseBody().write(body);
            }
            exchange.close();
        });
        server.start();
        try {
            Files.writeString(baseDir.resolve("jeka.properties"), "jeka.version=" + version + "\n"
                    + "jeka.distrib.repo=http://127.0.0.1:" + server.getAddress().getPort() + "/my-repo\n"
                    + "jeka.repos.download.username=me\njeka.repos.download.password=secret\n");

            JkProcResult result = executor.prepareJeka(false, baseDir, "--version")
                    .addEnv("jeka.distrib.location", "")
                    .setFailOnError(false)
                    .setCollectStderr(true)
                    .setCollectStdout(true)
                    .exec();

            String output = result.getStdoutAsString() + result.getStderrAsString();
            Assertions.assertEquals(0, result.getExitCode(), output);
            String basic = "Basic " + Base64.getEncoder().encodeToString("me:secret".getBytes());
            Assertions.assertEquals(List.of(basic, basic), credentials);
        } finally {
            server.stop(0);
            JkPathTree.of(distribCacheDir).deleteRootIfExists();
            JkPathTree.of(baseDir).deleteRoot();
        }
    }

    @Test
    void distribDownload_scriptStoredWritableByAll_unpackedWithoutGroupOrOthersWrite() throws Exception {

        // Unix modes don't apply to jeka.ps1
        Assumptions.assumeFalse(SystemUtils.IS_WINDOWS);
        Path baseDir = Files.createTempDirectory("jk-shell-distrib-modes");
        String version = "0.0.1-modes-test-" + System.nanoTime();
        Path distribCacheDir = JkLocator.getCacheDir().resolve("distributions").resolve(version);

        // A distribution holding the JeKa jar under test, and a script stored with mode 'rwxrwxrwx'
        Path coreJar = executor.getJekaShellPath().resolveSibling("dev.jeka.jeka-core.jar");
        Path zipFile = baseDir.resolve("distrib.zip");
        try (FileSystem zipFs = FileSystems.newFileSystem(zipFile,
                Map.of("create", "true", "enablePosixFileAttributes", "true"))) {
            Path zipBin = Files.createDirectories(zipFs.getPath("bin"));
            Files.copy(coreJar, zipBin.resolve("dev.jeka.jeka-core.jar"));
            Path script = Files.writeString(zipBin.resolve("jeka"), "#!/bin/bash\n");
            Files.setPosixFilePermissions(script, PosixFilePermissions.fromString("rwxrwxrwx"));
        }
        byte[] zipBytes = Files.readAllBytes(zipFile);

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/my-repo/", exchange -> {
            exchange.sendResponseHeaders(200, zipBytes.length);
            exchange.getResponseBody().write(zipBytes);
            exchange.close();
        });
        server.start();
        try {
            Files.writeString(baseDir.resolve("jeka.properties"), "jeka.version=" + version + "\n"
                    + "jeka.distrib.repo=http://127.0.0.1:" + server.getAddress().getPort() + "/my-repo\n");

            JkProcResult result = executor.prepareJeka(false, baseDir, "--version")
                    .addEnv("jeka.distrib.location", "")
                    .setFailOnError(false)
                    .setCollectStderr(true)
                    .setCollectStdout(true)
                    .exec();

            String output = result.getStdoutAsString() + result.getStderrAsString();
            Assertions.assertEquals(0, result.getExitCode(), output);
            Assertions.assertEquals("rwxr-xr-x", PosixFilePermissions.toString(
                    Files.getPosixFilePermissions(distribCacheDir.resolve("bin/jeka"))));
            try (Stream<Path> paths = Files.walk(distribCacheDir)) {
                for (Path path : paths.toList()) {
                    Set<PosixFilePermission> perms = Files.getPosixFilePermissions(path);
                    Assertions.assertFalse(perms.contains(PosixFilePermission.GROUP_WRITE), path.toString());
                    Assertions.assertFalse(perms.contains(PosixFilePermission.OTHERS_WRITE), path.toString());
                }
            }
        } finally {
            server.stop(0);
            JkPathTree.of(distribCacheDir).deleteRootIfExists();
            JkPathTree.of(baseDir).deleteRoot();
        }
    }

    @Test
    void distribDownload_longCredentials_sentWhole() throws Exception {

        // The PowerShell script encodes the credentials with .NET
        Assumptions.assumeFalse(SystemUtils.IS_WINDOWS);
        Path baseDir = Files.createTempDirectory("jk-shell-distrib-credentials");
        String version = "0.0.1-credentials-test-" + System.nanoTime();
        Path distribCacheDir = JkLocator.getCacheDir().resolve("distributions").resolve(version);

        // A distribution holding the JeKa jar under test
        Path coreJar = executor.getJekaShellPath().resolveSibling("dev.jeka.jeka-core.jar");
        ByteArrayOutputStream zip = new ByteArrayOutputStream();
        try (ZipOutputStream zipOut = new ZipOutputStream(zip)) {
            zipOut.putNextEntry(new ZipEntry("bin/dev.jeka.jeka-core.jar"));
            zipOut.write(Files.readAllBytes(coreJar));
            zipOut.closeEntry();
        }
        byte[] zipBytes = zip.toByteArray();

        // Longer than 57 bytes: GNU base64 would wrap its encoding
        String username = "a-rather-long-user-name@example.com";
        String password = "a-long-access-token-0123456789abcdef0123456789abcdef";
        String expectedHeader = "Basic " + Base64.getEncoder().encodeToString(
                (username + ":" + password).getBytes(StandardCharsets.UTF_8));
        List<String> receivedHeaders = new ArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/my-repo/", exchange -> {
            String header = exchange.getRequestHeaders().getFirst("Authorization");
            receivedHeaders.add(header);
            if (!expectedHeader.equals(header)) {
                exchange.sendResponseHeaders(401, -1);
            } else {
                exchange.sendResponseHeaders(200, zipBytes.length);
                exchange.getResponseBody().write(zipBytes);
            }
            exchange.close();
        });
        server.start();
        try {
            Files.writeString(baseDir.resolve("jeka.properties"), "jeka.version=" + version + "\n"
                    + "jeka.distrib.repo=http://127.0.0.1:" + server.getAddress().getPort() + "/my-repo\n"
                    + "jeka.repos.download.username=" + username + "\n"
                    + "jeka.repos.download.password=" + password + "\n");

            JkProcResult result = executor.prepareJeka(false, baseDir, "--version")
                    .addEnv("jeka.distrib.location", "")
                    .setFailOnError(false)
                    .setCollectStderr(true)
                    .setCollectStdout(true)
                    .exec();

            String output = result.getStdoutAsString() + result.getStderrAsString();
            Assertions.assertEquals(List.of(expectedHeader), receivedHeaders, output);
            Assertions.assertEquals(0, result.getExitCode(), output);
        } finally {
            server.stop(0);
            JkPathTree.of(distribCacheDir).deleteRootIfExists();
            JkPathTree.of(baseDir).deleteRoot();
        }
    }

    @Test
    void distribDownload_namedRepoWithReferencedCredentials_resolved() throws Exception {

        // Not implemented the same way in jeka.ps1, which is not run here
        Assumptions.assumeFalse(SystemUtils.IS_WINDOWS);
        Path baseDir = Files.createTempDirectory("jk-shell-distrib-named-repo");
        String version = "0.0.1-named-repo-test-" + System.nanoTime();
        Path distribCacheDir = JkLocator.getCacheDir().resolve("distributions").resolve(version);

        // A distribution holding the JeKa jar under test
        Path coreJar = executor.getJekaShellPath().resolveSibling("dev.jeka.jeka-core.jar");
        ByteArrayOutputStream zip = new ByteArrayOutputStream();
        try (ZipOutputStream zipOut = new ZipOutputStream(zip)) {
            zipOut.putNextEntry(new ZipEntry("bin/dev.jeka.jeka-core.jar"));
            zipOut.write(Files.readAllBytes(coreJar));
            zipOut.closeEntry();
        }
        byte[] zipBytes = zip.toByteArray();

        // Credentials given by environment variables, as 'setup: importMavenSettings' writes them
        String expectedHeader = "Basic " + Base64.getEncoder().encodeToString(
                "user:pass".getBytes(StandardCharsets.UTF_8));
        List<String> receivedHeaders = new ArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/my-repo/", exchange -> {
            String header = exchange.getRequestHeaders().getFirst("Authorization");
            receivedHeaders.add(header);
            if (!expectedHeader.equals(header)) {
                exchange.sendResponseHeaders(401, -1);
            } else {
                exchange.sendResponseHeaders(200, zipBytes.length);
                exchange.getResponseBody().write(zipBytes);
            }
            exchange.close();
        });
        server.start();
        try {
            Files.writeString(baseDir.resolve("jeka.properties"), "jeka.version=" + version + "\n"
                    + "jeka.repos.company=http://127.0.0.1:" + server.getAddress().getPort() + "/my-repo\n"
                    + "jeka.repos.company.username=${JK_TEST_COMPANY_USERNAME}\n"
                    + "jeka.repos.company.password=${JK_TEST_COMPANY_PASSWORD}\n"
                    + "jeka.repos.download=company, mavenCentral\n");

            JkProcResult result = executor.prepareJeka(false, baseDir, "--version")
                    .addEnv("jeka.distrib.location", "")
                    .addEnv("JK_TEST_COMPANY_USERNAME", "user")
                    .addEnv("JK_TEST_COMPANY_PASSWORD", "pass")
                    .setFailOnError(false)
                    .setCollectStderr(true)
                    .setCollectStdout(true)
                    .exec();

            String output = result.getStdoutAsString() + result.getStderrAsString();
            Assertions.assertEquals(List.of(expectedHeader), receivedHeaders, output);
            Assertions.assertEquals(0, result.getExitCode(), output);
        } finally {
            server.stop(0);
            JkPathTree.of(distribCacheDir).deleteRootIfExists();
            JkPathTree.of(baseDir).deleteRoot();
        }
    }

    @Test
    void distribDownload_sha256Set_usedOnlyIfItMatches() throws Exception {

        // Not run with jeka.ps1
        Assumptions.assumeFalse(SystemUtils.IS_WINDOWS);
        Path baseDir = Files.createTempDirectory("jk-shell-distrib-sha256");
        String version = "0.0.1-sha256-test-" + System.nanoTime();
        Path distribCacheDir = JkLocator.getCacheDir().resolve("distributions").resolve(version);

        // A distribution holding the JeKa jar under test
        Path coreJar = executor.getJekaShellPath().resolveSibling("dev.jeka.jeka-core.jar");
        ByteArrayOutputStream zip = new ByteArrayOutputStream();
        try (ZipOutputStream zipOut = new ZipOutputStream(zip)) {
            zipOut.putNextEntry(new ZipEntry("bin/dev.jeka.jeka-core.jar"));
            zipOut.write(Files.readAllBytes(coreJar));
            zipOut.closeEntry();
        }
        byte[] zipBytes = zip.toByteArray();
        String sha256 = java.util.HexFormat.of().formatHex(
                java.security.MessageDigest.getInstance("SHA-256").digest(zipBytes));
        String otherSha256 = "0".repeat(64);

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/my-repo/", exchange -> {
            exchange.sendResponseHeaders(200, zipBytes.length);
            exchange.getResponseBody().write(zipBytes);
            exchange.close();
        });
        server.start();
        try {
            String props = "jeka.version=" + version + "\n"
                    + "jeka.distrib.repo=http://127.0.0.1:" + server.getAddress().getPort() + "/my-repo\n";

            // Another distribution than the pinned one: refused, and nothing is left in the cache
            Files.writeString(baseDir.resolve("jeka.properties"), props + "jeka.distrib.sha256=" + otherSha256 + "\n");
            JkProcResult result = executor.prepareJeka(false, baseDir, "--version")
                    .addEnv("jeka.distrib.location", "")
                    .setFailOnError(false)
                    .setCollectStderr(true)
                    .setCollectStdout(true)
                    .exec();
            String output = result.getStdoutAsString() + result.getStderrAsString();
            Assertions.assertNotEquals(0, result.getExitCode(), output);
            Assertions.assertTrue(output.contains("Checksum mismatch"), output);
            Assertions.assertTrue(output.contains(sha256), output);
            Assertions.assertFalse(Files.exists(distribCacheDir), output);

            // Not a SHA-256: refused before downloading
            Files.writeString(baseDir.resolve("jeka.properties"), props + "jeka.distrib.sha256=abc123\n");
            result = executor.prepareJeka(false, baseDir, "--version")
                    .addEnv("jeka.distrib.location", "")
                    .setFailOnError(false)
                    .setCollectStderr(true)
                    .setCollectStdout(true)
                    .exec();
            output = result.getStdoutAsString() + result.getStderrAsString();
            Assertions.assertNotEquals(0, result.getExitCode(), output);
            Assertions.assertTrue(output.contains("Invalid jeka.distrib.sha256"), output);
            Assertions.assertFalse(Files.exists(distribCacheDir), output);

            // The pinned distribution, in upper case: used
            Files.writeString(baseDir.resolve("jeka.properties"),
                    props + "jeka.distrib.sha256=" + sha256.toUpperCase() + "\n");
            result = executor.prepareJeka(false, baseDir, "--version")
                    .addEnv("jeka.distrib.location", "")
                    .setFailOnError(false)
                    .setCollectStderr(true)
                    .setCollectStdout(true)
                    .exec();
            output = result.getStdoutAsString() + result.getStderrAsString();
            Assertions.assertEquals(0, result.getExitCode(), output);
            Assertions.assertTrue(Files.exists(distribCacheDir.resolve("bin/dev.jeka.jeka-core.jar")), output);
        } finally {
            server.stop(0);
            JkPathTree.of(distribCacheDir).deleteRootIfExists();
            JkPathTree.of(baseDir).deleteRoot();
        }
    }

    @Test
    void download_throttledWithWgetOnly_isRetried() throws Exception {

        Assumptions.assumeFalse(SystemUtils.IS_WINDOWS);
        Path binDir = wgetOnlyBinDir();
        Path scriptFile = wgetOnlyDownloadScript(binDir);
        Path targetDir = Files.createTempDirectory("jk-shell-wget-target");
        byte[] zipBytes = helloZip();

        // Answers 429 to the first request, as Maven Central does when it throttles
        AtomicInteger requestCount = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/my-repo/", exchange -> {
            if (requestCount.incrementAndGet() == 1) {
                exchange.sendResponseHeaders(429, -1);
            } else {
                exchange.sendResponseHeaders(200, zipBytes.length);
                exchange.getResponseBody().write(zipBytes);
            }
            exchange.close();
        });
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/my-repo/distrib.zip";
            JkProcResult result = JkProcess.of("/bin/bash", scriptFile.toString(), url, targetDir.toString())
                    .addEnv("PATH", binDir.toString())
                    .setFailOnError(false)
                    .setCollectStderr(true)
                    .setCollectStdout(true)
                    .exec();

            String output = result.getStdoutAsString() + result.getStderrAsString();
            Assertions.assertEquals(0, result.getExitCode(), output);
            Assertions.assertEquals(2, requestCount.get(), output);
            Assertions.assertEquals("hello", Files.readString(targetDir.resolve("hello.txt")), output);
        } finally {
            server.stop(0);
            Files.deleteIfExists(scriptFile);
            JkPathTree.of(binDir).deleteRoot();
            JkPathTree.of(targetDir).deleteRoot();
        }
    }

    @Test
    void download_withCredentialsAndWgetOnly_sendsAuthorizationToRepoOnly() throws Exception {

        Assumptions.assumeFalse(SystemUtils.IS_WINDOWS);
        Path binDir = wgetOnlyBinDir();
        Path scriptFile = wgetOnlyDownloadScript(binDir);
        Path targetDir = Files.createTempDirectory("jk-shell-wget-target");
        byte[] zipBytes = helloZip();
        String authHeader = "Basic dXNlcjpwYXNz";

        // A private repository: answers 401 without the credentials. Redirects '/moved/' to another host.
        List<String> otherHostAuthHeaders = new ArrayList<>();
        HttpServer otherHost = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        otherHost.createContext("/", exchange -> {
            otherHostAuthHeaders.add(String.valueOf(exchange.getRequestHeaders().getFirst("Authorization")));
            exchange.sendResponseHeaders(200, zipBytes.length);
            exchange.getResponseBody().write(zipBytes);
            exchange.close();
        });
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/my-repo/", exchange -> {
            if (!authHeader.equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
                exchange.sendResponseHeaders(401, -1);
            } else if (exchange.getRequestURI().getPath().contains("/moved/")) {
                exchange.getResponseHeaders().add("Location",
                        "http://localhost:" + otherHost.getAddress().getPort() + "/distrib.zip");
                exchange.sendResponseHeaders(302, -1);
            } else {
                exchange.sendResponseHeaders(200, zipBytes.length);
                exchange.getResponseBody().write(zipBytes);
            }
            exchange.close();
        });
        server.start();
        otherHost.start();
        try {
            String repoUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/my-repo/";
            JkProcResult result = JkProcess.of("/bin/bash", scriptFile.toString(), repoUrl + "distrib.zip",
                            targetDir.toString(), authHeader)
                    .addEnv("PATH", binDir.toString())
                    .setFailOnError(false)
                    .setCollectStderr(true)
                    .setCollectStdout(true)
                    .exec();
            String output = result.getStdoutAsString() + result.getStderrAsString();
            Assertions.assertEquals(0, result.getExitCode(), output);
            Assertions.assertEquals("hello", Files.readString(targetDir.resolve("hello.txt")), output);

            // wget would send the credentials to the host of the redirection, curl doesn't
            result = JkProcess.of("/bin/bash", scriptFile.toString(), repoUrl + "moved/distrib.zip",
                            targetDir.toString(), authHeader)
                    .addEnv("PATH", binDir.toString())
                    .setFailOnError(false)
                    .setCollectStderr(true)
                    .setCollectStdout(true)
                    .exec();
            output = result.getStdoutAsString() + result.getStderrAsString();
            Assertions.assertEquals(List.of(), otherHostAuthHeaders.stream()
                    .filter(header -> !"null".equals(header)).toList(), output);
        } finally {
            server.stop(0);
            otherHost.stop(0);
            Files.deleteIfExists(scriptFile);
            JkPathTree.of(binDir).deleteRoot();
            JkPathTree.of(targetDir).deleteRoot();
        }
    }

    @Test
    void download_withCredentialsAndWgetOnly_followsRedirections() throws Exception {

        Assumptions.assumeFalse(SystemUtils.IS_WINDOWS);
        Path binDir = wgetOnlyBinDir();
        Path scriptFile = wgetOnlyDownloadScript(binDir);
        Path targetDir = Files.createTempDirectory("jk-shell-wget-target");
        byte[] zipBytes = helloZip();
        String authHeader = "Basic dXNlcjpwYXNz";

        // A storage service, on another host
        List<String> otherHostAuthHeaders = new ArrayList<>();
        HttpServer otherHost = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        otherHost.createContext("/", exchange -> {
            otherHostAuthHeaders.add(String.valueOf(exchange.getRequestHeaders().getFirst("Authorization")));
            exchange.sendResponseHeaders(200, zipBytes.length);
            exchange.getResponseBody().write(zipBytes);
            exchange.close();
        });

        // A private repository: answers 401 without the credentials. Redirects 'same/distrib.zip' to itself with a
        // relative location, '/moved/' to the other host, and '/loop/' to itself forever.
        AtomicInteger loopCount = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/my-repo/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            if (!authHeader.equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
                exchange.sendResponseHeaders(401, -1);
            } else if (path.endsWith("/same/distrib.zip")) {
                exchange.getResponseHeaders().add("Location", "../distrib.zip");
                exchange.sendResponseHeaders(302, -1);
            } else if (path.contains("/moved/")) {
                exchange.getResponseHeaders().add("Location",
                        "http://localhost:" + otherHost.getAddress().getPort() + "/distrib.zip");
                exchange.sendResponseHeaders(307, -1);
            } else if (path.contains("/loop/")) {
                loopCount.incrementAndGet();
                exchange.getResponseHeaders().add("Location", path);
                exchange.sendResponseHeaders(301, -1);
            } else {
                exchange.sendResponseHeaders(200, zipBytes.length);
                exchange.getResponseBody().write(zipBytes);
            }
            exchange.close();
        });
        server.start();
        otherHost.start();
        try {
            String repoUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/my-repo/";

            // Same origin: the credentials are sent again
            Path sameDir = targetDir.resolve("same");
            JkProcResult result = runWgetOnlyDownload(binDir, scriptFile, repoUrl + "same/distrib.zip", sameDir,
                    authHeader);
            String output = result.getStdoutAsString() + result.getStderrAsString();
            Assertions.assertEquals(0, result.getExitCode(), output);
            Assertions.assertEquals("hello", Files.readString(sameDir.resolve("hello.txt")), output);

            // Other host: followed, without the credentials, as curl does
            Path movedDir = targetDir.resolve("moved");
            result = runWgetOnlyDownload(binDir, scriptFile, repoUrl + "moved/distrib.zip", movedDir, authHeader);
            output = result.getStdoutAsString() + result.getStderrAsString();
            Assertions.assertEquals(0, result.getExitCode(), output);
            Assertions.assertEquals("hello", Files.readString(movedDir.resolve("hello.txt")), output);
            Assertions.assertEquals(List.of("null"), otherHostAuthHeaders, output);

            // Endless redirections: stops
            result = runWgetOnlyDownload(binDir, scriptFile, repoUrl + "loop/distrib.zip", targetDir.resolve("loop"),
                    authHeader);
            output = result.getStdoutAsString() + result.getStderrAsString();
            Assertions.assertNotEquals(0, result.getExitCode(), output);
            Assertions.assertTrue(loopCount.get() <= 11, output);
        } finally {
            server.stop(0);
            otherHost.stop(0);
            Files.deleteIfExists(scriptFile);
            JkPathTree.of(binDir).deleteRoot();
            JkPathTree.of(targetDir).deleteRoot();
        }
    }

    // BusyBox wget sends the credentials to the host of a redirection and can't stop at one: Java downloads instead
    @Test
    void download_withCredentialsAndBusyBoxWget_downloadsWithJava() throws Exception {

        Assumptions.assumeFalse(SystemUtils.IS_WINDOWS);
        Path binDir = busyBoxWgetBinDir();
        Path scriptFile = wgetOnlyDownloadScript(binDir);
        Path targetDir = Files.createTempDirectory("jk-shell-busybox-target");
        Path wgetCalls = wgetCalls(binDir);
        byte[] zipBytes = helloZip();
        String authHeader = "Basic dXNlcjpwYXNz";

        // A storage service, on another host
        List<String> otherHostAuthHeaders = new ArrayList<>();
        HttpServer otherHost = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        otherHost.createContext("/", exchange -> {
            otherHostAuthHeaders.add(String.valueOf(exchange.getRequestHeaders().getFirst("Authorization")));
            exchange.sendResponseHeaders(200, zipBytes.length);
            exchange.getResponseBody().write(zipBytes);
            exchange.close();
        });

        // A private repository: answers 401 without the credentials. Redirects 'same/distrib.zip' to itself with a
        // relative location, and '/moved/' to the other host.
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/my-repo/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            if (!authHeader.equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
                exchange.sendResponseHeaders(401, -1);
            } else if (path.endsWith("/same/distrib.zip")) {
                exchange.getResponseHeaders().add("Location", "../distrib.zip");
                exchange.sendResponseHeaders(302, -1);
            } else if (path.contains("/moved/")) {
                exchange.getResponseHeaders().add("Location",
                        "http://localhost:" + otherHost.getAddress().getPort() + "/distrib.zip");
                exchange.sendResponseHeaders(302, -1);
            } else {
                exchange.sendResponseHeaders(200, zipBytes.length);
                exchange.getResponseBody().write(zipBytes);
            }
            exchange.close();
        });
        server.start();
        otherHost.start();
        String javaCmd = Paths.get(System.getProperty("java.home"), "bin", "java").toString();
        try {
            String repoUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/my-repo/";

            // Same origin: the credentials are sent again
            Path sameDir = targetDir.resolve("same");
            JkProcResult result = runBusyBoxDownload(binDir, scriptFile, repoUrl + "same/distrib.zip", sameDir,
                    authHeader, javaCmd);
            String output = result.getStdoutAsString() + result.getStderrAsString();
            Assertions.assertEquals(0, result.getExitCode(), output);
            Assertions.assertEquals("hello", Files.readString(sameDir.resolve("hello.txt")), output);

            // Other host: followed, without the credentials
            Path movedDir = targetDir.resolve("moved");
            result = runBusyBoxDownload(binDir, scriptFile, repoUrl + "moved/distrib.zip", movedDir, authHeader,
                    javaCmd);
            output = result.getStdoutAsString() + result.getStderrAsString();
            Assertions.assertEquals(0, result.getExitCode(), output);
            Assertions.assertEquals("hello", Files.readString(movedDir.resolve("hello.txt")), output);
            Assertions.assertEquals(List.of("null"), otherHostAuthHeaders, output);

            // No java: fails, without sending the credentials elsewhere
            result = runBusyBoxDownload(binDir, scriptFile, repoUrl + "moved/distrib.zip", targetDir.resolve("none"),
                    authHeader, "");
            output = result.getStdoutAsString() + result.getStderrAsString();
            Assertions.assertNotEquals(0, result.getExitCode(), output);
            Assertions.assertTrue(output.contains("Install curl or GNU Wget"), output);
            Assertions.assertEquals(List.of("null"), otherHostAuthHeaders, output);

            // wget never downloaded with the credentials
            Assertions.assertFalse(Files.exists(wgetCalls), () -> wgetCalls + " exists");
        } finally {
            server.stop(0);
            otherHost.stop(0);
            Files.deleteIfExists(scriptFile);
            Files.deleteIfExists(wgetCalls);
            JkPathTree.of(binDir).deleteRoot();
            JkPathTree.of(targetDir).deleteRoot();
        }
    }

    // With BusyBox wget, Java downloads through the proxy of http_proxy, with the credentials of its url
    @Test
    void download_withCredentialsAndBusyBoxWget_usesProxy() throws Exception {

        Assumptions.assumeFalse(SystemUtils.IS_WINDOWS);
        Path binDir = busyBoxWgetBinDir();
        Path scriptFile = wgetOnlyDownloadScript(binDir);
        Path targetDir = Files.createTempDirectory("jk-shell-busybox-target");
        byte[] zipBytes = helloZip();
        String authHeader = "Bearer repo-token";
        String proxyAuthHeader = "Basic " + Base64.getEncoder().encodeToString("pu:p@ss".getBytes(StandardCharsets.UTF_8));

        // A proxy asking for its credentials. It answers itself, so the repository host needs not exist.
        List<String> proxiedRequests = new ArrayList<>();
        HttpServer proxy = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        proxy.createContext("/", exchange -> {
            if (!proxyAuthHeader.equals(exchange.getRequestHeaders().getFirst("Proxy-Authorization"))) {
                exchange.getResponseHeaders().add("Proxy-Authenticate", "Basic realm=\"proxy\"");
                exchange.sendResponseHeaders(407, -1);
            } else {
                proxiedRequests.add(exchange.getRequestURI() + " "
                        + exchange.getRequestHeaders().getFirst("Authorization"));
                exchange.sendResponseHeaders(200, zipBytes.length);
                exchange.getResponseBody().write(zipBytes);
            }
            exchange.close();
        });
        proxy.start();
        String javaCmd = Paths.get(System.getProperty("java.home"), "bin", "java").toString();
        String proxyUrl = "http://pu:p%40ss@127.0.0.1:" + proxy.getAddress().getPort();
        String url = "http://repo.invalid/my-repo/distrib.zip";
        try {
            Path proxiedDir = targetDir.resolve("proxied");
            JkProcResult result = runBusyBoxDownload(binDir, scriptFile, url, proxiedDir, authHeader, javaCmd,
                    "http_proxy", proxyUrl);
            String output = result.getStdoutAsString() + result.getStderrAsString();
            Assertions.assertEquals(0, result.getExitCode(), output);
            Assertions.assertEquals("hello", Files.readString(proxiedDir.resolve("hello.txt")), output);
            Assertions.assertEquals(List.of(url + " " + authHeader), proxiedRequests, output);

            // The host is in no_proxy: not proxied, so it fails as the host doesn't exist
            result = runBusyBoxDownload(binDir, scriptFile, url, targetDir.resolve("direct"), authHeader, javaCmd,
                    "HTTP_PROXY", proxyUrl, "no_proxy", "localhost,.invalid");
            output = result.getStdoutAsString() + result.getStderrAsString();
            Assertions.assertNotEquals(0, result.getExitCode(), output);
            Assertions.assertEquals(1, proxiedRequests.size(), output);
            Assertions.assertFalse(Files.exists(wgetCalls(binDir)), output);
        } finally {
            proxy.stop(0);
            Files.deleteIfExists(scriptFile);
            Files.deleteIfExists(wgetCalls(binDir));
            JkPathTree.of(binDir).deleteRoot();
            JkPathTree.of(targetDir).deleteRoot();
        }
    }

    @Test
    void download_throttledWithPowerShell_isRetried() throws Exception {

        // Runs the download class of the 'jeka.ps1' script, with PowerShell 7 or, on Windows, Windows PowerShell
        Optional<Path> powerShell = findOnPath(SystemUtils.IS_WINDOWS ? "powershell.exe" : "pwsh");
        Assumptions.assumeTrue(powerShell.isPresent(), "PowerShell not found on PATH");
        String psScript = Files.readString(executor.getJekaShellPath().resolveSibling("jeka.ps1"));
        StringBuilder script = new StringBuilder();
        for (String function : List.of("function MessageInfo", "function MessageVerbose", "function Write-ErrorLine",
                "function Exit-Error", "class ZipExtractor")) {
            Matcher matcher = Pattern.compile("(?ms)^" + function + " \\{.*?^}$").matcher(psScript);
            Assertions.assertTrue(matcher.find(), function + " not found in the jeka.ps1 script");
            script.append(matcher.group()).append("\n");
        }
        script.append("$VerbosePreference = 'Continue'\n[ZipExtractor]::new($args[0], $args[1]).Extract()\n");
        Path scriptFile = Files.createTempFile("jk-shell-ps-download", ".ps1");
        Files.writeString(scriptFile, script);
        Path targetDir = Files.createTempDirectory("jk-shell-ps-target");
        byte[] zipBytes = helloZip();

        // Answers 429 to the first request, as Maven Central does when it throttles
        AtomicInteger requestCount = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/my-repo/", exchange -> {
            if (requestCount.incrementAndGet() == 1) {
                exchange.sendResponseHeaders(429, -1);
            } else {
                exchange.sendResponseHeaders(200, zipBytes.length);
                exchange.getResponseBody().write(zipBytes);
            }
            exchange.close();
        });
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/my-repo/distrib.zip";
            JkProcResult result = JkProcess.of(powerShell.get().toString(), "-NoProfile", "-NonInteractive",
                            "-ExecutionPolicy", "Bypass", "-File", scriptFile.toString(), url, targetDir.toString())
                    .setFailOnError(false)
                    .setCollectStderr(true)
                    .setCollectStdout(true)
                    .exec();

            String output = result.getStdoutAsString() + result.getStderrAsString();
            Assertions.assertEquals(0, result.getExitCode(), output);
            Assertions.assertEquals(2, requestCount.get(), output);
            Assertions.assertEquals("hello", Files.readString(targetDir.resolve("hello.txt")), output);
        } finally {
            server.stop(0);
            Files.deleteIfExists(scriptFile);
            JkPathTree.of(targetDir).deleteRoot();
        }
    }

    @Test
    void jekaPs1_parsesWithoutError() throws Exception {
        Optional<Path> powerShell = findPowerShell();
        Assumptions.assumeTrue(powerShell.isPresent(), "PowerShell not found on PATH");
        Path jekaPs1 = executor.getJekaShellPath().resolveSibling("jeka.ps1");

        // The parser also checks the classes: e.g. a method reading a variable it doesn't assign
        String script = """
                $errors = $null
                [void][System.Management.Automation.Language.Parser]::ParseFile($args[0], [ref]$null, [ref]$errors)
                $errors | ForEach-Object { "line $($_.Extent.StartLineNumber): $($_.Message)" }
                exit $errors.Count
                """;
        JkProcResult result = runPowerShell(powerShell.get(), script, jekaPs1.toString());

        Assertions.assertEquals(0, result.getExitCode(), result.getStdoutAsString() + result.getStderrAsString());
    }

    @Test
    void jekaPs1_calledFromPowerShellCode_argsNotSplit() throws Exception {
        Optional<Path> powerShell = findPowerShell();
        Assumptions.assumeTrue(powerShell.isPresent(), "PowerShell not found on PATH");

        // The jeka.ps1 script, printing the arguments it passes to Main instead of running it
        String psScript = Files.readString(executor.getJekaShellPath().resolveSibling("jeka.ps1"));
        int mainCall = psScript.lastIndexOf("Main -arguments ");
        Assertions.assertTrue(mainCall > 0, "Call to Main not found in the jeka.ps1 script");
        Path dir = Files.createTempDirectory("jk-shell-ps-args");
        try {
            Path printer = dir.resolve("jeka.ps1");
            Files.writeString(printer, psScript.substring(0, mainCall)
                    + "function Main { param([array]$arguments) $arguments | ForEach-Object { \"[$_]\" } }\n"
                    + psScript.substring(mainCall));

            // As typed in a console
            String script = """
                    $value = 'a b'
                    & $args[0] project: runJar -Djeka.java.version=25 -Da=1.2.3 "-Dquoted.b=1" -Dc.d=$value -v
                    & $args[0] -cp=lib.jar -Durl=http://host.org/path -De.f=x,y `
                        -Dnext.line=1
                    & $args[0] -r ./dir -cp ./lib.jar --long.option=1 pack.jarType=FAT
                    & $args[0] --version
                    & $args[0]
                    """;
            JkProcResult result = runPowerShell(powerShell.get(), script, printer.toString());

            String output = result.getStdoutAsString() + result.getStderrAsString();
            Assertions.assertEquals(0, result.getExitCode(), output);
            Assertions.assertEquals(List.of(
                    "[project:]", "[runJar]", "[-Djeka.java.version=25]", "[-Da=1.2.3]", "[-Dquoted.b=1]",
                    "[-Dc.d=a b]", "[-v]",
                    "[-cp=lib.jar]", "[-Durl=http://host.org/path]", "[-De.f=x,y]", "[-Dnext.line=1]",
                    "[-r]", "[./dir]", "[-cp]", "[./lib.jar]", "[--long.option=1]", "[pack.jarType=FAT]",
                    "[--version]"), result.getStdoutAsString().lines().toList(), output);

            // As jeka.bat does, with -File
            JkProcResult fileResult = JkProcess.of(powerShell.get().toString(), "-NoProfile", "-NonInteractive",
                            "-ExecutionPolicy", "Bypass", "-File", printer.toString(), "-Da.b=1", "-r", "./dir")
                    .setFailOnError(false)
                    .setCollectStderr(true)
                    .setCollectStdout(true)
                    .exec();
            Assertions.assertEquals(List.of("[-Da.b=1]", "[-r]", "[./dir]"),
                    fileResult.getStdoutAsString().lines().toList(), fileResult.getStderrAsString());
        } finally {
            JkPathTree.of(dir).deleteRoot();
        }
    }

    @Test
    void gitCloneWithPowerShell_tagIntoPathWithSpaces_okAndFailureCleansUp() throws Exception {
        Optional<Path> powerShell = findPowerShell();
        Assumptions.assumeTrue(powerShell.isPresent(), "PowerShell not found on PATH");
        Assumptions.assumeTrue(findOnPath(SystemUtils.IS_WINDOWS ? "git.exe" : "git").isPresent(),
                "git not found on PATH");
        Path workDir = Files.createTempDirectory("jk-shell-ps-git");
        try {
            // A local repository with a tag
            Path repo = workDir.resolve("repo");
            Files.createDirectories(repo);
            Files.writeString(repo.resolve("jeka.properties"), "a=b\n");
            for (String args : List.of("init -q", "-c user.name=t -c user.email=t@t add .",
                    "-c user.name=t -c user.email=t@t commit -q -m init", "tag 1.0")) {
                List<String> cmd = new ArrayList<>(List.of("git", "-C", repo.toString()));
                cmd.addAll(Arrays.asList(args.split(" ")));
                JkProcess.of(cmd.toArray(new String[0])).setLogCommand(false).exec();
            }
            String repoUrl = repo.toUri().toString();
            Path target = workDir.resolve("with space").resolve("clone");
            Path missingTarget = workDir.resolve("missing");

            String psScript = Files.readString(executor.getJekaShellPath().resolveSibling("jeka.ps1"));
            StringBuilder script = new StringBuilder();
            for (String function : List.of("function MessageInfo", "class BaseDirResolver")) {
                Matcher matcher = Pattern.compile("(?ms)^" + function + " \\{.*?^}$").matcher(psScript);
                Assertions.assertTrue(matcher.find(), function + " not found in the jeka.ps1 script");
                script.append(matcher.group()).append("\n");
            }
            // As in jeka.ps1, where a git warning on stderr stopped the script
            script.append("""
                    $ErrorActionPreference = 'Stop'
                    [BaseDirResolver]::new($args[0] + '#1.0', $args[2], $false).GitClone($args[1])
                    try {
                      [BaseDirResolver]::new($args[0] + '-missing#1.0', $args[2], $false).GitClone($args[3])
                      exit 3
                    } catch {
                      exit 0
                    }
                    """);
            JkProcResult result = runPowerShell(powerShell.get(), script.toString(), repoUrl, target.toString(),
                    workDir.toString(), missingTarget.toString());

            String output = result.getStdoutAsString() + result.getStderrAsString();
            Assertions.assertEquals(0, result.getExitCode(), output);
            // Git converts line ends on Windows
            Assertions.assertEquals("a=b", Files.readString(target.resolve("jeka.properties")).strip(), output);
            Assertions.assertFalse(Files.exists(missingTarget), output);
        } finally {
            // Git makes its object files read-only, and Windows doesn't delete read-only files
            try (var paths = Files.walk(workDir)) {
                paths.forEach(path -> path.toFile().setWritable(true));
            }
            JkPathTree.of(workDir).deleteRoot();
        }
    }

    private static Optional<Path> findPowerShell() {
        return findOnPath(SystemUtils.IS_WINDOWS ? "powershell.exe" : "pwsh");
    }

    private static JkProcResult runPowerShell(Path powerShell, String script, String... args) throws Exception {
        Path scriptFile = Files.createTempFile("jk-shell-ps", ".ps1");
        try {
            Files.writeString(scriptFile, script);
            List<String> cmd = new ArrayList<>(List.of(powerShell.toString(), "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-File", scriptFile.toString()));
            cmd.addAll(Arrays.asList(args));
            return JkProcess.of(cmd.toArray(new String[0]))
                    .addEnv("GIT_TERMINAL_PROMPT", "0")
                    .setFailOnError(false)
                    .setCollectStderr(true)
                    .setCollectStdout(true)
                    .exec();
        } finally {
            Files.deleteIfExists(scriptFile);
        }
    }

    private static JkProcResult runWgetOnlyDownload(Path binDir, Path scriptFile, String url, Path targetDir,
                                                    String authHeader) {
        return JkProcess.of("/bin/bash", scriptFile.toString(), url, targetDir.toString(), authHeader)
                .addEnv("PATH", binDir.toString())
                .setFailOnError(false)
                .setCollectStderr(true)
                .setCollectStdout(true)
                .exec();
    }

    // envNamesAndValues: other environment variables, as name, value, name, value...
    private static JkProcResult runBusyBoxDownload(Path binDir, Path scriptFile, String url, Path targetDir,
                                                   String authHeader, String javaCmd, String... envNamesAndValues) {
        JkProcess process = JkProcess.of("/bin/bash", scriptFile.toString(), url, targetDir.toString(), authHeader)
                .addEnv("PATH", binDir.toString())
                .addEnv("JAVA_CMD", javaCmd)
                .setFailOnError(false)
                .setCollectStderr(true)
                .setCollectStdout(true);
        for (String name : List.of("http_proxy", "https_proxy", "no_proxy", "HTTP_PROXY", "HTTPS_PROXY", "NO_PROXY")) {
            process.addEnv(name, "");  // not those of the machine running the tests
        }
        for (int i = 0; i < envNamesAndValues.length; i += 2) {
            process.addEnv(envNamesAndValues[i], envNamesAndValues[i + 1]);
        }
        return process.exec();
    }

    // A PATH without curl, holding a wget whose help has no --max-redirect, as BusyBox's: records its downloads,
    // which fail
    private static Path busyBoxWgetBinDir() throws Exception {
        Path binDir = binDir(List.of("mktemp", "rm", "cat", "grep", "tail", "cut", "sleep", "mkdir", "unzip", "chmod", "mv"));
        Files.writeString(binDir.resolve("wget"), String.join("\n",
                "#!/bin/bash",
                "if [ \"$1\" == \"--help\" ]; then",
                "  echo 'BusyBox v1.38.0 multi-call binary. Usage: wget [-cqS] [--spider] [--header STR] [-O FILE] URL' >&2",
                "  exit 1",
                "fi",
                "echo \"$@\" >> '" + wgetCalls(binDir) + "'",
                "exit 1", ""));
        binDir.resolve("wget").toFile().setExecutable(true);
        return binDir;
    }

    private static Path wgetCalls(Path binDir) {
        return binDir.resolveSibling(binDir.getFileName() + "-wget-calls.txt");
    }

    // A PATH holding wget but not curl
    private static Path wgetOnlyBinDir() throws Exception {
        return binDir(List.of("wget", "mktemp", "rm", "cat", "grep", "tail", "cut", "sleep", "mkdir", "unzip", "chmod", "mv"));
    }

    // A PATH holding the specified commands only
    private static Path binDir(List<String> commands) throws Exception {
        Path binDir = Files.createTempDirectory("jk-shell-wget-bin");
        for (String command : commands) {
            Optional<Path> commandPath = findOnPath(command);
            if (commandPath.isEmpty()) {
                JkPathTree.of(binDir).deleteRoot();
            }
            Assumptions.assumeTrue(commandPath.isPresent(), command + " not found on PATH");
            Files.createSymbolicLink(binDir.resolve(command), commandPath.get());
        }
        return binDir;
    }

    // Runs the download function of the 'jeka' script: args are the url, the target dir and the Authorization header
    private Path wgetOnlyDownloadScript(Path binDir) throws Exception {
        String jekaScript = Files.readString(executor.getJekaShellPath());
        StringBuilder script = new StringBuilder();
        for (String function : List.of("msg", "debug", "url_origin", "resolve_location", "java_download",
                "download_and_unpack")) {
            Matcher matcher = Pattern.compile("(?ms)^" + function + "\\(\\) \\{.*?^}$").matcher(jekaScript);
            Assertions.assertTrue(matcher.find(), "Function " + function + " not found in the jeka script");
            script.append(matcher.group()).append("\n");
        }
        script.append("set -e\ndownload_and_unpack \"$1\" \"$2\" zip \"$3\"\n");
        Path scriptFile = binDir.resolveSibling(binDir.getFileName() + ".sh");
        Files.writeString(scriptFile, script);
        return scriptFile;
    }

    private static byte[] helloZip() throws Exception {
        ByteArrayOutputStream zip = new ByteArrayOutputStream();
        try (ZipOutputStream zipOut = new ZipOutputStream(zip)) {
            zipOut.putNextEntry(new ZipEntry("hello.txt"));
            zipOut.write("hello".getBytes());
            zipOut.closeEntry();
        }
        return zip.toByteArray();
    }

    private static Optional<Path> findOnPath(String command) {
        return Arrays.stream(System.getenv("PATH").split(File.pathSeparator))
                .map(dir -> Paths.get(dir).resolve(command))
                .filter(Files::isExecutable)
                .findFirst();
    }

}
