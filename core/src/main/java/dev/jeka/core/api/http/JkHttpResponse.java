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
import dev.jeka.core.internal.utils.AssertUtils;

import java.nio.charset.StandardCharsets;
import java.io.*;
import java.net.HttpURLConnection;
import java.util.List;
import java.util.Map;

/**
 * The response of an HTTP request executed by {@link JkHttpRequest#execute()}: status code, headers and body.
 */
public class JkHttpResponse {

    private final int statusCode;
    private final Map<String, List<String>> headers;
    private final String body;

    /**
     * Creates a response with the specified status code, headers and body.
     */
    public JkHttpResponse(int statusCode, Map<String, List<String>> headers, String body) {
        this.statusCode = statusCode;
        this.headers = headers;
        this.body = body;
    }

    /**
     * Sends the request of the specified connection if not already done, and reads its response.
     * For error status codes, the body is read from the error stream.
     */
    public static JkHttpResponse get(HttpURLConnection connection) {
        try {
            int code = connection.getResponseCode();
            String body = readResponseBody(connection);
            Map<String, List<String>> responseHeaders = getResponseHeaders(connection);
            return new JkHttpResponse(code, responseHeaders, body);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Returns the HTTP status code.
     */
    public int getStatusCode() {
        return statusCode;
    }

    /**
     * Returns <code>true</code> if the status code is 400 or more.
     */
    public boolean isError() {
        return statusCode >= HttpURLConnection.HTTP_BAD_REQUEST;
    }

    /**
     * Returns <code>true</code> if the status code is a client error (4xx).
     */
    public boolean isClientError() {
        return statusCode >= HttpURLConnection.HTTP_BAD_REQUEST && statusCode < HttpURLConnection.HTTP_INTERNAL_ERROR ;
    }

    /**
     * Returns <code>true</code> if the status code is 500 or more.
     */
    public boolean isServerError() {
        return statusCode >= HttpURLConnection.HTTP_INTERNAL_ERROR ;
    }

    /**
     * Throws an {@link IllegalStateException} if the status code is an error (400 or more).
     */
    public JkHttpResponse assertNoError() {
        AssertUtils.state(!isError(), "Returned HTTP status code was not OK : %s", this.statusCode);
        return this;
    }

    /**
     * Returns the response headers, keyed by name. The status line has a <code>null</code> key.
     */
    public Map<String, List<String>> getHeaders() {
        return headers;
    }

    /**
     * Returns the response body, decoded from UTF-8 and trimmed. Returns an empty string if there is no body.
     */
    public String getBody() {
        return body;
    }

    @Override
    public String toString() {
        return "{" +
                "statusCode=" + statusCode +
                ", headers=" + headers +
                ", body='" + body + '\'' +
                '}';
    }

    static String readResponseBody(HttpURLConnection conn) throws IOException {
        InputStream inputStream;
        int status = conn.getResponseCode();

        // Use error stream for non-2xx responses
        if (status < HttpURLConnection.HTTP_BAD_REQUEST) {
            inputStream = conn.getInputStream();
        } else {
            inputStream = conn.getErrorStream();  // may be null
        }

        if (inputStream == null) {
            return "";
        }

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream, StandardCharsets.UTF_8))) {
            StringBuilder response = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                response.append(line).append("\n");
            }
            return response.toString().trim(); // remove final newline
        }
    }

    private static Map<String, List<String>> getResponseHeaders(HttpURLConnection conn) {
        try {
            // Trigger the actual request
            int statusCode = conn.getResponseCode();
            String statusMessage = conn.getResponseMessage();
            JkLog.debug("HTTP Status: " + statusCode + " " + statusMessage);

            // Read headers
            Map<String, List<String>> headers = conn.getHeaderFields();
            for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
                String name = entry.getKey();
                List<String> values = entry.getValue();
                if (name != null) {
                    JkLog.debug(name + ": " + java.lang.String.join(", ", values));
                }
            }
            return headers;

        } catch (IOException e) {
            throw new UncheckedIOException("Failed to read response headers", e);
        }
    }
}
