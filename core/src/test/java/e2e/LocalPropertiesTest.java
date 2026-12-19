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
 * The jeka.local.properties file of the build root applies to every base of the build, from the engine and from the
 * launcher script, with precedence over jeka.properties.
 */
class LocalPropertiesTest {

    private final JekaCmdLineExecutor executor = new JekaCmdLineExecutor();

    private Path dir;

    @BeforeEach
    void setUp() throws IOException {
        dir = Files.createTempDirectory("jk-local-props");
    }

    @AfterEach
    void tearDown() {
        if (dir != null) {
            JkPathTree.of(dir).deleteRoot();
        }
    }

    @Test
    void engine_rootLocalPropertiesApplyToChildBase() throws IOException {
        Path root = Files.createDirectories(dir.resolve("root"));
        Files.writeString(root.resolve("jeka.properties"), "_jeka.child-bases=mods/a\n");
        Path child = Files.createDirectories(root.resolve("mods/a"));
        Files.writeString(root.resolve("mods/jeka.properties"), "");
        Files.writeString(child.resolve("jeka.properties"), "@greeter.name=Committed\nsuffix=${my.suffix}\n");
        Files.createDirectories(child.resolve("jeka-src"));
        Files.writeString(child.resolve("jeka-src/Greeter.java"),
                "public class Greeter extends dev.jeka.core.tool.KBean {\n"
                + "  public String name = \"nobody\";\n"
                + "  public void greet() { System.out.println(\"greeting \" + name + "
                + "getRunbase().getProperties().get(\"suffix\")); }\n"
                + "}\n");
        Files.writeString(root.resolve("jeka.local.properties"), "@greeter.name=Local\nmy.suffix=!\n");

        assertOutputContains(run(root, "-cb=mods/a greeter: greet"), "greeting Local!");
        assertOutputContains(run(child, "greeter: greet"), "greeting Local!");
    }

    @Test
    void shell_rootLocalPropertiesWinOverJekaProperties() throws IOException {
        Assumptions.assumeFalse(SystemUtils.IS_WINDOWS);  // the fake JDKs are shell scripts
        Path root = Files.createDirectories(dir.resolve("root"));
        Files.writeString(root.resolve("jeka.properties"), """
                jeka.java.version=21
                jeka.jdk.21=%s
                jeka.jdk.25=%s
                """.formatted(fakeJdk("21"), fakeJdk("25")));
        Path child = Files.createDirectories(root.resolve("child"));
        Files.writeString(child.resolve("jeka.properties"), "");
        Assertions.assertEquals("jdk 21", runShellVersion(child));

        Files.writeString(root.resolve("jeka.local.properties"), "jeka.java.version=25\n");
        Assertions.assertEquals("jdk 25", runShellVersion(child));
        Assertions.assertEquals("jdk 25", runShellVersion(root));

        // A jeka.local.properties out of the build root is ignored
        Files.delete(root.resolve("jeka.local.properties"));
        Files.writeString(child.resolve("jeka.local.properties"), "jeka.java.version=25\n");
        Assertions.assertEquals("jdk 21", runShellVersion(child));
    }

    private JkProcResult run(Path baseDir, String cmdLine) {
        return executor.prepareJeka(false, baseDir, cmdLine)
                .setFailOnError(false)
                .setCollectStdout(true)
                .setCollectStderr(true)
                .exec();
    }

    private static void assertOutputContains(JkProcResult result, String expected) {
        String output = result.getStdoutAsString() + result.getStderrAsString();
        Assertions.assertEquals(0, result.getExitCode(), output);
        Assertions.assertTrue(output.contains(expected), output);
    }

    private String runShellVersion(Path baseDir) {
        // Not with executor.prepareJeka, which passes -Djeka.java.version
        JkProcResult result = JkProcess.of(executor.getJekaShellPath().toString(), "--version")
                .setWorkingDir(baseDir)
                .addEnv("JEKA_JDK_HOME", "")  // would win over jeka.java.version
                .setFailOnError(false)
                .setCollectStdout(true)
                .setCollectStderr(true)
                .exec();
        Assertions.assertEquals(0, result.getExitCode(), result.getStderrAsString());
        return result.getStdoutAsString().trim();
    }

    // Its 'java' only prints the JDK it belongs to
    private Path fakeJdk(String version) throws IOException {
        Path java = Files.createDirectories(dir.resolve("jdk-" + version + "/bin")).resolve("java");
        Files.writeString(java, "#!/bin/sh\necho \"jdk " + version + "\"\n");
        Assertions.assertTrue(java.toFile().setExecutable(true));
        return dir.resolve("jdk-" + version);
    }

}
