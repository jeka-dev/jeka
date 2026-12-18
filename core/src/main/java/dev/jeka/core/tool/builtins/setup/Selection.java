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

package dev.jeka.core.tool.builtins.setup;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.IntUnaryOperator;

/**
 * The answer to a numbered list: <code>all</code>, <code>none</code>, or items such as <code>1,2b</code>, where the
 * number is the line and the optional letter a sub-choice of that line.
 */
final class Selection {

    /** Means the default choice of a line, when no letter is given. */
    static final int DEFAULT_CHOICE = -1;

    final boolean all;

    /** Line number (1-based) to the chosen sub-choice (0-based), or {@link #DEFAULT_CHOICE}. */
    final Map<Integer, Integer> items;

    private Selection(boolean all, Map<Integer, Integer> items) {
        this.all = all;
        this.items = Collections.unmodifiableMap(items);
    }

    boolean isNone() {
        return !all && items.isEmpty();
    }

    /**
     * Parses the answer.
     *
     * @param lineCount The number of lines of the list.
     * @param choiceCount Gives the number of sub-choices of a line (1-based).
     * @throws IllegalArgumentException with a message for the user, when the answer is not valid.
     */
    static Selection parse(String answer, int lineCount, IntUnaryOperator choiceCount) {
        String text = answer == null ? "" : answer.trim().toLowerCase();
        if (text.equals("all")) {
            return new Selection(true, Map.of());
        }
        if (text.equals("none")) {
            return new Selection(false, Map.of());
        }
        if (text.isEmpty()) {
            throw new IllegalArgumentException("Type all, none, or numbers.");
        }
        Map<Integer, Integer> result = new LinkedHashMap<>();
        for (String token : text.split("[,\\s]+")) {
            if (!token.isEmpty()) {
                addItem(result, token, lineCount, choiceCount);
            }
        }
        return new Selection(false, result);
    }

    private static void addItem(Map<Integer, Integer> result, String token, int lineCount,
                                IntUnaryOperator choiceCount) {
        if (!token.matches("\\d+[a-z]?")) {
            throw new IllegalArgumentException("'" + token + "' is not a number such as 1 or 2b.");
        }
        char last = token.charAt(token.length() - 1);
        boolean hasLetter = Character.isLetter(last);
        int line = Integer.parseInt(hasLetter ? token.substring(0, token.length() - 1) : token);
        if (line < 1 || line > lineCount) {
            throw new IllegalArgumentException("There is no line " + line + ".");
        }
        int choice = hasLetter ? last - 'a' : DEFAULT_CHOICE;
        if (hasLetter && choice >= choiceCount.applyAsInt(line)) {
            throw new IllegalArgumentException("Line " + line + " has no choice " + last + ".");
        }
        Integer previous = result.get(line);
        if (previous != null && previous != choice) {
            throw new IllegalArgumentException("Choose only one item of line " + line + ".");
        }
        result.put(line, choice);
    }

}
