/*
 * Copyright 2014-2025  the original author or authors.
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

/**
 * Builds strings containing ANSI escape sequences (colors, attributes, cursor moves).<p>
 * All JeKa code that emits ANSI sequences must go through this class. It has no dependency: it
 * writes the standard escape sequences itself. On Windows, the console is set up to interpret them
 * by {@link JkAnsiConsole}.<p>
 * When ANSI is disabled (see {@link #setEnabled(boolean)}, turned off by <code>--no-ansi</code>),
 * only the text is kept: no escape sequence is written.
 */
public final class JkAnsi {

    private static final String ESC = "\u001B[";

    private static volatile boolean enabled = true;

    private final boolean on;

    private final StringBuilder sb = new StringBuilder();

    private JkAnsi() {
        this.on = enabled;
    }

    /**
     * Creates an empty ANSI builder. It writes escape sequences only if ANSI is enabled at creation time.
     */
    public static JkAnsi of() {
        return new JkAnsi();
    }

    /**
     * Enables or disables the escape sequences written by the {@link JkAnsi} instances created afterward.
     */
    public static void setEnabled(boolean enabled) {
        JkAnsi.enabled = enabled;
    }

    /**
     * Returns <code>true</code> if ANSI escape sequences are written.
     */
    public static boolean isEnabled() {
        return enabled;
    }

    public static String colorize(Color color, String string) {
        return JkAnsi.of().fg(color).a(string).reset().toString();
    }

    public static String yellow(String string) {
        return colorize(Color.YELLOW, string);
    }

    public static String magenta(String string) {
        return colorize(Color.MAGENTA, string);
    }

    public static String green(String string) {
        return colorize(Color.GREEN, string);
    }

    public static void eraseAllLine() {
        System.out.print(of().eraseLine(EraseKind.ALL));
    }

    public static void moveCursorUp(int count) {
        System.out.print(of().cursorUp(count));
    }

    public static void moveCursorLeft(int count) {
        System.out.print(of().cursorLeft(count));
    }

    public JkAnsi fg(Color color) {
        return escape(color.fg() + "m");
    }

    public JkAnsi fgBright(Color color) {
        return escape(color.fgBright() + "m");
    }

    public JkAnsi a(String text) {
        sb.append(text);
        return this;
    }

    public JkAnsi a(Attribute attribute) {
        return escape(attribute.value() + "m");
    }

    public JkAnsi reset() {
        return a(Attribute.RESET);
    }

    /**
     * Moves the cursor up by the specified number of lines. Does nothing if <code>count</code> is not positive.
     */
    public JkAnsi cursorUp(int count) {
        return count > 0 ? escape(count + "A") : this;
    }

    /**
     * Moves the cursor left by the specified number of columns. Does nothing if <code>count</code> is not positive.
     */
    public JkAnsi cursorLeft(int count) {
        return count > 0 ? escape(count + "D") : this;
    }

    /**
     * Erases from the cursor to the end of the line.
     */
    public JkAnsi eraseLine() {
        return eraseLine(EraseKind.FORWARD);
    }

    public JkAnsi eraseLine(EraseKind eraseKind) {
        return escape(eraseKind.ordinal() + "K");
    }

    @Override
    public String toString() {
        return sb.toString();
    }

    private JkAnsi escape(String code) {
        if (on) {
            sb.append(ESC).append(code);
        }
        return this;
    }

    public enum Color {
        BLACK(0, "BLACK"),
        RED(1, "RED"),
        GREEN(2, "GREEN"),
        YELLOW(3, "YELLOW"),
        BLUE(4, "BLUE"),
        MAGENTA(5, "MAGENTA"),
        CYAN(6, "CYAN"),
        WHITE(7, "WHITE"),
        DEFAULT(9, "DEFAULT");

        private final int value;
        private final String name;

        Color(int index, String name) {
            this.value = index;
            this.name = name;
        }

        @Override
        public String toString() {
            return name;
        }

        public int value() {
            return value;
        }

        public int fg() {
            return value + 30;
        }

        public int bg() {
            return value + 40;
        }

        public int fgBright() {
            return value + 90;
        }

        public int bgBright() {
            return value + 100;
        }
    }

    public enum Attribute {
        RESET(0, "RESET"),
        INTENSITY_BOLD(1, "INTENSITY_BOLD"),
        INTENSITY_FAINT(2, "INTENSITY_FAINT"),
        ITALIC(3, "ITALIC_ON"),
        UNDERLINE(4, "UNDERLINE_ON"),
        BLINK_SLOW(5, "BLINK_SLOW"),
        BLINK_FAST(6, "BLINK_FAST"),
        NEGATIVE_ON(7, "NEGATIVE_ON"),
        CONCEAL_ON(8, "CONCEAL_ON"),
        STRIKETHROUGH_ON(9, "STRIKETHROUGH_ON"),
        UNDERLINE_DOUBLE(21, "UNDERLINE_DOUBLE"),
        INTENSITY_BOLD_OFF(22, "INTENSITY_BOLD_OFF"),
        ITALIC_OFF(23, "ITALIC_OFF"),
        UNDERLINE_OFF(24, "UNDERLINE_OFF"),
        BLINK_OFF(25, "BLINK_OFF"),
        NEGATIVE_OFF(27, "NEGATIVE_OFF"),
        CONCEAL_OFF(28, "CONCEAL_OFF"),
        STRIKETHROUGH_OFF(29, "STRIKETHROUGH_OFF");

        private final int value;
        private final String name;

        Attribute(int index, String name) {
            this.value = index;
            this.name = name;
        }

        @Override
        public String toString() {
            return name;
        }

        public int value() {
            return value;
        }
    }

    public enum EraseKind {
        FORWARD, BACKWARD, ALL
    }

}
