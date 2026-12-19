package dev.jeka.core.api.file;

import dev.jeka.core.internal.file.UrlFileProxy;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JkUrlFileProxyTest {

    @Test
    void get_downloadsOnce(@TempDir Path dir) throws Exception {
        AtomicInteger requestCount = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/file.txt", exchange -> {
            requestCount.incrementAndGet();
            byte[] body = "content".getBytes();
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/file.txt";
            Path file = UrlFileProxy.of(url, dir.resolve("file.txt")).get();
            assertEquals("content", Files.readString(file));
            assertEquals(1, requestCount.get());
        } finally {
            server.stop(0);
        }
    }
}
