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

import dev.jeka.core.api.utils.JkUtilsIO;
import dev.jeka.core.api.utils.JkUtilsString;
import dev.jeka.core.api.utils.JkUtilsSystem;
import dev.jeka.core.api.utils.JkUtilsTime;

import java.nio.charset.StandardCharsets;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.Charset;
import java.util.function.IntSupplier;

/**
 * Log decorator that indents the logs nested in a task, and prefixes tasks, warnings and errors with a colored
 * label. This is the default decorator.
 */
public final class JkIndentLogDecorator extends JkLog.JkLogDecorator {

    private static final Charset UTF8 = StandardCharsets.UTF_8;

    private static final String TASK = JkAnsi.of().fg(JkAnsi.Color.BLUE).a("Task: ").reset().toString();

    private static final String TASK_VERBOSE = JkAnsi.of().a(JkAnsi.Attribute.INTENSITY_FAINT).fg(JkAnsi.Color.BLUE).a("Task: ").reset().toString();

    private static final String WARN = JkAnsi.of().fg(JkAnsi.Color.YELLOW).a("WARN: ").reset().toString();

    private static final String ERROR = JkAnsi.of().fg(JkAnsi.Color.RED).a("Error: ").reset().toString();

    private static final String DURATION = "⏱ ";

    static final byte LINE_SEPARATOR = 10;

    static final byte[] MARGIN_UNIT = ("      ").getBytes(UTF8);

    // Wrapping leaves at least this number of columns for the text, otherwise lines are not wrapped
    private static final int MIN_TEXT_WIDTH = 20;

    private static volatile int terminalWidth = -1;

    private transient MarginStream marginOut;

    private transient MarginStream marginErr;

    private transient PrintStream out;

    private transient PrintStream err;

    @Override
    protected void init(PrintStream targetOut, PrintStream targetErr) {
        marginOut = new MarginStream(targetOut, JkIndentLogDecorator::wrapWidth);
        marginErr = new MarginStream(targetErr, JkIndentLogDecorator::wrapWidth);
        out = new PrintStream(marginOut);
        err = new PrintStream(marginErr);
    }

    @Override
    void notifyLineStart() {
        marginOut.mustPrintMargin = true;
        marginErr.mustPrintMargin = true;
    }

    private void readObject(ObjectInputStream objectInputStream) {
        marginOut = new MarginStream(System.out, JkIndentLogDecorator::wrapWidth);
        marginErr = new MarginStream(System.err, JkIndentLogDecorator::wrapWidth);
    }

    /**
     * Prints the specified event, indented according to the current task nesting level.
     */
    public void handle(JkLog.JkLogEvent event) {
        JkLog.Type logType = event.getType();
        PrintStream stream = out;
        String message = logType.isMessageType() ? decorate(logType, event.getMessage()) : event.getMessage();
        if (logType == JkLog.Type.END_TASK) {
            printEndTask(stream, message, event.getDurationMs());
        } else if (logType== JkLog.Type.START_TASK) {
            marginErr.flush();
            out.println(TASK + message);
            marginOut.notifyStart();
            marginErr.notifyStart();
            marginErr.mustPrintMargin = true;
        } else if (logType== JkLog.Type.START_TASK_VERBOSE) {
            marginErr.flush();
            out.println(TASK_VERBOSE + JkAnsi.of().a(JkAnsi.Attribute.INTENSITY_FAINT).a(message).reset().toString());
            marginOut.notifyStart();
            marginErr.notifyStart();
            marginErr.mustPrintMargin = true;
        } else {
            stream.println(message);
        }
    }

    private static String decorate(JkLog.Type logType, String message) {
        switch (logType) {
            case WARN:
                return WARN + message;
            case ERROR:
                return ERROR + message;
            case VERBOSE:
                return JkAnsi.of().a(JkAnsi.Attribute.INTENSITY_FAINT).a(message).reset().toString();
            case DEBUG:
                return JkAnsi.of().fgBright(JkAnsi.Color.BLACK).a(message).reset().toString();
            default:
                return message;
        }
    }

