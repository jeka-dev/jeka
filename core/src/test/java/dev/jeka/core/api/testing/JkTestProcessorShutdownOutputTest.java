package dev.jeka.core.api.testing;

import dev.jeka.core.api.file.JkPathSequence;
import dev.jeka.core.api.java.JkClassLoader;
import dev.jeka.core.api.java.JkJavaProcess;
import dev.jeka.core.api.system.JkProcResult;
import dev.jeka.core.internal.utils.IOUtils;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/*
 * What shutdown hooks of the forked JVM write after the tests (#657).
 */
class JkTestProcessorShutdownOutputTest {

    static final String PROP = "jeka.test.shutdownHookFixture";

    static final String MARKER = "SHUTDOWN-HOOK-OUTPUT";

    @Test
    void run_progressHidingTestOutput_hidesShutdownHookOutput() throws Exception {
        String log = runFixture(JkTestProcessor.JkProgressStyle.STEP);
        assertFalse(log.contains(MARKER), log);
    }

    @Test
    void run_fullProgress_showsShutdownHookOutput() throws Exception {
        String log = runFixture(JkTestProcessor.JkProgressStyle.FULL);
        assertTrue(log.contains(MARKER + " out"), log);
    }

    @Test
    void showsTestOutput() {
        assertTrue(JkTestProcessor.showsTestOutput(null));
        assertTrue(JkTestProcessor.showsTestOutput(JkTestProcessor.JkProgressStyle.FULL));
        assertFalse(JkTestProcessor.showsTestOutput(JkTestProcessor.JkProgressStyle.STEP));
        assertFalse(JkTestProcessor.showsTestOutput(JkTestProcessor.JkProgressStyle.BAR));
        assertFalse(JkTestProcessor.showsTestOutput(JkTestProcessor.JkProgressStyle.PLAIN));
        assertFalse(JkTestProcessor.showsTestOutput(JkTestProcessor.JkProgressStyle.MUTE));
    }

    // Runs the fixture in a forked JVM, as JkTestProcessor does, and returns what the JVM writes
    private String runFixture(JkTestProcessor.JkProgressStyle style) throws Exception {
        Path testClasses = Paths.get(getClass().getProtectionDomain().getCodeSource().getLocation().toURI());
        JkTestProcessor processor = JkTestProcessor.of(JkPathSequence::of, () -> testClasses);
        processor.engineBehavior.setProgressDisplayer(style);
        JkTestSelection selection = JkTestSelection.of().withTestClassRoots(JkPathSequence.of(testClasses))
                .addIncludePatterns(".*ShutdownHookOutputFixture");
        JkTestProcessor.Args args = JkTestProcessor.Args.of(processor.engineBehavior, selection, List.of());
        Path resultFile = Files.createTempFile("testResult-", ".ser");
        Path argFile = Files.createTempFile("testArgs-", ".ser");
        try {
            args.resultFile = resultFile.toString();
            IOUtils.serialize(args, argFile);
            JkProcResult procResult = JkJavaProcess.ofJava(JkTestProcessor.class.getName())
                    .setClasspath(JkPathSequence.of(testClasses).and(JkClassLoader.ofCurrent().getClasspath()))
                    .addJavaOptions("-D" + PROP + "=true")
                    .addParams(argFile.toString())
                    .setLogCommand(false)
                    .setLogWithJekaDecorator(false)
                    .setCollectStdout(true)
                    .setCollectStderr(true)
                    .exec();
            String output = procResult.getStdoutAsString() + procResult.getStderrAsString();
            JkTestResult result = IOUtils.deserialize(resultFile);
            assertEquals(1, result.getTestCount().getSucceeded(), output);
            return output;
        } finally {
            Files.deleteIfExists(resultFile);
            Files.deleteIfExists(argFile);
        }
    }

}
