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

package dev.jeka.core.api.function;

import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * A mutable, ordered chain of named {@link Consumer}s, itself acting as a single {@link Consumer}:
 * {@link #accept(Object)} passes the argument to each consumer of the chain, in order.
 * @param <T> The type consumed by the consumers.
 */
public class JkConsumers<T> implements Consumer<T> {

    private final LinkedList<Entry<Consumer<T>>> entries = new LinkedList<>();

    private JkConsumers() {
    }

    /**
     * Creates an empty {@link JkConsumers}.
     */
    public static <T> JkConsumers<T> of() {
        return new JkConsumers<T>();
    }

    /**
     * Appends the specified consumer to the chain, named after its <code>toString()</code>.
     */
    public JkConsumers<T> append(Consumer<T> consumer) {
        return append(consumer.toString(), consumer);
    }

    /**
     * Appends the specified consumer, with the specified name, to the consumer chain.
     */
    public JkConsumers<T> append(String name, Consumer<T> consumer) {
        this.entries.add(new Entry<>(name, consumer, null));
        return this;
    }

    /**
     * Appends the consumers of the specified {@code JkConsumers} to the end of this chain.
     */
    public JkConsumers<T> append(JkConsumers other) {
        this.entries.addAll(other.entries);
        return this;
    }

    /**
     * Inserts the specified consumer at the beginning of the chain, named after its <code>toString()</code>.
     */
    public JkConsumers<T> prepend(Consumer<T> consumer) {
        this.entries.add(0, new Entry<>(consumer.toString(), consumer, null));
        return this;
    }

    /**
     * Returns the names of the consumers, in execution order.
     */
    public List<String> getConsumerNames() {
        return Entry.sort(entries).stream()
                .map(entry -> entry.name)
                .collect(Collectors.toList());
    }

    @Override
    public void accept(T t) {
        entries.forEach(entry -> entry.runnable.accept(t));
    }

    @Override
    public String toString() {
        return getConsumerNames().toString();
    }

    /**
     * Returns <code>true</code> if the chain contains no consumer.
     */
    public boolean isEmpty() {
        return entries.isEmpty();
    }

    /**
     * Returns the consumers of the chain, keyed by name, in execution order.
     */
    public Map<String, Consumer<T>> toMap() {
        LinkedHashMap<String, Consumer<T>> map = new LinkedHashMap<>();
        for (Entry<Consumer<T>> entry : entries) {
            map.put(entry.name, entry.runnable);
        }
        return map;
    }
}