    /*
     * The width at which the lines are wrapped, so that the continuation lines get the margin too, instead of
     * being wrapped at column 0 by the terminal. 0 when the output is not a terminal: lines are not wrapped.
     * Computed at the first need only, as it may run 'stty'.
     */
    private static int wrapWidth() {
        int result = terminalWidth;
        if (result < 0) {
            boolean knownWidth = !JkUtilsSystem.IS_WINDOWS || System.getenv("COLUMNS") != null;  // No stty on Windows
            result = JkUtilsSystem.CONSOLE == null || !knownWidth ? 0 : JkUtilsSystem.getTerminalWidth();
            terminalWidth = result;
        }
        return result;
    }

    private static void printEndTask(PrintStream stream, String message, long durationMs) {
        if (!JkUtilsString.isBlank(message)) {
            JkUtilsIO.write(stream, MARGIN_UNIT);
            stream.println(message);
        }
        if (JkLog.isShowTaskDuration()) {
            JkUtilsIO.write(stream, MARGIN_UNIT);
            stream.printf(DURATION +  "%s%n", JkUtilsTime.formatMillis(durationMs));
        }
    }

    @Override
    public PrintStream getOut() {
        return out;
    }

    @Override
    public PrintStream getErr() {
        return err;
    }

    // Non-private for testing
    static class MarginStream extends OutputStream {

        private static final int ESC = 27;

        private final PrintStream delegate;

        // Supplies the number of columns to wrap lines at, 0 for no wrapping
        private final IntSupplier wrapWidth;

        private volatile boolean mustPrintMargin;

        // The column of the cursor, ANSI escape sequences excluded
        private int column;

        // 0: plain text, 1: after ESC, 2: inside an ANSI escape sequence
        private int escapeState;

        private void notifyStart() {
            flush();
        }

        MarginStream(PrintStream delegate, IntSupplier wrapWidth) {
            super();
            this.delegate = delegate;
            this.wrapWidth = wrapWidth;
        }

        @Override
        public synchronized void write(int aByte) throws IOException {
            if (mustPrintMargin) {
                printMargin();
                mustPrintMargin = false;
            }
            if (aByte == LINE_SEPARATOR) {
                delegate.write(aByte);
                column = 0;
                escapeState = 0;
                mustPrintMargin = true;
                return;
            }
            if (isPrintable(aByte)) {
                wrapIfNeeded();
                column++;
            }
            delegate.write(aByte);
        }

        void printMargin() throws IOException {
            int level = JkLog.getCurrentNestedLevel();
            for (int j = 0; j < level; j++) {
                delegate.write(MARGIN_UNIT);
            }
            column += level * MARGIN_UNIT.length;
        }

        // Tells if the byte takes a column, and updates the cursor position for the control characters
        private boolean isPrintable(int aByte) {
            int b = aByte & 0xFF;
            if (escapeState == 1) {
                escapeState = b == '[' ? 2 : 0;
                return false;
            }
            if (escapeState == 2) {
                if (b >= 0x40 && b <= 0x7E) {
                    escapeState = 0;
                }
                return false;
            }
            if (b == ESC) {
                escapeState = 1;
                return false;
            }
            if (b == '\r') {
                column = 0;
                return false;
            }
            if (b == '\b') {
                column = Math.max(0, column - 1);
                return false;
            }
            if (b == '\t') {
                column = (column / 8 + 1) * 8;
                return false;
            }
            // Control characters and UTF-8 continuation bytes don't take a column
            return b >= 0x20 && b != 0x7F && (b & 0xC0) != 0x80;
        }

        private void wrapIfNeeded() throws IOException {
            if (column == 0) {
                return;
            }
            int width = wrapWidth.getAsInt();
            int marginLength = JkLog.getCurrentNestedLevel() * MARGIN_UNIT.length;
            if (width <= 0 || marginLength == 0 || width - marginLength < MIN_TEXT_WIDTH || column < width) {
                return;
            }
            delegate.write(LINE_SEPARATOR);
            column = 0;
            printMargin();
        }

        @Override
        public void flush() {
            delegate.flush();
        }

    }

}
