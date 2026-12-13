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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TestReportCleanupTest {

    // Reports of an earlier run (another fork mode, a test class since removed) would be counted again by CI tools
    @Test
    void run_reportsOfEarlierRun_areDeleted(@TempDir Path workDir) throws IOException {
        Path classes = Files.createDirectories(workDir.resolve("classes"));
        Path reportDir = Files.createDirectories(workDir.resolve("reports"));
        Files.writeString(reportDir.resolve("TEST-junit-jupiter.xml"), "<old/>");
        Files.writeString(reportDir.resolve("TEST-app.RemovedTest.xml"), "<old/>");
        Files.createDirectories(reportDir.resolve("retry-1"));
        Files.writeString(reportDir.resolve("retry-1/TEST-app.FlakyTest.xml"), "<old/>");
        Files.writeString(reportDir.resolve("notes.txt"), "not a report");

        JkTestProcessor processor = JkTestProcessor.of(JkPathSequence::of, () -> List.of(classes));
        processor.engineBehavior.setProgressDisplayer(JkTestProcessor.JkProgressStyle.MUTE)
                .setLegacyReportDir(reportDir);
        processor.run(JkTestSelection.of());

        assertFalse(Files.exists(reportDir.resolve("TEST-junit-jupiter.xml")));
        assertFalse(Files.exists(reportDir.resolve("TEST-app.RemovedTest.xml")));
        assertFalse(Files.exists(reportDir.resolve("retry-1")));
        assertTrue(Files.exists(reportDir.resolve("notes.txt")), "Files other than reports are kept");
    }

}
