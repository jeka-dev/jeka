package e2e;

import com.sun.net.httpserver.HttpServer;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.api.system.JkProcResult;
import dev.jeka.core.api.utils.JkUtilsSystem;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

class ShellDistribRepoTest {

    private final JekaCmdLineExecutor executor = new JekaCmdLineExecutor();

    @Test
    void distribRepo_set_usedToDownloadDistrib() throws Exception {

        // The PowerShell script does not print the download URL
        Assumptions.assumeFalse(JkUtilsSystem.IS_WINDOWS);
        Path baseDir = Files.createTempDirectory("jk-shell-distrib-repo");

        // Nothing listens on port 9: the download fails, after the URL is printed
        Files.writeString(baseDir.resolve("jeka.properties"),
                "jeka.version=0.0.1-distrib-repo-test\njeka.distrib.repo=http://127.0.0.1:9/my-repo\n");

        // The executor sets the distrib location, which prevents any download
        JkProcResult result = executor.prepareJeka(false, baseDir, "--version")
                .setEnv("jeka.distrib.location", "")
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
    void distribDownload_throttled_isRetried() throws Exception {

        // The PowerShell script does not retry
        Assumptions.assumeFalse(JkUtilsSystem.IS_WINDOWS);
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
                    .setEnv("jeka.distrib.location", "")
                    .setFailOnError(false)
                    .setCollectStderr(true)
                    .setCollectStdout(true)
                    .exec();

            String output = result.getStdoutAsString() + result.getStderrAsString();
            Assertions.assertEquals(0, result.getExitCode(), output);
            Assertions.assertEquals(2, requestCount.get(), output);
        } finally {
            server.stop(0);
            JkPathTree.of(distribCacheDir).deleteRootIfExist();
            JkPathTree.of(baseDir).deleteRoot();
        }
    }

}
