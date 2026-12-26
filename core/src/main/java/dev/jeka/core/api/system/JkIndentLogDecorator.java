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

import dev.jeka.core.internal.utils.IOUtils;
import dev.jeka.core.internal.utils.StringUtils;
import dev.jeka.core.internal.utils.SystemUtils;
import dev.jeka.core.internal.utils.TimeUtils;

import java.util.Objects;
import java.nio.charset.StandardCharsets;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.io.UncheckedIOException;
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

    // The Windows console, not in UTF-8 by default, shows the symbol as odd characters
    private static final String DURATION = SystemUtils.IS_WINDOWS ? "Duration: " : "⏱ ";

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
        marginOut = new MarginStream(System.out, JkIndentLogDecorator::wrapWidth);  // NOSONAR: the console is the log output
        marginErr = new MarginStream(System.err, JkIndentLogDecorator::wrapWidth);  // NOSONAR: idem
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
            boolean knownWidth = !SystemUtils.IS_WINDOWS || System.getenv("COLUMNS") != null;  // No stty on Windows
            result = SystemUtils.CONSOLE == null || !knownWidth ? 0 : SystemUtils.getTerminalWidth();
            terminalWidth = result;
        }
        return result;
    }

    private static void printEndTask(PrintStream stream, String message, long durationMs) {
        if (!StringUtils.isBlank(message)) {
            IOUtils.write(stream, MARGIN_UNIT);
            stream.println(message);
        }
        if (JkLog.isShowTaskDuration()) {
            IOUtils.write(stream, MARGIN_UNIT);
            stream.printf(DURATION +  "%s%n", TimeUtils.formatMillis(durationMs));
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

        private static final char ESC = 27;

        private final PrintStream delegate;

        // Supplies the number of columns to wrap lines at, 0 for no wrapping
        private final IntSupplier wrapWidth;

        private volatile boolean mustPrintMargin;

        // The column of the cursor, ANSI escape sequences excluded
        private int column;

        // 0: plain text, 1: after ESC, 2: inside an ANSI escape sequence
        private int escapeState;

        // The bytes of the word being written on the current line, color sequences included, so that it can be
        // moved to the next line when it does not fit
        private final ByteArrayOutputStream word = new ByteArrayOutputStream();

        // The column of the first character of 'word'
        private int wordColumn;

        // True while the end of a word that does not fit on the line is held back, until it is known whether the
        // whole word fits on the next line
        private boolean holding;

        // The bytes held back, not written yet
        private final ByteArrayOutputStream heldBytes = new ByteArrayOutputStream();

        // The number of columns of 'heldBytes'
        private int heldWidth;

        // The indentation of the message on the current line, given to its continuation lines: 0 while reading the
        // leading spaces, 1 after a '-' or '*' bullet following them, 2 once known
        private int indentState;

        // The number of leading spaces of the message on the current line
        private int leadingSpaces;

        // The indentation of the continuation lines: the leading spaces, plus 2 for a '- ' or '* ' bullet
        private int lineIndent;

        private void notifyStart() {
            flush();
        }

        MarginStream(PrintStream delegate, IntSupplier wrapWidth) {
            super();
            this.delegate = delegate;
            this.wrapWidth = wrapWidth;
        }

        @Override
        public synchronized void write(byte[] bytes, int offset, int length) throws IOException {
            Objects.checkFromIndexSize(offset, length, bytes.length);
            for (int i = offset; i < offset + length; i++) {
                write(bytes[i]);
            }
        }

        @Override
        public synchronized void write(int aByte) throws IOException {
            if (holding && hold(aByte)) {
                return;
            }
            if (mustPrintMargin) {
                printMargin();
                mustPrintMargin = false;
            }
            if (aByte == LINE_SEPARATOR) {
                delegate.write(aByte);
                column = 0;
                escapeState = 0;
                word.reset();
                indentState = 0;
                leadingSpaces = 0;
                lineIndent = 0;
                mustPrintMargin = true;
                return;
            }
            int columnBefore = column;
            int escapeStateBefore = escapeState;
            boolean printable = isPrintable(aByte);
            if (printable) {
                if (mustWrap()) {
                    if (aByte == ' ') {   // The space becomes the line break
                        wrap();
                        return;
                    }
                    if (canMoveWord()) {
                        // Whether the word is moved or cut depends on its length, not known yet
                        holding = true;
                        heldBytes.reset();
                        heldWidth = 0;
                        hold(aByte);
                        return;
                    }
                    wrap();
                    columnBefore = column;
                }
                column++;
            }
            delegate.write(aByte);
            updateWord(aByte & 0xFF, columnBefore, escapeStateBefore);
            updateIndent(aByte & 0xFF, printable);
        }

        // Reads the leading spaces and the bullet of the message, until its first character of text
        private void updateIndent(int b, boolean printable) {
            if (indentState == 2) {
                return;
            }
            if (b == '\r') {   // The line is overwritten: no indentation
                indentState = 2;
                lineIndent = 0;
            } else if (printable) {
                if (indentState == 0 && b == ' ') {
                    leadingSpaces++;
                } else if (indentState == 0 && (b == '-' || b == '*')) {
                    indentState = 1;
                } else {
                    lineIndent = indentState == 1 && b == ' ' ? leadingSpaces + 2 : leadingSpaces;
                    indentState = 2;
                }
            }
        }

        // Keeps the bytes of the word being written: a word ends at a space or a control character
        private void updateWord(int b, int columnBefore, int escapeStateBefore) {
            if (escapeStateBefore == 1) {
                if (b == '[') {
                    word.write(b);
                } else {
                    word.reset();   // Not a CSI sequence
                }
            } else if (escapeStateBefore == 2) {
                word.write(b);
                if (escapeState == 0 && b != 'm') {
                    word.reset();   // Only the color sequences can be replayed when the word is moved
                }
            } else if (b == ' ' || (b < 0x20 && b != ESC) || b == 0x7F) {
                word.reset();
            } else if ((b & 0xC0) == 0x80) {    // UTF-8 continuation byte
                if (word.size() > 0) {
                    word.write(b);
                }
            } else {
                startWord(columnBefore);
                word.write(b);
            }
        }

        private void startWord(int columnBefore) {
            if (word.size() == 0) {
                wordColumn = columnBefore;
            }
        }

        void printMargin() throws IOException {
            int level = JkLog.getCurrentNestedLevel();
            for (int j = 0; j < level; j++) {
                delegate.write(MARGIN_UNIT);
            }
            column += level * MARGIN_UNIT.length;
            word.reset();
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

        // Tells if the next character would go past the terminal width
        private boolean mustWrap() {
            if (column == 0) {
                return false;
            }
            int width = wrapWidth.getAsInt();
            int marginLength = marginLength();
            return width > 0 && marginLength > 0 && width - marginLength >= MIN_TEXT_WIDTH && column >= width;
        }

        // Starts a continuation line, with the margin and the indentation of the message
        private void wrap() throws IOException {
            delegate.write(LINE_SEPARATOR);
            column = 0;
            word.reset();
            printMargin();
            int indent = continuationIndent();
            for (int i = 0; i < indent; i++) {
                delegate.write(' ');
            }
            column += indent;
        }

        // The indentation of the message, or 0 if it would leave too few columns for the text
        private int continuationIndent() {
            int indent = indentState == 2 ? lineIndent : leadingSpaces;
            int textWidth = wrapWidth.getAsInt() - marginLength() - indent;
            return textWidth < MIN_TEXT_WIDTH ? 0 : indent;
        }

        // The column where the text of the continuation lines starts
        private int continuationColumn() {
            return marginLength() + continuationIndent();
        }

        // The word can be moved if it does not start where the next line would, and if the terminal can erase it
        private boolean canMoveWord() {
            return word.size() > 0 && wordColumn > continuationColumn() && column > wordColumn
                    && JkAnsi.isEnabled();
        }

        /*
         * Holds back the specified byte of the word that does not fit on the line. Releases the word once its end is
         * reached, or once it is known to be wider than a line. Returns false if the byte is not part of the word,
         * and must still be written.
         */
        private boolean hold(int aByte) throws IOException {
            int b = aByte & 0xFF;
            if (escapeState == 0 && (b < 0x20 || b == ' ' || b == 0x7F)) {
                releaseHeldWord(true);
                return false;
            }
            heldBytes.write(b);
            if (isPrintable(b)) {
                heldWidth++;
                int textWidth = wrapWidth.getAsInt() - continuationColumn();
                if (column - wordColumn + heldWidth > textWidth) {
                    releaseHeldWord(false);
                }
            }
            return true;
        }

        // Moves the word to the next line if it fits on a line, otherwise cuts it where it went past the line
        private void releaseHeldWord(boolean fits) throws IOException {
            holding = false;
            byte[] held = heldBytes.toByteArray();
            heldBytes.reset();
            if (fits) {
                moveWordToNextLine();
            } else {
                wrap();
            }
            int heldColumn = column;
            delegate.write(held);
            column += heldWidth;
            if (!fits) {
                // The rest of the word starts the line: it is cut again if it does not fit, not moved
                word.reset();
                wordColumn = heldColumn;
            }
            word.write(held);
        }

        // Erases the beginning of the word already written, and writes it again at the start of the next line
        private void moveWordToNextLine() throws IOException {
            int wordWidth = column - wordColumn;
            byte[] wordBytes = word.toByteArray();
            // '\r' then moving right, rather than backspaces, as the cursor may stand past the last column
            delegate.write('\r');
            delegate.write((ESC + "[" + wordColumn + "C" + ESC + "[K").getBytes(UTF8));
            wrap();
            delegate.write(wordBytes);
            word.write(wordBytes);
            wordColumn = column;
            column += wordWidth;
        }

        private static int marginLength() {
            return JkLog.getCurrentNestedLevel() * MARGIN_UNIT.length;
        }

        @Override
        public synchronized void flush() {
            if (holding) {
                try {
                    releaseHeldWord(true);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }
            delegate.flush();
        }

    }

}
