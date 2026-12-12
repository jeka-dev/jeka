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

import dev.jeka.core.api.depmanagement.JkRepo;
import dev.jeka.core.api.file.JkPathSequence;
import dev.jeka.core.api.java.JkClassLoader;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.utils.JkUtilsPath;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class TestRetryTest {

    static final String MARKER_PROP = "jeka.test.retryMarker";

    private static final JkTestSelection FIXTURE = JkTestSelection.of().addIncludePatterns(".*TestRetryFixture");

    @Test
    void noRetry_failuresKept() throws Exception {
        try (Run run = run(false, 0)) {
            assertEquals(2, run.result.getFailures().size(), run.log);
            assertEquals(1, run.result.getTestCount().getSucceeded(), run.log);
            assertFalse(run.log.contains("failed tests, attempt"), run.log);
        }
    }

    @Test
    void retryInProcess_flakyTestPasses_brokenTestStillFails() throws Exception {
        try (Run run = run(false, 2)) {
            assertRetried(run);
        }
    }

    @Test
    void retryInForkedJvm_flakyTestPasses_brokenTestStillFails() throws Exception {
        try (Run run = run(true, 1)) {
            assertRetried(run);
            assertTrue(Files.isDirectory(run.workDir.resolve("reports/retry-1")), "Retry reports go to a sub-folder");
        }
    }

    private static void assertRetried(Run run) {
        JkTestResult result = run.result;
        assertEquals(3, result.getTestCount().getFound(), run.log);
        assertEquals(2, result.getTestCount().getSucceeded(), run.log);
        assertEquals(1, result.getTestCount().getFailed(), run.log);
        assertEquals("broken()", result.getFailures().stream()
                .map(failure -> failure.getTestId().getDisplayName())
                .map(name -> name.substring(name.lastIndexOf('.') + 1))
                .collect(Collectors.joining(",")), run.log);
        assertTrue(run.log.contains("Retry 2 failed tests, attempt 1 of"), run.log);
        assertTrue(run.log.contains("1 flaky test failed, then passed on retry"), run.log);
        assertTrue(run.log.contains("flaky()"), run.log);
        assertTrue(run.log.contains("Flaky: 1"), run.log);
    }

    private Run run(boolean fork, int retryCount) throws Exception {
        Path testClasses = Paths.get(getClass().getProtectionDomain().getCodeSource().getLocation().toURI());
        Path workDir = JkUtilsPath.createTempDirectory("jeka-test-retry-");
        Path marker = workDir.resolve("flaky-marker");
        Path reportDir = workDir.resolve("reports");
        JkTestProcessor processor = JkTestProcessor.of(
                        () -> JkPathSequence.of(testClasses).and(JkClassLoader.ofCurrent().getClasspath()),
                        () -> testClasses)
                .setForkingProcess(fork)
                .setRetryCount(retryCount)
                .setRepoSetSupplier(() -> JkRepo.ofMavenCentral().toSet());
        processor.engineBehavior.setProgressDisplayer(JkTestProcessor.JkProgressStyle.MUTE)
                .setLegacyReportDir(reportDir);
        if (fork) {
            processor.getForkingProcess().addJavaOptions("-D" + MARKER_PROP + "=" + marker);
        }
        ByteArrayOutputStream log = new ByteArrayOutputStream();

        // Run alone, the test JVM has the no-op decorator of JkLog, which logs nothing even when redirected
        JkLog.JkState.save();
        PrintStream systemOut = System.out;
        PrintStream systemErr = System.err;
        JkLog.setDecorator(JkLog.Style.INDENT);
        PrintStream initialOut = JkLog.getOutPrintStream();
        PrintStream initialErr = JkLog.getErrPrintStream();
        PrintStream stream = new PrintStream(log, true);
        JkLog.redirect(stream, stream);
        String previous = System.setProperty(MARKER_PROP, marker.toString());
        try {
            return new Run(processor.run(FIXTURE), log.toString(), workDir);
        } finally {
            if (previous == null) {
                System.clearProperty(MARKER_PROP);
            } else {
                System.setProperty(MARKER_PROP, previous);
            }
            JkLog.redirect(initialOut, initialErr);
            JkLog.JkState.restore();
            System.setOut(systemOut);
            System.setErr(systemErr);
        }
    }

    private static final class Run implements AutoCloseable {

        final JkTestResult result;

        final String log;

        final Path workDir;

        Run(JkTestResult result, String log, Path workDir) {
            this.result = result;
            this.log = log;
            this.workDir = workDir;
        }

        @Override
        public void close() {
            JkUtilsPath.deleteIfExistsSafely(workDir);
        }
    }

}
