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

package dev.jeka.core.api.testing;

import dev.jeka.core.api.system.JkException;

import java.time.Duration;
import java.time.Instant;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * Result of a test execution: timing, counts of containers and tests, and failures.
 */
public final class JkTestResult implements Serializable {

    private static final long serialVersionUID = -855794466882934307L;

    private final long timeStarted;

    private final long timeFinished;

    private final JkCount containerCount;

    private final JkCount testCount;

    private final List<JkFailure> failures;

    private JkTestResult(long timeStarted, long timeFinished, JkCount containerCount, JkCount testCount, List<JkFailure> failures) {
        this.timeStarted = timeStarted;
        this.timeFinished = timeFinished;
        this.containerCount = containerCount;
        this.testCount = testCount;
        this.failures = failures;
    }

    /**
     * Creates a test result from the specified values.
     *
     * @param timeStarted Start time, in milliseconds since epoch.
     * @param timeFinished End time, in milliseconds since epoch.
     */
    public static JkTestResult of(long timeStarted, long timeFinished, JkCount containerCount, JkCount testCount, List<JkFailure> failures) {
        return new JkTestResult(timeStarted, timeFinished, containerCount, testCount, failures);
    }

    /**
     * Creates an empty test result, with no test run.
     */
    public static JkTestResult of() {
        return of(System.currentTimeMillis(), System.currentTimeMillis(), JkCount.of(), JkCount.of(),
                Collections.emptyList());
    }

    /**
     * Returns the result of both this execution and the specified one, as when tests run in several JVMs: counts
     * are summed, failures are concatenated, and the time span covers both.
     */
    public JkTestResult and(JkTestResult other) {
        List<JkFailure> allFailures = new ArrayList<>(failures);
        allFailures.addAll(other.failures);
        return new JkTestResult(Math.min(timeStarted, other.timeStarted), Math.max(timeFinished, other.timeFinished),
                containerCount.and(other.containerCount), testCount.and(other.testCount),
                Collections.unmodifiableList(allFailures));
    }

    /**
     * Returns the start time.
     */
    public Instant getTimeStarted() {
        return Instant.ofEpochMilli(timeStarted);
    }

    /**
     * Returns the end time.
     */
    public Instant getTimeFinished() {
        return Instant.ofEpochMilli(timeFinished);
    }

    /**
     * Returns the time between the start and the end.
     */
    public Duration getDuration() {
        return Duration.ofMillis(timeFinished - timeStarted);
    }

    /**
     * Returns the counts of test containers (e.g. test classes).
     */
    public JkCount getContainerCount() {
        return containerCount;
    }

    /**
     * Returns the counts of tests.
     */
    public JkCount getTestCount() {
        return testCount;
    }

    /**
     * Returns the failures of tests and containers.
     */
    public List<JkFailure> getFailures() {
        return failures;
    }

    @Override
    public String toString() {
        return "{" +
                "timeStarted=" + timeStarted +
                ", timeFinished=" + timeFinished +
                ", containerCount=" + containerCount +
                ", testCount=" + testCount +
                ", failures=" + failures +
                '}';
    }

    /**
     * Counts of tests, or containers, by outcome.
     */
    public static class JkCount implements Serializable {

        private static final long serialVersionUID = -6936658324403096375L;

        private final long found;

        private final long started;

        private final long skipped;

        private final long aborted;

        private final long succeeded;

        private final long failed;

        private JkCount(long found, long started, long skipped, long aborted, long succeeded, long failed) {
            this.found = found;
            this.started = started;
            this.skipped = skipped;
            this.aborted = aborted;
            this.succeeded = succeeded;
            this.failed = failed;
        }

        /**
         * Creates a count from the specified values.
         */
        public static JkCount of(long found, long started, long skipped, long aborted, long succeded, long failed) {
            return new JkCount(found, started, skipped, aborted, succeded, failed);
        }

        private static JkCount of() {
            return new JkCount(0, 0, 0, 0, 0, 0);
        }

        /**
         * Returns the sum of this count and the specified one.
         */
        public JkCount and(JkCount other) {
            return new JkCount(found + other.found, started + other.started, skipped + other.skipped,
                    aborted + other.aborted, succeeded + other.succeeded, failed + other.failed);
        }

        /**
         * Returns the number of items found.
         */
        public long getFound() {
            return found;
        }

        /**
         * Returns the number of items started.
         */
        public long getStarted() {
            return started;
        }

        /**
         * Returns the number of items skipped.
         */
        public long getSkipped() {
            return skipped;
        }

