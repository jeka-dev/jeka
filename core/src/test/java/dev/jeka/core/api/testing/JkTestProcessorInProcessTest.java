package dev.jeka.core.api.testing;

import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.system.JkLogBuffer;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests running in the JeKa JVM run one base at a time when child bases run in parallel.
 */
class JkTestProcessorInProcessTest {

    @Test
    void runInProcess_logsBuffered_oneThreadAtATime() throws Exception {
        assertEquals(1, maxConcurrentRuns(true));
    }

    @Test
    void runInProcess_logsNotBuffered_noLock() throws Exception {
        assertTrue(maxConcurrentRuns(false) > 1);
    }

    // Runs 3 threads calling runInProcess() at the same time, and returns the max number of them inside at once
    private static int maxConcurrentRuns(boolean buffered) throws Exception {
        AtomicInteger inside = new AtomicInteger();
        AtomicInteger max = new AtomicInteger();
        CountDownLatch allStarted = new CountDownLatch(3);
        List<Thread> threads = new ArrayList<>();
        List<JkLogBuffer> buffers = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            JkLogBuffer buffer = JkLogBuffer.of();
            buffers.add(buffer);
            Thread thread = new Thread(() -> {
                if (buffered) {
                    buffer.activate();
                }
                try {
                    allStarted.countDown();
                    await(allStarted);
                    JkTestProcessor.runInProcess(() -> {
                        max.accumulateAndGet(inside.incrementAndGet(), Math::max);
                        sleep(buffered ? 100 : 500);  // Without the lock, the 3 threads are inside at once
                        inside.decrementAndGet();
                        return null;
                    });
                } finally {
                    buffer.deactivate();
                }
            });
            threads.add(thread);
            thread.start();
        }
        for (Thread thread : threads) {
            thread.join(30_000);
        }
        buffers.forEach(JkLogBuffer::flush);
        JkLog.info("Max concurrent in-process runs: %s", max.get());
        return max.get();
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(20, TimeUnit.SECONDS));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);  // NOSONAR: simulates a test running for a while
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

}
