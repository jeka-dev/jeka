package e2e;

import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.api.system.JkProcResult;
import org.junit.jupiter.api.Test;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Runs a multi-module build with '--parallel' through the jeka command: the bases depend on each other, write to
 * System.out and run a process.
 */
class ParallelChildBasesTest {

    private static final String WORK_KBEAN = """
            import dev.jeka.core.api.system.*;
            import dev.jeka.core.tool.KBean;
            import java.nio.file.*;

            public class Work extends KBean {

                public void go() throws Exception {
                    String name = getBaseDir().getFileName().toString();
                    long start = System.currentTimeMillis();
                    JkLog.startTask("work-" + name);
                    JkLog.info("first line of " + name);
                    System.out.println("sysout of " + name);
                    String java = Paths.get(System.getProperty("java.home"), "bin", "java").toString();
                    String classDir = Paths.get(Work.class.getProtectionDomain().getCodeSource().getLocation().toURI())
                            .toString();
                    JkProcess.of(java, "-cp", classDir, "Echo", "process output of " + name).exec();
                    Thread.sleep(300);
                    if (Boolean.getBoolean("fail." + name)) {
                        throw new IllegalStateException("boom in " + name);
                    }
                    JkLog.info("last line of " + name);
                    JkLog.endTask();
                    Files.writeString(getBaseDir().resolve("times.txt"), start + " " + System.currentTimeMillis());
                }
            }
            """;

    private static final String ECHO = """
            public class Echo {
                public static void main(String[] args) {
                    System.out.println(args[0]);
                }
            }
            """;

    private final JekaCmdLineExecutor executor = new JekaCmdLineExecutor();

    @Test
    void parallel_dependenciesFirst_logsInBlocks_failFast() throws Exception {
        Path baseDir = Files.createTempDirectory("jk-parallel").toRealPath();
        Path classDir = compileKBean(baseDir.resolve("kbean-classes"));
        Files.writeString(baseDir.resolve("jeka.properties"), "_jeka.child-bases=a, b, c\n");
        for (String child : List.of("a", "b", "c")) {
            Files.createDirectories(baseDir.resolve(child));
            Files.writeString(baseDir.resolve(child).resolve("jeka.properties"), "");
        }
        Files.writeString(baseDir.resolve("c/jeka.project.deps"), "../a\n");  // Module dependency
        String cmdLine = "-cp=" + classDir + " work: go -Djeka.parallel=3 --parallel";

        JkProcResult result = run(baseDir, cmdLine);
        String output = withoutAnsi(result.getStdoutAsString() + result.getStderrAsString());
        assertEquals(0, result.getExitCode(), output);
        assertTrue(output.contains("Run child bases in parallel (3 threads)"), output);
        for (String child : List.of("a", "b", "c")) {
            assertBlock(output, child);
        }
        long[] a = times(baseDir.resolve("a"));
        long[] b = times(baseDir.resolve("b"));
        long[] c = times(baseDir.resolve("c"));
        long[] parent = times(baseDir);
        assertTrue(c[0] >= a[1], "c started before a, which it depends on, ended");
        assertTrue(parent[0] >= Math.max(a[1], Math.max(b[1], c[1])), "The parent base did not run last");

        // 'a' fails: 'c', which depends on it, does not run
        for (String child : List.of("a", "b", "c")) {
            Files.delete(baseDir.resolve(child).resolve("times.txt"));
        }
        JkProcResult failed = run(baseDir, cmdLine + " -Dfail.a=true");
        String failedOutput = withoutAnsi(failed.getStdoutAsString() + failed.getStderrAsString());
        assertNotEquals(0, failed.getExitCode(), failedOutput);
        assertTrue(failedOutput.contains("Child base a failed: boom in a"), failedOutput);
        assertTrue(failedOutput.contains("not run, because another one failed: c"), failedOutput);
        assertFalse(Files.exists(baseDir.resolve("c/times.txt")), failedOutput);

        JkPathTree.of(baseDir).deleteRoot();
    }

    // The lines of a base come together, including what it writes to System.out and what its process writes
    private static void assertBlock(String output, String base) {
        List<String> lines = Arrays.asList(output.split("\\R"));
        int first = indexOf(lines, "first line of " + base, output);
        int last = indexOf(lines, "last line of " + base, output);
        List<String> block = lines.subList(first, last + 1);
        assertTrue(lines.get(first - 2).contains("run-child-base " + base + " "), output);
        assertTrue(block.stream().anyMatch(line -> line.trim().equals("sysout of " + base)), output);
        assertTrue(block.stream().anyMatch(line -> line.trim().equals("process output of " + base)), output);
        List<String> others = block.stream()
                .filter(line -> line.matches(".* of [a-z]$") && !line.endsWith(" of " + base))
                .collect(Collectors.toList());
        assertEquals(List.of(), others, "Lines of other bases in the block of " + base + ":\n" + output);
    }

    private static int indexOf(List<String> lines, String text, String output) {
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).trim().equals(text)) {
                return i;
            }
        }
        fail("No line '" + text + "' in\n" + output);
        return -1;
    }

    private static long[] times(Path dir) throws Exception {
        String[] items = Files.readString(dir.resolve("times.txt")).trim().split(" ");
        return new long[] {Long.parseLong(items[0]), Long.parseLong(items[1])};
    }

    private static String withoutAnsi(String text) {
        return text.replaceAll("\u001B\\[[;\\d]*[A-Za-z]", "");
    }

    private static Path compileKBean(Path classDir) throws Exception {
        Path srcDir = Files.createDirectories(classDir.resolveSibling("kbean-src"));
        Files.createDirectories(classDir.resolve("META-INF"));
        Files.writeString(srcDir.resolve("Work.java"), WORK_KBEAN);
        Files.writeString(srcDir.resolve("Echo.java"), ECHO);
        Files.writeString(classDir.resolve("META-INF/jeka-kbeans"), "Work\n");
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        ByteArrayOutputStream errors = new ByteArrayOutputStream();
        int status = compiler.run(null, null, errors, "-d", classDir.toString(),
                "-cp", JkLocator.getJekaJarPath().toString(),
                srcDir.resolve("Work.java").toString(), srcDir.resolve("Echo.java").toString());
        assertEquals(0, status, errors.toString());
        return classDir;
    }

    private JkProcResult run(Path baseDir, String cmdLine) {
        return executor.prepareJeka(false, baseDir, cmdLine)
                .setFailOnError(false)
                .setCollectStdout(true)
                .setCollectStderr(true)
                .exec();
    }

}
