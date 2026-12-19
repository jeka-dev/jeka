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

package dev.jeka.core.api.tooling.nativeimage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/*
 * The folder selected in index.json must be the one the GraalVM build tools select (Native Build Tools 1.1.18,
 * with 'useLatestConfigWhenVersionIsUntested', as the Maven and Gradle plugins query the repository).
 * The first cases are the fixtures of SingleModuleJsonVersionToConfigDirectoryIndexTest of the build tools.
 */
class JkNativeCompilationMetadataVersionTest {

    // artifact-1/com.foo/bar of the build tools tests
    private static final String ARTIFACT_1 = "[\n" +
            "  { \"tested-versions\": [\"1.0\", \"1.1\", \"1.2\", \"1.3\"], \"metadata-version\": \"1.0\" },\n" +
            "  { \"tested-versions\": [\"2.0\", \"2.1\"], \"metadata-version\": \"2.0\", \"latest\": true, " +
            "\"override\": true }\n" +
            "]";

    // artifact-2/com.foo/bar of the build tools tests
    private static final String ARTIFACT_2 = "[\n" +
            "  { \"tested-versions\": [\"1.0\"], \"metadata-version\": \"1.0\", \"default-for\": \"1\\\\..*\" },\n" +
            "  { \"tested-versions\": [\"2.0\", \"2.1\"], \"metadata-version\": \"2.0\", \"latest\": true }\n" +
            "]";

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
    Path moduleDir;

    @Test
    void select_artifact1() throws IOException {
        List<JkNativeCompilation.IndexEntry> index = index(ARTIFACT_1);

        assertEquals("1.0", select(index, "1.0"));
        assertEquals("1.0", select(index, "1.3"));
        assertEquals("2.0", select(index, "2.0"));
        assertTrue(JkNativeCompilation.selectIndexEntry(index, "2.0", null).override);
        assertEquals("2.0", select(index, "2.5"));      // untested: the latest
        assertEquals("2.0", select(index, "123"));
    }

    @Test
    void select_artifact2_defaultFor() throws IOException {
        List<JkNativeCompilation.IndexEntry> index = index(ARTIFACT_2);

        assertEquals("1.0", select(index, "1.0"));
        assertEquals("1.0", select(index, "1.1"));      // default-for, before the latest
        assertEquals("2.0", select(index, "2.0"));
        assertEquals("2.0", select(index, "2.1"));
        assertEquals("2.0", select(index, "123"));
    }

    // As the build tools: only index.json counts, and the 'latest' entry applies even if it is a pre-release
    @Test
    void select_hibernate() throws IOException {
        List<JkNativeCompilation.IndexEntry> index = index(HIBERNATE_INDEX);

        assertEquals("7.3.0.Final", select(index, "7.3.0.Final"));
        assertEquals("7.2.0.Final", select(index, "7.3.0.CR1"));    // tested-versions
        assertEquals("7.3.0.Final", select(index, "7.4.15.Final")); // default-for
        assertEquals("7.2.0.Final", select(index, "7.2.5.Final"));
        assertEquals("6.6.0.Final", select(index, "6.6.3.Final"));
        assertEquals("8.0.0.Beta1", select(index, "9.1.0.Final"));  // untested: the latest, even a pre-release
    }

    @Test
    void select_forcedVersion() throws IOException {
        List<JkNativeCompilation.IndexEntry> index = index(HIBERNATE_INDEX);

        assertEquals("7.2.0.Final", JkNativeCompilation.selectIndexEntry(index, "7.4.15.Final", "7.2.1.Final")
                .metadataVersion);                                   // tested-versions of the forced version
        assertEquals("6.6.0.Final", JkNativeCompilation.selectIndexEntry(index, "7.4.15.Final", "6.6.9")
                .metadataVersion);                                   // default-for of the forced version
        assertNull(JkNativeCompilation.selectIndexEntry(index, "7.4.15.Final", "5.0"));  // no latest fallback
    }

    @Test
    void select_noMatchAndNoLatest_returnsNull() throws IOException {
        List<JkNativeCompilation.IndexEntry> index = index(
                "[{ \"tested-versions\": [\"1.0\"], \"metadata-version\": \"1.0\" }]");

        assertNull(JkNativeCompilation.selectIndexEntry(index, "2.0", null));
    }

    @Test
    void readIndex_noIndexFile_returnsEmpty() {
        assertTrue(JkNativeCompilation.readIndex(moduleDir).isEmpty());
    }

    private List<JkNativeCompilation.IndexEntry> index(String json) throws IOException {
        Files.writeString(moduleDir.resolve("index.json"), json);
        return JkNativeCompilation.readIndex(moduleDir);
    }

    private static String select(List<JkNativeCompilation.IndexEntry> index, String version) {
        JkNativeCompilation.IndexEntry entry = JkNativeCompilation.selectIndexEntry(index, version, null);
        return entry == null ? null : entry.metadataVersion;
    }

}
