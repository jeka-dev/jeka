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
import dev.jeka.plugins.centralportal.JkCentralPortalPublisher.StatusResponse;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class StatusResponseTest {

    @Test
    void of_failedDeployment_readsAllFields() {
        StatusResponse response = parse("""
                {"deploymentId": "28570f16-da32", "deploymentName": "my-bundle", "deploymentState": "FAILED",
                 "purls": ["pkg:maven/org.acme/lib@1.0"], "unknown": 1,
                 "errors": {"pkg:maven/org.acme/lib@1.0": ["Missing signature", "Missing javadoc"]}}
                """);

        assertEquals("28570f16-da32", response.deploymentId);
        assertEquals("my-bundle", response.deploymentName);
        assertEquals(JkCentralPortalPublisher.FAILED_STATUS, response.deploymentState);
        assertEquals(List.of("pkg:maven/org.acme/lib@1.0"), response.purls);
        assertEquals(List.of("[Missing signature, Missing javadoc]"), response.errorList());
        assertEquals(Map.of("pkg:maven/org.acme/lib@1.0", List.of("Missing signature", "Missing javadoc")),
                Json.parseObject(response.toString()).get("errors"));
    }

    @Test
    void of_pendingDeployment_missingFieldsAreEmpty() {
        StatusResponse response = parse("{\"deploymentId\": \"x\", \"deploymentState\": \"PENDING\", \"purls\": null}");

        assertEquals("PENDING", response.deploymentState);
        assertNull(response.deploymentName);
        assertTrue(response.purls.isEmpty());
        assertTrue(response.errorList().isEmpty());
    }

    private static StatusResponse parse(String json) {
        return StatusResponse.of(Json.parseObject(json));
    }
}
