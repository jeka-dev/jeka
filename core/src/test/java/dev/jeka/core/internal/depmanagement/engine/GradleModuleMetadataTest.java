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

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class GradleModuleMetadataTest {

    @Test
    void jsonParser_readsObjectsArraysStringsAndLiterals() {
        Object parsed = new GradleModuleMetadata.JsonParser("""
                {"a": [1, -2.5e3, true, false, null], "b": {"c": "x\\"y\\\\z\\u0041\\n"}, "e": {}, "f": []}
                """).parse();
        Map<?, ?> map = (Map<?, ?>) parsed;
        assertEquals(List.of("1", "-2.5e3", true, false), ((List<?>) map.get("a")).subList(0, 4));
        assertNull(((List<?>) map.get("a")).get(4));
        assertEquals("x\"y\\zA\n", ((Map<?, ?>) map.get("b")).get("c"));
        assertEquals(Map.of(), map.get("e"));
        assertEquals(List.of(), map.get("f"));
    }

    @Test
    void jsonParser_rejectsMalformedDocuments() {
        assertThrows(IllegalArgumentException.class, () -> new GradleModuleMetadata.JsonParser("{\"a\": }").parse());
        assertThrows(IllegalArgumentException.class, () -> new GradleModuleMetadata.JsonParser("[1, 2").parse());
        assertThrows(IllegalArgumentException.class, () -> new GradleModuleMetadata.JsonParser("{} x").parse());
    }

    @Test
    void read_takesTheConstraintsOfTheRuntimeLibraryVariant() {
        String json = """
                {"variants": [
                  {"name": "sourcesElements", "attributes": {"org.gradle.category": "documentation",
                   "org.gradle.usage": "java-runtime"},
                   "dependencyConstraints": [{"group": "g", "module": "sources", "version": {"requires": "9"}}]},
                  {"name": "apiElements", "attributes": {"org.gradle.category": "library", "org.gradle.usage": "java-api"},
                   "dependencyConstraints": [{"group": "g", "module": "api", "version": {"requires": "9"}}]},
                  {"name": "debugRuntime", "attributes": {"org.gradle.category": "library",
                   "org.gradle.usage": "java-runtime"},
                   "dependencyConstraints": [{"group": "g", "module": "debug", "version": {"requires": "9"}}]},
                  {"name": "releaseRuntime", "attributes": {"org.gradle.category": "library",
                   "org.gradle.usage": "java-runtime"},
                   "dependencyConstraints": [
                     {"group": "g", "module": "a", "version": {"requires": "1.0"}},
                     {"group": "g", "module": "b", "version": {"strictly": "2.0", "requires": "1.5"}},
                     {"group": "g", "module": "c", "version": {"rejects": ["3.0"]}},
                     {"group": "g", "module": "d"}]}
                ]}
                """;
        GradleModuleMetadata.Content content = GradleModuleMetadata.read(json, List.of("jvm"));
        assertEquals(Map.of("g:a", "1.0", "g:b", "2.0"), content.constraints());
        assertNull(content.selected());
        assertTrue(GradleModuleMetadata.read("{}", List.of("jvm")).constraints().isEmpty());
    }

    @Test
    void platformModule_followsThePreferredPlatforms() {
        String json = """
                {"variants": [
                  {"name": "jvmApiElements-published", "attributes": {"org.gradle.usage": "java-api",
                   "org.jetbrains.kotlin.platform.type": "jvm"},
                   "available-at": {"group": "g", "module": "lib-jvm-api", "version": "1"}},
                  {"name": "jvmRuntimeElements-published", "attributes": {"org.gradle.usage": "java-runtime",
                   "org.jetbrains.kotlin.platform.type": "jvm"},
                   "available-at": {"group": "g", "module": "lib-jvm", "version": "1"}}
                ]}
                """;
        assertEquals(ArtifactRef.pom("g", "lib-jvm", "1"),
                GradleModuleMetadata.platformModule(json, List.of("androidJvm", "jvm")));
        assertNull(GradleModuleMetadata.platformModule(json, List.of("js")));
        assertNull(GradleModuleMetadata.platformModule("{\"formatVersion\": \"1.1\"}", List.of("jvm")));
    }

}
