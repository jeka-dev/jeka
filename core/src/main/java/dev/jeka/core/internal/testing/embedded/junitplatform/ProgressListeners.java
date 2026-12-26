/*
 * Copyright 2014-2024  the original author or authors.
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

package dev.jeka.core.internal.testing.embedded.junitplatform;

import dev.jeka.core.api.system.JkAnsi;
import dev.jeka.core.api.testing.JkTestProcessor;
import dev.jeka.core.internal.utils.IOUtils;
import dev.jeka.core.internal.utils.StringUtils;
import dev.jeka.core.internal.utils.SystemUtils;
import dev.jeka.core.internal.utils.TimeUtils;
import org.junit.platform.engine.TestDescriptor;
import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.engine.UniqueId;
import org.junit.platform.engine.support.descriptor.ClassSource;
import org.junit.platform.launcher.TestExecutionListener;
import org.junit.platform.launcher.TestIdentifier;
import org.junit.platform.launcher.TestPlan;

import java.io.PrintStream;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Optional;

/*
 * Progress listeners for test execution.
 */
class ProgressListeners {

    private ProgressListeners() {
        // Not meant to be instantiated
    }

    static TestExecutionListener get(JkTestProcessor.JkProgressStyle progressDisplayer) {
        if (progressDisplayer == null) {
            return null;
        }
        switch (progressDisplayer) {
            case BAR: return new ProgressBarExecutionListener();
            case FULL: return new MavenLikeProgressExecutionListener(false);
            case PLAIN: return new MavenLikeProgressExecutionListener(true);
            case STEP: return new StepProgressExecutionListener();
            case MUTE: return new SilentProgressExecutionListener();
            default: return null;
        }
    }

    /*
     * Returns the listener showing the progress of a single unit (typically a test class) in a JVM running tests
     * in parallel with others. Its output is sent to JeKa once the unit is done, which displays it as a whole, or
     * the progress bar itself.
     */
    static TestExecutionListener getForUnit(JkTestProcessor.JkProgressStyle progressDisplayer) {
        if (progressDisplayer == null) {
            return null;
        }
        switch (progressDisplayer) {
            case FULL: return new MavenLikeProgressExecutionListener(false, false);
            case PLAIN: return new MavenLikeProgressExecutionListener(true, false);
            case STEP: return new StepProgressExecutionListener(false);
            default: return new SilentProgressExecutionListener(false);
        }
    }

    /**
     * Displays no progress, and silences the standard output and error streams while tests run.
     */
    static class SilentProgressExecutionListener implements TestExecutionListener {

        private final Silencer silencer = new Silencer();

        private final boolean wholePlan;

        SilentProgressExecutionListener() {
            this(true);
        }

        SilentProgressExecutionListener(boolean wholePlan) {
            this.wholePlan = wholePlan;
        }

        @Override
        public void testPlanExecutionStarted(TestPlan testPlan) {
            if (wholePlan) {
                printTestContainerCount(testPlan);
            }
            silencer.silent(true);
        }

        @Override
        public void testPlanExecutionFinished(TestPlan testPlan) {
            silencer.silent(false);
        }

    }

    /**
     * Prints each test class and its result, as Maven does. The test output can be silenced.
     */
    static class MavenLikeProgressExecutionListener implements TestExecutionListener {

        private final Silencer silencer;

        // One per class container running, innermost first: a @Nested class runs inside its enclosing class
        private final Deque<ClassCounts> running = new ArrayDeque<>();

        private final boolean wholePlan;

        MavenLikeProgressExecutionListener(boolean muteTestStdout) {
            this(muteTestStdout, true);
        }

        MavenLikeProgressExecutionListener(boolean muteTestStdout, boolean wholePlan) {
            this.silencer = muteTestStdout ? new Silencer() : Silencer.NO_OP;
            this.wholePlan = wholePlan;
        }

        @Override
        public void testPlanExecutionStarted(TestPlan testPlan) {
            if (wholePlan) {
                printTestContainerCount(testPlan);
            }
        }

        @Override
        public void executionStarted(TestIdentifier testIdentifier) {
            if(mustShow(testIdentifier)) {
                silencer.silent(false);
                System.out.println("Running " + className(testIdentifier));
                silencer.silent(true);
                running.push(new ClassCounts());
            }
        }

        @Override
        public void executionSkipped(TestIdentifier testIdentifier, String reason) {
            if (testIdentifier.getType().isTest() && !running.isEmpty()) {
                running.peek().skipped++;
            }
            if (isClassContainer(testIdentifier)) {
                System.out.println(className(testIdentifier) + ": skipped");
            }

        }

