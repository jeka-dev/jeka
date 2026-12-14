package dev.jeka.core.tool.builtins.setup;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class SelectionTest {

    // Line 2 has 2 choices, the others 1
    private static Selection parse(String answer) {
        return Selection.parse(answer, 3, line -> line == 2 ? 2 : 1);
    }

    @Test
    void allAndNone() {
        assertTrue(parse("all").all);
        assertTrue(parse(" ALL ").all);
        assertTrue(parse("none").isNone());
    }

    @Test
    void numbersAndLetters() {
        Selection selection = parse("1, 2b 3");
        assertFalse(selection.all);
        assertEquals(Map.of(1, Selection.DEFAULT_CHOICE, 2, 1, 3, Selection.DEFAULT_CHOICE), selection.items);
        assertEquals(Map.of(2, 0), parse("2a,2a").items);
    }

    @Test
    void invalid_refusedWithMessage() {
        assertTrue(assertThrows(IllegalArgumentException.class, () -> parse("2a,2b")).getMessage()
                .contains("only one"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> parse("4")).getMessage()
                .contains("no line 4"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> parse("2c")).getMessage()
                .contains("no choice c"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> parse("1b")).getMessage()
                .contains("no choice b"));
        assertThrows(IllegalArgumentException.class, () -> parse("x"));
        assertThrows(IllegalArgumentException.class, () -> parse(""));
        assertThrows(IllegalArgumentException.class, () -> parse("0"));
    }

}
