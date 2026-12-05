package e2e;

import com.sun.net.httpserver.HttpServer;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.api.system.JkProcResult;
import dev.jeka.core.api.system.JkProcess;
import dev.jeka.core.api.utils.JkUtilsSystem;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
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

    @Test
    void download_throttledWithWgetOnly_isRetried() throws Exception {

        // Runs the download function of the 'jeka' script, with a PATH holding wget but not curl
        Assumptions.assumeFalse(JkUtilsSystem.IS_WINDOWS);
        Path binDir = Files.createTempDirectory("jk-shell-wget-bin");
        for (String command : List.of("wget", "mktemp", "rm", "grep", "tail", "cut", "sleep", "mkdir", "unzip")) {
            Optional<Path> commandPath = findOnPath(command);
            Assumptions.assumeTrue(commandPath.isPresent(), command + " not found on PATH");
            Files.createSymbolicLink(binDir.resolve(command), commandPath.get());
        }
        String jekaScript = Files.readString(executor.getJekaShellPath());
        StringBuilder script = new StringBuilder();
        for (String function : List.of("msg", "debug", "download_and_unpack")) {
            Matcher matcher = Pattern.compile("(?ms)^" + function + "\\(\\) \\{.*?^}$").matcher(jekaScript);
            Assertions.assertTrue(matcher.find(), "Function " + function + " not found in the jeka script");
            script.append(matcher.group()).append("\n");
        }
        script.append("set -e\ndownload_and_unpack \"$1\" \"$2\" zip \"\"\n");
        Path scriptFile = binDir.resolveSibling(binDir.getFileName() + ".sh");
        Files.writeString(scriptFile, script);
        Path targetDir = Files.createTempDirectory("jk-shell-wget-target");

        ByteArrayOutputStream zip = new ByteArrayOutputStream();
        try (ZipOutputStream zipOut = new ZipOutputStream(zip)) {
            zipOut.putNextEntry(new ZipEntry("hello.txt"));
            zipOut.write("hello".getBytes());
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
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/my-repo/distrib.zip";
            JkProcResult result = JkProcess.of("/bin/bash", scriptFile.toString(), url, targetDir.toString())
                    .setEnv("PATH", binDir.toString())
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

    private static Optional<Path> findOnPath(String command) {
        return Arrays.stream(System.getenv("PATH").split(File.pathSeparator))
                .map(dir -> Paths.get(dir).resolve(command))
                .filter(Files::isExecutable)
                .findFirst();
    }

}
