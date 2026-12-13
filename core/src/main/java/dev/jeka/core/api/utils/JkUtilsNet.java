/*
 * Copyright 2014-2024  the original author or authors.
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

package dev.jeka.core.api.utils;

import dev.jeka.core.api.system.JkLog;

import java.nio.charset.StandardCharsets;
import java.io.*;
import java.net.*;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Utility methods to deal with network: HTTP checks and ports.
 */
public class JkUtilsNet {

    private JkUtilsNet() {
        // Not meant to be instantiated
    }

    /**
     * Throws an {@link IllegalStateException} if the response status code of the specified connection is 400 or
     * above. The exception message contains the request body and the response error body.
     *
     * @param body The body of the request, used in the error message only.
     */
    public static void assertResponseOk(HttpURLConnection con, String body) throws IOException {
        int code = con.getResponseCode();
        if (code >= 400) {
            InputStream inputStream = con.getErrorStream();
            if (inputStream == null) {
                throw new IllegalStateException("Request " + con.getRequestMethod() + " " + con.getURL()
                        + " failed with status code " + code + "\nRequest body : " + body);
            }
            try (BufferedReader br = new BufferedReader(new InputStreamReader(con.getErrorStream(), StandardCharsets.UTF_8))) {
                StringBuilder response = new StringBuilder();
                String responseLine = null;
                while ((responseLine = br.readLine()) != null) {
                    response.append(responseLine.trim());
                }
                throw new IllegalStateException("Request " + con.getURL() + " failed with status code " + code + "\n"
                        + "Request body : " + body + "\n"
                        + "Response body : " + response);
            }
        }
    }

    /**
     * Sends GET requests to the specified URL until it answers with a 2xx or 3xx status code.
     * This is a simple health check.
     *
     * @param timeoutMillis The time after which this method gives up.
     * @param sleepMillis The time to wait between two attempts.
     * @throws IllegalStateException if no request succeeds within the timeout.
     */
    public static void checkUntilOk(String url, int timeoutMillis, int sleepMillis) {
        long start = System.currentTimeMillis();
        int statusCode = -1;

        while ( sinceStart(start) < timeoutMillis ) {
            try {
                URL actualUrl = new URL(url);
                HttpURLConnection connection = (HttpURLConnection) actualUrl.openConnection();
                connection.setRequestMethod("GET");
                connection.setConnectTimeout(500);
                connection.setReadTimeout(500);
                connection.connect();


                statusCode = responseCodeOrMinusOneOnTimeout(connection);
                JkLog.debug("Pinging %s returned %s%n", url, statusCode);
                if (isOK(statusCode)) {
                    JkLog.verbose("Check ping on %s returned success code : %s", url, statusCode);
                    return;
                }
                JkLog.debug("Check ping on %s returned fail code : %s. Waiting %s ms before next attemp", url,
                        statusCode, sleepMillis);
                connection.disconnect();
                JkUtilsSystem.sleep(sleepMillis);
            } catch (Exception e) {
                JkLog.debug("Error pinging %s : %s. Sleep %s millis before next attempt", url ,e.getMessage(),
                        sleepMillis);
                JkUtilsSystem.sleep(sleepMillis);
            }
        }
        throw new IllegalStateException("Request " + url + " failed with status code " + statusCode +
                " for more than " + timeoutMillis +  " millis.");

    }

    private static int responseCodeOrMinusOneOnTimeout(HttpURLConnection connection) throws IOException {
        try {
            return connection.getResponseCode();
        } catch (SocketTimeoutException e) {
            return -1;
        }
    }

    /**
     * Sends a GET request to the specified URL and returns <code>true</code> if it answers with a 2xx or 3xx
     * status code. Returns <code>false</code> if the connection is refused or times out (500 ms).
     *
     * @param log If <code>true</code>, the request and its status code are printed on the standard output.
     * @throws UncheckedIOException on other I/O errors.
     */
    public static boolean isStatusOk(String url, boolean log) {
        try {
            URL actualUrl = new URL(url);
            HttpURLConnection connection = (HttpURLConnection) actualUrl.openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(500);
            connection.setReadTimeout(500);
            if (log) {
                System.out.printf("Pinging %s ...%n", url);
            }
            Thread.yield();
            connection.connect();
            int statusCode = connection.getResponseCode();
            if (log) {
                System.out.printf(" result status %s%n", statusCode);
            }
            return isOK(statusCode);
        } catch (ConnectException | SocketTimeoutException e) {
           return false;  // can't connect may mean no server listen
        } catch (ProtocolException | MalformedURLException e) {
            throw new IllegalStateException(e);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Same as {@link #isStatusOk(String, boolean)} but returns <code>false</code> instead of throwing an exception.
     */
    public static boolean isAvailableAndOk(String url, boolean log) {
        try {
            return isStatusOk(url, log);
        } catch (RuntimeException e) {
            JkLog.debug("Error while pinging %s : %s", url, e.getMessage());
            return false;
        }
    }

    /**
     * Returns <code>true</code> if a connection can be opened on the specified host and port.
     *
     * @param hostAndPort The host and port, in the format "host:port".
     * @param millis      The connection timeout, in milliseconds.
     */
    public static boolean checkPortOpen(String hostAndPort, int millis) {
        String[] hostPort = hostAndPort.split(":");
        int portNum = Integer.parseInt(hostPort[1]);
        return checkPortOpen(hostPort[0], portNum, millis);
    }

    /**
     * Returns <code>true</code> if a connection can be opened on the specified host and port within the specified
     * timeout.
     */
    public static boolean checkPortOpen(String host, int port, int timeoutMillis) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), timeoutMillis);
            return true; // If connect() succeeds, the port is open
        } catch (IOException e) {
            return false; // If connect() fails, the port is closed
        }
    }

    /**
     * Returns a free local port within the specified range, both bounds included. The search starts at a random port
     * of the range, so that processes looking for a port at the same time, as parallel test JVMs, rarely get the same
     * one before binding it.
     *
     * @throws IllegalStateException if no port of the range is free.
     */
    public static int findFreePort(int from, int to) {
        int size = to - from + 1;
        int offset = ThreadLocalRandom.current().nextInt(size);
        for (int i = 0; i < size; i++) {
            int port = from + (offset + i) % size;
            try (ServerSocket serverSocket = new ServerSocket(port)) {
                return port;
            } catch (IOException e) {
                JkLog.verbose("Tested port %s is already in use", port);
            }
        }
        throw new IllegalStateException("No free port found between " + from + " and " + to);
    }

    private static boolean isOK(int statusCode) {
        return statusCode >= 200 && statusCode < 400;
    }

    private static long sinceStart(long startTime) {
        return System.currentTimeMillis() - startTime;
    }
}
