package dev.jeka.core.api.system;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class JkProcResultTest {

    @Test
    void getStdout_notCollected_throwsIllegalState() {
        JkProcResult result = new JkProcResult(0, null, null);
        IllegalStateException e = assertThrows(IllegalStateException.class, result::getStdout);
        assertTrue(e.getMessage().contains("setCollectStdout"), e.getMessage());
        assertThrows(IllegalStateException.class, result::getStdoutAsString);
    }

    @Test
    void getStderr_onlyStderrCollected_returnsIt() {
        JkProcResult result = new JkProcResult(0, null, "err".getBytes());
        assertEquals("err", new String(result.getStderr()));
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> new JkProcResult(0, "out".getBytes(), null).getStderr());
        assertTrue(e.getMessage().contains("setCollectStderr"), e.getMessage());
        assertThrows(IllegalStateException.class, () -> new JkProcResult(0, null, null).getStderrAsString());

    }
}
