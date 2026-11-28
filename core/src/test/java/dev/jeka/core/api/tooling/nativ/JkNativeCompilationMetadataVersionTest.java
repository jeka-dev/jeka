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

package dev.jeka.core.api.tooling.nativ;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class JkNativeCompilationMetadataVersionTest {

    // Excerpt of org.hibernate.orm/hibernate-core/index.json in graalvm-reachability-metadata 1.1.20
    private static final String HIBERNATE_INDEX = "[\n" +
            "  { \"latest\": true, \"metadata-version\": \"8.0.0.Beta1\", \"tested-versions\": [\"8.0.0.Beta1\"] },\n" +
            "  { \"metadata-version\": \"8.0.0.Alpha1\", \"tested-versions\": [\"8.0.0.Alpha1\"] },\n" +
            "  { \"default-for\": \"7\\\\.[34]\\\\..*\", \"metadata-version\": \"7.3.0.Final\",\n" +
            "    \"tested-versions\": [\"7.3.0.Final\"] },\n" +
            "  { \"default-for\": \"7\\\\.2\\\\..*\", \"metadata-version\": \"7.2.0.Final\",\n" +
            "    \"tested-versions\": [\"7.2.0.Final\", \"7.2.1.Final\", \"7.3.0.CR1\"] },\n" +
            "  { \"default-for\": \"6\\\\.6\\\\..*\", \"metadata-version\": \"6.6.0.Final\" }\n" +
            "]\n";

    @TempDir
    Path artifactDir;

    @Test
    void findMetadataVersion_followsIndex() throws IOException {
        createDirs("6.6.0.Final", "7.2.0.Final", "7.3.0.Final", "8.0.0.Alpha1", "8.0.0.Beta1");
        Files.write(artifactDir.resolve("index.json"), HIBERNATE_INDEX.getBytes());

        // Exact folder
        assertEquals("7.3.0.Final", JkNativeCompilation.findMetadataVersion(artifactDir, "7.3.0.Final"));
        // Tested version, even a pre-release
        assertEquals("7.2.0.Final", JkNativeCompilation.findMetadataVersion(artifactDir, "7.3.0.CR1"));
        // 'default-for', not the latest pre-release
        assertEquals("7.3.0.Final", JkNativeCompilation.findMetadataVersion(artifactDir, "7.4.15.Final"));
        assertEquals("7.2.0.Final", JkNativeCompilation.findMetadataVersion(artifactDir, "7.2.5.Final"));
        // No match in the index: the highest release, not the latest pre-release
        assertEquals("7.3.0.Final", JkNativeCompilation.findMetadataVersion(artifactDir, "9.1.0.Final"));
        // A pre-release requested accepts the latest pre-release
        assertEquals("8.0.0.Beta1", JkNativeCompilation.findMetadataVersion(artifactDir, "8.0.0.CR1"));
    }

    @Test
    void findMetadataVersion_withoutIndex_skipsPreReleases() throws IOException {
        createDirs("2.1.0", "2.5.0-Beta1", "2.5.0-Beta2");

        assertEquals("2.1.0", JkNativeCompilation.findMetadataVersion(artifactDir, "2.2.0"));
        assertEquals("2.5.0-Beta2", JkNativeCompilation.findMetadataVersion(artifactDir, "2.5.0-RC1"));
        assertEquals("2.5.0-Beta1", JkNativeCompilation.findMetadataVersion(artifactDir, "2.5.0-Beta1"));
    }

    @Test
    void findMetadataVersion_onlyPreReleases_returnsNullForARelease() throws IOException {
        createDirs("1.0.0-M1");

        assertNull(JkNativeCompilation.findMetadataVersion(artifactDir, "1.0.0"));
    }

    @Test
    void isPreRelease() {
        assertTrue(JkNativeCompilation.isPreRelease("8.0.0.Beta1"));
        assertTrue(JkNativeCompilation.isPreRelease("2.5.0-Beta2"));
        assertTrue(JkNativeCompilation.isPreRelease("7.3.0.CR1"));
        assertTrue(JkNativeCompilation.isPreRelease("6.0.0-M3"));
        assertTrue(JkNativeCompilation.isPreRelease("1.0-SNAPSHOT"));
        assertTrue(JkNativeCompilation.isPreRelease("3.0.0-RC2"));
        assertFalse(JkNativeCompilation.isPreRelease("7.3.0.Final"));
        assertFalse(JkNativeCompilation.isPreRelease("4.0.6"));
        assertFalse(JkNativeCompilation.isPreRelease("1.2.3.RELEASE"));
        assertFalse(JkNativeCompilation.isPreRelease("33.4.0-jre"));
    }

    private void createDirs(String... names) throws IOException {
        for (String name : names) {
            Files.createDirectories(artifactDir.resolve(name));
        }
    }

}
