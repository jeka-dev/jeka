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

package dev.jeka.core.api.java;

import dev.jeka.core.api.file.JkPathMatcher;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.file.JkPathTreeSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JkJavadocProcessorTest {

    @Test
    void errorSummary_keepsErrorLinesAndCount() {
        String output = """
                Loading source files for package dev.jeka.core.api.file...
                src\\main\\java\\dev\\jeka\\core\\api\\file\\JkResourceProcessor.java:100: error: missing reference label
                     * @see JkPathMatcher##addInterpolator(PathMatcher, Map)
                       ^
                1 error
                """;

        assertEquals("src\\main\\java\\dev\\jeka\\core\\api\\file\\JkResourceProcessor.java:100: "
                + "error: missing reference label\n1 error", JkJavadocProcessor.errorSummary(output));
    }

    @Test
    void errorSummary_withoutRecognizedError_keepsLastLines() {
        String output = IntStream.rangeClosed(1, 30).mapToObj(i -> "line " + i).collect(Collectors.joining("\n"));

        String summary = JkJavadocProcessor.errorSummary(output);

        assertEquals(20, summary.lines().count());
        assertEquals("line 11", summary.lines().findFirst().orElseThrow());
        assertEquals("line 30", summary.lines().reduce((first, second) -> second).orElseThrow());
    }

    @Test
    void make_validSources_generatesJavadoc(@TempDir Path tempDir) throws Exception {
        Path srcDir = writeSource(tempDir, "/** A class. @see #run() */ public class App { public void run() {} }");
        Path outputDir = tempDir.resolve("javadoc");

        JkJavadocProcessor.of().make(List.of(), JkPathTreeSet.ofRoots(srcDir), outputDir);

        assertTrue(Files.exists(outputDir.resolve("app/App.html")));
    }

    @Test
    void make_javadocError_doesNotFail(@TempDir Path tempDir) throws Exception {
        // The broken reference that made the core Javadoc fail
        Path srcDir = writeSource(tempDir, "/** @see App##run() */ public class App { public void run() {} }");
        Path outputDir = tempDir.resolve("javadoc");

        assertDoesNotThrow(() -> JkJavadocProcessor.of().make(List.of(), JkPathTreeSet.ofRoots(srcDir), outputDir));
    }

    @Test
    void make_javadocErrorAndFailOnError_failsWithTheError(@TempDir Path tempDir) throws Exception {
        Path srcDir = writeSource(tempDir, "/** @see App##run() */ public class App { public void run() {} }");
        Path outputDir = tempDir.resolve("javadoc");

        IllegalStateException e = assertThrows(IllegalStateException.class, () -> JkJavadocProcessor.of()
                .setFailOnError(true).make(List.of(), JkPathTreeSet.ofRoots(srcDir), outputDir));

        assertTrue(e.getMessage().contains("missing reference label"), e.getMessage());
    }

    @Test
    void make_excludedPackage_notDocumented(@TempDir Path tempDir) throws Exception {
        Path srcDir = writeSource(tempDir, "/** An app. */ public class App { }");

        // As jekasrc: excludes its private '_' packages, here a test that javadoc could not compile
        Path testDir = Files.createDirectories(srcDir.resolve("_dev/test"));
        Files.writeString(testDir.resolve("MyTest.java"),
                "package _dev.test;\nimport org.junit.jupiter.api.Test;\npublic class MyTest { @Test void run() {} }\n");
        JkPathTreeSet sources = JkPathTreeSet.of(JkPathTree.of(srcDir)
                .withMatcher(JkPathMatcher.of("_*", "_*/**").negate()));
        Path outputDir = tempDir.resolve("javadoc");

        assertDoesNotThrow(() -> JkJavadocProcessor.of().setFailOnError(true).make(List.of(), sources, outputDir));
        assertTrue(Files.exists(outputDir.resolve("app/App.html")));
        assertFalse(Files.exists(outputDir.resolve("_dev")));
    }

    @Test
    void make_noPublicClassAndFailOnError_onlyWarns(@TempDir Path tempDir) throws Exception {
        Path srcDir = writeSource(tempDir, "class App {}");
        Path outputDir = tempDir.resolve("javadoc");

        assertDoesNotThrow(() -> JkJavadocProcessor.of()
                .setFailOnError(true).make(List.of(), JkPathTreeSet.ofRoots(srcDir), outputDir));
    }

    @Test
    void errorSummary_capitalizedError_isKept() {
        String output = "Error: No public or protected classes found to document.\n1 error";

        assertEquals(output, JkJavadocProcessor.errorSummary("Loading source files...\n" + output));
    }

    private static Path writeSource(Path baseDir, String classCode) throws Exception {
        Path srcDir = baseDir.resolve("src");
        Path packageDir = Files.createDirectories(srcDir.resolve("app"));
        Files.writeString(packageDir.resolve("App.java"), "package app;\n" + classCode + "\n");
        return srcDir;
    }

    @Test
    void errorSummary_emptyOutput_isEmpty() {
        assertEquals("", JkJavadocProcessor.errorSummary(null));
        assertEquals("", JkJavadocProcessor.errorSummary(" \n "));
    }

}
