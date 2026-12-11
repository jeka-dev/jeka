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
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.utils.JkUtilsPath;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class TestForkPoolTest {

    @Test
    void effectiveForkCount_integer() {
        assertEquals(1, TestForkPool.effectiveForkCount("1", 8, 100, Collections.emptyList()));
        assertEquals(4, TestForkPool.effectiveForkCount("4", 8, 100, Collections.emptyList()));
        assertEquals(4, TestForkPool.effectiveForkCount(" 4 ", 8, 100, Collections.emptyList()));
    }

    @Test
    void effectiveForkCount_perCore() {
        assertEquals(4, TestForkPool.effectiveForkCount("0.5C", 8, 100, Collections.emptyList()));
        assertEquals(8, TestForkPool.effectiveForkCount("1c", 8, 100, Collections.emptyList()));
        assertEquals(1, TestForkPool.effectiveForkCount("0.1C", 2, 100, Collections.emptyList()));
    }

    @Test
    void effectiveForkCount_neverMoreThanTestClasses() {
        assertEquals(3, TestForkPool.effectiveForkCount("8", 8, 3, Collections.emptyList()));
        assertEquals(1, TestForkPool.effectiveForkCount("8", 8, 0, Collections.emptyList()));
    }

    @Test
    void effectiveForkCount_invalid_fails() {
        for (String invalid : new String[] {"0", "-1", "1.5", "abc", "C", "0C"}) {
            assertThrows(IllegalArgumentException.class,
                    () -> TestForkPool.effectiveForkCount(invalid, 8, 100, Collections.emptyList()), invalid);
        }
    }

    @Test
    void effectiveForkCount_autoWithoutDurations_singleForkForSmallSuites() {
        assertEquals(1, TestForkPool.effectiveForkCount("auto", 8, 49, Collections.emptyList()));
        assertEquals(4, TestForkPool.effectiveForkCount("auto", 8, 50, Collections.emptyList()));
    }

    @Test
    void effectiveForkCount_autoWithDurations() {

        // Short suite: the overhead of parallel forks exceeds the gain
        List<Long> shortSuite = Collections.nCopies(60, 10L);
        assertEquals(1, TestForkPool.effectiveForkCount("auto", 16, 60, shortSuite));

        // Long suite: as many forks as allowed (half the cores)
        List<Long> longSuite = Collections.nCopies(200, 2_000L);
        assertEquals(8, TestForkPool.effectiveForkCount("auto", 16, 200, longSuite));

        // One class takes most of the time: more forks don't help
        List<Long> skewed = new ArrayList<>(Collections.nCopies(100, 100L));
        skewed.add(60_000L);
        assertEquals(2, TestForkPool.effectiveForkCount("auto", 16, 101, skewed));
    }

    @Test
    void order_unknownFirstThenLongestFirst() {
        Map<String, Long> durations = new HashMap<>();
        durations.put("a", 10L);
        durations.put("b", 300L);
        durations.put("c", 20L);
        List<String> ordered = TestForkPool.order(Arrays.asList("a", "b", "c", "new1", "new2"), durations);
        assertEquals(Arrays.asList("new1", "new2", "b", "c", "a"), ordered);
    }

    @Test
    void durations_savedThenLoaded() {
        Path dir = JkUtilsPath.createTempDirectory("jeka-test-durations-");
        try {
            Path file = dir.resolve("sub/durations.properties");
            Map<String, Long> previous = new HashMap<>();
            previous.put("[engine:junit-jupiter]/[class:a.ATest]", 100L);
            previous.put("[engine:junit-jupiter]/[class:a.BTest]", 200L);
            Map<String, Long> current = Collections.singletonMap("[engine:junit-jupiter]/[class:a.BTest]", 50L);
            TestForkPool.saveDurations(file, previous, current);

            Map<String, Long> loaded = TestForkPool.loadDurations(file);
            assertEquals(100L, loaded.get("[engine:junit-jupiter]/[class:a.ATest]"));
            assertEquals(50L, loaded.get("[engine:junit-jupiter]/[class:a.BTest]"));
            assertTrue(TestForkPool.loadDurations(dir.resolve("missing")).isEmpty());
        } finally {
            JkUtilsPath.deleteIfExistsSafely(dir);
        }
    }

    @Test
    void testResultAnd_sumsCountsAndFailures() {
        JkTestResult.JkFailure failure = JkTestResult.JkFailure.of(
                JkTestResult.JkTestIdentifier.of(JkTestResult.JkTestIdentifier.JkType.TEST, "id", "name",
                        Collections.emptySet()), "java.lang.AssertionError", "boom", new StackTraceElement[0]);
        JkTestResult first = JkTestResult.of(100, 200, JkTestResult.JkCount.of(1, 1, 0, 0, 1, 0),
                JkTestResult.JkCount.of(3, 3, 0, 0, 2, 1), Collections.singletonList(failure));
        JkTestResult second = JkTestResult.of(50, 150, JkTestResult.JkCount.of(2, 2, 0, 0, 2, 0),
                JkTestResult.JkCount.of(4, 3, 1, 0, 3, 0), Collections.emptyList());
        JkTestResult result = first.and(second);
        assertEquals(50, result.getTimeStarted());
        assertEquals(200, result.getTimeFinished());
        assertEquals(3, result.getContainerCount().getFound());
        assertEquals(7, result.getTestCount().getFound());
        assertEquals(6, result.getTestCount().getStarted());
        assertEquals(1, result.getTestCount().getSkipped());
        assertEquals(5, result.getTestCount().getSucceeded());
        assertEquals(1, result.getTestCount().getFailed());
        assertEquals(1, result.getFailures().size());
    }

    @Test
    void countTestClasses_appliesPatternsAndSkipsNestedClasses() throws Exception {
        Path testClasses = testClassDir();
        JkTestSelection selection = JkTestSelection.of()
                .addIncludePatterns(".*TestForkPoolTest", ".*JkModuleIdTest")
                .withTestClassRoots(testClasses);
        assertEquals(2, JkTestProcessor.countTestClasses(selection));
        assertTrue(Files.exists(testClasses.resolve("dev/jeka/core/api/testing/TestForkPoolTest.class")));
    }

    @Test
    void run_twoForks_mergesResults() throws Exception {
        Path testClasses = testClassDir();
        Path durationsFile = JkUtilsPath.createTempFile("jeka-test-durations-", ".properties");
        JkUtilsPath.deleteIfExists(durationsFile);
        JkTestProcessor processor = JkTestProcessor.of(
                () -> JkPathSequence.of(testClasses), () -> testClasses)
                .setForkingProcess(true)
                .setForkCount(2)
                .setDurationsFile(() -> durationsFile)
                .setRepoSetSupplier(() -> JkRepo.ofMavenCentral().toSet());
        processor.engineBehavior.setProgressDisplayer(JkTestProcessor.JkProgressStyle.PLAIN);
        ByteArrayOutputStream log = new ByteArrayOutputStream();
        PrintStream initialOut = JkLog.getOutPrintStream();
        PrintStream initialErr = JkLog.getErrPrintStream();
        PrintStream stream = new PrintStream(log, true);
        JkLog.redirect(stream, stream);
        final JkTestResult result;
        try {
            result = processor.run(JkTestSelection.of()
                    .addIncludePatterns(".*JkModuleIdTest", ".*JkVersionTest", ".*JkCoordinateTest"));
        } finally {
            JkLog.redirect(initialOut, initialErr);
        }
        try {
            assertTrue(result.getFailures().isEmpty(), log.toString());
            assertTrue(result.getTestCount().getFound() > 3, log.toString());
            Map<String, Long> durations = TestForkPool.loadDurations(durationsFile);
            assertEquals(3, durations.size(), durations.toString());
            assertTrue(durations.keySet().stream().anyMatch(id -> id.contains("JkVersionTest")), durations.toString());
        } finally {
            JkUtilsPath.deleteIfExists(durationsFile);
        }
    }

    private Path testClassDir() throws Exception {
        return Paths.get(getClass().getProtectionDomain().getCodeSource().getLocation().toURI());
    }

}
