package dev.jeka.core.internal.utils;

import com.sun.net.httpserver.HttpServer;
import dev.jeka.core.api.file.JkPathTree;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;
import java.util.jar.JarFile;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class NetZipJdkThrowableUtilsTest {

    private HttpServer server;

    private String baseUrl;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/ok", exchange -> respond(exchange, 200, "fine"));
        server.createContext("/missing", exchange -> respond(exchange, 404, "not here"));
        server.createContext("/empty-error", exchange -> {
            exchange.sendResponseHeaders(500, -1);
            exchange.close();
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    private static void respond(com.sun.net.httpserver.HttpExchange exchange, int code, String body)
            throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(code, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    @Test
    void isStatusOk_answersOnTheStatusCode() {
        assertTrue(NetUtils.isStatusOk(baseUrl + "/ok", true));
        assertFalse(NetUtils.isStatusOk(baseUrl + "/missing", false));
        assertTrue(NetUtils.isAvailableAndOk(baseUrl + "/ok", false));
        assertFalse(NetUtils.isAvailableAndOk("not-an-url", false), "a malformed url is not available");
    }

    @Test
    void isStatusOk_noServer_false() throws IOException {
        int port;
        try (ServerSocket socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        }
        assertFalse(NetUtils.isStatusOk("http://127.0.0.1:" + port + "/", false));
        assertFalse(NetUtils.checkPortOpen("127.0.0.1:" + port, 300));
        assertTrue(NetUtils.checkPortOpen("127.0.0.1", server.getAddress().getPort(), 1000));
    }

    @Test
    void checkUntilOk_okUrl_returns_failingUrl_throwsAfterTimeout() {
        assertDoesNotThrow(() -> NetUtils.checkUntilOk(baseUrl + "/ok", 5000, 10));
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> NetUtils.checkUntilOk(baseUrl + "/missing", 200, 50));
        assertTrue(e.getMessage().contains("404"), e.getMessage());
        assertThrows(IllegalStateException.class, () -> NetUtils.checkUntilOk("bad://url", 100, 50));
    }

    @Test
    void assertResponseOk_errorStatus_throwsWithBodies() throws IOException {
        HttpURLConnection ok = (HttpURLConnection) URI.create(baseUrl + "/ok").toURL().openConnection();
        assertDoesNotThrow(() -> NetUtils.assertResponseOk(ok, "req"));

        HttpURLConnection missing = (HttpURLConnection) URI.create(baseUrl + "/missing").toURL().openConnection();
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> NetUtils.assertResponseOk(missing, "my-request"));
        assertTrue(e.getMessage().contains("my-request") && e.getMessage().contains("not here"), e.getMessage());

        HttpURLConnection empty = (HttpURLConnection) URI.create(baseUrl + "/empty-error").toURL().openConnection();
        e = assertThrows(IllegalStateException.class, () -> NetUtils.assertResponseOk(empty, "b"));
        assertTrue(e.getMessage().contains("500"), e.getMessage());
    }

    @Test
    void findFreePort_returnsABindablePort() throws IOException {
        int port = NetUtils.findFreePort(40000, 40100);
        assertTrue(port >= 40000 && port <= 40100);
        try (ServerSocket socket = new ServerSocket(port)) {
            assertEquals(port, socket.getLocalPort());
        }
    }

    @Test
    void zip_openAndUnzip(@TempDir Path dir) throws IOException {
        Path zip = dir.resolve("a.zip");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip))) {
            out.putNextEntry(new ZipEntry("sub/hello.txt"));
            out.write("hi".getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }
        try (ZipFile zipFile = ZipUtils.getZipFile(zip.toFile()); JarFile jarFile = ZipUtils.jarFile(zip)) {
            assertNotNull(zipFile.getEntry("sub/hello.txt"));
            assertNotNull(jarFile.getEntry("sub/hello.txt"));
        }
        Path target = dir.resolve("out");
        ZipUtils.unzip(zip, target);
        assertEquals("hi", Files.readString(target.resolve("sub/hello.txt")));

        assertThrows(RuntimeException.class, () -> ZipUtils.getZipFile(dir.resolve("none.zip").toFile()));
        assertThrows(UncheckedIOException.class, () -> ZipUtils.jarFile(dir.resolve("none.jar")));
    }

    @Test
    void expandTarGz_extractsWithTheTarCommand(@TempDir Path dir) throws Exception {
        Assumptions.assumeFalse(SystemUtils.IS_WINDOWS);
        Path src = dir.resolve("src");
        Files.createDirectories(src);
        Files.writeString(src.resolve("f.txt"), "content");
        Path tgz = dir.resolve("a.tar.gz");
        Process process = new ProcessBuilder("tar", "-czf", tgz.toString(), "-C", src.toString(), "f.txt").start();
        Assumptions.assumeTrue(process.waitFor() == 0, "tar is not available");
        Path target = dir.resolve("out");
        Files.createDirectories(target);

        ZipUtils.expandTarGz(tgz, target);

        assertEquals("content", Files.readString(target.resolve("f.txt")));
        assertEquals(1, JkPathTree.of(target).count(1, false));
    }

    @Test
    void jdk_javaHomeAndArch() {
        assertEquals(Path.of(System.getProperty("java.home")), JdkUtils.javaHome());
        String initial = System.getProperty("os.arch");
        try {
            String[][] cases = {{"amd64", "x64"}, {"x86_64", "x64"}, {"i386", "x32"}, {"aarch64", "aarch64"},
                    {"arm", "arm"}, {"ppc64", "ppc64"}, {"ppc64le", "ppc64le"}, {"s390x", "s390x"},
                    {"arm64", "arm64"}, {"riscv64", "riscv64"}, {"sparc", "unknown"}};
            for (String[] c : cases) {
                System.setProperty("os.arch", c[0]);
                assertEquals(c[1], JdkUtils.getArch(), c[0]);
            }
        } finally {
            System.setProperty("os.arch", initial);
        }
    }

    @Test
    void throwable_helpers() {
        RuntimeException runtime = new IllegalStateException("x");
        assertSame(runtime, ThrowableUtils.unchecked(runtime));
        assertSame(runtime, ThrowableUtils.unchecked(runtime, "msg"));
        IOException checked = new IOException("io");
        assertSame(checked, ThrowableUtils.unchecked(checked).getCause());
        RuntimeException wrapped = ThrowableUtils.unchecked(checked, "wrapped");
        assertEquals("wrapped", wrapped.getMessage());
        assertSame(checked, wrapped.getCause());

        Exception nested = new RuntimeException("outer", new Exception("inner"));
        assertTrue(ThrowableUtils.nestedContains(nested, Exception.class, "inner"));
        assertFalse(ThrowableUtils.nestedContains(nested, Exception.class, "other"));
        assertTrue(ThrowableUtils.isInCause(nested, RuntimeException.class));
        assertFalse(ThrowableUtils.isInCause(nested, IOException.class));

        Consumer<String> consumer = ThrowableUtils.ThrowingConsumer.unchecked(s -> {
            throw new IOException(s);
        });
        RuntimeException e = assertThrows(RuntimeException.class, () -> consumer.accept("boom"));
        assertEquals("boom", e.getCause().getMessage());

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Throwable throwable = new Throwable("t", new Exception("c"));
        ThrowableUtils.printStackTrace(new PrintStream(out, true), throwable, 1);
        assertTrue(out.toString().contains("    at "), out.toString());
        assertTrue(out.toString().contains("..."), out.toString());
        assertTrue(out.toString().contains("Caused by: java.lang.Exception: c"), out.toString());
    }
}
