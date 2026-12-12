package dev.jeka.core.api.system;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class JkLogBufferTest {

    private PrintStream initialOut;

    private PrintStream initialErr;

    private boolean initialShowDuration;

    private final ByteArrayOutputStream out = new ByteArrayOutputStream();

    private final ByteArrayOutputStream err = new ByteArrayOutputStream();

    @BeforeEach
    void setUp() {
        initialOut = System.out;
        initialErr = System.err;
        initialShowDuration = JkLog.isShowTaskDuration();
        JkLog.JkState.save();
        JkLog.setShowTaskDuration(false);
        JkLog.setDecorator(new JkIndentLogDecorator());
        JkLog.redirect(new PrintStream(out, true), new PrintStream(err, true));
    }

    @AfterEach
    void tearDown() {
        JkLog.JkState.restore();
        JkLog.setShowTaskDuration(initialShowDuration);
        System.setOut(initialOut);
        System.setErr(initialErr);
    }

    @Test
    void threadLogs_bufferedUntilFlush_sameRenderingAsDirectLogs() throws Exception {
        int initialLevel = JkLog.getCurrentNestedLevel();  // Other tests may leave tasks open
        JkLog.startTask("outer");
        out.reset();

        // Logged directly, as in sequence
        logSome("direct");
        String direct = out.toString(StandardCharsets.UTF_8);
        out.reset();

        // Logged by another thread, to a buffer
        JkLogBuffer buffer = JkLogBuffer.of();
        Thread thread = new Thread(() -> {
            buffer.activate();
            try {
                logSome("direct");
            } finally {
                buffer.deactivate();
            }
        });
        thread.start();
        thread.join();
        assertEquals("", out.toString(StandardCharsets.UTF_8), "Written before flush");
        assertFalse(buffer.isEmpty());

        buffer.flush();
        assertEquals(direct, out.toString(StandardCharsets.UTF_8));
        assertTrue(buffer.isEmpty());

        // The global task level is not changed by the thread
        assertEquals(initialLevel + 1, JkLog.getCurrentNestedLevel());
        JkLog.endTask();
    }

    @Test
    void otherThreads_logDirectly() throws Exception {
        JkLogBuffer buffer = JkLogBuffer.of();
        Thread thread = new Thread(() -> {
            buffer.activate();
            try {
                JkLog.info("from buffered thread");
                Thread other = new Thread(() -> JkLog.info("from thread created by the buffered thread"));
                other.start();
                join(other);
            } finally {
                buffer.deactivate();
            }
            JkLog.info("after deactivate");
        });
        thread.start();
        JkLog.info("from main thread");
        thread.join();

        String direct = out.toString(StandardCharsets.UTF_8);
        assertTrue(direct.contains("from main thread"), direct);
        assertTrue(direct.contains("after deactivate"), direct);
        assertFalse(direct.contains("from buffered thread"), direct);
        assertFalse(direct.contains("from thread created by the buffered thread"), direct);

        out.reset();
        buffer.flush();
        String flushed = out.toString(StandardCharsets.UTF_8);
        assertEquals(List.of("from buffered thread", "from thread created by the buffered thread"), lines(flushed));
    }

    @Test
    void errorStream_flushedToErrorTarget() throws Exception {
        JkLogBuffer buffer = JkLogBuffer.of();
        Thread thread = new Thread(() -> {
            buffer.activate();
            try {
                JkLog.getOutPrintStream().println("out 1");
                JkLog.getErrPrintStream().println("err 1");
                JkLog.getOutPrintStream().println("out 2");
            } finally {
                buffer.deactivate();
            }
        });
        thread.start();
        thread.join();
        buffer.flush();
        assertEquals(List.of("out 1", "out 2"), lines(out.toString(StandardCharsets.UTF_8)));
        assertEquals(List.of("err 1"), lines(err.toString(StandardCharsets.UTF_8)));
    }

    @Test
    void routeSystemStreams_toBufferOfCurrentThread() throws Exception {
        ByteArrayOutputStream previous = new ByteArrayOutputStream();
        PrintStream previousStream = new PrintStream(previous, true);
        System.setOut(previousStream);
        System.setErr(previousStream);
        JkLogBuffer buffer = JkLogBuffer.of();
        try (AutoCloseable ignored = JkLogBuffer.routeSystemStreams()) {
            Thread thread = new Thread(() -> {
                buffer.activate();
                try {
                    System.out.println("sysout of buffered thread");
                    System.err.println("syserr of buffered thread");
                    Thread other = new Thread(() -> System.out.println("sysout of created thread"));
                    other.start();
                    join(other);
                } finally {
                    buffer.deactivate();
                }
            });
            thread.start();
            System.out.println("sysout of main thread");
            thread.join();
        }
        assertSame(previousStream, System.out);
        assertSame(previousStream, System.err);
        assertEquals(List.of("sysout of main thread"), lines(previous.toString(StandardCharsets.UTF_8)));

        buffer.flush();
        assertEquals(List.of("sysout of buffered thread", "sysout of created thread"),
                lines(out.toString(StandardCharsets.UTF_8)));
        assertEquals(List.of("syserr of buffered thread"), lines(err.toString(StandardCharsets.UTF_8)));
    }

    private static void logSome(String prefix) {
        JkLog.info(prefix + " info");
        JkLog.startTask(prefix + " task");
        JkLog.info(prefix + " nested info");
        JkLog.warn(prefix + " nested warn");
        JkLog.getOutPrintStream().println(prefix + " printed");
        JkLog.endTask();
        JkLog.info(prefix + " end");
    }

    // Trimmed: the margin depends on the tasks other tests may leave open
    private static List<String> lines(String text) {
        return Arrays.stream(text.split("\\R")).map(String::trim).collect(Collectors.toList());
    }

    private static void join(Thread thread) {
        try {
            thread.join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

}
