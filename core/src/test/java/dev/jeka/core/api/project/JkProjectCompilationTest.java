package dev.jeka.core.api.project;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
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

    @Test
    void run_moduleInfoRequiringDependency_compilesWithModulePath() throws Exception {
        JkProject app = modularApp();
        app.compilation.run();
        assertTrue(Files.exists(classDir(app).resolve("module-info.class")));

        // Tests without module-info.java are compiled on the classpath, against the main classes
        app.test.compilation.run();
        assertTrue(Files.exists(testClassDir(app).resolve("app/MainTest.class")));
    }

    @Test
    void run_moduleInfoAndModulePathIfModularFalse_fails() throws Exception {
        JkProject app = modularApp();
        app.compilation.setModulePathIfModular(false);
        assertThrows(IllegalStateException.class, app.compilation::run);
    }

    @Test
    void run_debugInfo_writesLocalVariableTable() throws Exception {
        write("src/main/java/A.java", "public class A { int f() { int local = 1; return local; } }");
        JkProject project = project();
        project.compilation.setDebugInfo(true).setSkipIfUpToDate(false);
        project.compilation.run();
        assertTrue(hasLocalVariableTable(classDir(project).resolve("A.class")));

        project.compilation.setDebugInfo(false);
        project.compilation.run();
        assertFalse(hasLocalVariableTable(classDir(project).resolve("A.class")));
    }

    @Test
    void run_debugInfoAndGVariantInOptions_keepsTheVariant() throws Exception {
        write("src/main/java/A.java", "public class A { int f() { int local = 1; return local; } }");
        JkProject project = project();
        project.compilation.setDebugInfo(true).addJavaCompilerOptions("-g:none");
        project.compilation.run();
        assertFalse(hasLocalVariableTable(classDir(project).resolve("A.class")));
    }

    private static boolean hasLocalVariableTable(Path classFile) throws IOException {
        return new String(Files.readAllBytes(classFile), StandardCharsets.ISO_8859_1)
                .contains("LocalVariableTable");
    }

    // A modular 'app' project requiring the module of a 'lib' jar
    private JkProject modularApp() throws IOException {
        write("lib/src/main/java/module-info.java", "module lib { exports lib; }");
        write("lib/src/main/java/lib/Lib.java", "package lib; public class Lib { }");
        JkProject lib = JkProject.of().setBaseDir(baseDir.resolve("lib"));
        lib.pack.run();

        write("app/src/main/java/module-info.java", "module app { requires lib; }");
        write("app/src/main/java/app/Main.java", "package app; public class Main { lib.Lib lib; }");
        write("app/src/test/java/app/MainTest.java", "package app; public class MainTest { Main main; }");
        JkProject app = JkProject.of().setBaseDir(baseDir.resolve("app"));
        app.compilation.dependencies.add(lib.artifactLocator.getMainArtifactPath());
        assertTrue(app.compilation.isModular());
        assertFalse(app.test.compilation.isModular());
        return app;
    }

    // A later compilation rewrites class files, so changes their timestamps
    private void compile() {
        JkProject project = project();
        project.compilation.run();
        project.test.compilation.run();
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
