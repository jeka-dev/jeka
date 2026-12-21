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


package dev.jeka.plugins.owasp;

import dev.jeka.core.api.project.JkProject;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JkOwaspTest {

    @Test
    void settings_defaults_noOssIndexNoExternalTools() {
        Map<String, String> settings = owasp().settings();
        assertEquals("true", settings.get("odc.autoupdate"));
        assertEquals("false", settings.get("analyzer.ossindex.enabled"));
        assertEquals("false", settings.get("analyzer.assembly.enabled"));
        assertEquals("false", settings.get("analyzer.node.audit.enabled"));
        assertFalse(settings.containsKey("nvd.api.key"));
        assertTrue(settings.get("data.directory").endsWith("owasp-dependency-check"), settings.toString());
    }

    @Test
    void settings_keyCredentialsAndOverride() {
        Map<String, String> settings = owasp()
                .setNvdApiKey("my-key")
                .setOssIndexCredentials("me", "secret")
                .setSuppressionFile(Path.of("suppressions.xml"))
                .setSetting("analyzer.central.enabled", "false")
                .setSetting("analyzer.assembly.enabled", "true")
                .settings();
        assertEquals("my-key", settings.get("nvd.api.key"));
        assertEquals("true", settings.get("analyzer.ossindex.enabled"));
        assertEquals("me", settings.get("analyzer.ossindex.user"));
        assertTrue(settings.get("suppression.file").endsWith("suppressions.xml"));
        assertEquals("false", settings.get("analyzer.central.enabled"));
        assertEquals("true", settings.get("analyzer.assembly.enabled"), "Extra settings override");
    }

    @Test
    void effectiveScore_scoreOrSeverity() {
        assertEquals(9.8, vulnerability(9.8, "CRITICAL").effectiveScore());
        assertEquals(9.0, vulnerability(null, "CRITICAL").effectiveScore());
        assertEquals(7.0, vulnerability(null, "high").effectiveScore());
        assertEquals(4.0, vulnerability(null, "MODERATE").effectiveScore());
        assertEquals(0, vulnerability(null, "").effectiveScore());
    }

    @Test
    void atLeast_filtersOnThreshold() {
        List<JkOwasp.Vulnerability> all = List.of(vulnerability(9.8, "CRITICAL"), vulnerability(5.3, "MEDIUM"),
                vulnerability(null, "HIGH"));
        assertEquals(2, JkOwasp.atLeast(all, 7).size());
        assertEquals(3, JkOwasp.atLeast(all, 0).size());
        assertTrue(JkOwasp.atLeast(all, 11).isEmpty(), "11 never fails");
    }

    @Test
    void analyze_noJar_nothingToDo() {
        assertTrue(owasp().analyze(List.of(), "app", Path.of("out")).isEmpty());
    }

    private static JkOwasp.Vulnerability vulnerability(Double score, String severity) {
        return new JkOwasp.Vulnerability("lib.jar", "CVE-2000-0001", score, severity);
    }

    private static JkOwasp owasp() {
        return JkOwasp.of(JkProject.of().dependencyResolver);
    }

}
