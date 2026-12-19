package dev.jeka.core.api.system;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class JkProgressLineTest {

    private final ByteArrayOutputStream console = new ByteArrayOutputStream();

    private PrintStream initialOut;

    private PrintStream initialErr;

    @BeforeEach
    void setUp() {
        initialOut = System.out;
        initialErr = System.err;
        JkLog.JkState.save();
        JkLog.setDecorator(new JkIndentLogDecorator());
        PrintStream consoleStream = new PrintStream(console, true);
        JkLog.redirect(consoleStream, consoleStream);
    }

    @AfterEach
    void tearDown() {
        JkProgressLine.stop();
        JkLog.JkState.restore();
        System.setOut(initialOut);
        System.setErr(initialErr);
    }

    @Test
    void line_displayed_erasedBeforeBlocks_andAtStop() throws Exception {
        AtomicReference<String> text = new AtomicReference<>("running: a, b");
        JkProgressLine.startWithoutConsoleCheck(new PrintStream(console, true), text::get);
        waitFor("running: a, b");

        // A block is written on a new line: the progress line is erased first
        JkLogBuffer buffer = JkLogBuffer.of();
        Thread thread = new Thread(() -> {
            buffer.activate();
            JkLog.info("block line");
            buffer.deactivate();
        });
        thread.start();
        thread.join();
        buffer.flush();
        String afterBlock = content();
        int blockIndex = afterBlock.indexOf("block line");
        String beforeBlock = afterBlock.substring(0, blockIndex).replaceAll(" +\\z", "");  // Margin removed
        assertTrue(beforeBlock.replace(" ", "").endsWith("running:a,b\r\r"), beforeBlock.replace("\r", "\\r"));

        // Displayed again, with the new text, after the block
        text.set("running: b");
        waitFor("running: b");
        assertTrue(content().lastIndexOf("running: b") > blockIndex, content());

        // Erased at stop: the end of the console is blank
        JkProgressLine.stop();
        String end = content().substring(content().lastIndexOf("running: b"));
        assertTrue(end.matches("(?s)running: b *\\r +\\r"), end.replace("\r", "\\r"));
    }

    @Test
    void longText_truncated() throws Exception {
        String longText = "x".repeat(150);
        JkProgressLine.startWithoutConsoleCheck(new PrintStream(console, true), () -> longText);
        waitFor("...");
        JkProgressLine.stop();
        assertFalse(content().contains("x".repeat(98)), content());
    }

    @Test
    void start_withoutConsole_displaysNothing() {
        JkProgressLine.start(new PrintStream(console, true), () -> "running");
        JkProgressLine.stop();
        if (dev.jeka.core.internal.utils.SystemUtils.CONSOLE == null) {
            assertEquals("", content());
        }
    }

    private void waitFor(String text) throws InterruptedException {
        for (int i = 0; i < 100 && !content().contains(text); i++) {
            Thread.sleep(20);  // NOSONAR: polls the output of the progress thread
        }
        assertTrue(content().contains(text), content());
    }

    private String content() {
        return console.toString(StandardCharsets.UTF_8);
    }

}
