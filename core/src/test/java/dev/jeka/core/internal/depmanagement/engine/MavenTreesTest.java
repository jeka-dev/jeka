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

import dev.jeka.core.api.file.JkPathTree;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class MavenTreesTest {

    @Test
    void casesForCurrentPlatform_prefersCurrentPlatformTree_andSkipsSetsOfOtherPlatformsOnly() throws Exception {
        Path dir = Files.createTempDirectory("maven-trees-test");
        try {
            String current = MavenTrees.currentPlatform();
            Files.writeString(dir.resolve("generic.txt"), "");
            Files.writeString(dir.resolve("both.txt"), "");
            Files.writeString(dir.resolve("both@" + current + ".txt"), "");
            Files.writeString(dir.resolve("other@other-os-arch.txt"), "");

            Map<String, Path> cases = MavenTrees.casesForCurrentPlatform(dir).stream()
                    .collect(Collectors.toMap(MavenTrees.TreeCase::name,
                            treeCase -> treeCase.file() == null ? dir.resolve("NONE") : treeCase.file()));

            assertEquals(List.of("both", "generic", "other"), cases.keySet().stream().sorted().toList());
            assertEquals(dir.resolve("generic.txt"), cases.get("generic"));
            assertEquals(dir.resolve("both@" + current + ".txt"), cases.get("both"));
            assertEquals(dir.resolve("NONE"), cases.get("other"));
        } finally {
            JkPathTree.of(dir).deleteRoot();
        }
    }

    @Test
    void currentPlatform_isOsAndNormalizedArch() {
        String platform = MavenTrees.currentPlatform();

        assertTrue(platform.matches("[a-z0-9]+-[a-z0-9_]+"), platform);
        assertNull(MavenTrees.platformOf(Path.of("quarkus.txt")));
        assertEquals("linux-x86_64", MavenTrees.platformOf(Path.of("quarkus@linux-x86_64.txt")));
    }

}
