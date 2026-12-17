package dev.jeka.core.api.system;

import dev.jeka.core.api.java.JkJavaProcess;
import dev.jeka.core.api.utils.JkUtilsSystem;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

// Covers the API of the system package as changed for 0.12 (issue #595)
class JkSystemApi012Test {

    private static final String JAVA = JkJavaProcess.CURRENT_JAVA_EXEC_DIR.resolve("java").toString();

    @Test
    void execCmd_returnsTheResultOfTheRunAndLeavesTheProcessUnchanged() {
        JkProcess process = JkProcess.of(JAVA).setLogCommand(false).setCollectStderr(true);

        JkProcResult result = process.execCmd("-version");

        assertTrue(result.isSuccess());
        result.assertSuccess();
        assertTrue(result.getStderrAsString().contains("version"), result.getStderrAsString());
        assertEquals(1, process.getParams().size(), "the copy ran, not this process");
    }

    @Test
    void execCmdLine_returnsTheResult() {
        JkProcResult result = JkProcess.of(JAVA).setLogCommand(false).setFailOnError(false)
                .execCmdLine("-no-such-option-%s", "x");

        assertFalse(result.isSuccess());
    }

    @Test
    void os_matchesOneOperatingSystemAtMost() {
        int count = (JkOs.isWindows() ? 1 : 0) + (JkOs.isMacOs() ? 1 : 0) + (JkOs.isLinux() ? 1 : 0);

        assertTrue(count <= 1);
        assertEquals(JkUtilsSystem.IS_WINDOWS, JkOs.isWindows());
        assertEquals(JkUtilsSystem.IS_MACOS, JkOs.isMacOs());
        assertEquals(JkUtilsSystem.IS_LINUX, JkOs.isLinux());
    }

    @Test
    void properties_factories() {
        assertTrue(JkProperties.of().getAll().isEmpty());
        assertSame(JkProperties.ofEnvironmentVariables(), JkProperties.ofEnvironmentVariables());
        JkProperties props = JkProperties.ofInputStream(
                new ByteArrayInputStream("a=1\nb.c=2".getBytes(StandardCharsets.UTF_8)));
        assertEquals("1", props.get("a"));
        assertEquals("2", props.get("b.c"));
        JkProperties fromSupplier = JkProperties.ofInputStream(
                () -> new ByteArrayInputStream("x=y".getBytes(StandardCharsets.UTF_8)));
        assertEquals("y", fromSupplier.get("x"));
    }

    @Test
    void log_animationAndVerbosityAccessors() {
        boolean initial = JkLog.isAcceptAnimation();
        try {
            JkLog.setAcceptAnimation(!initial);
            assertEquals(!initial, JkLog.isAcceptAnimation());
        } finally {
            JkLog.setAcceptAnimation(initial);
        }
        assertEquals(JkLog.isVerbose(), JkLog.getVerbosity() == JkLog.Verbosity.VERBOSE
                || JkLog.getVerbosity() == JkLog.Verbosity.DEBUG);
    }

}
