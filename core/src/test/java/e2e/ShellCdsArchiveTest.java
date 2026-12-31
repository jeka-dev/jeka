package e2e;

import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.system.JkProcResult;
import dev.jeka.core.api.system.JkProcess;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The CDS archive from which the shell scripts start JeKa. Each test uses its own copy of the distribution, as the archive
 * is created next to the JeKa jar.
 */
class ShellCdsArchiveTest {

    private static final String JAR_NAME = "dev.jeka.jeka-core.jar";

    private static final String PRINT_JVM_ARGS = "check: print";

    private final JekaCmdLineExecutor executor = new JekaCmdLineExecutor();

    private Path root;

    private Path binDir;

    private Path baseDir;

    @BeforeEach
    void setUp() throws IOException {
        root = Files.createTempDirectory("jk-shell-cds");
        binDir = Files.createDirectories(root.resolve("distrib/bin"));
        Path jar = executor.getJekaShellPath().resolveSibling(JAR_NAME);
        Files.copy(jar, binDir.resolve(JAR_NAME), StandardCopyOption.COPY_ATTRIBUTES);
        baseDir = root.resolve("project");
        Files.createDirectories(baseDir.resolve("jeka-src"));
        Files.writeString(baseDir.resolve("jeka-src/Check.java"),
                "import dev.jeka.core.tool.KBean;\n"
                + "public class Check extends KBean {\n"
                + "  public void print() {\n"
                + "    System.out.println(\"args=\" + java.lang.management.ManagementFactory.getRuntimeMXBean()"
                + ".getInputArguments());\n"
                + "  }\n"
                + "}\n");
    }

    @AfterEach
    void tearDown() {
        JkPathTree.of(root).deleteRoot();
    }

    @Test
    void firstBuild_createsArchive_usedByNextRuns() throws Exception {
        String output = run("--help", "on", "");
        Assertions.assertEquals(List.of(), archives(), output);  // nothing compiled

        output = run(PRINT_JVM_ARGS, "on", "");
        Assertions.assertTrue(output.contains("-XX:+RecordDynamicDumpInfo"), output);
        assertNoJvmMessage(output);
        Assertions.assertEquals(1, archives().size(), output);

        output = run(PRINT_JVM_ARGS, "", "");
        Assertions.assertTrue(output.contains("-XX:SharedArchiveFile="), output);
        assertNoJvmMessage(output);
        String logFile = "classes.log";
        run(PRINT_JVM_ARGS, "", "-Xlog:class+load:file=" + logFile);
        List<String> lines = Files.readAllLines(baseDir.resolve(logFile));
        Assertions.assertTrue(lines.stream().anyMatch(line -> line.contains("dev.jeka.core.tool.Main ")
                && line.contains("shared objects file (top)")), "JeKa classes not loaded from the archive");
    }

    @Test
    void jarNewerThanArchive_archiveCreatedAgain() throws Exception {
        run(PRINT_JVM_ARGS, "on", "");
        Path archive = archives().get(0);
        Files.setLastModifiedTime(archive, FileTime.fromMillis(0));

        // jeka-src is up to date: nothing is compiled, so the outdated archive is neither used nor created again
        String output = run(PRINT_JVM_ARGS, "on", "");
        Assertions.assertTrue(output.contains("-XX:+RecordDynamicDumpInfo"), output);
        Assertions.assertEquals(0, Files.getLastModifiedTime(archive).toMillis());

        JkPathTree.of(baseDir.resolve(".jeka-work")).deleteRoot();
        run(PRINT_JVM_ARGS, "on", "");
        Assertions.assertTrue(Files.getLastModifiedTime(archive).toMillis() > 0);
    }

    @Test
    void ci_archiveNotCreated() throws Exception {
        String output = run(PRINT_JVM_ARGS, "", "");
        Assertions.assertFalse(output.contains("RecordDynamicDumpInfo"), output);
        Assertions.assertEquals(List.of(), archives());
    }

    @Test
    void off_archiveNeitherCreatedNorUsed() throws Exception {
        run(PRINT_JVM_ARGS, "off", "");
        Assertions.assertEquals(List.of(), archives());
        run("-cw " + PRINT_JVM_ARGS, "on", "");
        Assertions.assertEquals(1, archives().size());
        String output = run(PRINT_JVM_ARGS, "off", "");
        Assertions.assertFalse(output.contains("SharedArchiveFile"), output);
    }

    @Test
    void jekaBootDir_noArchive() throws Exception {
        Files.createDirectories(baseDir.resolve("jeka-boot"));
        String output = run(PRINT_JVM_ARGS, "on", "");
        Assertions.assertFalse(output.contains("RecordDynamicDumpInfo"), output);
        Assertions.assertEquals(List.of(), archives());
    }

    private static void assertNoJvmMessage(String output) {
        Assertions.assertFalse(output.contains("[cds"), output);
        Assertions.assertFalse(output.contains("[warning]"), output);
        Assertions.assertFalse(output.contains("dynamic archive"), output);
    }

    private List<Path> archives() throws IOException {
        Path dir = binDir.resolve("cds");
        if (!Files.exists(dir)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(dir)) {
            return files.collect(Collectors.toList());
        }
    }

    // Always as on CI. Setting JEKA_OPTS replaces the jacoco agent that JekaCmdLineExecutor may set.
    private String run(String cmdLine, String jekaCds, String jekaOpts) {
        JkProcess process = executor.prepareJeka(false, baseDir, cmdLine)
                .addEnv("jeka.distrib.location", binDir.toString())
                .addEnv("CI", "true")
                .addEnv("JEKA_CDS", jekaCds)
                .addEnv("JEKA_OPTS", jekaOpts)
                .setFailOnError(false)
                .setCollectStdout(true)
                .setCollectStderr(true);
        JkProcResult result = process.exec();
        String output = result.getStdoutAsString() + result.getStderrAsString();
        Assertions.assertEquals(0, result.getExitCode(), output);
        return output;
    }

}
