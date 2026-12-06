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

import java.lang.reflect.Array;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.*;
import java.util.Map.Entry;

/**
 * Utility class for dealing with {@link Iterable}.
 *
 * @author Jerome Angibaud
 */
public final class JkUtilsIterable {

    /**
     * Returns a list holding the elements of the specified {@link Iterable}.
     * If the specified {@link Iterable} is already a {@link List}, it is returned as is; otherwise a new
     * {@link List} is created.
     */
    public static <T> List<T> listOf(Iterable<T> it) {
        if (it instanceof List) {
            return (List<T>) it;
        }
        final List<T> result = new LinkedList<>();
        for (final T t : it) {
            result.add(t);

        }
        return result;
    }

    /**
     * Returns a new mutable list holding the specified items, in order.
     */
    @SafeVarargs
    public static <T> List<T> listOf2orMore(T item1, T item2, T... others) {
        ArrayList<T> result = new ArrayList<>(others.length + 2);
        result.add(item1);
        result.add(item2);
        Collections.addAll(result, others);
        return result;
    }

    /**
     * Returns a new mutable list holding the specified items, in order.
     */
    @SafeVarargs
    public static <T> List<T> listOf1orMore(T item1, T... others) {
        ArrayList<T> result = new ArrayList<>(others.length + 1);
        result.add(item1);
        Collections.addAll(result, others);
        return result;
    }

    /**
     * Returns a list of the specified items without duplicates, keeping the first occurrence of each.
     */
    public static <T> List<T> listWithoutDuplicateOf(Iterable<T> items) {
        final Set<T> set = new HashSet<>();
        final LinkedList<T> result = new LinkedList<>();
        for (final T item : items) {
            if (!set.contains(item)) {
                set.add(item);
                result.add(item);
            }
        }
        return result;
    }

    /**
     * Adds the specified items to the recipient collection, skipping those it already contains.
     */
    public static <T> void addAllWithoutDuplicate(Collection<T> recipientList, Iterable<? extends T> items) {
        for (final T item : items) {
            if (!recipientList.contains(item)) {
                recipientList.add(item);
            }
        }
    }

    /**
     * Creates an array of the specified component type holding the items of the specified {@link Iterable}.
     */
    @SuppressWarnings("unchecked")
    public static <T> T[] arrayOf(Iterable<T> it, Class<T> clazz) {
        final List<T> list = listOf(it);
        final T[] result = (T[]) Array.newInstance(clazz, list.size());
        int i = 0;
        for (final T t : it) {
            result[i] = t;
            i++;
        }
        return result;
    }

    /**
     * Creates a mutable set of the specified items.
     */
    @SafeVarargs
    public static <T> Set<T> setOf(T... items) {
        final HashSet<T> result = new HashSet<>();
        result.addAll(Arrays.asList(items));
        return result;
    }

    /**
     * Creates a mutable set of the specified items.
     */
    public static <T> Set<T> setOf(Iterable<T> items) {
        final HashSet<T> result = new HashSet<>();
        for (final T item : items) {
            result.add(item);
        }
        return result;
    }

    /**
     * Creates a mutable map of the specified keys and values, passed in sequence as
     * <code>mapOf(key1, value1, key2, value2, ...)</code>.
     */
    @SuppressWarnings("unchecked")
    public static <T, U> Map<T, U> mapOf(T key, U value, Object... others) {
        final Map<T, U> result = new HashMap<>();
        result.put(key, value);
        for (int i = 0; i < others.length; i = i + 2) {
            final T otherKey = (T) others[i];
            final U otherValue = (U) others[i + 1];
            result.put(otherKey, otherValue);
        }
        return result;
    }

    /**
     * Creates a mutable map, keeping insertion order, of the specified keys and values, passed in sequence as
     * <code>mapOfAny(key1, value1, key2, value2, ...)</code>.
     */
    @SuppressWarnings("unchecked")
    public static <T, U> Map<T, U> mapOfAny(Object... others) {
        final Map<T, U> result = new LinkedHashMap<>();
        for (int i = 0; i < others.length; i = i + 2) {
            final T otherKey = (T) others[i];
            final U otherValue = (U) others[i + 1];
            result.put(otherKey, otherValue);
        }
        return result;
    }

    private static <T> List<Iterable<T>> removeEmptyIt(Iterable<Iterable<T>> iterables) {
        final List<Iterable<T>> result = new LinkedList<>();
        for (final Iterable<T> iterable : iterables) {
            if (iterable.iterator().hasNext()) {
                result.add(iterable);
            }
        }
        return result;
    }

