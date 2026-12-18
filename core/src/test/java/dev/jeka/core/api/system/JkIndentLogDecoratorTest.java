package dev.jeka.core.api.system;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JkIndentLogDecoratorTest {

    private static final String MARGIN = "      ";

    // A line longer than the terminal is wrapped by JeKa, so that the continuation line gets the margin
    @Test
    void longLine_isWrappedWithMargin() {
        String result = writeNested(40, "a".repeat(40) + "\n");
        assertEquals(MARGIN + "a".repeat(34) + "\n" + MARGIN + "a".repeat(6) + "\n", result);
    }

    // A line filling the terminal exactly is not followed by an empty line
    @Test
    void lineOfTerminalWidth_isNotWrapped() {
        String result = writeNested(40, "a".repeat(34) + "\n");
        assertEquals(MARGIN + "a".repeat(34) + "\n", result);
    }

    // ANSI escape sequences and UTF-8 continuation bytes don't take a column
    @Test
    void ansiAndMultiByteCharacters_takeNoColumn() {
        String colored = "\u001b[34m" + "é".repeat(34) + "\u001b[0m";
        String result = writeNested(40, colored + "\n");
        assertEquals(MARGIN + colored + "\n", result);
    }

    // Without terminal width, lines are written as they are
    @Test
    void noWidth_noWrapping() {
        String result = writeNested(0, "a".repeat(100) + "\n");
        assertEquals(MARGIN + "a".repeat(100) + "\n", result);
    }

    // A word that does not fit is erased and written again on the next line
    @Test
    void wordNotFitting_isMovedToNextLine() {
        String result = writeNested(40, "a".repeat(30) + " bbbbbbbb\n");
        String erase = "\r\u001b[37C\u001b[K";
        assertEquals(MARGIN + "a".repeat(30) + " bbb" + erase + "\n" + MARGIN + "bbbbbbbb\n", result);
    }

    // A word wider than a line is not moved, it is cut where it goes past the line
    @Test
    void wordWiderThanLine_isCut() {
        String result = writeNested(40, "a".repeat(20) + " " + "b".repeat(40) + "\n");
        assertEquals(MARGIN + "a".repeat(20) + " " + "b".repeat(13) + "\n" + MARGIN + "b".repeat(27) + "\n", result);
    }

    // A word wider than two lines is cut at the end of each line
    @Test
    void wordWiderThanTwoLines_isCutAtEachLine() {
        String result = writeNested(40, "a".repeat(20) + " " + "b".repeat(80) + "\n");
        assertEquals(MARGIN + "a".repeat(20) + " " + "b".repeat(13) + "\n" + MARGIN + "b".repeat(34) + "\n"
                + MARGIN + "b".repeat(33) + "\n", result);
    }

    // A word filling a whole line is still moved
    @Test
    void wordOfLineWidth_isMoved() {
        String result = writeNested(40, "a".repeat(20) + " " + "b".repeat(34) + "\n");
        String erase = "\r\u001b[27C\u001b[K";
        assertEquals(MARGIN + "a".repeat(20) + " " + "b".repeat(13) + erase + "\n" + MARGIN + "b".repeat(34) + "\n",
                result);
    }

    // The continuation lines keep the leading spaces of the message
    @Test
    void continuationLine_keepsMessageIndent() {
        String result = writeNested(40, "    " + "a".repeat(28) + " bbb\n");
        String erase = "\r\u001b[39C\u001b[K";
        assertEquals(MARGIN + "    " + "a".repeat(28) + " b" + erase + "\n" + MARGIN + "    bbb\n", result);
    }

    // The continuation lines of a bulleted item are aligned on its text
    @Test
    void continuationLine_isAlignedOnBulletText() {
        String result = writeNested(40, "  - " + "a".repeat(30) + " bbb\n");
        assertEquals(MARGIN + "  - " + "a".repeat(30) + "\n" + MARGIN + "    bbb\n", result);
    }

    // A dash not followed by a space is text, not a bullet
    @Test
    void dashWithoutSpace_isNotBullet() {
        String result = writeNested(40, "  --" + "a".repeat(30) + " bbb\n");
        assertEquals(MARGIN + "  --" + "a".repeat(30) + "\n" + MARGIN + "  bbb\n", result);
    }

    // The indentation is dropped when it would leave too few columns for the text
    @Test
    void largeIndent_isDropped() {
        String result = writeNested(40, " ".repeat(20) + "a".repeat(14) + " bbb\n");
        assertEquals(MARGIN + " ".repeat(20) + "a".repeat(14) + "\n" + MARGIN + "bbb\n", result);
    }

    // The space where the line is wrapped is not written at the start of the next line
    @Test
    void spaceAtWrapColumn_becomesTheLineBreak() {
        String result = writeNested(40, "a".repeat(34) + " bbb\n");
        assertEquals(MARGIN + "a".repeat(34) + "\n" + MARGIN + "bbb\n", result);
    }

    // The colors of a moved word are written again with it
    @Test
    void coloredWord_isMovedWithItsColor() {
        String word = "\u001b[33m" + "bbbbbbbb" + "\u001b[0m";
        String result = writeNested(40, "a".repeat(30) + " " + word + "\n");
        String erase = "\r\u001b[37C\u001b[K";
        assertEquals(MARGIN + "a".repeat(30) + " \u001b[33mbbb" + erase + "\n" + MARGIN + word + "\n", result);
    }

    // Without ANSI, the terminal can't erase the beginning of the word: it is cut
    @Test
    void noAnsi_wordIsCut() {
        boolean ansi = JkAnsi.isEnabled();
        JkAnsi.setEnabled(false);
        try {
            String result = writeNested(40, "a".repeat(30) + " bbbbbbbb\n");
            assertEquals(MARGIN + "a".repeat(30) + " bbb\n" + MARGIN + "bbbbb\n", result);
        } finally {
            JkAnsi.setEnabled(ansi);
        }
    }

    private static String writeNested(int width, String text) {
        JkLog.JkState.save();
        try {
            JkLog.setDecorator(JkLog.Style.FLAT);
            // At level 0 whatever the tests run before left: the margin depends on the nesting level
            JkLog.setThreadContext(JkLog.getDecorator(), 0);
            JkLog.startTask("task");
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            JkIndentLogDecorator.MarginStream marginStream =
                    new JkIndentLogDecorator.MarginStream(new PrintStream(bytes), () -> width);
            try (PrintStream out = new PrintStream(marginStream, true, StandardCharsets.UTF_8)) {
                out.print("\n" + text);  // Starts a line, so that the margin is printed
                out.flush();
            }
            JkLog.endTask();
            return bytes.toString(StandardCharsets.UTF_8).substring(1);
        } finally {
            JkLog.clearThreadContext();
            JkLog.JkState.restore();
        }
    }

}
