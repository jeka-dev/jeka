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

package dev.jeka.core.internal.depmanagement.engine;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;

/**
 * A Maven repository served over HTTP from memory, for tests: PUT stores a file, GET and HEAD serve it. Every
 * request is recorded, and statuses can be queued to fail the next requests on a path.
 */
final class FakeHttpRepo implements AutoCloseable {

    record Request(String method, String path, Map<String, String> headers) {
    }

    private final HttpServer server;

    private final String prefix;

    // Stored files by path, relative to the repository root
    final Map<String, byte[]> files = new ConcurrentHashMap<>();

    final List<Request> requests = new CopyOnWriteArrayList<>();

    // Statuses to answer, by "METHOD path", before handling requests normally
    private final Map<String, Deque<Integer>> failures = new ConcurrentHashMap<>();

    FakeHttpRepo(String prefix) throws IOException {
        this.prefix = prefix;
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", this::handle);
        server.setExecutor(Executors.newCachedThreadPool());
        server.start();
    }

    String url() {
        return "http://localhost:" + server.getAddress().getPort() + "/" + prefix + "/";
    }

    void failNext(String method, String path, int... statuses) {
        Deque<Integer> queue = failures.computeIfAbsent(method + " " + path, key -> new ArrayDeque<>());
        Arrays.stream(statuses).forEach(queue::add);
    }

    List<Request> requests(String method) {
        return requests.stream().filter(request -> request.method().equals(method)).toList();
    }

    private void handle(HttpExchange exchange) throws IOException {
        String method = exchange.getRequestMethod();
        String path = exchange.getRequestURI().getPath().substring(prefix.length() + 2);
        Map<String, String> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        exchange.getRequestHeaders().forEach((name, values) -> headers.put(name, String.join(",", values)));
        requests.add(new Request(method, path, headers));
        byte[] requestBody = exchange.getRequestBody().readAllBytes();
        Deque<Integer> queued = failures.get(method + " " + path);
        Integer failure = queued == null ? null : queued.poll();
        if (failure != null) {
            respond(exchange, failure, null);
            return;
        }
        switch (method) {
            case "PUT" -> {
                files.put(path, requestBody);
                respond(exchange, 201, null);
            }
            case "GET" -> respond(exchange, files.containsKey(path) ? 200 : 404, files.get(path));
            case "HEAD" -> {
                exchange.sendResponseHeaders(files.containsKey(path) ? 200 : 404, -1);
                exchange.close();
            }
            default -> respond(exchange, 405, null);
        }
    }

    private static void respond(HttpExchange exchange, int status, byte[] body) throws IOException {
        exchange.sendResponseHeaders(status, body == null || body.length == 0 ? -1 : body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            if (body != null) {
                out.write(body);
            }
        }
    }

    @Override
    public void close() {
        server.stop(0);
    }

}
