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

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Reads the names found in the text of a Java source, whatever they stand for: comments, strings and characters are
 * left out.
 */
final class JavaNames {

    private static final String TEXT_BLOCK = "\"\"\"";

    private final String text;

    private int index;

    private final Set<String> names = new TreeSet<>();

    private JavaNames(String text) {
        this.text = text;
    }

    /**
     * Returns the names of the specified source.
     */
    static Set<String> read(String text) {
        JavaNames javaNames = new JavaNames(text.contains("\\u") ? translateEscapes(text) : text);
        javaNames.readAll();
        return javaNames.names;
    }

    /**
     * Returns the parts of the specified name before each '$': <code>A</code> and <code>A$B</code> for <code>A$B$C</code>.
     */
    static List<String> prefixes(String name) {
        List<String> result = new ArrayList<>();
        for (int i = name.indexOf('$', 1); i > 0; i = name.indexOf('$', i + 1)) {
            result.add(name.substring(0, i));
        }
        return result;
    }

    // As javac does before anything else: an escape can stand for any character, even a quote. After an odd number of
    // backslashes, it isn't one.
    private static String translateEscapes(String text) {
        StringBuilder result = new StringBuilder(text.length());
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (c != '\\' || i + 1 == text.length()) {
                result.append(c);
                i++;
            } else if (text.charAt(i + 1) != 'u') {
                result.append(c).append(text.charAt(i + 1));
                i += 2;
            } else {
                int digits = i + 1;
                while (digits < text.length() && text.charAt(digits) == 'u') {
                    digits++;
                }
                int end = Math.min(digits + 4, text.length());
                try {
                    result.append((char) Integer.parseInt(text.substring(digits, end), 16));
                } catch (NumberFormatException e) {
                    result.append(' ');  // javac fails on it
                }
                i = end;
            }
        }
        return result.toString();
    }

    private void readAll() {
        while (index < text.length()) {
            char c = text.charAt(index);
            if (text.startsWith("//", index)) {
                skipLine();
            } else if (text.startsWith("/*", index)) {
                skipTo("*/", index + 2);
            } else if (text.startsWith(TEXT_BLOCK, index)) {
                skipLiteral(TEXT_BLOCK);
            } else if (c == '"' || c == '\'') {
                skipLiteral(String.valueOf(c));
            } else if (Character.isJavaIdentifierPart(c)) {
                readName();
            } else {
                index++;
            }
        }
    }

    private void readName() {
        int start = index;
        while (index < text.length() && Character.isJavaIdentifierPart(text.charAt(index))) {
            index++;
        }
        String name = text.substring(start, index);
        names.add(name);
        names.addAll(prefixes(name));
    }

    private void skipLine() {
        while (index < text.length() && text.charAt(index) != '\n' && text.charAt(index) != '\r') {
            index++;
        }
    }

    private void skipTo(String end, int from) {
        int found = text.indexOf(end, from);
        index = found < 0 ? text.length() : found + end.length();
    }

    private void skipLiteral(String delimiter) {
        index += delimiter.length();
        while (index < text.length() && !text.startsWith(delimiter, index)) {
            index += text.charAt(index) == '\\' ? 2 : 1;
        }
        index += delimiter.length();
    }

}
