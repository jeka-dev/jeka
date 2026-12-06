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

package dev.jeka.core.api.system;

import dev.jeka.core.api.utils.JkUtilsAssert;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

/**
 * Represents the result of a process execution.
 */
public class JkProcResult {

    static final String NO_COLLECT_MSG = "The process has been launched without collecting %s, or with inheritIO=true, " +
            "therefore the output result can't be retrieved.\n" +
            "Execute the process using #setCollect%s(true), and/or disable inheritIO, to retrieve the output.";

    private final int exitCode;

    private final byte[] collectedStdout;

    private final byte[] collectedStderr;

    JkProcResult(int exitCode, byte[] collectedStdout, byte[] collectedStderr) {
        this.exitCode = exitCode;
        this.collectedStdout = collectedStdout;
        this.collectedStderr = collectedStderr;
    }

    /**
     * Returns the exit code of the process execution.
     */
    public int getExitCode() {
        return exitCode;
    }

    /**
     * Returns <code>true</code> if the process succeeded, meaning its exit code is <code>0</code>.
     */
    public boolean hasSucceed() {
        return exitCode == 0;
    }

    /**
     * Throws an {@link IllegalStateException} if the process failed, meaning its exit code is not <code>0</code>.
     */
    public void assertSucceed() {
        JkUtilsAssert.state(hasSucceed(), "Process failed. Exit code : %s ", exitCode);
    }

    /**
     * Returns the standard output collected from the process.
     *
     * @throws IllegalStateException if the standard output is not collected.
     */
    public byte[] getStdout() {
        JkUtilsAssert.state(hasCollectedStdout(), NO_COLLECT_MSG, "std out", "Stdout");
        return collectedStdout;
    }

    /**
     * Returns the error output collected from the process.
     *
     * @throws IllegalStateException if the error output is not collected.
     */
    public byte[] getStderr() {
        JkUtilsAssert.state(hasCollectedStderr(), NO_COLLECT_MSG, "std err", "Stderr");
        return collectedStderr;
    }

    /**
     * Returns <code>true</code> if the standard output of the process is collected.
     * <p>
     * To collect it, the process must be configured with {@link JkAbstractProcess#setCollectStdout(boolean)}.
     */
    public boolean hasCollectedStdout() {
        return collectedStdout != null;
    }

    /**
     * Returns <code>true</code> if the error output of the process is collected.
     * <p>
     * To collect it, the process must be configured with {@link JkAbstractProcess#setCollectStderr(boolean)}.
     */
    public boolean hasCollectedStderr() {
        return collectedStderr != null;
    }

    /**
     * Returns the standard output of the process as a string, decoded as UTF-8.
     *
     * @throws IllegalStateException if the standard output is not collected.
     */
    public String getStdoutAsString() {
        JkUtilsAssert.state(hasCollectedStdout(), NO_COLLECT_MSG, "std out", "Stdout");
        return new String(collectedStdout, StandardCharsets.UTF_8);
    }

    /**
     * Returns the standard output of the process, one item per line, decoded as UTF-8.
     *
     * @throws IllegalStateException if the standard output is not collected.
     */
    public List<String> getStdoutAsMultiline() {
        return Arrays.asList(getStdoutAsString().split("\n"));
    }

    /**
     * Returns the error output of the process as a string, decoded as UTF-8.
     *
     * @throws IllegalStateException if the error output is not collected.
     */
    public String getStderrAsString() {
        JkUtilsAssert.state(hasCollectedStderr(), NO_COLLECT_MSG, "std err", "Stderr");

        return new String(collectedStderr, StandardCharsets.UTF_8);
    }

}
