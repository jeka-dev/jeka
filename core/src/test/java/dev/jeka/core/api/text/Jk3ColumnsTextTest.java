package dev.jeka.core.api.text;

import dev.jeka.core.internal.text.ThreeColumnsText;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Jk3ColumnsTextTest {

    @Test
    void toString_longRightValue_wrapsAlignedOnTheRightColumn() {
        ThreeColumnsText text = ThreeColumnsText.of(6, 0, 20).add("key", "aaa bbb ccc ddd eee fff");

        List<String> lines = text.toString().lines().skip(1).toList();

        assertTrue(lines.size() > 1, String.join("\n", lines));
        assertTrue(lines.get(0).startsWith("key    : aaa"), lines.get(0));
        lines.stream().skip(1).forEach(line -> {
            assertTrue(line.startsWith(" ".repeat(9)), line);
            assertTrue(!Character.isWhitespace(line.charAt(9)), line);
        });
    }

    @Test
    void toString_leftLongerThanItsColumn_putsRightValueOnNextLines() {
        ThreeColumnsText text = ThreeColumnsText.of(3, 0, 20).add("longKey", "value");

        List<String> lines = text.toString().lines().skip(1).toList();

        assertEquals(List.of("longKey : ", "      value"), lines);
    }

}
