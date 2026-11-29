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

import org.junit.jupiter.api.Test;

import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;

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
    void errorSummary_emptyOutput_isEmpty() {
        assertEquals("", JkJavadocProcessor.errorSummary(null));
        assertEquals("", JkJavadocProcessor.errorSummary(" \n "));
    }

}
