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

package dev.jeka.core.api.testing;

import dev.jeka.core.api.file.JkPathSequence;
import dev.jeka.core.api.system.JkLog;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class MavenLikeProgressTest {

    @Test
    void fullProgress_classWithNestedClass_eachLineCountsItsOwnTests() throws Exception {
        Path testClasses = Paths.get(getClass().getProtectionDomain().getCodeSource().getLocation().toURI());
        JkTestProcessor processor = JkTestProcessor.of(() -> JkPathSequence.of(testClasses), () -> testClasses)
                .setForkingProcess(false);
        processor.engineBehavior.setProgressDisplayer(JkTestProcessor.JkProgressStyle.FULL);

        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        PrintStream stream = new PrintStream(captured, true);
        PrintStream initialOut = System.out;
        PrintStream initialLogOut = JkLog.getOutPrintStream();
        PrintStream initialLogErr = JkLog.getErrPrintStream();
        System.setOut(stream);
        JkLog.redirect(stream, stream);
        final JkTestResult result;
        try {
            result = processor.run(JkTestSelection.of().addIncludePatterns(".*ProgressNestedFixture.*"));
        } finally {
            System.setOut(initialOut);
            JkLog.redirect(initialLogOut, initialLogErr);
        }
        String output = captured.toString();

        assertTrue(result.getFailures().isEmpty(), output);
        assertEquals(3, result.getTestCount().getSucceeded(), output);
        assertTrue(lineOf(output, "-- in ProgressNestedFixture").contains("run: 1, Failure: 0, Skipped: 0"), output);
        assertTrue(lineOf(output, "-- in ProgressNestedFixture$Inner").contains("run: 2, Failure: 0, Skipped: 1"),
                output);
    }

    private static String lineOf(String output, String suffix) {
        return Arrays.stream(output.split("\\R"))
                .filter(line -> line.trim().endsWith(suffix))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No line ending with '" + suffix + "' in:\n" + output));
    }

}
