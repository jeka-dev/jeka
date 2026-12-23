package e2e;

import com.sun.net.httpserver.HttpServer;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.internal.utils.SystemUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/*
 * Runs the scripts updating the installed JeKa (jeka-update, jeka-update.ps1), and jeka.bat from PowerShell 7.
 */
class ShellUpdateTest {

    private static final String MAVEN_CENTRAL = "https://repo1.maven.org/maven2";

    private final JekaCmdLineExecutor executor = new JekaCmdLineExecutor();

    @TempDir
    Path dir;

    @Test
    void update_throttled_retriesAndReplacesInstalledFiles() throws Exception {
        Path jekaHome = dir.resolve("jeka-home");
        Path bin = Files.createDirectories(jekaHome.resolve("bin"));
        Path doc = Files.createDirectories(jekaHome.resolve("doc"));
        for (String name : List.of("jeka", "jeka.ps1", "dev.jeka.jeka-core.jar")) {
            Files.writeString(bin.resolve(name), "former");
            Assertions.assertTrue(bin.resolve(name).toFile().setExecutable(true));
        }
        Files.writeString(doc.resolve("llms-full.txt"), "former");
        byte[] zip = zip(Map.of(
                "bin/jeka", "new".getBytes(StandardCharsets.UTF_8),
                "bin/jeka.ps1", "new".getBytes(StandardCharsets.UTF_8),
                "bin/dev.jeka.jeka-core.jar", "new".getBytes(StandardCharsets.UTF_8),
                "doc/llms-full.txt", "new".getBytes(StandardCharsets.UTF_8)));
        byte[] metadata = "<metadata>\n<versioning>\n<latest>9.9.9</latest>\n</versioning>\n</metadata>\n"
                .getBytes(StandardCharsets.UTF_8);

        // Answers 429 to the first request of each file, as Maven Central does when it throttles
        Map<String, Integer> requestCounts = new ConcurrentHashMap<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            if (requestCounts.merge(path, 1, Integer::sum) == 1) {
                exchange.sendResponseHeaders(429, -1);
            } else {
                byte[] body = path.endsWith(".xml") ? metadata : zip;
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
            exchange.close();
        });
        server.start();
        try {
            Path script = script("http://127.0.0.1:" + server.getAddress().getPort());
            ProcessBuilder processBuilder = SystemUtils.IS_WINDOWS
                    ? new ProcessBuilder("powershell.exe", "-ExecutionPolicy", "ByPass", "-File", script.toString())
                    : new ProcessBuilder("/bin/bash", script.toString());
            processBuilder.environment().put("JEKA_USER_HOME", jekaHome.toString());
            processBuilder.environment().put("PATH", bin + File.pathSeparator + System.getenv("PATH"));
            String output = run(processBuilder, "y\n", 0);

            Assertions.assertEquals(Map.of(
                    "/dev/jeka/jeka-core/maven-metadata.xml", 2,
                    "/dev/jeka/jeka-core/9.9.9/jeka-core-9.9.9-distrib.zip", 2), requestCounts, output);
            Assertions.assertEquals("new", Files.readString(bin.resolve("jeka")), output);
            Assertions.assertEquals("new", Files.readString(bin.resolve("dev.jeka.jeka-core.jar")), output);
            Assertions.assertEquals("new", Files.readString(doc.resolve("llms-full.txt")), output);
            Assertions.assertFalse(Files.exists(bin.resolve("llms-full.txt")), output);
            Assertions.assertFalse(Files.exists(bin.resolve("bin")), output);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void jekaBat_fromPowerShell7_checksDownloads() throws Exception {
        Assumptions.assumeTrue(SystemUtils.IS_WINDOWS);
        Assumptions.assumeTrue(isPowerShell7Present());
        String version = "0.0.1-pwsh-test-" + System.nanoTime();
        Path distribCacheDir = JkLocator.getCacheDir().resolve("distributions").resolve(version);
        Path jekaScript = executor.getJekaShellPath();
        byte[] zip = zip(Map.of("bin/dev.jeka.jeka-core.jar",
                Files.readAllBytes(jekaScript.resolveSibling("dev.jeka.jeka-core.jar"))));
        String sha256 = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(zip));
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            exchange.sendResponseHeaders(200, zip.length);
            exchange.getResponseBody().write(zip);
            exchange.close();
        });
        server.start();
        try {
            Files.writeString(dir.resolve("jeka.properties"), "jeka.version=" + version + "\n"
                    + "jeka.distrib.repo=http://127.0.0.1:" + server.getAddress().getPort() + "\n"
                    + "jeka.distrib.sha256=" + sha256 + "\n");

            // Checking the SHA-256 needs a module of Windows PowerShell
            ProcessBuilder processBuilder = new ProcessBuilder("pwsh", "-NoProfile", "-Command",
                    "& '" + jekaScript.resolveSibling("jeka.bat") + "' --version; exit $LASTEXITCODE")
                    .directory(dir.toFile());
            processBuilder.environment().remove("jeka.distrib.location");
            processBuilder.environment().remove("PSModulePath");  // set by PowerShell 7 to its own
            String output = run(processBuilder, "", 0);
            Assertions.assertTrue(Files.exists(distribCacheDir.resolve("bin/dev.jeka.jeka-core.jar")), output);
        } finally {
            server.stop(0);
            JkPathTree.of(distribCacheDir).deleteRootIfExists();
        }
    }

    // The update script using the specified repository, and leaving the PATH of the user unchanged
    private Path script(String repoUrl) throws IOException {
        String name = SystemUtils.IS_WINDOWS ? "jeka-update.ps1" : "jeka-update";
        String content = Files.readString(executor.getJekaShellPath().resolveSibling(name));
        Assertions.assertTrue(content.contains(MAVEN_CENTRAL), content);
        content = content.replace(MAVEN_CENTRAL, repoUrl).replaceAll("(?m)^ +Add-Path .*$", "");
        return Files.writeString(dir.resolve(name), content);
    }

    private static byte[] zip(Map<String, byte[]> entries) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue());
                zip.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    private String run(ProcessBuilder processBuilder, String input, int expectedExitCode) throws Exception {
        Path outputFile = dir.resolve("output.txt");
        Process process = processBuilder.redirectErrorStream(true).redirectOutput(outputFile.toFile()).start();
        try (var stdin = process.getOutputStream()) {
            stdin.write(input.getBytes(StandardCharsets.UTF_8));
        }
        boolean finished = process.waitFor(3, TimeUnit.MINUTES);
        if (!finished) {
            process.destroyForcibly().waitFor();
        }
        String output = new String(Files.readAllBytes(outputFile), StandardCharsets.UTF_8);
        Assertions.assertTrue(finished, output);
        Assertions.assertEquals(expectedExitCode, process.exitValue(), output);
        return output;
    }

    private static boolean isPowerShell7Present() throws InterruptedException {
        try {
            return new ProcessBuilder("pwsh", "-NoProfile", "-Command", "exit 0").inheritIO().start().waitFor() == 0;
        } catch (IOException e) {
            return false;
        }
    }

}
