package dev.jeka.core.api.project;

import dev.jeka.core.internal.utils.PathUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.*;

class JkProjectTestingTest {

    @TempDir
    Path baseDir;

    @Test
    void forkedTests_runInTheBaseDirOfTheProject() {
        // As a module of a multi-module build, run from the root of the build
        Path moduleDir = baseDir.resolve("net/download/service");
        JkProject project = JkProject.of().setBaseDir(moduleDir);
        project.test.processor.setFork(true);
        project.test.setDefaultWorkingDir();
        assertEquals(moduleDir.toAbsolutePath().normalize(),
                project.test.processor.getForkingProcess().getWorkingDir());
    }

    @Test
    void forkedTests_keepAWorkingDirSetExplicitly() {
        JkProject project = JkProject.of().setBaseDir(baseDir.resolve("module"));
        project.test.processor.setFork(true);
        project.test.processor.getForkingProcess().setWorkingDir(baseDir);
        project.test.setDefaultWorkingDir();
        assertEquals(baseDir, project.test.processor.getForkingProcess().getWorkingDir());
    }

    @Test
    void run_reportIsInTheOutputDirOfTheProject() throws Exception {
        writeSources();
        runTests();
        assertTrue(Files.exists(baseDir.resolve("jeka-output/test-report/TEST-junit-jupiter.xml")));
    }

    @Test
    void run_unchangedInputs_skipsTheTests() throws Exception {
        writeSources();
        runTests();
        runTests();
        assertEquals(1, runCount());
    }

    @Test
    void run_testChanged_runsTheTests() throws Exception {
        writeSources();
        runTests();
        write("src/test/java/ATest.java", testSource("System.out.print(\"\");"));
        runTests();
        assertEquals(2, runCount());
    }

    @Test
    void run_mainClassChanged_runsTheTests() throws Exception {
        writeSources();
        runTests();
        write("src/main/java/A.java", "public class A { int field; }");
        runTests();
        assertEquals(2, runCount());
    }

    @Test
    void run_testCommentChanged_skipsTheTests() throws Exception {
        writeSources();
        runTests();
        write("src/test/java/ATest.java", testSource("// a comment, the same bytecode"));
        runTests();
        assertEquals(1, runCount());
    }

    @Test
    void run_outputCleaned_runsTheTests() throws Exception {
        writeSources();
        JkProject project = runTests();
        PathUtils.deleteQuietly(project.getOutputDir(), false);
        runTests();
        assertEquals(2, runCount());
    }

    @Test
    void run_selectionChanged_runsTheTests() throws Exception {
        writeSources();
        runTests();
        JkProject project = project();
        project.test.selection.addIncludePatterns(".*ATest");
        project.test.run();
        assertEquals(2, runCount());
    }

    @Test
    void run_skipIfUpToDateFalse_runsTheTests() throws Exception {
        writeSources();
        runTests();
        JkProject project = project();
        project.test.setSkipIfUpToDate(false);
        project.test.run();
        assertEquals(2, runCount());
    }

    @Test
    void run_afterAFailure_runsTheTestsAgain() throws Exception {
        writeSources();
        write("src/test/java/ATest.java", testSource("if (true) throw new AssertionError(\"failing\");"));
        for (int i = 0; i < 2; i++) {
            JkProject project = project();
            project.test.setBreakOnFailures(false);
            project.test.run();
        }
        assertEquals(2, runCount());
    }

    // A new project at each run, as a new build would
    private JkProject runTests() {
        JkProject project = project();
        project.test.run();
        return project;
    }

    private JkProject project() {
        JkProject project = JkProject.of().setBaseDir(baseDir);
        project.test.compilation.dependencies.add(jarOf(Test.class));
        project.test.processor.setFork(false);
        return project;
    }

    // Each run of the test appends a line to this file
    private long runCount() throws IOException {
        Path file = baseDir.resolve("runs.txt");
        return Files.exists(file) ? Files.readAllLines(file).size() : 0;
    }

    private void writeSources() throws IOException {
        write("src/main/java/A.java", "public class A { }");
        write("src/test/java/ATest.java", testSource(""));
    }

    private String testSource(String extra) {
        String runs = baseDir.resolve("runs.txt").toAbsolutePath().toString().replace("\\", "\\\\");
        return "import java.nio.file.*;\n"
                + "public class ATest {\n"
                + "    @org.junit.jupiter.api.Test\n"
                + "    void count() throws Exception {\n"
                + "        Files.writeString(Paths.get(\"" + runs + "\"), \"run\\n\", "
                + "StandardOpenOption.CREATE, StandardOpenOption.APPEND);\n"
                + "        new A();\n"
                + "        " + extra + "\n"
                + "    }\n"
                + "}\n";
    }

    private void write(String relPath, String content) throws IOException {
        Path file = baseDir.resolve(relPath);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }

    private static Path jarOf(Class<?> clazz) {
        try {
            return Paths.get(clazz.getProtectionDomain().getCodeSource().getLocation().toURI());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

}
