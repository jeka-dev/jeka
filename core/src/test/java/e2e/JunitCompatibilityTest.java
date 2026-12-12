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

package e2e;

import dev.jeka.core.api.file.JkPathFile;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.scaffold.JkScaffold;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.system.JkProcResult;
import dev.jeka.core.api.utils.JkUtilsPath;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Runs the tests of a small project with several JUnit versions, forked and in-process.
 * <p>
 * JeKa's test launcher is compiled against JUnit Platform 1.9.3 (core/libs/compile-only), but runs on the
 * JUnit Platform the project brings: a JUnit release that removes an API JeKa calls breaks users only at run time.
 * This test catches it. The versions: the oldest JeKa handles (see JkTestProcessor), the last 5.x, and the one
 * scaffolded projects get. Add a version here when a new JUnit major or minor version is released.
 */
class JunitCompatibilityTest {

    static final List<String> JUNIT_VERSIONS = List.of("5.5.2", "5.14.5", JkScaffold.JUNIT_VERSION);

    private static final String FAILURE_MESSAGE = "expected failure of the JUnit compatibility test";

    private final JekaCmdLineExecutor executor = new JekaCmdLineExecutor();

    @BeforeAll
    static void beforeAll() {
        JkLog.setDecorator(JkLog.Style.INDENT);
    }

    @TestFactory
    Stream<DynamicTest> projectTest_runsOnTheJunitOfTheProject() {
        List<DynamicTest> result = new ArrayList<>();
        for (String version : JUNIT_VERSIONS) {
            for (boolean fork : new boolean[] {true, false}) {
                result.add(DynamicTest.dynamicTest("JUnit " + version + (fork ? ", forked" : ", in-process"),
                        () -> runProjectTests(version, fork)));
            }
            result.add(DynamicTest.dynamicTest("JUnit " + version + ", 2 parallel forks",
                    () -> runProjectTestsInParallelForks(version)));
        }
        return result.stream();
    }

    // Each fork runs the test classes it takes from a queue, in its own test plan: this uses more of the
    // JUnit Platform API than a single fork. The failed test is retried, selected by its unique id.
    private void runProjectTestsInParallelForks(String junitVersion) {
        Path baseDir = JkUtilsPath.createTempDirectory("jeka-junit-compat-test-");
        try {
            createProject(baseDir, junitVersion);
            JkPathFile.of(baseDir.resolve("src/test/java/sample/OtherTest.java")).createIfNotExist().write(
                    "package sample;\n" +
                    "\n" +
                    "import org.junit.jupiter.api.*;\n" +
                    "\n" +
                    "class OtherTest {\n" +
                    "\n" +
                    "    @Test\n" +
                    "    void forkNumberIsSet() {\n" +
                    "        String forkNumber = System.getProperty(\"jeka.test.forkNumber\");\n" +
                    "        Assertions.assertTrue(\"1\".equals(forkNumber) || \"2\".equals(forkNumber), forkNumber);\n" +
                    "    }\n" +
                    "}\n");
            JkProcResult procResult = executor
                    .prepareJeka(false, baseDir, "project: test test.forkCount=2 test.progress=PLAIN test.retryCount=1")
                    .setCollectStdout(true)
                    .setCollectStderr(true)
                    .setLogWithJekaDecorator(false)
                    .setFailOnError(false)
                    .exec();
            String output = procResult.getStdoutAsString() + procResult.getStderrAsString();

            Assertions.assertNotEquals(0, procResult.getExitCode(),
                    "The build should fail on the failing test. Output:\n" + output);
            Assertions.assertTrue(output.contains("run in 2 forked JVMs"), output);
            Assertions.assertTrue(output.contains("1 failure found."), output);
            Assertions.assertTrue(output.contains(FAILURE_MESSAGE), output);
            Assertions.assertTrue(output.contains("Test Found: 5, Run: 4, Fail: 1, Success: 3, Skipped: 1"), output);

            // The failing test is retried alone, selected by its unique id, and fails again
            Assertions.assertTrue(output.contains("Retry 1 failed test, attempt 1 of 1."), output);
            Assertions.assertFalse(output.contains("results are ignored"), output);

            // A report per test class, so that forks don't overwrite each other's
            Path reportDir = baseDir.resolve("jeka-output/test-report");
            String report = JkPathFile.of(reportDir.resolve("TEST-sample.SampleTest.xml")).readAsString();
            Assertions.assertTrue(report.contains("tests=\"4\""), report);
            Assertions.assertTrue(report.contains("failures=\"1\""), report);
            Assertions.assertTrue(report.contains("name=\"innerTest()\""),
                    "The nested test should run. Report:\n" + report);
            String otherReport = JkPathFile.of(reportDir.resolve("TEST-sample.OtherTest.xml")).readAsString();
            Assertions.assertTrue(otherReport.contains("tests=\"1\""), otherReport);
            Assertions.assertTrue(otherReport.contains("failures=\"0\""), otherReport);

            // Durations are recorded for the next runs
            Assertions.assertTrue(Files.exists(baseDir.resolve(".jeka-work/test-durations.properties")));
        } finally {
            JkUtilsPath.deleteIfExistsSafely(baseDir);
        }
    }

