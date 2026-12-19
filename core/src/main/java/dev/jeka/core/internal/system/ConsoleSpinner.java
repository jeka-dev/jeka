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

package dev.jeka.core.internal.system;

import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.system.JkMemoryBufferLogDecorator;
import dev.jeka.core.internal.utils.SystemUtils;

import java.io.Console;
import java.io.PrintStream;

/**
 * Displays an animated spinner on the console while a task runs. Logs emitted during the task are buffered and
 * printed only if the task fails.<p>
 * The spinner is not shown when there is no console, when the log is verbose or animations are disabled: the
 * task then runs normally, after logging the alternative message, if any.
 */
public class ConsoleSpinner {

    private final String message;

    private String alternativeMassage;

    private ConsoleSpinner(String message, String alternativeMassage) {
        this.message = message;
        this.alternativeMassage = alternativeMassage;
    }

    /**
     * Creates a spinner displaying the specified message.
     */
    public static ConsoleSpinner of(String message) {
        return new ConsoleSpinner(message, null);
    }

    /**
     * Sets the message logged instead of the spinner, when the spinner can not be displayed.
     */
    public ConsoleSpinner setAlternativeMassage(String alternativeMassage) {
        this.alternativeMassage = alternativeMassage;
        return this;
    }

    /**
     * Runs the specified task while displaying the spinner.
     */
    public void run(Runnable runnable) {
        Console console = SystemUtils.CONSOLE;
        if (console == null || JkLog.isVerbose() || !JkLog.isAcceptAnimation()
                || JkMemoryBufferLogDecorator.isActive()) {
            if (alternativeMassage != null) {
                JkLog.info(alternativeMassage);
            }
            runnable.run();
            return;
        }
        PrintStream printStream = JkLog.getErrPrintStream();
        JkMemoryBufferLogDecorator.activateOnJkLog();
        BusyIndicator.start(printStream, message);
        try {
            runnable.run();
        } catch (Throwable t) {
            JkMemoryBufferLogDecorator.flush();
            throw t;
        } finally {
            BusyIndicator.stop();
            JkMemoryBufferLogDecorator.inactivateOnJkLog();
        }
    }



}
