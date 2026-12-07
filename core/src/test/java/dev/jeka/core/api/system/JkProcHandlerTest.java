package dev.jeka.core.api.system;

import org.junit.jupiter.api.Test;

import java.nio.file.Paths;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class JkProcHandlerTest {

    private static JkProcess javaVersionProcess() {
        String java = Paths.get(System.getProperty("java.home"), "bin", "java").toString();
        return JkProcess.of(java, "-version").setLogCommand(false).setCollectStderr(true);
    }

    @Test
    void waitFor_returnsExitCode() {
        assertEquals(0, javaVersionProcess().execAsync().waitFor());
    }

    @Test
    void waitForWithTimeout_processEnds() {
        assertTrue(javaVersionProcess().execAsync().waitFor(60, TimeUnit.SECONDS));
    }

    // The interrupted status is kept, for the caller to stop
    @Test
    void waitFor_interrupted_keepsInterruptedStatus() {
        JkProcHandler handler = javaVersionProcess().execAsync();
        Thread.currentThread().interrupt();
        try {
            assertThrows(IllegalStateException.class, handler::waitFor);
            assertTrue(Thread.interrupted());   // also clears the status
        } finally {
            handler.waitFor(60, TimeUnit.SECONDS);
        }
    }

}
