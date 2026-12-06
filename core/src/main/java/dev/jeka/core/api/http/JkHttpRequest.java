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

package dev.jeka.core.api.http;

import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.utils.JkUtilsIO;
import dev.jeka.core.api.utils.JkUtilsPath;

import java.io.*;
import java.net.HttpURLConnection;
import java.net.ProtocolException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Builds and executes an HTTP request, on top of {@code HttpURLConnection}.
 * It configures headers, body, timeouts and redirects, and supports multipart file uploads.
 * An instance stands for a single request.
 */
public class JkHttpRequest {

    private final HttpURLConnection connection;

    private final List<MultipartPart> multipartParts = new ArrayList<>();

    private JkHttpRequest(HttpURLConnection connection) {
        this.connection = connection;
    }

    /**
     * Creates an instance of {@code JkHttpRequest} configured with the specified URL and HTTP method.
     *
     * @param url    the URL for the HTTP request.
     * @param method the HTTP method to be used for the request (e.g., "GET", "POST").
     * @return a new {@code JkHttpRequest} object representing the HTTP request.
     * @throws UncheckedIOException if an I/O error occurs while creating the connection.
     */
    public static JkHttpRequest of(String url, String method) {
        try {
            URL urlConn = new URL(url);
            HttpURLConnection conn = (HttpURLConnection) urlConn.openConnection();
            conn.setRequestMethod(method.toUpperCase());
            return new JkHttpRequest(conn);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Creates an instance of {@code JkHttpRequest} configured with the specified URL
     * and defaults to the "GET" HTTP method.
     *
     * @param url the URL for the HTTP request.
     * @return a new {@code JkHttpRequest} object representing the HTTP request.
     * @throws UncheckedIOException if an I/O error occurs while creating the connection.
     */
    public static JkHttpRequest of(String url) {
        return of(url, "GET");
    }

    /**
     * Creates an instance of {@code JkHttpRequest} configured for a multipart/form-data POST request.
     *
     * @param url the URL for the HTTP request.
     * @return a new {@code JkHttpRequest} object configured for multipart/form-data handling.
     * @throws UncheckedIOException if an I/O error occurs while creating the connection.
     */
    public static JkHttpRequest ofMultipart(String url) {
        return of(url, "POST")
                .addHeader("Content-Type", "multipart/form-data; boundary=" + MultipartPart.MULTIPART_BOUNDARY)
                .useCaches(false)
                .setDoInput(true)
                .setDoOutput(true);
    }

    /**
     * Sets the HTTP request method for this {@code JkHttpRequest}.
     *
     * @param method the HTTP method to be used for the request (e.g., "GET", "POST").
     *               The provided method will be converted to upper case.
     * @return this {@code JkHttpRequest} instance, allowing for method chaining.
     * @throws UncheckedIOException if the specified method is invalid or an I/O error occurs.
     */
    public JkHttpRequest setRequestMethod(String method) {
        try {
            connection.setRequestMethod(method.toUpperCase());
        } catch (ProtocolException e) {
            throw new UncheckedIOException(e);
        }
        return this;
    }

    /**
     * Adds a header to the HTTP request.
     *
     * @param name  the name of the header to be added.
     * @param value the value of the header to be added.
     * @return this {@code JkHttpRequest} instance, allowing for method chaining.
     */
    public JkHttpRequest addHeader(String name, String value) {
        connection.setRequestProperty(name, value);
        return this;
    }

    /**
     * Adds the specified headers to the HTTP request.
     */
    public JkHttpRequest addHeaders(Map<String, String> headers) {
        headers.forEach(this::addHeader);
        return this;
    }

    /**
     * Adds a multipart part to the HTTP request. The parts are written to the underlying
     * {@link HttpURLConnection}'s output stream, in the order they were added, when the request is executed.
     *
     * @param part the {@link MultipartPart} to be added to the HTTP request. The part
     *             must contain the necessary field name, file name, and file content to
     *             be included in the multipart request body.
     * @return this {@code JkHttpRequest} instance, allowing for method chaining.
     */
    public JkHttpRequest addMultipartPart(MultipartPart part) {
        multipartParts.add(part);
        return this;
    }

    // Writes the multipart parts, then the closing boundary, if parts have been added
    private void writeMultipartParts() {
        if (multipartParts.isEmpty()) {
            return;
        }
        try {
            OutputStream output = connection.getOutputStream();
            for (MultipartPart part : multipartParts) {
                part.writePart(output);
            }
            output.write(("--" + MultipartPart.MULTIPART_BOUNDARY + "--" + MultipartPart.LINE_FEED)
                    .getBytes(StandardCharsets.UTF_8));
            output.close();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        multipartParts.clear();
    }

    /**
     * Adds a file as a multipart part to the HTTP request. The file is included in the
     * multipart request body with the specified field name and file name.
     *
     * @param fieldName the field name for the file in the multipart request.
     * @param fileName  the name of the file to be sent in the multipart request.
     * @param file      the {@link Path} representing the file to be added.
     * @return this {@code JkHttpRequest} instance, allowing for method chaining.
     */
    public JkHttpRequest addMultipartFile(String fieldName, String fileName, Path file) {
        return addMultipartPart(MultipartPart.ofFile(fieldName, fileName, file));
    }

    /**
     * Adds a file as a multipart part to the HTTP request. The file is included in the
     * multipart request body with the specified field name and the file's name derived from
     * the provided {@link Path}.
     *
     * @param fieldName the field name for the file in the multipart request.
     * @param file      the {@link Path} representing the file to be added.
     * @return this {@code JkHttpRequest} instance, allowing for method chaining.
     */
    public JkHttpRequest addMultipartFile(String fieldName, Path file) {
        return addMultipartFile(fieldName, file.getFileName().toString(), file);
    }

    /**
     * Sets the body content for this {@code JkHttpRequest}. The provided body is written to the
     * output stream of the underlying {@link HttpURLConnection}.
     * The method enables output mode on the connection and ensures the body content is sent
     * in the request.
     *
     * @param body the content to be used as the request body. It is encoded
     *             using the platform's default charset.
     * @return this {@code JkHttpRequest} instance, allowing for method chaining.
     * @throws UncheckedIOException if an I/O error occurs while writing the body content to
     *                              the output stream.
     */
    public JkHttpRequest setBody(String body) {
        connection.setDoOutput(true);
        try {
            OutputStream os = connection.getOutputStream();
            os.write(body.getBytes());
            os.flush();
            os.close();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return this;
    }

    /**
     * Configures whether the underlying {@link HttpURLConnection} should use caches.
     *
     * @param useCaches a boolean indicating whether caching is enabled for this connection.
     *                  If {@code true}, the connection is allowed to use cached responses.
     * @return this {@code JkHttpRequest} instance, allowing for method chaining.
     */
    public JkHttpRequest useCaches(boolean useCaches) {
        connection.setUseCaches(useCaches);
        return this;
    }

    /**
     * Sets the read timeout for the HTTP request.
     * The read timeout is the amount of time, in milliseconds,
     * to wait for a response from the server after the request has been sent.
     *
     * @param readTimeout the timeout value in milliseconds. A value of 0 means no timeout.
     * @return this {@code JkHttpRequest} instance, allowing for method chaining.
     */
    public JkHttpRequest setReadTimeout(int readTimeout) {
        connection.setReadTimeout(readTimeout);
        return this;
    }

    /**
     * Sets whether HTTP redirects (3xx) are followed automatically.
     */
    public JkHttpRequest setFollowRedirect(boolean followRedirect) {
        connection.setInstanceFollowRedirects(followRedirect);
        return this;
    }

    /**
     * Sets the timeout, in milliseconds, for opening the connection. A value of 0 means no timeout.
     */
    public JkHttpRequest setConnectionTimeout(int connectionTimeout) {
        connection.setConnectTimeout(connectionTimeout);
        return this;
    }

    /**
     * Sets whether the connection is used to read the response.
     * @see HttpURLConnection#setDoInput(boolean)
     */
    public JkHttpRequest setDoInput(boolean doInput) {
        connection.setDoInput(doInput);
        return this;
    }

    /**
     * Sets whether the connection is used to write a request body.
     * @see HttpURLConnection#setDoOutput(boolean)
     */
    public JkHttpRequest setDoOutput(boolean doOutput) {
        connection.setDoOutput(doOutput);
        return this;
    }

    /**
     * Applies a customizer function to the underlying {@link HttpURLConnection}.
     * This allows for direct customization of the {@link HttpURLConnection} instance
     * associated with this {@code JkHttpRequest}.
     *
     * @param customizer a {@link Consumer} that accepts the {@link HttpURLConnection} to be customized.
     *                   The provided consumer can perform operations such as setting headers,
     *                   configuring connection properties, or manipulating the connection.
     * @return this {@code JkHttpRequest} instance, allowing for method chaining.
     */
    public JkHttpRequest customize(Consumer<HttpURLConnection> customizer) {
        customizer.accept(connection);
        return this;
    }

    /**
     * Executes the HTTP request and returns the response, then disconnects. Error status codes do not
     * throw exceptions: check the returned response.
     *
     * @return the status code, headers and body of the response received from the server.
     */
    public JkHttpResponse execute() {
        JkLog.debug("%s %s", connection.getRequestMethod(), connection.getURL());
        writeMultipartParts();
        JkHttpResponse response = JkHttpResponse.get(connection);
        connection.disconnect();
        return response;
    }

    /**
     * Executes the HTTP request, and passes the status code and the response stream to the specified
     * {@link BiConsumer}. The HTTP connection is disconnected after processing.
     *
     * @param consumer a {@link BiConsumer} that accepts the HTTP response status code
     *                 and the input stream representing the response content. The consumer
     *                 is responsible for handling the provided data.
     * @return the HTTP response status code received from the server.
     * @throws UncheckedIOException if an I/O error occurs while accessing the connection
     *                              or input stream. This includes error status codes (4xx, 5xx),
     *                              for which no response stream is available.
     */
    public int consumeResponseStream(BiConsumer<Integer, InputStream> consumer) {
        int statusCode;
        writeMultipartParts();
        try {
            statusCode = connection.getResponseCode();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }

        if (statusCode > HttpURLConnection.HTTP_BAD_REQUEST) {
            JkLog.debug("HTTP response status code for %s: %d", connection.getURL(), statusCode);
            try {
                JkLog.debug("HTTP response status msg: %s", JkHttpResponse.readResponseBody(connection), statusCode);
            } catch (IOException e) {
                JkLog.debug("HTTP response status msg not available");
            }
        }
        try {
            consumer.accept(statusCode, connection.getInputStream());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            connection.disconnect();
        }
        return statusCode;
    }

    /**
     * Downloads the response content and saves it to the specified file, replacing any existing file.
     *
     * @param downloadFilePath the path where the downloaded file is saved. The parent
     *                         directories are created if they do not exist.
     * @return the HTTP response status code.
     * @throws UncheckedIOException if the server responds with an error status code (HTTP 4xx or 5xx),
     *                              or if an I/O error occurs.
     */
    public int downloadFile(Path downloadFilePath) {
        BiConsumer<Integer, InputStream> consumer = (statusCode, inputStream) -> {
            if (statusCode >= HttpURLConnection.HTTP_BAD_REQUEST) {
                throw new IllegalStateException("No file to download at " + connection.getURL()
                        + " : Server replied with statud code: " + statusCode);
            }
            JkUtilsPath.createDirectories(downloadFilePath.getParent());
            JkUtilsPath.copy(inputStream, downloadFilePath, StandardCopyOption.REPLACE_EXISTING);
        };
        return consumeResponseStream(consumer);
    }

    /**
     * A part of a <code>multipart/form-data</code> request body.
     */
    public static class MultipartPart {

        private static final String MULTIPART_BOUNDARY = "----WebKitFormBoundary" + UUID.randomUUID();

        private static final String LINE_FEED = "\r\n";

        private final String fieldName;

        private final String fileName;

        private final Path file;

        private MultipartPart(String fieldName, String fileName, Path file) {
            this.fieldName = fieldName;
            this.fileName = fileName;
            this.file = file;
        }

        /**
         * Creates a part holding the content of the specified file.
         *
         * @param fieldName The name of the form field.
         * @param fileName The file name sent to the server.
         * @param file The file whose content is sent.
         */
        public static MultipartPart ofFile(String fieldName, String fileName, Path file) {
            return new MultipartPart(fieldName, fileName, file);
        }

        // Writes this part, without the closing boundary, and leaves the stream open
        private void writePart(OutputStream output) throws IOException {
            PrintWriter writer = new PrintWriter(new OutputStreamWriter(output, StandardCharsets.UTF_8), true);
            writer.append("--").append(MULTIPART_BOUNDARY).append(LINE_FEED);
            writer.append("Content-Disposition: form-data; name=\"").append(fieldName).append("\"");
            if (fileName != null) {
                writer.append("; filename=\"").append(fileName).append("\"");
            }
            writer.append(LINE_FEED);
            if (file != null) {
                writer.append("Content-Type: ").append(Files.probeContentType(file)).append(LINE_FEED);
            }
            writer.append(LINE_FEED).flush();

            if (file != null) {
                try (InputStream inputStream = Files.newInputStream(file)) {
                    JkUtilsIO.copy(inputStream, output);
                }
                output.flush();
            }
            writer.append(LINE_FEED).flush();
        }

    }
}
