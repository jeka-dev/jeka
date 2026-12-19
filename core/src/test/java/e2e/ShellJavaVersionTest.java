package e2e;

import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.system.JkProcResult;
import dev.jeka.core.api.system.JkProcess;
import dev.jeka.core.internal.utils.SystemUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The official Java Docker images export JAVA_VERSION (e.g. 'jdk-25.0.5.1+2'): it must not be taken for
 * 'jeka.java.version'.
 */
class ShellJavaVersionTest {

    private final JekaCmdLineExecutor executor = new JekaCmdLineExecutor();

    private Path dir;

    private Path baseDir;

    @BeforeEach
    void setUp() throws IOException {
        Assumptions.assumeFalse(SystemUtils.IS_WINDOWS);  // jeka.ps1 doesn't use JAVA_VERSION
        dir = Files.createTempDirectory("jk-shell-java-version");
        baseDir = Files.createDirectories(dir.resolve("base"));
        Files.writeString(baseDir.resolve("jeka.properties"), """
                jeka.java.version=25
                jeka.jdk.21=%s
                jeka.jdk.25=%s
                """.formatted(fakeJdk("21"), fakeJdk("25")));
    }

    @AfterEach
    void tearDown() {
        if (dir != null) {
            JkPathTree.of(dir).deleteRoot();
        }
    }

    @Test
    void javaVersionEnvVar_notNumeric_ignored() {
        Assertions.assertEquals("jdk 25, JAVA_VERSION=jdk-25.0.5.1+2", run("jdk-25.0.5.1+2"));
    }

    @Test
    void javaVersionEnvVar_numeric_propertyWins() {
        Assertions.assertEquals("jdk 25, JAVA_VERSION=21", run("21"));
    }

    // With no jeka.java.version, the JAVA_HOME of the user is used: one older than 21 gives a clear error
    @Test
    void javaHome_olderThan21_clearError() throws IOException {
        Path noVersionDir = Files.createDirectories(dir.resolve("no-version"));
        Files.writeString(noVersionDir.resolve("jeka.properties"), "");
        Path jdk17 = fakeJdk("17");
        Files.writeString(jdk17.resolve("release"), "JAVA_VERSION=\"17.0.10\"\n");
        Path jdk21 = fakeJdk("21");
        Files.writeString(jdk21.resolve("release"), "JAVA_VERSION=\"21.0.5\"\n");

        JkProcResult old = runWithJavaHome(noVersionDir, jdk17);
        Assertions.assertNotEquals(0, old.getExitCode());
        Assertions.assertTrue(old.getStderrAsString().contains("JAVA_HOME points to Java 17"),
                old.getStderrAsString());

        JkProcResult recent = runWithJavaHome(noVersionDir, jdk21);
        Assertions.assertEquals(0, recent.getExitCode(), recent.getStderrAsString());
        Assertions.assertTrue(recent.getStdoutAsString().contains("jdk 21"), recent.getStdoutAsString());
    }

    // A jeka.java.version older than 21 stops with a clear error, before JeKa runs on a JDK it can't run on
    @Test
    void javaVersion_olderThan21_clearError() throws IOException {
        Path oldVersionDir = Files.createDirectories(dir.resolve("old-version"));
        Files.writeString(oldVersionDir.resolve("jeka.properties"), """
                jeka.java.version=17
                jeka.jdk.17=%s
                """.formatted(fakeJdk("17")));
        JkProcResult result = JkProcess.of(executor.getJekaShellPath().toString(), "--version")
                .setWorkingDir(oldVersionDir)
                .addEnv("JEKA_JDK_HOME", "")
                .setFailOnError(false)
                .setCollectStdout(true)
                .setCollectStderr(true)
                .exec();
        Assertions.assertNotEquals(0, result.getExitCode());
        String stderr = result.getStderrAsString();
        Assertions.assertTrue(stderr.contains("jeka.java.version is set to 17, but JeKa needs Java 21 or higher"), stderr);
        Assertions.assertTrue(stderr.contains("@project.javaVersion=17"), stderr);
        Assertions.assertFalse(result.getStdoutAsString().contains("jdk 17"), "JeKa must not be run");
    }

    private JkProcResult runWithJavaHome(Path workingDir, Path javaHome) {
        return JkProcess.of(executor.getJekaShellPath().toString(), "--version")
                .setWorkingDir(workingDir)
                .addEnv("JAVA_HOME", javaHome.toString())
                .addEnv("JEKA_JDK_HOME", "")
                .setFailOnError(false)
                .setCollectStdout(true)
                .setCollectStderr(true)
                .exec();
    }

    private String run(String javaVersionEnvVar) {
        // Not with executor.prepareJeka, which passes -Djeka.java.version: the version must come from jeka.properties
        JkProcResult result = JkProcess.of(executor.getJekaShellPath().toString(), "--version")
                .setWorkingDir(baseDir)
                .addEnv("JAVA_VERSION", javaVersionEnvVar)
                .addEnv("JEKA_JDK_HOME", "")  // would win over jeka.java.version
                .setFailOnError(false)
                .setCollectStdout(true)
                .setCollectStderr(true)
                .exec();
        Assertions.assertEquals(0, result.getExitCode(), result.getStderrAsString());
        return result.getStdoutAsString().trim();
    }

    // Its 'java' only prints the JDK it belongs to, and the JAVA_VERSION it inherits
    private Path fakeJdk(String version) throws IOException {
        Path java = Files.createDirectories(dir.resolve("jdk-" + version + "/bin")).resolve("java");
        Files.writeString(java, "#!/bin/sh\necho \"jdk " + version + ", JAVA_VERSION=$JAVA_VERSION\"\n");
        Assertions.assertTrue(java.toFile().setExecutable(true));
        return dir.resolve("jdk-" + version);
    }

}
