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

package dev.jeka.core.internal.marshalling.json;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Minimal JSON reader and writer, without third-party library. It handles {@link Map}, {@link Collection}, {@link String},
 * {@link Number}, {@link Boolean} and <code>null</code>, not other Java classes.
 */
public final class Json {

    private final String text;

    private int pos;

    private Json(String text) {
        this.text = text;
    }

    /**
     * Parses a JSON object. Numbers are mapped to {@link Double}, and the order of the keys is kept.
     *
     * @throws IllegalArgumentException if the text is not a valid JSON object.
     */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> parseObject(String json) {
        if (parse(json) instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }
        throw new IllegalArgumentException("Invalid JSON: an object is expected");
    }

    /**
     * Parses a JSON array.
     *
     * @see #parseObject(String)
     */
    @SuppressWarnings("unchecked")
    public static List<Object> parseArray(String json) {
        if (parse(json) instanceof List<?> list) {
            return (List<Object>) list;
        }
        throw new IllegalArgumentException("Invalid JSON: an array is expected");
    }

    /**
     * Writes the specified value as JSON, on a single line. The entries of a map whose value is <code>null</code> are
     * left out.
     *
     * @throws IllegalArgumentException if the value holds an object of a type not handled.
     */
    public static String toJson(Object value) {
        StringBuilder out = new StringBuilder();
        write(value, out);
        return out.toString();
    }

    private static void write(Object value, StringBuilder out) {
        if (value instanceof String string) {
            writeString(string, out);
        } else if (value instanceof Map<?, ?> map) {
            String separator = "";
            out.append('{');
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (entry.getValue() != null) {
                    out.append(separator);
                    writeString(String.valueOf(entry.getKey()), out);
                    out.append(':');
                    write(entry.getValue(), out);
                    separator = ",";
                }
            }
            out.append('}');
        } else if (value instanceof Collection<?> collection) {
            String separator = "";
            out.append('[');
            for (Object item : collection) {
                out.append(separator);
                write(item, out);
                separator = ",";
            }
            out.append(']');
        } else if (value == null || value instanceof Boolean
                || value instanceof Number number && Double.isFinite(number.doubleValue())) {
            out.append(value);
        } else {
            throw new IllegalArgumentException("Cannot write as JSON: " + value + " (" + value.getClass().getName() + ")");
        }
    }

    private static void writeString(String string, StringBuilder out) {
        out.append('"');
        for (char c : string.toCharArray()) {
            switch (c) {
                case '"', '\\' -> out.append('\\').append(c);
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < ' ') {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        out.append('"');
    }

    private static Object parse(String text) {
        Json parser = new Json(text);
        Object result = parser.value();
        if (parser.peek() != 0) {
            throw parser.error("end of text expected");
        }
        return result;
    }

    private Object value() {
        char c = peek();
        return switch (c) {
            case '{' -> object();
            case '[' -> array();
            case '"' -> string();
            case 't' -> literal("true", true);
            case 'f' -> literal("false", false);
            case 'n' -> literal("null", null);
            default -> number();
        };
    }

    private Map<String, Object> object() {
        Map<String, Object> result = new LinkedHashMap<>();
        expect('{');
        if (!skip('}')) {
            do {
                peek();
                String key = string();
                expect(':');
                result.put(key, value());
            } while (skip(','));
            expect('}');
        }
        return result;
    }

    private List<Object> array() {
        List<Object> result = new ArrayList<>();
        expect('[');
        if (!skip(']')) {
            do {
                result.add(value());
            } while (skip(','));
            expect(']');
        }
        return result;
    }

    private String string() {
        expect('"');
        StringBuilder result = new StringBuilder();
        while (true) {
            char c = next();
            if (c == '"') {
                return result.toString();
            }
            if (c < ' ') {
                throw error("control character in a string");
            }
            result.append(c == '\\' ? escaped() : c);
        }
    }

    private char escaped() {
        char c = next();
        return switch (c) {
            case '"', '\\', '/' -> c;
            case 'b' -> '\b';
            case 'f' -> '\f';
            case 'n' -> '\n';
            case 'r' -> '\r';
            case 't' -> '\t';
            case 'u' -> {
                int code = 0;
                for (int i = 0; i < 4; i++) {
                    int digit = Character.digit(next(), 16);
                    if (digit < 0) {
                        throw error("4 hexadecimal digits expected");
                    }
                    code = code * 16 + digit;
                }
                yield (char) code;
            }
            default -> throw error("unknown escape sequence");
        };
    }

    private Double number() {
        int start = pos;
        while (pos < text.length() && "+-.eE0123456789".indexOf(text.charAt(pos)) >= 0) {
            pos++;
        }
        String number = text.substring(start, pos);
        if (!number.matches("-?(0|[1-9][0-9]*)([.][0-9]+)?([eE][+-]?[0-9]+)?")) {
            pos = start;
            throw error("value expected");
        }
        return Double.valueOf(number);
    }

    private Object literal(String literal, Object value) {
        if (!text.startsWith(literal, pos)) {
            throw error("value expected");
        }
        pos += literal.length();
        return value;
    }

    // The next character that is not a white space, without consuming it, or 0 at the end of the text
    private char peek() {
        while (pos < text.length() && " \t\r\n".indexOf(text.charAt(pos)) >= 0) {
            pos++;
        }
        return pos < text.length() ? text.charAt(pos) : 0;
    }

    private boolean skip(char expected) {
        if (peek() != expected) {
            return false;
        }
        pos++;
        return true;
    }

    private void expect(char expected) {
        if (!skip(expected)) {
            throw error("'" + expected + "' expected");
        }
    }

    private char next() {
        if (pos >= text.length()) {
            throw error("unexpected end of text");
        }
        return text.charAt(pos++);
    }

    private IllegalArgumentException error(String message) {
        return new IllegalArgumentException("Invalid JSON at position " + pos + ": " + message);
    }
}
