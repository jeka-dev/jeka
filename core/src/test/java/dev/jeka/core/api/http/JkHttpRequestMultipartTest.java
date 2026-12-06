package dev.jeka.core.api.http;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class JkHttpRequestMultipartTest {

    @Test
    void twoParts_areBothSent(@TempDir Path dir) throws Exception {
        Path file1 = Files.write(dir.resolve("one.txt"), "content-one".getBytes());
        Path file2 = Files.write(dir.resolve("two.txt"), "content-two".getBytes());
        AtomicReference<String> receivedBody = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/upload", exchange -> {
            try (InputStream in = exchange.getRequestBody()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                in.transferTo(out);
                receivedBody.set(out.toString(StandardCharsets.UTF_8));
            }
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/upload";
            JkHttpResponse response = JkHttpRequest.ofMultipart(url)
                    .addMultipartFile("first", file1)
                    .addMultipartFile("second", file2)
                    .execute();
            assertEquals(200, response.getStatusCode());
        } finally {
            server.stop(0);
        }
        String body = receivedBody.get();
        assertTrue(body.contains("content-one"), body);
        assertTrue(body.contains("content-two"), body);
        assertTrue(body.indexOf("name=\"second\"") < body.lastIndexOf("--\r\n"), body);
        assertEquals(1, body.split("--\r\n", -1).length - 1, "one closing boundary expected:\n" + body);
    }
}
