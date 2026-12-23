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

import dev.jeka.core.api.depmanagement.JkVersion;
import dev.jeka.core.internal.http.HttpRequest;
import dev.jeka.core.internal.marshalling.json.Json;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.tooling.git.JkGit;
import dev.jeka.core.internal.utils.StringUtils;
import dev.jeka.core.internal.utils.SystemUtils;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

class SdkmanPublisher {

    private static final long MAX_WAIT_MS = 120 * 60 * 1000;

    private static final long DELAY_MS = 60 * 1000;

    private static final String RELEASE_URL = "https://vendors.sdkman.io/release";

    private static final String DEFAULT_URL = "https://vendors.sdkman.io/default";

    private static final String CONSUMER_KEY_ENV_VAR = "SDKMAN_KEY";

    private static final String TOKEN_ENV_VAR = "SDKMAN_TOKEN";

    private static final String VERSION_ENV_VAR =  "SDKMAN_CANDIDATE_VERSION";

    private static final String CANDIDATE = "jeka";

    static void publishOnVersionTag() {
        String version = System.getenv(VERSION_ENV_VAR);

        // If the version is not explicitly provided, compute it from hit
        if (version == null) {
            List<String> tags = JkGit.of().getTagsOnCurrentCommit();
            if (tags.isEmpty()) {
                JkLog.info("No tags on current commit: won't publish.");
                return;
            }
            version = tags.get(0);
        }

        // Check version is semVer
        JkVersion parsedVersion = JkVersion.of(version);
        if (!parsedVersion.isDigitsOnly() || parsedVersion.toItems().size() != 3) {
            JkLog.info("Current tag %s is not a semVer version: won't publish.", version);
            return;
        }

        String path = String.format("/maven2/dev/jeka/jeka-core/%s/jeka-core-%s-sdkman.zip", version, version);
        String url = "https://repo1.maven.org" + path;   // the URL that SDKMAN downloads

        // Ask repo1.maven.org only once the zip is on Maven Central: its CDN caches a 'not found' answer, and an
        // answer cached before the zip arrives can be served for hours (0.12.0 release). repo.maven.apache.org
        // serves the same content through another CDN.
        long deadline = System.nanoTime() + MAX_WAIT_MS * 1_000_000;
        boolean found = waitFor("https://repo.maven.apache.org" + path, deadline) && waitFor(url, deadline);
        if (!found) {
            JkLog.error("Artifact %s not deployed after %s min. SdkMan deployment aborted.", url, MAX_WAIT_MS/(1000*60));
            System.exit(1);
        }
        release(url, version);
        setAsDefault(version);
    }

    // Returns true once the specified URL answers with a success status code, false if the deadline passes before.
    private static boolean waitFor(String url, long deadlineNanos) {
        while (true) {
            JkLog.info("Checking presence of %s ...", url);
            int statusCode = HttpRequest.of(url, "HEAD").execute().getStatusCode();
            if (statusCode < 400) {
                JkLog.info("Found!");
                return true;
            }
            if (System.nanoTime() + DELAY_MS * 1_000_000 > deadlineNanos) {
                return false;
            }
            JkLog.info("Still not present (HTTP %s). Wait %ss before retrying ...", statusCode, DELAY_MS/1000);
            SystemUtils.sleep(DELAY_MS);
        }
    }

    private static void release(String url, String version) {
        request("POST", RELEASE_URL, url, version);
    }

    private static void setAsDefault(String version) {
        request("PUT", DEFAULT_URL, null, version);
    }

    private static void request(String method, String sdkmanUrl, String candidateUrl, String version) {
        JkLog.info("Posting Jeka %s to %s...", version, sdkmanUrl);
        String body = Json.toJson(body(version, candidateUrl));
        HttpRequest.of(sdkmanUrl, method)
                .addHeader("Consumer-Key", System.getenv(CONSUMER_KEY_ENV_VAR))
                .addHeader("Consumer-Token", System.getenv(TOKEN_ENV_VAR))
                .addHeader("Content-Type", "application/json")
                .addHeader("Accept", "application/json")
                .setBody(body)
                .execute()
                .assertNoError();
    }

    // Without url when null
    private static Map<String, Object> body(String version, String url) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("candidate", CANDIDATE);
        result.put("version", version);
        result.put("url", url);
        return result;
    }
}
