package dev.jeka.core.tool;

import dev.jeka.core.api.depmanagement.resolution.JkInternalDependencyResolver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MainTest {

    @Test
    void errorMessage_noMessage_showsExceptionAndCause() {
        Throwable t = new ExceptionInInitializerError(new IllegalStateException("Enum init failed"));

        assertEquals("java.lang.ExceptionInInitializerError caused by java.lang.IllegalStateException: "
                + "Enum init failed", Main.errorMessage(t));
        assertEquals("java.lang.NullPointerException", Main.errorMessage(new NullPointerException()));
        assertEquals("Bad value", Main.errorMessage(new IllegalArgumentException("Bad value")));
    }

    private final String initialEngine = System.getProperty(JkInternalDependencyResolver.ENGINE_PROPERTY);

    private final String initialOffline = System.getProperty(JkInternalDependencyResolver.OFFLINE_PROPERTY);

    private final String initialUpdatePolicy = System.getProperty(JkInternalDependencyResolver.UPDATE_POLICY_PROPERTY);

    @BeforeEach
    void clearDependencyEngineProperties() {
        System.clearProperty(JkInternalDependencyResolver.ENGINE_PROPERTY);
        System.clearProperty(JkInternalDependencyResolver.OFFLINE_PROPERTY);
        System.clearProperty(JkInternalDependencyResolver.UPDATE_POLICY_PROPERTY);
    }

    @AfterEach
    void restoreDependencyEngineProperties() {
        restore(JkInternalDependencyResolver.ENGINE_PROPERTY, initialEngine);
        restore(JkInternalDependencyResolver.OFFLINE_PROPERTY, initialOffline);
        restore(JkInternalDependencyResolver.UPDATE_POLICY_PROPERTY, initialUpdatePolicy);
    }

    private static void restore(String name, String value) {
        if (value == null) {
            System.clearProperty(name);
        } else {
            System.setProperty(name, value);
        }
    }

    // Regression test for issue #347: the engine must be known before anything resolves a dependency.
    @Test
    void applyDependencyEngineSettings_fromJekaProperties(@TempDir Path baseDir) throws IOException {
        Files.writeString(baseDir.resolve("jeka.properties"), "jeka.dep.engine=native\njeka.dep.offline=true\n");

        Main.applyDependencyEngineSettings(baseDir, new CmdLineArgs("project:", "pack"));

        assertEquals("native", System.getProperty(JkInternalDependencyResolver.ENGINE_PROPERTY));
        assertEquals("true", System.getProperty(JkInternalDependencyResolver.OFFLINE_PROPERTY));
    }

    @Test
    void applyDependencyEngineSettings_commandLineWins(@TempDir Path baseDir) throws IOException {
        Files.writeString(baseDir.resolve("jeka.properties"), "jeka.dep.engine=ivy\n");

        Main.applyDependencyEngineSettings(baseDir, new CmdLineArgs("-Djeka.dep.engine=native", "project:", "pack"));

        assertEquals("native", System.getProperty(JkInternalDependencyResolver.ENGINE_PROPERTY));
    }

    @Test
    void applyDependencyEngineSettings_commandLineWithSeparateValue(@TempDir Path baseDir) throws IOException {
        Files.writeString(baseDir.resolve("jeka.properties"), "jeka.dep.engine=ivy\n");

        Main.applyDependencyEngineSettings(baseDir,
                new CmdLineArgs("-D", "jeka.dep.engine=native", "-D", "jeka.dep.offline=true", "project:", "pack"));

        assertEquals("native", System.getProperty(JkInternalDependencyResolver.ENGINE_PROPERTY));
        assertEquals("true", System.getProperty(JkInternalDependencyResolver.OFFLINE_PROPERTY));
    }

}
