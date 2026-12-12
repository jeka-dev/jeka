package dev.jeka.core.api.testing;

import dev.jeka.core.api.depmanagement.JkRepo;
import dev.jeka.core.api.file.JkPathSequence;
import dev.jeka.core.api.java.JkClassLoader;
import dev.jeka.core.api.java.JkJavaCompilerToolChain;
import dev.jeka.core.api.java.JkJavaVersion;
import dev.jeka.core.api.system.JkLog;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.*;

class JkTestProcessorForkTest {

    @Test
    void canForkOnTargetJvm_below21_false() {
        assertFalse(JkTestProcessor.canForkOnTargetJvm(JkJavaVersion.V8));
        assertFalse(JkTestProcessor.canForkOnTargetJvm(JkJavaVersion.V17));
    }

    @Test
    void canForkOnTargetJvm_21orUnknown_true() {
        assertTrue(JkTestProcessor.canForkOnTargetJvm(JkJavaVersion.V21));
        assertTrue(JkTestProcessor.canForkOnTargetJvm(JkJavaVersion.of("25")));
        assertTrue(JkTestProcessor.canForkOnTargetJvm(null));
    }

    @Test
    void run_forkedWithTargetBelow21_runsOnCurrentJdk() throws Exception {
        Path testClasses = Paths.get(getClass().getProtectionDomain().getCodeSource().getLocation().toURI());
        JkTestProcessor processor = JkTestProcessor.of(
                // The fork sees only the test classpath: JUnit comes from the classpath of this JVM
                () -> JkPathSequence.of(testClasses).and(JkClassLoader.ofCurrent().getClasspath()),
                () -> testClasses)
                .setForkingProcess(true)
                .setToolChain(JkJavaCompilerToolChain.JkJdks.of(), JkJavaVersion.V8, null)
                .setRepoSetSupplier(() -> JkRepo.ofMavenCentral().toSet());
        processor.engineBehavior.setProgressDisplayer(JkTestProcessor.JkProgressStyle.MUTE);
        ByteArrayOutputStream log = new ByteArrayOutputStream();
        PrintStream initialOut = JkLog.getOutPrintStream();
        PrintStream initialErr = JkLog.getErrPrintStream();
        PrintStream stream = new PrintStream(log, true);
        JkLog.redirect(stream, stream);
        final JkTestResult result;
        try {
            result = processor.run(JkTestSelection.of().addIncludePatterns(".*JkModuleIdTest"));
        } finally {
            JkLog.redirect(initialOut, initialErr);
        }
        assertTrue(result.getTestCount().getFound() > 0, log.toString());
        assertTrue(result.getFailures().isEmpty(), log.toString());
    }

}
