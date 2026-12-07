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

package dev.jeka.core.tool;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class JkMultiValueTest {

    @Test
    void nameMath() {
        assertTrue(JkMultiValue.propNameMatches("phones.[key]", "phones.gsm"));
        assertTrue(JkMultiValue.propNameMatches("phones.[key]", "phones."));
    }

    @Test
    void keys_numeric_areSortedAsNumbers() {
        JkMultiValue<String> multiValue = JkMultiValue.of(String.class);
        multiValue.put("10", "ten");
        multiValue.put("9", "nine");
        multiValue.put("-1.5", "minus");
        multiValue.put(".5", "half");
        multiValue.put("b", "letter");
        assertEquals(java.util.List.of("-1.5", ".5", "9", "10", "b"), multiValue.getKeys());
    }

    // Used to backtrack in super-linear time on long non-numeric keys
    @Test
    void keys_longNonNumeric_areSortedQuickly() {
        String longKey = "1".repeat(50_000) + "x";
        JkMultiValue<String> multiValue = JkMultiValue.of(String.class);
        assertTimeoutPreemptively(java.time.Duration.ofSeconds(5), () -> {
            multiValue.put(longKey, "a");
            multiValue.put(longKey + "y", "b");
        });
        assertEquals(2, multiValue.getKeys().size());
    }

}