        /**
         * Returns the number of items aborted.
         */
        public long getAborted() {
            return aborted;
        }

        /**
         * Returns the number of items that succeeded.
         */
        public long getSucceeded() {
            return succeeded;
        }

        /**
         * Returns the number of items that failed.
         */
        public long getFailed() {
            return failed;
        }

        @Override
        public String toString() {
            return "{" +
                    "tests found=" + found +
                    ", started=" + started +
                    ", skipped=" + skipped +
                    ", aborted=" + aborted +
                    ", succeed=" + succeeded +
                    ", failed=" + failed +
                    '}';
        }

        /**
         * Returns a one-line human-readable summary of these counts.
         */
        public String toReportString() {
            return "Test Found: " + found +
                    ", Run: " + started +
                    ", Fail: " + failed +
                    ", Success: " + succeeded +
                    ", Skipped: " + skipped +
                    ", Aborted: " + aborted;
        }
    }


    /**
     * Throws a {@link JkException} if there is any failure.
     */
    public void assertSuccess() {
        if (failures.isEmpty()) {
            return;
        }
        throw new JkException("Failures detected in test execution");
    }

    /**
     * The failure of a test or a container, with the exception that caused it.
     */
    public static final class JkFailure implements Serializable {

        private static final long serialVersionUID = -2836260954120708050L;

        private final JkTestIdentifier testId;

        private final String throwableClassName;

        private final String throwableMessage;

        private final StackTraceElement[] stackTraces;

        private JkFailure(JkTestIdentifier testId, String throwableClassname,
                          String throwableMessage, StackTraceElement[] stacktraces) {
            this.testId = testId;
            this.throwableMessage = throwableMessage;
            this.stackTraces = stacktraces;
            this.throwableClassName = throwableClassname;
        }

        /**
         * Creates a failure from the specified values.
         */
        public static JkFailure of(JkTestIdentifier testId, String throwableClassname, String throwableMessage, StackTraceElement[] stacktraces) {
            return new JkFailure(testId, throwableClassname, throwableMessage, stacktraces);
        }

        /**
         * Returns the identifier of the failed test or container.
         */
        public JkTestIdentifier getTestId() {
            return testId;
        }

        /**
         * Returns the class name of the exception that caused the failure.
         */
        public String getThrowableClassname() {
            return throwableClassName;
        }

        /**
         * Returns <code>true</code> if the failure is caused by an assertion
         * (<code>org.opentest4j.AssertionFailedError</code>).
         */
        public boolean isAssertionFailure() {
            return "org.opentest4j.AssertionFailedError".equals(throwableClassName);
        }

        /**
         * Returns the message of the exception that caused the failure.
         */
        public String getThrowableMessage() {
            return throwableMessage;
        }

        /**
         * Returns the stack trace of the exception that caused the failure.
         */
        public StackTraceElement[] getStackTraces() {
            return stackTraces;
        }

        @Override
        public String toString() {
            return "{" +
                    "testId=" + testId +
                    ", throwableMessage='" + throwableMessage + '\'' +
                    ", stacktraces=" + Arrays.toString(stackTraces) +
                    '}';
        }


    }

    /**
     * Identifies a test or a container.
     */
    public static final class JkTestIdentifier implements Serializable {

        private static final long serialVersionUID = 6798288174695984997L;

        private final JkType type;

        private final String id;

        private final String displayName;

        private final Set<String> tags;

        private JkTestIdentifier(JkType type, String id, String displayName, Set<String> tags) {
            this.type = type;
            this.id = id;
            this.displayName = displayName;
            this.tags = tags;
        }

        /**
         * Creates an identifier from the specified values.
         */
        public static JkTestIdentifier of(JkType type, String id, String displayName, Set<String> tags) {
            return new JkTestIdentifier(type, id, displayName, tags);
        }

        /**
         * Returns whether this identifies a test, a container or both.
         */
        public JkType getType() {
            return type;
        }

        /**
         * Returns the unique id given by the test engine.
         */
        public String getId() {
            return id;
        }

        /**
         * Returns the name to display.
         */
        public String getDisplayName() {
            return displayName;
        }

        /**
         * Returns the tags of the test.
         */
        public Set<String> getTags() {
            return tags;
        }

        @Override
        public String toString() {
            return "{" +
                    "type=" + type +
                    ", id='" + id + '\'' +
                    ", displayName='" + displayName + '\'' +
                    ", tags=" + tags +
                    '}';
        }

        /**
         * Kind of item identified.
         */
        public enum JkType {
            TEST, CONTAINER, CONTAINER_AND_TEST
        }

    }

}