        @Override
        public void executionFinished(TestIdentifier testIdentifier, TestExecutionResult testExecutionResult) {
            // As Maven does, a class counts its own tests, not those of its @Nested classes, which have their own line
            if (testIdentifier.getType().isTest() && !running.isEmpty()) {
                ClassCounts counts = running.peek();
                counts.run++;
                if (testExecutionResult.getStatus() == TestExecutionResult.Status.FAILED) {
                    counts.failed++;
                }
            }
            if (mustShow(testIdentifier) && !running.isEmpty()) {
                ClassCounts counts = running.pop();
                String status = counts.failed > 0 ? "Fail" : "Success";
                String elapsed = TimeUtils.formatMillis(TimeUtils.durationInMillis(counts.startTime));
                String message = String.format("%s, run: %s, Failure: %s, Skipped: %s, Time elapsed: %s -- in %s",
                        status,
                        counts.run,
                        counts.failed,
                        counts.skipped,
                        elapsed,
                        StringUtils.removePackagePrefix(className(testIdentifier)));
                this.silencer.silent(false);
                System.out.println("-> " + message);
                this.silencer.silent(true);
            }
        }

        @Override
        public void testPlanExecutionFinished(TestPlan testPlan) {
            silencer.silent(false);
        }

        private static boolean mustShow(TestIdentifier testIdentifier) {
            return isClassContainer(testIdentifier);
        }

        private static final class ClassCounts {

            final long startTime = System.nanoTime();

            int run;

            int failed;

            int skipped;
        }

    }

    /**
     * Prints a status character for each executed test, with at most 100 characters per line.
     */
    static class StepProgressExecutionListener implements TestExecutionListener {

        private static final int DOT_COUNT_PER_LINE = 100;

        private final Silencer silencer = new Silencer();

        private int bootingCharCount;

        private int dotInCurrentRowCount;

        // When false, only a unit of the plan runs here: the symbols are displayed by JeKa, after those of the
        // other units, so no header and no line break is printed.
        private final boolean wholePlan;

        StepProgressExecutionListener() {
            this(true);
        }

        StepProgressExecutionListener(boolean wholePlan) {
            this.wholePlan = wholePlan;
        }

        @Override
        public void testPlanExecutionStarted(TestPlan testPlan) {
            if (wholePlan) {
                printTestContainerCount(testPlan);
            }
            silencer.silent(true);
        }

        @Override
        public void executionStarted(TestIdentifier testIdentifier) {
            if (mustShow(testIdentifier) && bootingCharCount > 0) {
                silencer.silent(false);
                deleteLastChars(bootingCharCount);
                silencer.silent(true);
                bootingCharCount = 0;
            }
        }

        @Override
        public void executionFinished(TestIdentifier testIdentifier, TestExecutionResult testExecutionResult) {
            if (mustShow(testIdentifier)) {
                printProgress(testExecutionResult.getStatus());
            }
        }

        @Override
        public void executionSkipped(TestIdentifier testIdentifier, String reason) {
            if(mustShow(testIdentifier)) {
                printProgress(TestExecutionResult.Status.ABORTED);
            }
        }

        private void printProgress(TestExecutionResult.Status status) {
            String symbol = statusSymbol(status);
            this.silencer.silent(false);
            if (wholePlan && dotInCurrentRowCount >= DOT_COUNT_PER_LINE) {
                System.out.println();
                dotInCurrentRowCount = 0;
            }
            System.out.print(symbol);
            dotInCurrentRowCount++;
            this.silencer.silent(true);
        }

        @Override
        public void testPlanExecutionFinished(TestPlan testPlan) {
            silencer.silent(false);
            if (wholePlan) {
                System.out.println();
            }
        }

        private static boolean mustShow(TestIdentifier testIdentifier) {
            return isClassContainer(testIdentifier);
        }
    }

    /**
     * Displays a progress bar with the test being executed.
     */
    static class ProgressBarExecutionListener implements TestExecutionListener {

        private static final int BAR_LENGTH = 50;

        private static final int MIN_BAR_LENGTH = 10;

        private static final int LOG_INDENT_MARGIN = 12;

        private final Silencer silencer = new Silencer();

        int index;

        private int charCount;

        private long testContainerCount;

        private int terminalWidth;

        @Override
        public void testPlanExecutionStarted(TestPlan testPlan) {
            testContainerCount = printTestContainerCount(testPlan);
            terminalWidth = SystemUtils.getTerminalWidth();
            String bootingLine = "Booting tests ...";
            System.out.print(bootingLine);
            charCount = bootingLine.length();
            System.out.flush();
            silencer.silent(true);
        }


        @Override
        public void executionStarted(TestIdentifier testIdentifier) {
            if(mustShow(testIdentifier)) {
                index++;  // counts the class containers only, as 'testContainerCount' does

                deleteCurrentLine();  // may need to delete booting line

                // Print new line
                silencer.silent(false);
                String line = line(index, testContainerCount,
                        StringUtils.substringAfterLast(friendlyName(testIdentifier), "."), terminalWidth);
                charCount = JkAnsi.visibleLength(line);
                System.out.print(line);
                System.out.flush();
                silencer.silent(true);
            }
        }

