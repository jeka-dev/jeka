package e2e;

import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.system.JkProcResult;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The shell scripts pass each JVM option of the JEKA_OPTS environment variable as its own argument.
 */
class ShellJekaOptsTest {

    private final JekaCmdLineExecutor executor = new JekaCmdLineExecutor();

    @Test
    void jekaOpts_severalOptions_eachPassedToJvm() throws Exception {
        Path baseDir = Files.createTempDirectory("jk-shell-jeka-opts");
        Files.createDirectories(baseDir.resolve("jeka-src"));
        Files.writeString(baseDir.resolve("jeka-src/Check.java"),
                "import dev.jeka.core.tool.KBean;\n"
                + "public class Check extends KBean {\n"
                + "  public void print() {\n"
                + "    for (String key : new String[] {\"opt.a\", \"opt.b\", \"opt.c\"}) {\n"
                + "      System.out.println(key + \"=[\" + System.getProperty(key) + \"]\");\n"
                + "    }\n"
                + "  }\n"
                + "}\n");

        // Replaces the jacoco agent that JekaCmdLineExecutor may set: this run is not covered
        JkProcResult result = executor.prepareJeka(false, baseDir, "check: print")
                .setEnv("JEKA_OPTS", "-Dopt.a=1  -Dopt.b=2 \"-Dopt.c=a b\"")
                .setFailOnError(false)
                .setCollectStdout(true)
                .setCollectStderr(true)
                .exec();

        String output = result.getStdoutAsString() + result.getStderrAsString();
        Assertions.assertEquals(0, result.getExitCode(), output);
        Assertions.assertTrue(output.contains("opt.a=[1]"), output);
        Assertions.assertTrue(output.contains("opt.b=[2]"), output);
        Assertions.assertTrue(output.contains("opt.c=[a b]"), output);
        JkPathTree.of(baseDir).deleteRoot();
    }

}
