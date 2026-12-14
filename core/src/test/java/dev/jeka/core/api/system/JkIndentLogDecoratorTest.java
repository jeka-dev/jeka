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
            PrintStream out = new PrintStream(marginStream, true, StandardCharsets.UTF_8);
            out.print("\n" + text);  // Starts a line, so that the margin is printed
            out.flush();
            JkLog.endTask();
            return bytes.toString(StandardCharsets.UTF_8).substring(1);
        } finally {
            JkLog.clearThreadContext();
            JkLog.JkState.restore();
        }
    }

}
