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

package dev.jeka.core.tool;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;

/*
 * Runs tasks on a pool of threads, each one once the tasks it depends on are done. Used to run the child bases of a
 * multi-module build in parallel.
 *
 * Fails fast: once a task fails, the tasks not started yet are cancelled. The tasks already running finish, then the
 * first failure is thrown.
 */
final class ParallelScheduler<T> {

    private final int threadCount;

    private final Function<T, Collection<T>> dependencies;

    private final List<T> cancelled = Collections.synchronizedList(new ArrayList<>());

    /**
     * @param dependencies returns the items an item depends on. Items not among those to run are ignored.
     */
    ParallelScheduler(int threadCount, Function<T, Collection<T>> dependencies) {
        this.threadCount = threadCount;
        this.dependencies = dependencies;
    }

    /**
     * Runs the task on each item, and returns once they are all done or cancelled. Throws the first exception
     * thrown by a task, as is if unchecked.
     * @param items in the order to start them, when they don't depend on each other.
     */
    void run(List<T> items, Consumer<T> task) {
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicInteger threadIndex = new AtomicInteger();
        Map<T, CompletableFuture<Void>> futures = new LinkedHashMap<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(threadCount, runnable -> {
            Thread thread = new Thread(runnable, "jeka-parallel-" + threadIndex.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        })) {
            for (T item : sorted(items)) {
                CompletableFuture<?>[] dependencyFutures = dependenciesAmong(item, items).stream()
                        .map(futures::get)
                        .filter(Objects::nonNull)  // dependency cycle: the order of the items decides
                        .toArray(CompletableFuture<?>[]::new);
                CompletableFuture<Void> future = CompletableFuture.allOf(dependencyFutures)
                        .handle((ignored, dependencyFailure) -> dependencyFailure == null)
                        .thenAcceptAsync(dependenciesDone -> runTask(item, task, dependenciesDone, failure),
                                executor);
                futures.put(item, future);
            }
            try {
                CompletableFuture.allOf(futures.values().toArray(new CompletableFuture<?>[0])).join();
            } catch (CompletionException | CancellationException e) {
                // Completes once all the tasks are done or cancelled: the first failure is thrown below
            }
        }  // All the tasks are done: closing the executor doesn't wait
        Throwable throwable = failure.get();
        if (throwable instanceof RuntimeException runtimeException) {
            throw runtimeException;
        }
        if (throwable instanceof Error error) {
            throw error;
        }
        if (throwable != null) {
            throw new IllegalStateException(throwable);
        }
    }

    /*
     * The items, each one after the items it depends on, otherwise in the specified order.
     */
    List<T> sorted(List<T> items) {
        LinkedHashSet<T> result = new LinkedHashSet<>();
        Set<T> visiting = new HashSet<>();
        items.forEach(item -> visit(item, items, visiting, result));
        return new ArrayList<>(result);
    }

    private void visit(T item, List<T> items, Set<T> visiting, LinkedHashSet<T> result) {
        if (result.contains(item) || !visiting.add(item)) {
            return;
        }
        dependenciesAmong(item, items).forEach(dependency -> visit(dependency, items, visiting, result));
        result.add(item);
    }

    private List<T> dependenciesAmong(T item, List<T> items) {
        return dependencies.apply(item).stream()
                .filter(dependency -> !dependency.equals(item))
                .filter(items::contains)
                .distinct()
                .toList();
    }

    /*
     * The items not run because a task failed, in the order they were cancelled.
     */
    List<T> getCancelled() {
        return new ArrayList<>(cancelled);
    }

    private void runTask(T item, Consumer<T> task, boolean dependenciesDone, AtomicReference<Throwable> failure) {
        if (!dependenciesDone || failure.get() != null) {
            cancelled.add(item);
            throw new CancellationException(item + " cancelled");
        }
        try {
            task.accept(item);
        } catch (Throwable t) {  //NOSONAR the first failure is thrown again by run()
            failure.compareAndSet(null, t);
            throw t;
        }
    }

}
