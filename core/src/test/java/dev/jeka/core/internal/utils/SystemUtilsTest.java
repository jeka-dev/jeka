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

package dev.jeka.core.internal.utils;

import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SystemUtilsTest {

    @Test
    void terminalWidth_columnsVariable_thenStty_thenDefault() {
        assertEquals(90, SystemUtils.terminalWidth("90", () -> "40 200"));
        assertEquals(200, SystemUtils.terminalWidth(null, () -> "40 200\n"));
        assertEquals(200, SystemUtils.terminalWidth("abc", () -> "40 200"));
        assertEquals(120, SystemUtils.terminalWidth(null, () -> null));
        assertEquals(120, SystemUtils.terminalWidth("0", () -> "garbage"));
    }

    @Test
    void supportsSymbols_windows_needsUtf8AndACapableTerminal() {
        Map<String, String> windowsTerminal = Map.of("WT_SESSION", "id");

        assertTrue(SystemUtils.supportsSymbols(true, "UTF-8", true, windowsTerminal));
        assertTrue(SystemUtils.supportsSymbols(true, "UTF-8", true, Map.of("TERM_PROGRAM", "vscode")));
        assertTrue(SystemUtils.supportsSymbols(true, "UTF-8", true, Map.of("TERMINAL_EMULATOR", "JetBrains-JediTerm")));
        assertTrue(SystemUtils.supportsSymbols(true, "UTF-8", false, Map.of()), "output of an IDE");
        assertFalse(SystemUtils.supportsSymbols(true, "UTF-8", true, Map.of()), "classic console");
        assertFalse(SystemUtils.supportsSymbols(true, "cp850", true, windowsTerminal));
        assertFalse(SystemUtils.supportsSymbols(true, null, false, Map.of()));
    }

    @Test
    void symbolOr_unsupported_returnsText() {
        assertEquals("⏱", SystemUtils.symbolOr(true, "⏱", "Duration:"));
        assertEquals("Duration:", SystemUtils.symbolOr(false, "⏱", "Duration:"));
    }

    @Test
    void supportsSymbols_otherSystems_always() {
        assertTrue(SystemUtils.supportsSymbols(false, null, true, Map.of()));
    }

}
