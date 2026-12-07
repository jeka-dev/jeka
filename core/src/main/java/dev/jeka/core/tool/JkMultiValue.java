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

import java.math.BigDecimal;
import java.util.*;

/**
 * A type-safe container mapping String keys to values, sorted by key. Numeric keys are compared as numbers
 * (so "2" comes before "10"); other keys are compared as strings.
 *
 * <h2>Overview</h2>
 * <p>This container is designed to be used as {@code public final} fields of KBean classes, so that
 * its entries can be set from properties or from the command line.</p>
 *
 * <h2>Usage Example</h2>
 * <pre>{@code
 * class MyKBean extends KBean {
 *
 *     public final JkMultiValue<String> phones = JkMultiValue.of(String.class);
 *
 *     public final JkMultiValue<Address> addresses = JkMultiValue.of(Address.class);
 *
 *     public static class Address {
 *         @JkDoc("The street name and number")
 *         public String street;
 *         public int zip;
 *     }
 * }
 * }</pre>
 *
 * <h2>Property Configuration</h2>
 * <pre>{@code
 * # jeka.properties example
 * @my.phones.gsm=0856432321
 * @my.phones.home=0123456789
 *
 * @my.addresses.main.street=Buckingham Street 45
 * @my.addresses.main.zip=21050
 *
 * @my.addresses.secondary.street=Rue boyard 32
 * @my.addresses.secondary.zip=14540
 * }</pre>
 *
 * @param <T> The type of values stored in this container
 */
public final class JkMultiValue<T> {

    static final String KEY_TEXT = "[key]";

    private final TreeMap<String, T> values;

    private final Class<T> type;

    private JkMultiValue(Class<T> type) {
        this.type = type;
        this.values = new TreeMap<>(new NumericAwareComparator());
    }

    /**
     * Creates an empty container for values of the specified type.
     */
    public static <T> JkMultiValue<T> of(Class<T> type) {
        return new JkMultiValue<T>(type);
    }

    /**
     * Returns the value associated with the specified key, or <code>null</code> if there is none.
     */
    public T get(String name) {
        return values.get(name);
    }

    /**
     * Returns the keys, sorted.
     */
    public List<String> getKeys() {
        return new ArrayList<>(values.keySet());
    }

    /**
     * Returns the values, sorted by key.
     */
    public List<T> getValues() {
        return new ArrayList<>(values.values());
    }

    /**
     * Returns the key-value entries, sorted by key.
     */
    public List<Map.Entry<String, T>> getEntries() {
        return new ArrayList<>(values.entrySet());
    }

    /**
     * Associates the specified value with the specified key, replacing any previous value.
     */
    public void put(String key, T value) {
        values.put(key, value);
    }

    /**
     * Returns the type of the values held by this container.
     */
    public Class<T> getType() {
        return type;
    }

    void putAny(String key, Object value) {
        values.put(key, (T) value);
    }

    static boolean propNameMatches(String propDescName, String actualPropName) {
        if (propDescName.equals(actualPropName)) {
            return true;
        }
        String[] candidateParts = actualPropName.split("\\.");

        // Hande case where the key is empty, like in 'phones.=098989'
        if (actualPropName.endsWith(".")) {
            String[] newArray = new String[candidateParts.length + 1];
            System.arraycopy(candidateParts, 0, newArray, 0, candidateParts.length);
            newArray[newArray.length - 1] = "";
            candidateParts = newArray;
        }
        String[] nameParts = propDescName.split("\\.");
        if (candidateParts.length != nameParts.length) {
            return false;
        }
        for (int i = 0; i < nameParts.length; i++) {
            String namePart = nameParts[i];
            if (namePart.equals(KEY_TEXT)) {
                continue;
            }
            if (!namePart.equals(candidateParts[i])) {
                return false;
            }
        }
        return true;
    }

    @Override
    public String toString() {
        return values.toString();
    }

    private static class NumericAwareComparator implements Comparator<String> {
        @Override
        public int compare(String s1, String s2) {
            // Check if both strings represent numbers (including decimals)
            if (isNumeric(s1) && isNumeric(s2)) {
                try {
                    // Try parsing as BigDecimal to handle both integers and decimals
                    BigDecimal n1 = new BigDecimal(s1);
                    BigDecimal n2 = new BigDecimal(s2);
                    return n1.compareTo(n2);
                } catch (NumberFormatException e) {
                    // Fallback to string comparison
                    return s1.compareTo(s2);
                }
            }
            // Default to natural string comparison
            return s1.compareTo(s2);
        }

        private boolean isNumeric(String str) {
            if (str == null || str.isEmpty()) {
                return false;
            }
            // Regex for numbers (including decimals and negative numbers)
            return str.matches("-?(\\d+(\\.\\d+)?|\\.\\d+)");
        }
    }

}
