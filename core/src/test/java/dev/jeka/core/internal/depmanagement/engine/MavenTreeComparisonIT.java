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

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Checks that the native engine, in Maven mode, resolves the same trees as <code>mvn dependency:tree</code>.
 * The Maven trees are recorded in <code>maven-trees/</code> (see {@link MavenTrees}), so Maven is not needed here.
 * A tree depending on the platform is compared only on the platforms it is recorded for.
 * The dependencies are fetched from Maven Central.
 */
class MavenTreeComparisonIT {

    @TestFactory
    Stream<DynamicTest> nativeTree_sameAsMaven() throws IOException, URISyntaxException {
        Path dir = Paths.get(MavenTreeComparisonIT.class.getResource("maven-trees").toURI());
        return MavenTrees.casesForCurrentPlatform(dir).stream().map(treeCase ->
                DynamicTest.dynamicTest(treeCase.name(), () -> {
                    Path file = treeCase.file();
                    assumeTrue(file != null, () -> "No Maven tree of " + treeCase.name() + " recorded for "
                            + MavenTrees.currentPlatform() + ". Record one with MavenTrees#main.");
                    List<String> mavenTree = MavenTrees.read(file);
                    List<String> nativeTree = MavenTrees.nativeTree(MavenTrees.directDependencies(mavenTree));
                    assertEquals(String.join("\n", mavenTree), String.join("\n", nativeTree),
                            "Native tree differs from Maven's one for " + file.getFileName());
                }));
    }

}
