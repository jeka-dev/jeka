/*
 * Copyright 2014-2024  the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package dev.jeka.core.api.function;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class JkConsumersNamedOperationsTest {

    @Test
    void insertBeforeAndAfter_runInPlace() {
        JkConsumers<List<String>> consumers = JkConsumers.of();
        consumers.append("a", list -> list.add("a"))
                .append("c", list -> list.add("c"))
                .insertBefore("b", "c", list -> list.add("b"))
                .insertAfter("d", "c", list -> list.add("d"));
        List<String> calls = new ArrayList<>();
        consumers.accept(calls);
        assertEquals(List.of("a", "b", "c", "d"), calls);
        assertEquals(List.of("a", "b", "c", "d"), consumers.getConsumerNames());
        assertEquals(List.of("a", "b", "c", "d"), new ArrayList<>(consumers.toMap().keySet()));
    }

    @Test
    void replaceOrAppend_keepsThePlace() {
        JkConsumers<List<String>> consumers = JkConsumers.of();
        consumers.append("a", list -> list.add("a")).append("b", list -> list.add("b"));
        consumers.replaceOrAppend("a", list -> list.add("A")).replaceOrAppend("c", list -> list.add("c"));
        List<String> calls = new ArrayList<>();
        consumers.accept(calls);
        assertEquals(List.of("A", "b", "c"), calls);
    }

    @Test
    void removeAndContains() {
        JkConsumers<List<String>> consumers = JkConsumers.of();
        consumers.append("a", list -> list.add("a"));
        assertTrue(consumers.contains("a"));
        consumers.remove("a").remove("missing");
        assertFalse(consumers.contains("a"));
        assertTrue(consumers.isEmpty());
    }

    @Test
    void insertBefore_existingName_fails() {
        JkConsumers<List<String>> consumers = JkConsumers.of();
        consumers.append("a", list -> list.add("a"));
        assertThrows(IllegalArgumentException.class, () -> consumers.insertBefore("a", "a", list -> {}));
    }

    @Test
    void appendOther_andRunnablesFillWith_chain() {
        JkConsumers<List<String>> other = JkConsumers.of();
        other.append("x", list -> list.add("x"));
        JkConsumers<List<String>> consumers = JkConsumers.<List<String>>of().append(other);
        assertEquals(List.of("x"), consumers.getConsumerNames());
        JkRunnables runnables = JkRunnables.of().fillWith(JkRunnables.of().append("r", () -> {}));
        assertEquals(List.of("r"), runnables.getRunnableNames());
    }
}
