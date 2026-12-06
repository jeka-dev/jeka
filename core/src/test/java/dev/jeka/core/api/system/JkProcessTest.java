package dev.jeka.core.api.system;

import dev.jeka.core.api.utils.JkUtilsSystem;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.TimeUnit;

/**
 * Created by angibaudj on 25-07-17.
 */
class JkProcessTest {

    @Test
    void dirOnWindows() throws Exception {
        //JkLog.setDecorator(JkLog.Style.BRACE);

        if (JkUtilsSystem.IS_WINDOWS) {
            Path toto = Paths.get(JkProcessTest.class.getResource( "toto").toURI());
            Path totoWithSpaces = Paths.get(JkProcessTest.class.getResource("toto with spaces").toURI());
            Path parent = toto.getParent();

            Assertions.assertTrue(Files.exists(parent));
            JkProcess.of("find", "a string", totoWithSpaces.toAbsolutePath().toString())
                    //.setLogCommand(true)
                    .exec();
        }
    }

    @Test
    void destroyAtJvmShutdown_syncExec_leavesNoShutdownHook() {
        int initialCount = JkAbstractProcess.destroyHookCount();
        for (int i = 0; i < 20; i++) {
            shortProcess().setDestroyAtJvmShutdown(true).exec();
        }

        // Not 'equals': the hook of a process started by another test may be removed meanwhile
        int count = JkAbstractProcess.destroyHookCount();
        Assertions.assertTrue(count <= initialCount, "Hooks left by exec(): " + (count - initialCount));
    }

    @Test
    void destroyAtJvmShutdown_asyncExec_removesShutdownHookWhenProcessEnds() throws Exception {
        Process process = longProcess().setDestroyAtJvmShutdown(true).execAsync().getProcess();
        try {
            Thread hook = JkAbstractProcess.destroyHook(process);
            Assertions.assertNotNull(hook, "A running process should have its hook.");
            process.destroyForcibly();
            Assertions.assertTrue(process.waitFor(20, TimeUnit.SECONDS));

            Assertions.assertTrue(awaitHookRemoved(process), "The hook of an ended process should be removed.");

            // 'removeShutdownHook' returns false when the hook is not registered in the JVM
            Assertions.assertFalse(Runtime.getRuntime().removeShutdownHook(hook),
                    "The hook should have been removed from the JVM.");
        } finally {
            process.destroyForcibly();
        }
    }

    @Test
    void destroyAtJvmShutdown_runningProcess_isDestroyedByItsHook() throws Exception {
        Process process = longProcess().setDestroyAtJvmShutdown(true).execAsync().getProcess();
        try {
            Thread hook = JkAbstractProcess.destroyHook(process);
            Assertions.assertNotNull(hook);
            Assertions.assertTrue(process.isAlive());

            // 'removeShutdownHook' returns true only if the hook was registered in the JVM.
            // Once taken out, run it as the JVM does at shutdown.
            Assertions.assertTrue(Runtime.getRuntime().removeShutdownHook(hook),
                    "The hook of a running process should be registered in the JVM.");
            hook.run();

            Assertions.assertTrue(process.waitFor(20, TimeUnit.SECONDS), "The hook should destroy the process.");
        } finally {
            process.destroyForcibly();
            awaitHookRemoved(process);
        }
    }

    // The hook is removed by a callback, shortly after the process ended
    private static boolean awaitHookRemoved(Process process) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (JkAbstractProcess.destroyHook(process) != null && System.nanoTime() < deadline) {
            Thread.sleep(20);
        }
        return JkAbstractProcess.destroyHook(process) == null;
    }

    private static JkProcess shortProcess() {
        return JkUtilsSystem.IS_WINDOWS ? JkProcess.of("cmd", "/c", "exit", "0") : JkProcess.of("true");
    }

    // Runs for about one minute, unless destroyed
    private static JkProcess longProcess() {
        return JkUtilsSystem.IS_WINDOWS
                ? JkProcess.of("ping", "-n", "60", "127.0.0.1")
                : JkProcess.of("sleep", "60");
    }

    // A subclass that does not override copy()
    private static class NoCopyProcess extends JkAbstractProcess<NoCopyProcess> {
    }

    @Test
    void execCmd_withoutCopyOverride_failsClearly() {
        Assertions.assertThrows(UnsupportedOperationException.class, () -> new NoCopyProcess().execCmd("x"));
    }
}
