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

package dev.jeka.plugins.centralportal;

import dev.jeka.core.internal.marshalling.json.Json;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.internal.http.HttpResponse;
import dev.jeka.core.internal.http.HttpRequest;
import dev.jeka.core.internal.utils.SystemUtils;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Client of the Sonatype Central Portal publisher REST API. It uploads deployment bundles to Maven Central and
 * monitors the state of the resulting deployments.
 * <p>
 * Bundles are created with {@link JkCentralPortalBundler}. They can be published automatically, or wait for a manual
 * release from the Central Portal web UI.
 */
public class JkCentralPortalPublisher {

    private static final String UPLOAD_URL = "https://central.sonatype.com/api/v1/publisher/upload";

    private static final String STATUS_URL = "https://central.sonatype.com/api/v1/publisher/status";

    /** Deployment state: the bundle is valid and waits to be published. */
    public static final String VALIDATED_STATUS = "VALIDATED";

    /** Deployment state: the bundle is being published to Maven Central. */
    public static final String PUBLISHING_STATUS = "PUBLISHING";

    /** Deployment state: the bundle is published to Maven Central. */
    public static final String PUBLISHED_STATUS = "PUBLISHED";

    /** Deployment state: the validation or the publication failed. */
    public static final String FAILED_STATUS = "FAILED";

    private static final List<String> STATUSES = Arrays.asList(
            "PENDING",
            "VALIDATING",
            VALIDATED_STATUS,
            PUBLISHING_STATUS,
            PUBLISHED_STATUS,
            FAILED_STATUS);

    private static final List<String> PUBLISH_SUCCESS_STATUS = Arrays.asList(PUBLISHING_STATUS, PUBLISHED_STATUS);

    private final String username;

    private final String password;

    private JkCentralPortalPublisher(String username, String password) {
        this.username = username;
        this.password = password;
    }

    /**
     * Creates a {@code JkCentralPortalPublisher} that authenticates with the specified Central Portal user token.
     *
     * @param username the user name of the Central Portal token
     * @param password the password of the Central Portal token
     */
    public static JkCentralPortalPublisher of(String username, String password) {
        return new JkCentralPortalPublisher(username, password);
    }