    /**
     * Puts an entry in the specified map for each specified key, all with the same value.
     */
    public static <K, V> void putMultiEntry(Map<K, V> map, Iterable<K> keys, V value) {
        for (final K key : keys) {
            map.put(key, value);
        }
    }

    /**
     * Returns a new list concatenating the specified iterables.
     * The result is not backed by the specified {@link Iterable}s.
     */
    @SafeVarargs
    public static <T> List<T> concatLists(Iterable<? extends T>... lists) {
        final List<T> result = new LinkedList<>();
        for (final Iterable<? extends T> list : lists) {
            for (final T item : list) {
                result.add(item);
            }
        }
        return result;
    }

    /**
     * Creates a {@link Map} holding the specified properties.
     */
    public static Map<String, String> propertiesToMap(Properties properties) {
        final Map<String, String> result = new HashMap<>();
        for (final Object propKey : properties.keySet()) {
            result.put(propKey.toString(), properties.getProperty(propKey.toString()));
        }
        return result;
    }

    /**
     * Returns a string representation of the specified map, formatted as
     * <code>key0=value0, key1=value1, ...</code>
     */
    @SuppressWarnings("unchecked")
    public static String toString(Map<?, ?> map) {
        final StringBuilder builder = new StringBuilder();
        for (final Iterator<?> it = map.entrySet().iterator(); it.hasNext();) {
            final Map.Entry<Object, Object> entry = (Entry<Object, Object>) it.next();
            builder.append(entry.getKey()).append("=");
            builder.append(JkUtilsObject.toString(entry.getValue()));
            if (it.hasNext()) {
                builder.append(", ");
            }
        }
        return builder.toString();
    }

    /**
     * Returns the entries of the specified map as a list of strings, each formatted as <code>key=value</code>.
     */
    @SuppressWarnings("unchecked")
    public static List<String> toStrings(Map<?, ?> map) {
        final List<String> result = new LinkedList<>();
        for (final Object name : map.entrySet()) {
            final Map.Entry<Object, Object> entry = (Entry<Object, Object>) name;
            result.add(entry.getKey() + "=" + JkUtilsObject.toString(entry.getValue()));
        }
        return result;
    }

    /**
     * Returns a new array concatenating the two specified arrays.
     */
    public static <T> T[] concat(T[] a, T[] b) {
        final int aLen = a.length;
        final int bLen = b.length;

        @SuppressWarnings("unchecked")
        final T[] c = (T[]) Array.newInstance(a.getClass().getComponentType(), aLen + bLen);
        System.arraycopy(a, 0, c, 0, aLen);
        System.arraycopy(b, 0, c, aLen, bLen);

        return c;
    }

    /**
     * Returns the specified items one per line, each prefixed with the specified margin.
     */
    public static String toMultiLineString(Iterable<?> items, String margin) {
        StringBuilder sb = new StringBuilder();
        for (Iterator<?> it = items.iterator(); it.hasNext();) {
            Object item = it.next();
            sb.append(margin + item);
            if (it.hasNext()) {
                sb.append("\n");
            }
        }
        return sb.toString();
    }

    /**
     * Writes the specified strings, joined with the specified delimiter, to the specified file in UTF-8,
     * replacing its content. The file is created if needed.
     */
    public static void writeStringsTo(Path path, String delimiter, List<String> strings) {
        JkUtilsPath.createFileSafely(path);
        String content = String.join(delimiter, strings);
        JkUtilsPath.write(path, content.getBytes(StandardCharsets.UTF_8),
                StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING);
    }

    /**
     * Reads the specified UTF-8 file and splits its content with the specified delimiter. As the delimiter is
     * a regular expression, special characters must be escaped.
     */
    public static List<String> readStringsFrom(Path path, String delimiter) {
        String content = new String(JkUtilsPath.readAllBytes(path), StandardCharsets.UTF_8);
        return Arrays.asList(content.split(delimiter));
    }

    /**
     * Same as {@link #readStringsFrom(Path, String)} but returns an empty list if the file does not exist.
     */
    public static List<String> readStringSafelyFrom(Path path, String delimiter) {
        if (!Files.exists(path)) {
            return Collections.emptyList();
        }
        return readStringsFrom(path, delimiter);
    }

}
