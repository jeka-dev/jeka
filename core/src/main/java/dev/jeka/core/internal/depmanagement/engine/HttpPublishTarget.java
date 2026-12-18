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

import dev.jeka.core.api.depmanagement.JkRepo;
import dev.jeka.core.api.system.JkLog;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.UnknownHostException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.channels.UnresolvedAddressException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.function.Supplier;

/**
 * A remote Maven repository to publish into, over HTTP: files are uploaded with <code>PUT</code>, with the
 * repository's credentials and headers, as the native resolver downloads them.
 * <p>
 * Requests failing on a timeout, a lost connection or an HTTP 5xx response are retried, up to 3 attempts in all.
 * Requests throttled with an HTTP 429 are retried longer, about a minute, as downloads are. Other errors fail at once.
 */
final class HttpPublishTarget implements PublishTarget {

    private static final int MAX_ATTEMPTS = 3;

    // Delay before the first retry, doubled at each retry. Not final, so that tests can shorten it.
    Duration retryDelay = Duration.ofMillis(500);

    private final JkRepo repo;

    private final String baseUrl;

    HttpPublishTarget(JkRepo repo) {
        this.repo = repo;
        String url = repo.getUrl().toString();
        this.baseUrl = url.endsWith("/") ? url : url + "/";
    }

    @Override
    public boolean exists(String path) {
        String url = location(path);
        HttpResponse<Void> response = send(url,
                () -> RepoClient.newRequest(repo, url).method("HEAD", HttpRequest.BodyPublishers.noBody()).build(),
                HttpResponse.BodyHandlers.discarding());
        int status = response.statusCode();
        if (status == 405 || status == 501) {  // HEAD not supported by the server
            response = send(url, () -> RepoClient.newRequest(repo, url).GET().build(),
                    HttpResponse.BodyHandlers.discarding());
            status = response.statusCode();
        }
        if (isSuccess(status)) {
            return true;
        }
        if (status == 404 || status == 410) {
            return false;
        }
        throw failure("check", url, status);
    }

    @Override
    public InputStream openIfExists(String path) {
        String url = location(path);
        HttpResponse<InputStream> response = send(url, () -> RepoClient.newRequest(repo, url).GET().build(),
                HttpResponse.BodyHandlers.ofInputStream());
        int status = response.statusCode();
        if (isSuccess(status)) {
            return response.body();
        }
        closeQuietly(response.body());
        if (status == 404 || status == 410) {
            return null;
        }
        throw failure("download", url, status);
    }

    @Override
    public void put(Path source, String path, boolean overwrite) {
        String url = location(path);
        if (!overwrite && exists(path)) {
            throw new IllegalStateException(url + " already exists: it cannot be overwritten.");
        }
        HttpResponse<String> response = send(url, () -> {
            try {
                return RepoClient.newRequest(repo, url)
                        .header("Content-Type", "application/octet-stream")
                        .PUT(HttpRequest.BodyPublishers.ofFile(source))
                        .build();
            } catch (FileNotFoundException e) {
                throw new UncheckedIOException(e);
            }
        }, HttpResponse.BodyHandlers.ofString());
        if (!isSuccess(response.statusCode())) {
            throw failure("upload", url, response.statusCode());
        }
    }

    @Override
    public String location(String path) {
        return baseUrl + path;
    }

    private <T> HttpResponse<T> send(String url, Supplier<HttpRequest> request,
                                     HttpResponse.BodyHandler<T> bodyHandler) {
        Duration delay = retryDelay;
        for (int attempt = 1; ; attempt++) {
            String failure;
            try {
                HttpResponse<T> response = RepoClient.httpClient().send(request.get(), bodyHandler);
                int status = response.statusCode();
                if (!isRetryable(status, attempt)) {
                    return response;
                }
                failure = "HTTP " + status;
                if (response.body() instanceof InputStream body) {
                    closeQuietly(body);
                }
            } catch (IOException e) {
                if (isUnknownHost(e)) {
                    throw new IllegalStateException("Cannot reach " + url + ": unknown host.", e);
                }
                if (attempt >= MAX_ATTEMPTS) {
                    throw new UncheckedIOException("Cannot reach " + url + " (" + attempt + " attempts)", e);
                }
                failure = e.toString();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted while publishing to " + url, e);
            }
            JkLog.verbose("Request to %s failed: %s. Retrying in %s ms.", url, failure, delay.toMillis());
            sleep(delay, url);
            delay = delay.multipliedBy(2);
        }
    }

    // Too many requests (429) and server errors are retried, a limited number of times
    private static boolean isRetryable(int status, int attempt) {
        if (status != 429 && status < 500) {
            return false;
        }
        return attempt < (status == 429 ? RepoClient.MAX_THROTTLED_ATTEMPTS : MAX_ATTEMPTS);
    }

    private static void sleep(Duration delay, String url) {
        try {
            Thread.sleep(delay.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while publishing to " + url, e);
        }
    }

    private IllegalStateException failure(String action, String url, int status) {
        String hint = "";
        if (status == 401 || status == 403) {
            hint = " Check the credentials of repository " + repo.getUrl() + ".";
        } else if (status == 409) {
            hint = " The repository refused the file: it may already exist on a repository that forbids redeployment,"
                    + " or the repository may not accept this version (e.g. a snapshot on a release repository)."
                    + " To publish snapshots without overwriting files, set jeka.repos.publish.unique-snapshot=true"
                    + " (jeka.repos.<name>.unique-snapshot=true for a named repository).";
        } else if (status == 429) {
            hint = " The repository is rate-limiting requests: publish again later.";
        }
        return new IllegalStateException("Cannot " + action + " " + url + ": HTTP " + status + "." + hint);
    }

    private static boolean isSuccess(int status) {
        return status >= 200 && status < 300;
    }

    private static boolean isUnknownHost(Throwable e) {
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof UnknownHostException || cause instanceof UnresolvedAddressException) {
                return true;
            }
        }
        return false;
    }

    private static void closeQuietly(InputStream in) {
        try {
            in.close();
        } catch (IOException e) {
            JkLog.verbose("Cannot close response: %s", e.getMessage());
        }
    }

}