    /**
     * Uploads the specified bundle to Central Portal.
     *
     * @param automatic if <code>true</code>, the bundle is released to Maven Central once validated, without
     *                  manual intervention.
     * @return the deployment id
     */
    String publish(Path bundle, boolean automatic) {
        try {
            return doPublish(bundle, automatic);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Fetches the current status of the specified deployment from Central Portal.
     *
     * @param deploymentId the id of the deployment
     * @throws UncheckedIOException if an I/O error occurs
     * @throws IllegalStateException if the server responds with an error
     */
    public StatusResponse getStatus(String deploymentId) {
        try {
            return doGetStatus(deploymentId);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Waits until the specified deployment is validated, that is in state {@value #VALIDATED_STATUS},
     * {@value #PUBLISHING_STATUS} or {@value #PUBLISHED_STATUS}. The status is checked every 5 seconds.
     *
     * @param deploymentId   the id of the deployment to monitor
     * @param timeoutSeconds the maximum time to wait, in seconds
     * @throws IllegalStateException if the deployment fails or the timeout is reached
     */
    public void waitUntilValidate(String deploymentId, int timeoutSeconds) {
        List<String> successStatuses = new ArrayList<>(PUBLISH_SUCCESS_STATUS);
        successStatuses.add(VALIDATED_STATUS);
        waitUntil(deploymentId, timeoutSeconds, 5, successStatuses);
    }

    /**
     * Waits until the specified deployment is in state {@value #PUBLISHING_STATUS} or {@value #PUBLISHED_STATUS}.
     * The status is checked every 7 seconds.
     *
     * @param deploymentId   the id of the deployment to monitor
     * @param timeoutSeconds the maximum time to wait, in seconds
     * @throws IllegalStateException if the deployment fails or the timeout is reached
     */
    public void waitUntilPublishing(String deploymentId, int timeoutSeconds) {
        waitUntil(deploymentId, timeoutSeconds, 7, PUBLISH_SUCCESS_STATUS);
    }

    private void waitUntil(String deploymentId, int timeoutSecond, int elapseRetrySecond, List<String> statuses) {
        try {
            doWaitUntil(deploymentId, timeoutSecond, elapseRetrySecond, statuses);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void doWaitUntil(String deploymentId, int timeoutSecond, int elapseRetrySecond, List<String> statuses)
            throws IOException {

        long start = System.currentTimeMillis();
        StatusResponse status = null;
        while (System.currentTimeMillis() - start < timeoutSecond * 1000L) {
            status = getStatus(deploymentId);
            JkLog.verbose("Current Status: %s", status);
            if (FAILED_STATUS.equals(status.deploymentState)) {
                throw new IllegalStateException("Deployment " + deploymentId + " has status FAILED: "
                        + status.errorList());
            }
            if (statuses.contains(status.deploymentState)) {
                return;
            }
            SystemUtils.sleep(elapseRetrySecond * 1000L);
        }
        throw new IllegalStateException("Timed out of " + timeoutSecond + "s waiting for deployment status of "
                + deploymentId + ". " + "Last status was: " + status);
    }

    private StatusResponse doGetStatus(String deploymentId) throws IOException {
        String url = STATUS_URL + "?id=" + deploymentId;

        HttpResponse response = HttpRequest.of(url, "POST")
                .customize(connection -> connection.setUseCaches(false))
                .addHeader("Authorization", authorizationHeader())
                .execute();

        if (response.isError()) {
            final String msg = String.format("Error getting status of deploymentId: %s, status code: %s," +
                                " message: %s", deploymentId, response.getStatusCode(), response.getBody());
            throw new IllegalStateException(msg);
        }

        // Read the response
        StatusResponse statusResponse = StatusResponse.of(Json.parseObject(response.getBody()));
        JkLog.verbose("Deployment status for %s: %s ", deploymentId, statusResponse.deploymentState);
        return statusResponse;
    }

    private String doPublish(Path bundle, boolean automatic) throws IOException {

        String url = UPLOAD_URL + (automatic ? "?publishingType=AUTOMATIC" : "");

        HttpResponse response = HttpRequest.ofMultipart(url)
                .addHeader("Authorization", authorizationHeader())
                .addMultipartFile("bundle", bundle)
                .execute();

        if (response.isError()) {
            final String msg = String.format("Error publishing bundle. on: %s responded status code: %s, message: %s",
                    UPLOAD_URL, response.getStatusCode(), response.getBody());
            throw new IllegalStateException(msg);
        }

        // The body is supposed to contain the deploymentId
        return response.getBody();
    }

    private String authorizationHeader() {
        String encoded = Base64.getEncoder().encodeToString((username + ":" + password).getBytes());
        return "Bearer " + encoded;
    }

    /**
     * Status of a deployment, as returned by the Central Portal API.
     */
    public static class StatusResponse {

        /** The id of the deployment. */
        public String deploymentId;

        /** The name of the deployment. */
        public String deploymentName;

        /** The state of the deployment, such as {@value JkCentralPortalPublisher#VALIDATED_STATUS}. */
        public String deploymentState;

        /** The package URLs of the deployed components. */
        public List<String> purls = new ArrayList<>();

        /** The errors reported for the deployment. */
        public Map<String, Object> errors = new HashMap<>();

        @SuppressWarnings("unchecked")
        static StatusResponse of(Map<String, Object> json) {
            StatusResponse result = new StatusResponse();
            result.deploymentId = (String) json.get("deploymentId");
            result.deploymentName = (String) json.get("deploymentName");
            result.deploymentState = (String) json.get("deploymentState");
            if (json.get("purls") instanceof List<?> purls) {
                result.purls = (List<String>) purls;
            }
            if (json.get("errors") instanceof Map<?, ?> errors) {
                result.errors = (Map<String, Object>) errors;
            }
            return result;
        }

        @Override
        public String toString() {
            Map<String, Object> json = new LinkedHashMap<>();
            json.put("deploymentId", deploymentId);
            json.put("deploymentName", deploymentName);
            json.put("deploymentState", deploymentState);
            json.put("purls", purls);
            json.put("errors", errors);
            return Json.toJson(json);
        }

        /**
         * Returns the reported errors as a list of strings.
         */
        public List<String> errorList() {
            return errors.values().stream()
                    .map(Objects::toString)
                    .collect(Collectors.toList());
        }
    }
}