    private void runProjectTests(String junitVersion, boolean fork) {
        Path baseDir = JkUtilsPath.createTempDirectory("jeka-junit-compat-test-");
        try {
            createProject(baseDir, junitVersion);
            JkProcResult procResult = executor
                    .prepareJeka(false, baseDir, "project: test test.fork=" + fork)
                    .setCollectStdout(true)
                    .setCollectStderr(true)
                    .setLogWithJekaDecorator(false)
                    .setFailOnError(false)
                    .exec();
            String output = procResult.getStdoutAsString() + procResult.getStderrAsString();

            // The failing test must fail the build and be reported, with its message.
            Assertions.assertNotEquals(0, procResult.getExitCode(),
                    "The build should fail on the failing test. Output:\n" + output);
            Assertions.assertTrue(output.contains("1 failure found."), output);
            Assertions.assertTrue(output.contains(FAILURE_MESSAGE), output);
            Assertions.assertTrue(output.contains("Test Found: 4, Run: 3, Fail: 1, Success: 2, Skipped: 1"), output);

            // The XML report, written by the junit-platform-reporting module, counts every test.
            String report = readXmlReport(baseDir.resolve("jeka-output/test-report"));
            Assertions.assertTrue(report.contains("tests=\"4\""), report);
            Assertions.assertTrue(report.contains("failures=\"1\""), report);
            Assertions.assertTrue(report.contains("skipped=\"1\""), report);
            Assertions.assertTrue(report.contains("name=\"innerTest()\""),
                    "The nested test should run. Report:\n" + report);
        } finally {
            JkUtilsPath.deleteIfExistsSafely(baseDir);
        }
    }

    private static void createProject(Path baseDir, String junitVersion) {
        JkPathFile.of(baseDir.resolve("jeka.project.deps")).write(
                "[test]\n" +
                "org.junit.jupiter:junit-jupiter:" + junitVersion + "\n");
        JkPathFile.of(baseDir.resolve("src/test/java/sample/SampleTest.java")).createIfNotExist().write(
                "package sample;\n" +
                "\n" +
                "import org.junit.jupiter.api.*;\n" +
                "\n" +
                "class SampleTest {\n" +
                "\n" +
                "    @Test\n" +
                "    void passingTest() {\n" +
                "        Assertions.assertEquals(2, 1 + 1);\n" +
                "    }\n" +
                "\n" +
                "    @Test\n" +
                "    void failingTest() {\n" +
                "        Assertions.fail(\"" + FAILURE_MESSAGE + "\");\n" +
                "    }\n" +
                "\n" +
                "    @Test\n" +
                "    @Disabled\n" +
                "    void skippedTest() {\n" +
                "    }\n" +
                "\n" +
                "    @Nested\n" +
                "    class Inner {\n" +
                "\n" +
                "        @Test\n" +
                "        void innerTest() {\n" +
                "        }\n" +
                "    }\n" +
                "\n" +
                "}\n");
    }

    private static String readXmlReport(Path reportDir) {
        Assertions.assertTrue(Files.isDirectory(reportDir), "No test report in " + reportDir);
        List<Path> reports = JkPathTree.of(reportDir).andMatching("*.xml").getFiles();
        Assertions.assertFalse(reports.isEmpty(), "No XML report in " + reportDir);
        return reports.stream()
                .map(path -> JkPathFile.of(path).readAsString())
                .collect(Collectors.joining("\n"));
    }

}
