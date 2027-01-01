/*
 * Copyright 2014-2024  the original author or authors.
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

package dev.jeka.core.api.project;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class JavaNamesTest {

    @Test
    void read_leavesOutCommentsAndLiterals() {
        String source = """
                import a.B; // C
                /* D " */ class E { char c = '"'; char d = '\\''; F f; /** {@link G} */
                String s = "H \\" I // "; J j = K.L; String t = \"""
                    M " N \\\""" O
                    \"""; P$Q$R<S> x; }
                """;
        Set<String> names = JavaNames.read(source);
        assertTrue(names.containsAll(List.of("a", "B", "E", "F", "J", "K", "L", "P", "P$Q", "P$Q$R", "S")), names.toString());
        for (String name : List.of("C", "D", "G", "H", "I", "M", "N", "O")) {
            assertFalse(names.contains(name), name);
        }
    }

    @Test
    void read_translatesUnicodeEscapes() {
        String escape = "\\" + "u";
        assertTrue(JavaNames.read("class A { " + escape + "0042 b; }").contains("B"));
        assertTrue(JavaNames.read("String s = " + escape + "0022 X " + escape + "uu0022; Y y;").contains("Y"));
        assertFalse(JavaNames.read("String s = " + escape + "0022 X " + escape + "uu0022; Y y;").contains("X"));
        assertTrue(JavaNames.read("String s = \"\\" + escape + "0022\"; Y y;").contains("Y"));  // not an escape
    }

    @Test
    void read_unterminated_ends() {
        for (String source : List.of("\"abc", "'", "/* a", "\"\"\" a", "\"\\", "\\" + "u12", "// a")) {
            assertNotNull(JavaNames.read(source));
        }
    }

}
