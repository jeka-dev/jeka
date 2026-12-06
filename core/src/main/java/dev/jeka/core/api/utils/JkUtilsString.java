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

package dev.jeka.core.api.utils;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Utility class for dealing with strings.
 *
 * @author Jerome Angibaud
 */
public final class JkUtilsString {

    private JkUtilsString() {
        // Not meant to be instantiated
    }

    /**
     * Joins the elements of the given iterable into a single string using the specified separator.
     *
     * @param items     the iterable containing the elements to be joined
     * @param separator the string to be used as separator between the elements
     */
    static String join(Iterable<?> items, String separator) {
        final StringBuilder builder = new StringBuilder();
        final Iterator<?> it = items.iterator();
        while (it.hasNext()) {
            builder.append(it.next().toString());
            if (it.hasNext()) {
                builder.append(separator);
            }
        }
        return builder.toString();
    }

    /**
     * Returns the specified string but upper-casing its first character.
     */
    public static String capitalize(String string) {
        if (string.isEmpty()) {
            return string;
        }
        if (string.length() == 1) {
            return string.toUpperCase();
        }
        final String first = string.substring(0, 1);
        final String remaining = string.substring(1);
        return first.toUpperCase() + remaining;
    }

    /**
     * Returns the specified string but lower-casing its first character.
     */
    public static String uncapitalize(String string) {
        if (string.isEmpty()) {
            return string;
        }
        if (string.length() == 1) {
            return string.toLowerCase();
        }
        final String first = string.substring(0, 1);
        final String remaining = string.substring(1);
        return first.toLowerCase() + remaining;
    }