        @Override
        public void executionFinished(TestIdentifier testIdentifier, TestExecutionResult testExecutionResult) {
            if (mustShow(testIdentifier)) {
               deleteCurrentLine();
            }
        }

        @Override
        public void testPlanExecutionFinished(TestPlan testPlan) {
            silencer.silent(false);
        }

        private void deleteCurrentLine() {
            silencer.silent(false);
            deleteLastChars(charCount);
            System.out.flush();
            charCount = 0;
            silencer.silent(true);
        }

        // Shorter than the terminal, as the backspaces that erase the line can't go back over a wrapped line: the bar
        // shrinks first, then the line is cut. Keeps a margin for the indentation that JeKa's log adds to the first
        // line. Non-private for testing.
        static String line(int index, long containerCount, String testName, int terminalWidth) {
            int digitLength = Long.toString(containerCount).length();
            String counter = String.format("Executing test %s/%s ",
                    StringUtils.padStart(Integer.toString(index), digitLength, '0'),
                    StringUtils.padStart(Long.toString(containerCount), digitLength, '0'));
            int maxLength = Math.max(terminalWidth - 1 - LOG_INDENT_MARGIN, 0);
            int barLength = maxLength - counter.length() - testName.length() - 3;  // 2 bar ends and a space
            barLength = Math.max(MIN_BAR_LENGTH, Math.min(BAR_LENGTH, barLength));
            String bar = JkAnsi.progressBar(index, containerCount, barLength);
            int nameLength = maxLength - counter.length() - (barLength + 2) - 1;
            if (nameLength >= 0) {
                return counter + bar + " " + testName.substring(0, Math.min(nameLength, testName.length()));
            }
            // Too narrow for the whole bar: shows only the counter
            return counter.length() > maxLength ? counter.substring(0, maxLength) : counter;
        }

        private static boolean mustShow(TestIdentifier testIdentifier) {
            return isClassContainer(testIdentifier);
        }

    }

    /**
     * Silences the standard output and error streams, and restores them.
     */
    static class Silencer {

        // The streams in use when the listener is created, restored after each silence
        private final PrintStream standardOutputStream = System.out;  // NOSONAR: the console, silenced and restored

        private final PrintStream standardErrStream = System.err;  // NOSONAR: idem

        static final Silencer NO_OP = new NoOp();

        public void silent(boolean silent) {
            if (silent) {
                System.out.flush();
                System.err.flush();
                System.setOut(IOUtils.nopPrintStream());
                System.setErr(IOUtils.nopPrintStream());
            } else {
                System.out.flush();  // before to recover from silence, we need to purge the stream
                System.err.flush();
                System.setOut(standardOutputStream);
                System.setErr(standardErrStream);
            }
        }

        private static class NoOp extends Silencer {

            @Override
            public void silent(boolean silent) {
                // Do nothing
            }
        }
    }

    private static void deleteLastChars(int charCount) {
        System.out.print("\b".repeat(charCount));
        System.out.print(" ".repeat(charCount));
        System.out.print("\b".repeat(charCount));
    }

    private static String statusSymbol(TestExecutionResult.Status status) {
        // The Windows console, not in UTF-8 by default, shows the symbols as odd characters
        if (SystemUtils.CONSOLE == null || SystemUtils.IS_WINDOWS) {
            if (status == TestExecutionResult.Status.ABORTED) {
                return "o";
            }
            if (status == TestExecutionResult.Status.FAILED) {
                return "x";
            }
            return ".";
        }
        if (status == TestExecutionResult.Status.ABORTED) {
            return "-";
        }
        if (status == TestExecutionResult.Status.FAILED) {
            return "✗";
        }
        return "✓";
    }

    static String friendlyName(TestIdentifier testIdentifier) {
        Optional<UniqueId> parentUniqueId = testIdentifier.getParentIdObject();
        String prefix = "";
        if (parentUniqueId.isPresent()) {
            prefix = parentUniqueId.get().getLastSegment().getValue() + ".";
        }
        String candidate = prefix + testIdentifier.getDisplayName();
        return StringUtils.ellipse(candidate, 80);
    }

    private static boolean isClassContainer(TestIdentifier testIdentifier) {
        return testIdentifier.getType() == TestDescriptor.Type.CONTAINER
                && testIdentifier.getSource().isPresent()
                && (testIdentifier.getSource().get() instanceof ClassSource);
    }

    private static String className(TestIdentifier testIdentifier) {
        ClassSource classSource = (ClassSource) testIdentifier.getSource().get();
        return classSource.getClassName();
    }

    private static long printTestContainerCount(TestPlan testPlan) {
        long count = testPlan.countTestIdentifiers(ProgressListeners::isClassContainer);
        System.out.println("Found " + count + " test containers.");
        return count;
    }

}
