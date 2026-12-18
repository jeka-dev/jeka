package dev.jeka.core.api.system;

import dev.jeka.core.internal.system.BusyIndicator;
import dev.jeka.core.api.java.JkJavaProcess;
import dev.jeka.core.internal.utils.SystemUtils;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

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
        assertEquals(SystemUtils.IS_WINDOWS, JkOs.isWindows());
        assertEquals(SystemUtils.IS_MACOS, JkOs.isMacOs());
        assertEquals(SystemUtils.IS_LINUX, JkOs.isLinux());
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

    @Test
    void addEnv_isSeenByTheProcess() {
        Assumptions.assumeFalse(JkOs.isWindows());
        JkProcResult result = JkProcess.of("sh", "-c", "echo $JK_TEST_VAR").setLogCommand(false)
                .addEnv("JK_TEST_VAR", "hello").setCollectStdout(true).exec();

        assertEquals("hello", result.getStdoutAsString().strip());
    }

    @Test
    void setRedirectErrorStream_sendsStderrToStdout() {
        JkProcResult result = JkProcess.of(JAVA, "-version").setLogCommand(false)
                .setRedirectErrorStream(true).setCollectStdout(true).exec();

        assertTrue(result.getStdoutAsString().contains("version"), result.getStdoutAsString());
    }

    @Test
    void execAsync_handlerReadsStdout() {
        JkProcHandler handler = JkProcess.of(JAVA, "-version").setLogCommand(false)
                .setRedirectErrorStream(true).setCollectStdout(true).execAsync();

        assertEquals(0, handler.waitFor());
        assertTrue(handler.getStdoutAsString().contains("version"), handler.getStdoutAsString());
        assertTrue(handler.getStdoutAsMultiline().stream().anyMatch(line -> line.contains("version")));
    }

    @Test
    void propertiesOfUrl_readsAFileUrl(@TempDir Path tempDir) throws Exception {
        Path file = tempDir.resolve("p.properties");
        Files.writeString(file, "k=v");

        assertEquals("v", JkProperties.ofUrl(file.toUri().toString()).get("k"));
    }

    @Test
    void locatorAndInfo_accessors() {
        assertTrue(Files.isDirectory(JkLocator.getJekaRepositoryCacheDir()));
        assertEquals(JkInfo.getJekaVersion(), JkInfo.getJekaVersion());
    }

    @Test
    void ansiBuilder_replacesTheRemovedStatics() {
        boolean initial = JkAnsi.isEnabled();
        try {
            JkAnsi.setEnabled(true);
            assertEquals("\u001b[33mx\u001b[0m", JkAnsi.colorize(JkAnsi.Color.YELLOW, "x"));
            assertEquals("\u001b[2A", JkAnsi.of().cursorUp(2).toString());
            assertEquals("\u001b[2K", JkAnsi.of().eraseLine(JkAnsi.EraseKind.ALL).toString());
        } finally {
            JkAnsi.setEnabled(initial);
        }
    }

    @Test
    void inheritJkLogOptions_animationsDisabled_addsLnaOption() {
        boolean initial = JkLog.isAcceptAnimation();
        try {
            JkLog.setAcceptAnimation(false);
            assertTrue(JkProcess.of("x").inheritJkLogOptions().getParams().contains("-lna"));
            JkLog.setAcceptAnimation(true);
            assertFalse(JkProcess.of("x").inheritJkLogOptions().getParams().contains("-lna"));
        } finally {
            JkLog.setAcceptAnimation(initial);
        }
    }

    @Test
    void verbosity_getterDrivesWhatIsPrinted() {
        JkLog.Verbosity initial = JkLog.getVerbosity();
        try {
            JkLog.setVerbosity(JkLog.Verbosity.MUTE);
            assertSame(JkLog.getOutPrintStream(), JkLog.getErrPrintStream(), "both are the no-op stream");

            JkLog.setVerbosity(JkLog.Verbosity.WARN_AND_ERRORS);
            assertEquals(JkLog.Verbosity.WARN_AND_ERRORS, JkLog.getVerbosity());
            JkLog.info("not printed");
            JkLog.warn("printed");
            JkLog.error("printed");

            JkLog.setVerbosity(JkLog.Verbosity.DEBUG);
            JkLog.debug(20, "debug message %s", "wrapped");
            assertTrue(JkLog.isVerbose());
        } finally {
            JkLog.setVerbosity(initial);
        }
    }

    @Test
    void progressLineAndBusyIndicator_animationsDisabled_doNothing() {
        boolean initial = JkLog.isAcceptAnimation();
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        try {
            JkLog.setAcceptAnimation(false);
            java.io.PrintStream printStream = new java.io.PrintStream(out, true);
            JkProgressLine.start(printStream, () -> "progress");
            JkProgressLine.stop();
            BusyIndicator.start(printStream, "busy");
            BusyIndicator.stop();
        } finally {
            JkLog.setAcceptAnimation(initial);
        }
        assertEquals("", out.toString());
    }

}
