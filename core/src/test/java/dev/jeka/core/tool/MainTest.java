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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MainTest {

    // Undefined references get a specific hint, instead of suggesting --inspect, which fails the same way
    @Test
    void isUndefinedReference() {
        assertTrue(Main.isUndefinedReference(new IllegalArgumentException(
                "Property 'my.prop' references '${MY_VAR}' which is not defined (from jeka.properties).")));
        assertTrue(Main.isUndefinedReference(new RuntimeException("wrapped", new IllegalArgumentException(
                "Property 'a.b' references '${c}' which is not defined."))));
        assertFalse(Main.isUndefinedReference(new IllegalArgumentException("Bad value")));
        assertFalse(Main.isUndefinedReference(new IllegalStateException(
                "Property 'a' references '${b}' which is not defined.")));
    }

    // jeka.local.properties doesn't see jeka.properties: "in a property file" would send the user the wrong way
    @Test
    void undefinedReferenceHint_localFile_namesTheFilesItSees() {
        String local = Main.undefinedReferenceHint("Property 'x' references '${y}' which is not defined "
                + "(from /work/app/jeka.local.properties).");
        assertTrue(local.contains("in jeka.local.properties or in global.properties"), local);
        String other = Main.undefinedReferenceHint("Property 'x' references '${y}' which is not defined "
                + "(from /work/app/jeka.properties).");
        assertTrue(other.contains("or in a property file"), other);
    }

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

    // A property defined only with '-D' must be usable in a '${}' reference of jeka.properties
    @Test
    void applyDependencyEngineSettings_systemPropertyOptionReferencedInJekaProperties(@TempDir Path baseDir)
            throws IOException {
        Files.writeString(baseDir.resolve("jeka.properties"), "my.ref=${my.donly}/y\n");
        try {
            Main.applyDependencyEngineSettings(baseDir,
                    new CmdLineArgs("-Dmy.donly=D", "-D", "my.separate=a=b", "-Dmy.empty", "base:", "info"));

            assertEquals("D/y", PropertiesHandler.constructRunbaseProperties(baseDir).get("my.ref"));
            assertEquals("a=b", System.getProperty("my.separate"));
            assertEquals("", System.getProperty("my.empty"));
        } finally {
            System.clearProperty("my.donly");
            System.clearProperty("my.separate");
            System.clearProperty("my.empty");
        }
    }

}
