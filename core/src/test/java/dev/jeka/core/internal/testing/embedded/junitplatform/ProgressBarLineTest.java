/*
 * Copyright 2014-2026  the original author or authors.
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

package dev.jeka.core.internal.testing.embedded.junitplatform;

import dev.jeka.core.api.system.JkAnsi;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProgressBarLineTest {

    @AfterEach
    void restore() {
        JkAnsi.setEnabled(true);
    }

    @Test
    void line_narrowTerminal_barShrinksAndTestNameStaysVisible() {
        JkAnsi.setEnabled(false);
        String line = ProgressListeners.ProgressBarExecutionListener.line(210, 421, "FastDateParserTest", 70);

        assertTrue(line.length() <= 69 - 12, line);
        assertTrue(line.startsWith("Executing test 210/421 [====="), line);
        assertTrue(line.endsWith("] FastDateParserTest"), line);
    }

    @Test
    void line_veryNarrowTerminal_testNameIsCut() {
        JkAnsi.setEnabled(false);
        String line = ProgressListeners.ProgressBarExecutionListener.line(1, 421, "FastDateParserTest", 50);

        assertEquals(50 - 1 - 12, line.length(), line);
        assertTrue(line.startsWith("Executing test 001/421 [  "), line);
        assertTrue(line.endsWith("] F"), line);
    }

    @Test
    void line_tooNarrowForTheBar_showsCounterOnly() {
        String line = ProgressListeners.ProgressBarExecutionListener.line(1, 421, "FastDateParserTest", 40);

        assertEquals("Executing test 001/421 ", line);
    }

    @Test
    void line_ansi_plainBarOfVisibleLengthUnderTerminalWidth() {
        String line = ProgressListeners.ProgressBarExecutionListener.line(210, 421, "FastDateParserTest", 70);

        assertTrue(JkAnsi.visibleLength(line) <= 69 - 12, line);
        assertTrue(line.contains("\u2588") && line.endsWith(" FastDateParserTest"), line);
    }

    @Test
    void line_wideTerminal_fullBar() {
        JkAnsi.setEnabled(false);
        String line = ProgressListeners.ProgressBarExecutionListener.line(2, 2, "MyTest", 200);

        assertEquals("Executing test 2/2 [" + "=".repeat(50) + "] MyTest", line);
    }

}
