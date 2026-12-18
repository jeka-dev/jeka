package dev.jeka.core.tool;

import org.junit.jupiter.api.Test;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class ParallelSchedulerTest {

    private final Map<String, Long> starts = new ConcurrentHashMap<>();

    private final Map<String, Long> ends = new ConcurrentHashMap<>();

    @Test
    void dependencies_runBefore() {
        Map<String, List<String>> deps = Map.of("c", List.of("a"), "d", List.of("c", "b"));
        ParallelScheduler<String> scheduler = new ParallelScheduler<>(4,
                item -> deps.getOrDefault(item, List.of()));
        scheduler.run(List.of("a", "b", "c", "d"), this::recordRun);
        assertEquals(Set.of("a", "b", "c", "d"), ends.keySet());
        assertTrue(starts.get("c") >= ends.get("a"), "c started before a ended");
        assertTrue(starts.get("d") >= ends.get("c"), "d started before c ended");
        assertTrue(starts.get("d") >= ends.get("b"), "d started before b ended");
        assertTrue(scheduler.getCancelled().isEmpty());
    }

    @Test
    void independentItems_runConcurrently() {
        CyclicBarrier barrier = new CyclicBarrier(2);
        ParallelScheduler<String> scheduler = new ParallelScheduler<>(2, item -> List.of());

        // Each item waits for the other one: they can only end if they run at the same time
        assertDoesNotThrow(() -> scheduler.run(List.of("a", "b"), item -> {
            try {
                barrier.await(20, TimeUnit.SECONDS);
            } catch (Exception e) {
                throw new IllegalStateException(item + " did not run at the same time as the other item", e);
            }
        }));
    }

    @Test
    void failure_cancelsItemsNotStarted_andIsThrown() {
        IllegalStateException boom = new IllegalStateException("boom");
        ParallelScheduler<String> scheduler = new ParallelScheduler<>(1, item -> List.of());
        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> scheduler.run(List.of("a", "b", "c"), item -> {
                    recordRun(item);
                    if (item.equals("a")) {
                        throw boom;
                    }
                }));
        assertSame(boom, thrown);
        assertEquals(Set.of("a"), starts.keySet());
        assertEquals(List.of("b", "c"), scheduler.getCancelled());
    }

    @Test
    void failure_cancelsDependentItems() {
        ParallelScheduler<String> scheduler = new ParallelScheduler<>(2,
                item -> item.equals("b") ? List.of("a") : List.of());
        assertThrows(IllegalStateException.class, () -> scheduler.run(List.of("a", "b"), item -> {
            recordRun(item);
            throw new IllegalStateException(item);
        }));
        assertEquals(Set.of("a"), starts.keySet());
        assertEquals(List.of("b"), scheduler.getCancelled());
    }

    @Test
    void sorted_dependenciesFirst_otherwiseSameOrder() {
        Map<String, List<String>> deps = Map.of("a", List.of("c"), "c", List.of("x"), "b", List.of("b"));
        ParallelScheduler<String> scheduler = new ParallelScheduler<>(2,
                item -> deps.getOrDefault(item, List.of()));

        // 'x' is not among the items: ignored. 'b' depending on itself is ignored.
        assertEquals(List.of("c", "a", "b", "d"), scheduler.sorted(List.of("a", "b", "c", "d")));
    }

    @Test
    void sorted_cycle_keepsOrder() {
        Map<String, List<String>> deps = Map.of("a", List.of("b"), "b", List.of("a"));
        ParallelScheduler<String> scheduler = new ParallelScheduler<>(2,
                item -> deps.getOrDefault(item, List.of()));
        assertEquals(List.of("b", "a"), scheduler.sorted(List.of("a", "b")));
        assertDoesNotThrow(() -> scheduler.run(List.of("a", "b"), this::recordRun));
        assertEquals(Set.of("a", "b"), ends.keySet());
    }

    private void recordRun(String item) {
        starts.put(item, System.nanoTime());
        try {
            Thread.sleep(50);  // NOSONAR: simulates work, so that the items overlap in time
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        ends.put(item, System.nanoTime());
    }

}
