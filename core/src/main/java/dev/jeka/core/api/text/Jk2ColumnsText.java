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

package dev.jeka.core.api.text;

import dev.jeka.core.api.utils.JkUtilsString;

import java.util.Arrays;
import java.util.LinkedList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Formats text into two columns separated by a delimiter. The right column is wrapped to fit a maximum
 * line size.
 */
public class Jk2ColumnsText {

    private final int leftSize;

    private final int maxSize;

    private final String delimiter;

    private boolean adjustLeft;

    private String marginLeft = "";

    /**
     * The rows added to this text.
     */
    public final List<Row> rows = new LinkedList<>();

    private Jk2ColumnsText(int leftSize, int maxSize, String delimiter) {
        this.leftSize = leftSize;
        this.maxSize = maxSize;
        this.delimiter = delimiter;
    }

    /**
     * Creates a <code>Jk2ColumnsText</code> with the specified parameters.
     *
     * @param leftSize the size of the left column
     * @param maxSize the maximum size of each line
     * @param delimiter the delimiter separating the columns
     */
    public static Jk2ColumnsText of(int leftSize, int maxSize, String delimiter) {
        return new Jk2ColumnsText(leftSize, maxSize, delimiter);
    }

    /**
     * Creates a <code>Jk2ColumnsText</code> with the specified sizes and " : " as delimiter.
     *
     * @see #of(int, int, String)
     */
    public static Jk2ColumnsText of(int leftSize, int maxSize) {
        return new Jk2ColumnsText(leftSize, maxSize, " : ");
    }

    /**
     * Adds a row with the specified left and right values.
     */
    public Jk2ColumnsText add(String left, Object right) {
        rows.add(new Row(left, Objects.toString(right)));
        return this;
    }

    /**
     * Sets whether the left column shrinks to the longest left value fitting in the left size. Left values
     * longer than the left size are never truncated: their right value starts on the next line.
     * <p>
     * Initial value is <code>false</code>.
     */
    public Jk2ColumnsText setAdjustLeft(boolean adjustLeft) {
        this.adjustLeft = adjustLeft;
        return this;
    }

    /**
     * Sets the string prefixing each line of the result.
     */
    public Jk2ColumnsText setMarginLeft(String marginLeft) {
        this.marginLeft = marginLeft;
        return this;
    }

    @Override
    public String toString() {
        int effectiveLeftSize = adjustLeft ? Integer.min(largestOkLeft(), leftSize)
                : leftSize;
        String result = rows.stream()
                .map(row -> row.format(effectiveLeftSize, maxSize, delimiter))
                .flatMap(List::stream)
                .map(line -> marginLeft + line)
                .reduce("", (init, line) -> init + line + "\n");
        if (result.isEmpty()) {
            return "";
        }
        return result.substring(0, result.length()-1); // remove last '\n'
    }

    private int largestOkLeft() {
        return rows.stream()
                .map(row -> row.left.length())
                .filter(length -> length <= leftSize)
                .max(Integer::compare).orElse(1000);
    }

    private static class Row {

        final String left;

        final String right;

        Row(String left, String right) {
            this.left = left;
            this.right = right;
        }

        List<String> format(int leftLength, int maxLength, String separator) {
            List<String> result = new LinkedList<>();
            int rightStartIndex = leftLength + separator.length();
            String rightPad = JkUtilsString.repeat(" ", rightStartIndex);
            int rightLength = maxLength - rightStartIndex;

            // If left exceed left size
            if (left.length() > leftLength) {
                result.add(left + separator);
                wrap(right, rightLength).map(line -> rightPad + line).forEach(result::add);

            } else {
                List<String> rightLines = wrap(right, rightLength).collect(Collectors.toCollection(LinkedList::new));
                result.add(JkUtilsString.padEnd(left, leftLength, ' ') + separator + rightLines.get(0));
                rightLines.remove(0);
                rightLines.forEach(line -> result.add(rightPad + line));
            }
            return result;
        }

        private Stream<String> wrap(String original, int size) {
            return Arrays.stream(JkUtilsString.wrapStringCharacterWise(original, size).split("\n"));
        }
    }


}
