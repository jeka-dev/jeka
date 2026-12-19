package dev.jeka.core.api.system;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JkAnsiTest {

    private static final String ESC = "\u001B[";

    @AfterEach
    void restore() {
        JkAnsi.setEnabled(true);
    }

    @Test
    void colorsAndAttributes_enabled_writeStandardSequences() {
        assertEquals(ESC + "33mfoo" + ESC + "0m", JkAnsi.colorize(JkAnsi.Color.YELLOW, "foo"));
        assertEquals(ESC + "2m" + ESC + "34mTask: " + ESC + "0m",
                JkAnsi.of().a(JkAnsi.Attribute.INTENSITY_FAINT).fg(JkAnsi.Color.BLUE).a("Task: ").reset().toString());
        assertEquals(ESC + "90mx", JkAnsi.of().fgBright(JkAnsi.Color.BLACK).a("x").toString());
    }

    @Test
    void cursorAndErase_enabled_writeStandardSequences() {
        assertEquals(ESC + "3A", JkAnsi.of().cursorUp(3).toString());
        assertEquals(ESC + "2D", JkAnsi.of().cursorLeft(2).toString());
        assertEquals("", JkAnsi.of().cursorUp(0).toString());
        assertEquals(ESC + "0K", JkAnsi.of().eraseLine().toString());
        assertEquals(ESC + "2K", JkAnsi.of().eraseLine(JkAnsi.EraseKind.ALL).toString());
    }

    @Test
    void disabled_keepsTextOnly() {
        JkAnsi.setEnabled(false);
        assertEquals("foo", JkAnsi.colorize(JkAnsi.Color.YELLOW, "foo"));
        assertEquals("Task: ", JkAnsi.of().a(JkAnsi.Attribute.INTENSITY_FAINT).fg(JkAnsi.Color.BLUE)
                .a("Task: ").reset().cursorUp(1).eraseLine().toString());
    }


    @Test
    void progressBar_enabled_plainBarOfLengthPlusTwoCells() {
        String bar = JkAnsi.progressBar(1, 2, 8);

        assertEquals(ESC + "34m" + "\u2588".repeat(5) + ESC + "90m" + "\u2591".repeat(5) + ESC + "0m", bar);
        assertEquals(10, JkAnsi.visibleLength(bar));
        assertEquals(10, JkAnsi.visibleLength(JkAnsi.progressBar(5, 2, 8)));
    }

    @Test
    void progressBar_disabled_brackets() {
        JkAnsi.setEnabled(false);
        assertEquals("[====    ]", JkAnsi.progressBar(1, 2, 8));
        assertEquals("[        ]", JkAnsi.progressBar(0, 0, 8));
    }

}
