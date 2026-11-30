package dev.jeka.core.api.project;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;

import static org.junit.jupiter.api.Assertions.*;

class JkProjectCompilationTest {

    @TempDir
    Path baseDir;

    @Test
    void run_unchangedInputs_skipsCompilation() throws Exception {
        writeSources();
        compile();
        JkProject project = project();
        Path aClass = classDir(project).resolve("A.class");
        Path aTestClass = testClassDir(project).resolve("ATest.class");
        FileTime aTime = Files.getLastModifiedTime(aClass);
        FileTime aTestTime = Files.getLastModifiedTime(aTestClass);

        compile();
        assertEquals(aTime, Files.getLastModifiedTime(aClass));
        assertEquals(aTestTime, Files.getLastModifiedTime(aTestClass));
        assertTrue(Files.exists(classDir(project).resolve("res.txt")));
    }

    @Test
    void run_sourceChanged_recompilesMainAndTests() throws Exception {
        writeSources();
        compile();
        Path aClass = classDir(project()).resolve("A.class");
        Path aTestClass = testClassDir(project()).resolve("ATest.class");
        FileTime aTime = Files.getLastModifiedTime(aClass);
        FileTime aTestTime = Files.getLastModifiedTime(aTestClass);

        write("src/main/java/B.java", "public class B { int b = 2; }");
        JkProject project = project();
        project.compilation.run();
        project.test.compilation.run();
        assertNotEquals(aTime, Files.getLastModifiedTime(aClass));
        assertNotEquals(aTestTime, Files.getLastModifiedTime(aTestClass));
    }

    @Test
    void run_sourceDeleted_removesItsClass() throws Exception {
        writeSources();
        compile();
        Files.delete(baseDir.resolve("src/main/java/B.java"));
        JkProject project = project();
        project.compilation.run();
        assertFalse(Files.exists(classDir(project).resolve("B.class")));
        assertTrue(Files.exists(classDir(project).resolve("A.class")));
    }

    @Test
    void run_classDeleted_recompiles() throws Exception {
        writeSources();
        compile();
        JkProject project = project();
        Files.delete(classDir(project).resolve("B.class"));
        project.compilation.run();
        assertTrue(Files.exists(classDir(project).resolve("B.class")));
    }

    @Test
    void run_skipIfUpToDateFalse_recompiles() throws Exception {
        writeSources();
        compile();
        JkProject project = project();
        Path aClass = classDir(project).resolve("A.class");
        FileTime aTime = Files.getLastModifiedTime(aClass);
        project.compilation.setSkipIfUpToDate(false);
        project.compilation.run();
        assertNotEquals(aTime, Files.getLastModifiedTime(aClass));
    }

    @Test
    void run_customCompileAction_recompiles() throws Exception {
        writeSources();
        compile();
        JkProject project = project();
        Path aClass = classDir(project).resolve("A.class");
        FileTime aTime = Files.getLastModifiedTime(aClass);
        project.compilation.postCompileActions.append("custom", () -> {});
        project.compilation.run();
        assertNotEquals(aTime, Files.getLastModifiedTime(aClass));
    }

    // Compiles main and tests, then waits so that a later compilation gives other timestamps
    private void compile() throws InterruptedException {
        JkProject project = project();
        project.compilation.run();
        project.test.compilation.run();
        Thread.sleep(50);
    }

    private JkProject project() {
        return JkProject.of().setBaseDir(baseDir);
    }

    private static Path classDir(JkProject project) {
        return project.compilation.layout.resolveClassDir();
    }

    private static Path testClassDir(JkProject project) {
        return project.test.compilation.layout.resolveClassDir();
    }

    private void writeSources() throws IOException {
        write("src/main/java/A.java", "public class A { }");
        write("src/main/java/B.java", "public class B { }");
        write("src/main/resources/res.txt", "hello");
        write("src/test/java/ATest.java", "public class ATest { A a; B b; }");
    }

    private void write(String relPath, String content) throws IOException {
        Path file = baseDir.resolve(relPath);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }

}
