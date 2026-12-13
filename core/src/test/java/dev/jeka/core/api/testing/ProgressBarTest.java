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
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

class ProgressBarTest {

    @Test
    void barProgress_methodContainers_counterStaysWithinClassContainerCount() throws Exception {
        Path testClasses = Paths.get(getClass().getProtectionDomain().getCodeSource().getLocation().toURI());
        JkTestProcessor processor = JkTestProcessor.of(() -> JkPathSequence.of(testClasses), () -> testClasses)
                .setForkingProcess(false);
        processor.engineBehavior.setProgressDisplayer(JkTestProcessor.JkProgressStyle.BAR);

        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        PrintStream stream = new PrintStream(captured, true);
        PrintStream initialOut = System.out;
        PrintStream initialLogOut = JkLog.getOutPrintStream();
        PrintStream initialLogErr = JkLog.getErrPrintStream();
        System.setOut(stream);
        JkLog.redirect(stream, stream);
        final JkTestResult result;
        try {
            result = processor.run(JkTestSelection.of().addIncludePatterns(".*ProgressBarFixture.*"));
        } finally {
            System.setOut(initialOut);
            JkLog.redirect(initialLogOut, initialLogErr);
        }
        String output = captured.toString();

        assertTrue(result.getFailures().isEmpty(), output);
        List<String> counters = new ArrayList<>();
        Matcher matcher = Pattern.compile("Executing test (\\d+)/(\\d+)").matcher(output);
        while (matcher.find()) {
            counters.add(matcher.group(1) + "/" + matcher.group(2));
        }
        assertEquals(List.of("1/2", "2/2"), counters, output);
    }

}
