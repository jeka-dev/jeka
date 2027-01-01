package e2e;

import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.system.JkProcResult;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The JVM options that the shell scripts pass to JeKa: C1 only by default, then each option of the JEKA_OPTS environment
 * variable as its own argument.
 */
class ShellJekaOptsTest {

    // Asks the running JVM for the value it uses
    private static final String PRINT_TIERED_STOP_AT_LEVEL =
            "    System.out.println(\"tieredStopAtLevel=[\" + java.lang.management.ManagementFactory"
            + ".getPlatformMXBean(com.sun.management.HotSpotDiagnosticMXBean.class)"
            + ".getVMOption(\"TieredStopAtLevel\").getValue() + \"]\");\n"
            + "    System.out.println(\"reservedCodeCacheSize=[\" + java.lang.management.ManagementFactory"
            + ".getPlatformMXBean(com.sun.management.HotSpotDiagnosticMXBean.class)"
            + ".getVMOption(\"ReservedCodeCacheSize\").getValue() + \"]\");\n";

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
                .addEnv("JEKA_OPTS", "-Dopt.a=1  -Dopt.b=2 \"-Dopt.c=a b\"")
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

    @Test
    void noJekaOpts_jvmUsesC1Only() throws Exception {
        String output = runPrintingTieredStopAtLevel("");
        Assertions.assertTrue(output.contains("tieredStopAtLevel=[1]"), output);
        Assertions.assertTrue(output.contains("reservedCodeCacheSize=[" + 240 * 1024 * 1024 + "]"), output);
    }

    @Test
    void jekaOpts_tieredStopAtLevel_overridesDefault() throws Exception {
        String output = runPrintingTieredStopAtLevel("-XX:TieredStopAtLevel=4");
        Assertions.assertTrue(output.contains("tieredStopAtLevel=[4]"), output);
    }

    // The program is not JeKa: it keeps the defaults of the JVM
    @Test
    void program_jvmKeepsDefaultJit() throws Exception {
        Path baseDir = Files.createTempDirectory("jk-shell-jeka-opts");
        Path source = baseDir.resolve("src/main/java/app/Main.java");
        Files.createDirectories(source.getParent());
        Files.writeString(baseDir.resolve("jeka.properties"), "jeka.kbean.default=project\n");
        Files.writeString(source, "package app;\n"
                + "public class Main {\n"
                + "  public static void main(String[] args) {\n"
                + PRINT_TIERED_STOP_AT_LEVEL
                + "  }\n"
                + "}\n");
        String output = run(baseDir, "--program", "");
        Assertions.assertTrue(output.contains("tieredStopAtLevel=[4]"), output);
        JkPathTree.of(baseDir).deleteRoot();
    }

    private String runPrintingTieredStopAtLevel(String jekaOpts) throws Exception {
        Path baseDir = Files.createTempDirectory("jk-shell-jeka-opts");
        Files.createDirectories(baseDir.resolve("jeka-src"));
        Files.writeString(baseDir.resolve("jeka-src/Check.java"),
                "import dev.jeka.core.tool.KBean;\n"
                + "public class Check extends KBean {\n"
                + "  public void print() {\n"
                + PRINT_TIERED_STOP_AT_LEVEL
                + "  }\n"
                + "}\n");
        String output = run(baseDir, "check: print", jekaOpts);
        JkPathTree.of(baseDir).deleteRoot();
        return output;
    }

    // Setting JEKA_OPTS replaces the jacoco agent that JekaCmdLineExecutor may set: this run is not covered
    private String run(Path baseDir, String cmdLine, String jekaOpts) {
        JkProcResult result = executor.prepareJeka(false, baseDir, cmdLine)
                .addEnv("JEKA_OPTS", jekaOpts)
                .setFailOnError(false)
                .setCollectStdout(true)
                .setCollectStderr(true)
                .exec();
        String output = result.getStdoutAsString() + result.getStderrAsString();
        Assertions.assertEquals(0, result.getExitCode(), output);
        return output;
    }

}
