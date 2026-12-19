package dev.jeka.core.api.text;

import dev.jeka.core.internal.text.ThreeColumnsText;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class JkColumnTextRegressionTest {

    @Test
    void wrappedCell_showsNextPartOnNextLine() {
        String text = JkColumnText.ofSingle(4, 4).add("abc def ghi").toString();
        assertEquals(3, text.lines().count(), text);
        assertTrue(text.contains("def"), text);
        assertTrue(text.contains("ghi"), text);

    }

    @Test
    void threeColumnsText_of_keepsSizesInPlace() {
        // A max size swapped with the middle size truncates the right column to the middle size
        String text = ThreeColumnsText.of(5, 10, 80).add("left", "a right text longer than ten").toString();
        assertTrue(text.contains("a right text longer than ten"), text);
        String withDelimiter = ThreeColumnsText.of(5, 80, 10, " - ").add("left", "a right text longer than ten")
                .toString();
        assertTrue(withDelimiter.contains("a right text longer than ten"), withDelimiter);
    }

}