    /**
     * Returns the first of the specified candidates contained in the specified string, or <code>null</code> if
     * none is.
     */
    public static String firstMatching(String stringToMatch, String... candidates) {
        for (final String candidate : candidates) {
            if (stringToMatch.contains(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    /**
     * Returns the number of occurrences of the specified character in the specified string.
     */
    public static int countOccurrence(String matchedString, char occurrence) {
        int count = 0;
        for (final char c : matchedString.toCharArray()) {
            if (c == occurrence) {
                ++count;
            }
        }
        return count;
    }


    /**
     * Returns the substring after the last occurrence of the delimiter. The delimiter is not part of the result.
     * Returns an empty string if the delimiter is not found or if the string ends with it.
     */
    public static String substringAfterLast(String string, String delimiter) {
        final int index = string.lastIndexOf(delimiter);
        if (index == -1 || string.endsWith(delimiter)) {
            return "";
        }
        return string.substring(index + delimiter.length());
    }

    /**
     * Returns the substring before the first occurrence of the delimiter. The delimiter is not part of the result.
     * Returns an empty string if the delimiter is not found.
     */
    public static String substringBeforeFirst(String string, String delimiter) {
        final int index = string.indexOf(delimiter);
        if (index == -1) {
            return "";
        }
        return string.substring(0, index);
    }

    /**
     * Returns the substring after the first occurrence of the delimiter. The delimiter is not part of the result.
     * Returns an empty string if the delimiter is not found.
     */
    public static String substringAfterFirst(String string, String delimiter) {
        final int index = string.indexOf(delimiter);
        if (index == -1) {
            return "";
        }
        return string.substring(index + delimiter.length());
    }

    /**
     * Returns the substring before the last occurrence of the delimiter. The delimiter is not part of the result.
     * Returns an empty string if the delimiter is not found, or if the string starts with it (even when it occurs
     * again later).
     */
    public static String substringBeforeLast(String string, String delimiter) {
        final int index = string.lastIndexOf(delimiter);
        if (index == -1 || string.startsWith(delimiter)) {
            return "";
        }
        return string.substring(0, index);
    }

    /**
     * Returns a string made of the specified pattern repeated the specified number of times.
     * For example, <code>repeat("##", 3)</code> returns <i>######</i>.
     */
    public static String repeat(String pattern, int count) {
        final StringBuilder builder = new StringBuilder();
        for (int i = 0; i < count; i++) {
            builder.append(pattern);
        }
        return builder.toString();
    }

    /**
     * Returns a string containing the quantity and the noun, as "3 files". The noun is in plural form if
     * the quantity is greater than 1.
     */
    public static String pluralize(int count, String singular, String plural) {
        if (count > 1) {
            return count + " " + plural;
        }
        return count + " " + singular;
    }

    /**
     * Same as {@link #pluralize(int, String, String)}, with the plural form being the singular form + 's'.
     */
    public static String pluralize(int count, String singular) {
        return pluralize(count, singular, singular + 's');
    }

    private static final byte[] HEX_CHAR_TABLE = { (byte) '0', (byte) '1', (byte) '2', (byte) '3',
            (byte) '4', (byte) '5', (byte) '6', (byte) '7', (byte) '8', (byte) '9', (byte) 'a',
            (byte) 'b', (byte) 'c', (byte) 'd', (byte) 'e', (byte) 'f' };

    /**
     * Returns the lower-case hexadecimal form of the given array of bytes.
     */
    public static String toHexString(byte[] raw) throws IllegalArgumentException {
        final byte[] hex = new byte[2 * raw.length];
        int index = 0;

        for (final byte b : raw) {
            final int v = b & 0xFF;
            hex[index++] = HEX_CHAR_TABLE[v >>> 4];
            hex[index++] = HEX_CHAR_TABLE[v & 0xF];
        }
        return new String(hex, StandardCharsets.US_ASCII);
    }

    /**
     * Returns <code>true</code> if the specified string ends with any of the
     * candidates.
     */
    public static boolean endsWithAny(String stringToMatch, String... candidates) {
        for (final String candidate : candidates) {
            if (stringToMatch.endsWith(candidate)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns <code>true</code> if the specified string contains any of the candidates.
     */
    public static boolean containsAny(String stringToMatch, String... candidates) {
        for (final String candidate : candidates) {
            if (stringToMatch.contains(candidate)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns <code>true</code> if the specified string starts with any of the
     * candidates.
     */
    public static boolean startsWithAny(String stringToMatch, String... stringToCheckEquals) {
        for (final String candidate : stringToCheckEquals) {
            if (stringToMatch.startsWith(candidate)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Checks if the given string starts with an uppercase letter.
     *
     * @param str the string to check; may be null or empty
     * @return {@code true} if the string starts with an uppercase letter, {@code false} otherwise
     */
    public static boolean startsWithUpperCase(String str) {
        if (str == null || str.isEmpty()) {
            return false; // Return false if the string is null or empty
        }
        char firstChar = str.charAt(0);
        return Character.isUpperCase(firstChar); // Check if the first character is uppercase
    }

    /**
     * Returns <code>true</code> if the specified string is <code>null</code>, empty or a single space (" ").
     * Note that other whitespace strings, as "  " or "\t", are not considered blank.
     */
    public static boolean isBlank(String string) {
        if (string == null) {
            return true;
        }
        return string.isEmpty() || " ".equals(string);
    }

    /**
     * Returns <code>true</code> if the specified string can be parsed as a number by
     * {@link Double#parseDouble(String)}. So "1.5", "-3" or "1e3" are accepted, not only digits.
     */
    public static boolean isDigits(String string) {
        try {
            Double.parseDouble(string);
            return true;
        } catch(NumberFormatException e){
            return false;
        }
    }

    /**
     * Returns the names of the variable tokens, written <code>${name}</code>, found in the specified string, in
     * order of appearance.
     */
    public static List<String> extractVariableToken(String string) {
        boolean onDollar = false;
        boolean inToken = false;
        String currentToken = "";
        List<String> result = new LinkedList<>();
        for (int i = 0; i < string.length(); i++) {
            char currentChar = string.charAt(i);
            if (inToken) {
                if (currentChar == '}') {
                    result.add(currentToken);
                    currentToken = "";
                    inToken = false;
                } else {
                    currentToken = currentToken + currentChar;
                }
            } else if (onDollar) {
                if (currentChar == '{') {
                    inToken = true;
                }
            }
            onDollar = currentChar == '$';
        }
        return result;
    }

    /**
     * Replaces the variable tokens, written <code>${name}</code>, of the specified string with the values
     * provided by the replacer function.
     *
     * @param replacer A function that takes a token name and returns its replacement value.
     * @throws IllegalArgumentException if the replacer returns <code>null</code> for a token.
     */
    public static String interpolate(String string, Function<String, String> replacer) {
        List<String> variableTokens = JkUtilsString.extractVariableToken(string);
        String result = string;
        for (String token : variableTokens) {
            String value = replacer.apply(token);
            if (token != null) {
                JkUtilsAssert.argument(value != null, "No replacement defined for token %s", token);
                result = result.replace("${" + token + "}", value);
            }
        }
        return result;
    }

    /**
     * Returns the specified string truncated to the specified max length and ending with <i>...</i>, if it is
     * longer than this max length. Otherwise, or if max is negative, the string is returned as is.
     */
    public static String ellipse(String string, int max) {
        if (string.length() <= 3) {
            return string;
        }
        if (string.length() <= max || max < 0) {
            return string;
        }
        return string.substring(0, max-3) + "...";
    }

    /**
     * Splits a command line into arguments. Arguments are separated by spaces; single or double quotes
     * group words into one argument.
     * <p>
     * Borrowed from Ant.
     *
     * @throws IllegalArgumentException if the quotes of the command line are unbalanced.
     */
    public static String[] parseCommandline(String commandline) {
        if (commandline == null || commandline.isEmpty()) {
            // no command? no string
            return new String[0];
        }
        // parse with a simple finite state machine

        final int normal = 0;
        final int inQuote = 1;
        final int inDoubleQuote = 2;
        int state = normal;
        final StringTokenizer tok = new StringTokenizer(commandline, "\"' ", true);
        final ArrayList<String> result = new ArrayList<>();
        final StringBuilder current = new StringBuilder();
        boolean lastTokenHasBeenQuoted = false;

        while (tok.hasMoreTokens()) {
            final String nextTok = tok.nextToken();
            switch (state) {
            case inQuote:
                if ("'".equals(nextTok)) {
                    lastTokenHasBeenQuoted = true;
                    state = normal;
                } else {
                    current.append(nextTok);
                }
                break;
            case inDoubleQuote:
                if ("\"".equals(nextTok)) {
                    lastTokenHasBeenQuoted = true;
                    state = normal;
                } else {
                    current.append(nextTok);
                }
                break;
            default:
                if ("'".equals(nextTok)) {
                    state = inQuote;
                } else if ("\"".equals(nextTok)) {
                    state = inDoubleQuote;
                } else if (" ".equals(nextTok)) {
                    if (lastTokenHasBeenQuoted || current.length() != 0) {
                        result.add(current.toString());
                        current.setLength(0);
                    }
                } else {
                    current.append(nextTok);
                }
                lastTokenHasBeenQuoted = false;
                break;
            }
        }
        if (lastTokenHasBeenQuoted || current.length() != 0) {
            result.add(current.toString());
        }
        if (state == inQuote || state == inDoubleQuote) {
            throw new IllegalArgumentException("unbalanced quotes in " + commandline);
        }
        return result.toArray(new String[0]);
    }

    /**
     * Same as {@link #parseCommandline(String)}, but returns a list.
     */
    public static List<String> parseCommandlineAsList(String commandline) {
        return Arrays.asList(parseCommandline(commandline));
    }

    /**
     * Appends the specified pad character to the string until it reaches the minimum length.
     */
    public static String padEnd(String string, int minLength, char padChar) {
        if (string.length() >= minLength) {
            return string;
        }
        StringBuilder sb = new StringBuilder(minLength);
        sb.append(string);
        for (int i = string.length(); i < minLength; i++) {
            sb.append(padChar);
        }
        return sb.toString();
    }

    /**
     * Prepends the specified pad character to the string until it reaches the minimum length.
     */
    public static String padStart(String string, int minLength, char padChar) {
        if (string.length() >= minLength) {
            return string;
        }
        StringBuilder sb = new StringBuilder(minLength);
        for (int i = string.length(); i < minLength; i++) {
            sb.append(padChar);
        }
        sb.append(string);
        return sb.toString();
    }

    /**
     * Returns <code>null</code> if the specified string is blank (see {@link #isBlank(String)}), the string itself
     * otherwise.
     */
    public static String blankToNull(String in) {
        return isBlank(in) ? null : in;
    }

    /**
     * Returns an empty string if the specified string is <code>null</code>, the string itself otherwise.
     */
    public static String nullToEmpty(String in) {
        return in == null ? "" : in;
    }

    /**
     * Same as {@link #blankToNull(String)}.
     */
    public static String emptyToNull(String in) {
        return isBlank(in) ? null : in;
    }

    /**
     * Wraps the given text at word boundaries so that lines do not exceed the specified length. If a word is longer
     * than this length, the text is returned unchanged.
     */
    public static String wrapStringCharacterWise(String input, int maxLineLength) {
        StringBuilder stringBuilder = new StringBuilder(Optional.ofNullable(input).orElse(""));
        int index = 0;
        while(stringBuilder.length() > index + maxLineLength) {
            int lastLineReturn = stringBuilder.lastIndexOf("\n", index + maxLineLength);
            if (lastLineReturn > index) {
                index = lastLineReturn;
            } else {
                index = stringBuilder.lastIndexOf(" ", index + maxLineLength);
                if (index == -1) {

                    // One word is too long to fit, try best effort
                    int newMaxLength = Arrays.stream(input.split(" |\n"))
                            .map(String::length)
                            .max(Comparator.naturalOrder())
                            .orElse(input.length() +1);
                    if (newMaxLength >= maxLineLength) {
                        return input;
                    }
                    return wrapStringCharacterWise(input, newMaxLength);
                }
                stringBuilder.replace(index, index + 1, "\n");
                index++;
            }
        }
        return stringBuilder.toString();
    }

    /**
     * Returns the specified paragraph with the specified margin prepended to each line.
     */
    public static String withLeftMargin(String paragraph, String margin) {
        String all = Arrays.stream(paragraph.split("\n"))
                .map(line -> margin + line)
                .reduce("",  (one, two) -> one + "\n" + two);
        return all.substring(1); // remove first 'br'
    }

    /**
     * Returns a readable representation of command line arguments: each argument is split with the platform
     * path separator (':' or ';'), and each non-blank item is written on its own line, prefixed with the margin.
     */
    public static String readableCommandAgs(String margin, List<String> options) {
        StringBuilder sb = new StringBuilder();
        options.stream()
                .flatMap(item -> Stream.of(item.split(File.pathSeparator)))
                .filter(item -> !JkUtilsString.isBlank(item))
                .forEach(item -> sb.append(margin + item + "\n"));
        if (sb.length() > 0) {
            sb.deleteCharAt(sb.length() -1);
        }
        return sb.toString();
    }

    /**
     * Shortens a fully qualified name by abbreviating to their first letter the package segments, meaning those
     * before the first segment starting with an upper-case letter.
     * For instance, it replaces "com.example.pack.ClassName.method" with "c.e.p.ClassName.method".
     *
     * @param fullName The fully qualified name, including the class and optionally a member name.
     *                 If <code>null</code> or without dot, it is returned as is.
     */
    public static String shortenPackageName(String fullName) {
        if (fullName == null || !fullName.contains(".")) {
            return fullName; // Return as-is for invalid input or no package
        }

        String[] parts = fullName.split("\\.");
        boolean found = false;
        List<String> resultParts = new ArrayList<>();
        for (String part : parts) {
            if (part.isEmpty()) {
                resultParts.add("");

            } else if (found) {
                resultParts.add(part);

            } else if (startsWithUpperCase(part)) {
                found = true;
                resultParts.add(part);

            } else {
                resultParts.add(part.substring(0, 1));
            }
        }

        return String.join(".", resultParts);
    }

    /**
     * Removes the package segments, meaning those before the first segment starting with an upper-case letter,
     * from a fully qualified name. For instance, it replaces "com.example.ClassName.method" with
     * "ClassName.method".
     *
     * @param fullName The fully qualified name. If <code>null</code> or without dot, it is returned as is.
     */
    public static String removePackagePrefix(String fullName) {
        if (fullName == null || !fullName.contains(".")) {
            return fullName; // Return as-is for invalid input or no package
        }

        String[] parts = fullName.split("\\.");
        boolean found = false;
        List<String> resultParts = new ArrayList<>();
        for (String part : parts) {
            if (part.isEmpty()) {
                resultParts.add("");

            } else if (found) {
                resultParts.add(part);

            } else if (startsWithUpperCase(part)) {
                found = true;
                resultParts.add(part);
            }
        }

        return String.join(".", resultParts);
    }

    /**
     * Splits the specified string on spaces, after trimming it. Note that consecutive spaces produce empty
     * items. A <code>null</code> or blank string gives an empty list.
     */
    public static List<String> splitWhiteSpaces(String string) {
        String sanitized = JkUtilsString.nullToEmpty(string).trim();
        if (sanitized.isEmpty()) {
            return Collections.emptyList();
        }
        return Arrays.stream(JkUtilsString.nullToEmpty(string).trim().split(" "))
                .map(String::trim)
                .collect(Collectors.toList());
    }

    /**
     * Formats a list of command line options for display, one option per line. An option starting with '-' is
     * followed, on the same line, by its value. Options longer than 100 characters holding path separators,
     * as classpaths, are split one entry per line.
     */
    public static String formatOptions(List<String> options) {
        StringBuilder sb = new StringBuilder();
        boolean followHyphen = false;
        for (String option : options) {
            if (option.contains(File.pathSeparator) && option.length() > 100) {
                Arrays.stream(option.split(File.pathSeparator))
                        .forEach(item -> sb.append("\n    ").append(item));
            } else if (option.startsWith("-")) {
                sb.append("\n  ").append(option);
                followHyphen = true;
            } else if (followHyphen){
                sb.append(" ").append(option);
                followHyphen = false;
            } else {
                sb.append("\n  ").append(option);
                followHyphen = false;
            }
        }
        return sb.toString();
    }

    /**
     * Returns <code>true</code> if the text matches the pattern, where '*' matches any sequence of characters,
     * including an empty one. Returns <code>true</code> if both are <code>null</code>.
     */
    public static boolean matchesPattern(String text, String pattern) {
        if (text == null || pattern == null) {
            return text == null && pattern == null;
        }

        return matchesPatternRecursive(text, 0, pattern, 0);
    }

    private static boolean matchesPatternRecursive(String text, int textIndex,
                                                   String pattern, int patternIndex) {
        // If we've reached the end of the pattern
        if (patternIndex == pattern.length()) {
            return textIndex == text.length();
        }

        // If we've reached the end of the text but not the pattern
        if (textIndex == text.length()) {
            // Check if remaining pattern consists only of '*'
            for (int i = patternIndex; i < pattern.length(); i++) {
                if (pattern.charAt(i) != '*') {
                    return false;
                }
            }
            return true;
        }

        char patternChar = pattern.charAt(patternIndex);

        if (patternChar == '*') {
            // Try matching '*' with empty string, or with one or more characters
            // First try empty match (skip the '*')
            if (matchesPatternRecursive(text, textIndex, pattern, patternIndex + 1)) {
                return true;
            }
            // Then try matching one or more characters
            return matchesPatternRecursive(text, textIndex + 1, pattern, patternIndex);
        } else {
            // Regular character matching
            if (text.charAt(textIndex) == patternChar) {
                return matchesPatternRecursive(text, textIndex + 1, pattern, patternIndex + 1);
            } else {
                return false;
            }
        }
    }

}
