package dev.jeka.core.api.project;

import dev.jeka.core.api.file.JkPathTree;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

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

    // A module is built from its own directory, or from the root of the build: its paths are relative to the current directory
    @Test
    void run_fromAnotherCurrentDir_skipsCompilation() throws Exception {
        writeSources();
        assertEquals(0, buildFrom(baseDir, ""));
        Path aClass = classDir(project()).resolve("A.class");
        Path aTestClass = testClassDir(project()).resolve("ATest.class");
        FileTime aTime = Files.getLastModifiedTime(aClass);
        FileTime aTestTime = Files.getLastModifiedTime(aTestClass);

        assertEquals(0, buildFrom(baseDir.getParent(), baseDir.getFileName().toString()));
        assertEquals(aTime, Files.getLastModifiedTime(aClass));
        assertEquals(aTestTime, Files.getLastModifiedTime(aTestClass));
    }

    private static int buildFrom(Path currentDir, String project) throws Exception {
        return new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", System.getProperty("java.class.path"), Build.class.getName(), project)
                .directory(currentDir.toFile()).inheritIO().start().waitFor();
    }

    /** Compiles the project of the specified directory, relative to the current one. */
    static class Build {

        public static void main(String[] args) {
            JkProject project = JkProject.of().setBaseDir(Path.of(args[0]));
            project.compilation.run();
            project.test.compilation.run();
        }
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
    void run_methodBodyChanged_recompilesMainOnly() throws Exception {
        writeSources();
        write("src/main/java/B.java", "public class B { public int b() { return 1; } }");
        compile();
        String body2 = "public class B { public int b() { Runnable r = () -> { }; return 2; } }";
        write("src/main/java/B.java", body2);
        assertRecompiled(true, false, project -> { });
        assertRecompiled(false, false, project -> { });

        write("src/main/java/B.java", body2.replace("int b()", "long b()"));
        assertRecompiled(true, true, project -> { });
        assertRecompiled(false, false, project -> { });
    }

    @Test
    void run_methodBodyChangedAndTestPreCompileAction_recompilesMainOnly() throws Exception {
        writeSources();
        write("src/main/java/B.java", "public class B { public int b() { return 1; } }");
        Consumer<JkProject> config = project -> project.test.compilation.preCompileActions.append("custom", () -> { });
        assertRecompiled(true, true, config);
        write("src/main/java/B.java", "public class B { public int b() { return 2; } }");
        assertRecompiled(true, false, config);
        write("src/main/java/B.java", "public class B { public int c() { return 2; } }");
        assertRecompiled(true, true, config);
    }

    @Test
    void run_methodBodyChangedAndTestClassDeleted_recompilesTests() throws Exception {
        writeSources();
        write("src/main/java/B.java", "public class B { public int b() { return 1; } }");
        compile();
        write("src/main/java/B.java", "public class B { public int b() { return 2; } }");
        Files.delete(testClassDir(project()).resolve("ATest.class"));
        assertRecompiled(true, true, project -> { });
    }

    @Test
    void run_methodBodyChangedAndProcessorInClasspath_recompilesTests() throws Exception {
        writeSources();
        write("src/main/java/B.java", "public class B { public int b() { return 1; } }");
        Path lib = baseDir.resolve("processor-lib");
        write(lib.resolve("META-INF/services/javax.annotation.processing.Processor"), "# none");
        Path jar = baseDir.resolve("processor-lib.jar");
        JkPathTree.of(lib).zipTo(jar);
        Consumer<JkProject> config = project -> project.test.compilation.dependencies.add(jar);
        assertRecompiled(true, true, config);
        assertRecompiled(false, false, config);
        write("src/main/java/B.java", "public class B { public int b() { return 2; } }");
        assertRecompiled(true, true, config);

        // Processors are off
        Consumer<JkProject> noProc = config.andThen(project ->
                project.test.compilation.addJavaCompilerOptions("-proc:none"));
        assertRecompiled(false, true, noProc);
        write("src/main/java/B.java", "public class B { public int b() { return 3; } }");
        assertRecompiled(true, false, noProc);
    }

    private void assertRecompiled(boolean main, boolean tests, Consumer<JkProject> config) throws IOException {
        JkProject project = project();
        config.accept(project);
        Path mainMarker = classDir(project).resolve("A.class");
        Path testMarker = testClassDir(project).resolve("ATest.class");
        FileTime old = FileTime.fromMillis(0);
        FileTime mainTime = Files.exists(mainMarker) ? Files.getLastModifiedTime(mainMarker) : old;
        FileTime testTime = Files.exists(testMarker) ? Files.getLastModifiedTime(testMarker) : old;
        project.compilation.run();
        project.test.compilation.run();
        assertEquals(main, !mainTime.equals(Files.getLastModifiedTime(mainMarker)), "main");
        assertEquals(tests, !testTime.equals(Files.getLastModifiedTime(testMarker)), "tests");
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
    void run_customPreCompileActionUnchanged_skipsCompilation() throws Exception {
        writeSources();
        AtomicInteger runs = new AtomicInteger();
        Consumer<JkProject> config = project -> project.compilation.preCompileActions.append("custom", () -> {
            runs.incrementAndGet();
            write(classDir(project).resolve("generated.txt"), "generated");
        });
        assertTrue(compiles(config));
        FileTime aTime = Files.getLastModifiedTime(classDir(project()).resolve("A.class"));

        assertFalse(compiles(config));
        assertEquals(2, runs.get());
        assertEquals(aTime, Files.getLastModifiedTime(classDir(project()).resolve("A.class")));
        assertEquals("generated", Files.readString(classDir(project()).resolve("generated.txt")));
        assertEquals("hello", Files.readString(classDir(project()).resolve("res.txt")));
        assertFalse(Files.exists(classDir(project()).resolveSibling("classes-previous")));
    }

    @Test
    void run_customPreCompileActionAndSourceChanged_recompilesOnceAndRunsActionOnce() throws Exception {
        writeSources();
        AtomicInteger runs = new AtomicInteger();
        Consumer<JkProject> config = project ->
                project.compilation.preCompileActions.append("custom", runs::incrementAndGet);
        compiles(config);
        Files.delete(baseDir.resolve("src/main/java/B.java"));
        assertTrue(compiles(config));
        assertEquals(2, runs.get());
        assertFalse(Files.exists(classDir(project()).resolve("B.class")));
        assertFalse(compiles(config));
    }

    @Test
    void run_customPreCompileActionAndClassDeleted_recompiles() throws Exception {
        writeSources();
        Consumer<JkProject> config = project ->
                project.compilation.preCompileActions.append("custom", () -> {});
        compiles(config);
        Files.delete(classDir(project()).resolve("B.class"));
        assertTrue(compiles(config));
        assertTrue(Files.exists(classDir(project()).resolve("B.class")));
    }

    @Test
    void run_sourceGeneratedByActionChanged_recompiles() throws Exception {
        writeSources();
        AtomicReference<String> body = new AtomicReference<>("int a;");
        AtomicInteger runs = new AtomicInteger();
        Consumer<JkProject> config = project -> {
            Path dir = baseDir.resolve("jeka-output/my-sources");
            project.compilation.layout.addSources(dir);
            project.compilation.preCompileActions.append("custom", () -> {
                runs.incrementAndGet();
                write(dir.resolve("Gen.java"), "public class Gen { " + body.get() + " }");
            });
        };
        assertTrue(compiles(config));
        assertFalse(compiles(config));

        body.set("int b;");
        assertTrue(compiles(config));
        assertEquals("b", loadedFieldName("Gen"));
        assertEquals(3, runs.get());
        assertFalse(compiles(config));
    }

    @Test
    void run_resourceGeneratedByActionChangedOrRemoved_updatesClassDir() throws Exception {
        writeSources();
        AtomicReference<String> content = new AtomicReference<>("1");
        Consumer<JkProject> config = project -> {
            Path dir = baseDir.resolve("jeka-output/my-resources");
            project.compilation.layout.addResources(dir);
            project.compilation.preCompileActions.insertBefore("custom",
                    JkProjectCompilation.RESOURCES_PROCESS_ACTION, () -> {
                        JkPathTree.of(dir).createIfNotExists().deleteContent();
                        if (content.get() != null) {
                            write(dir.resolve("gen.txt"), content.get());
                        }
                    });
        };
        checkGeneratedFile(config, content);
    }

    // The files written in the class dir are not part of the resources, and are not deleted by the action
    @Test
    void run_fileWrittenInClassDirByActionChangedOrRemoved_updatesClassDir() throws Exception {
        writeSources();
        AtomicReference<String> content = new AtomicReference<>("1");
        checkGeneratedFile(project -> project.compilation.preCompileActions.append("custom", () -> {
            if (content.get() != null) {
                write(classDir(project).resolve("gen.txt"), content.get());
            }
        }), content);
    }

    private void checkGeneratedFile(Consumer<JkProject> config, AtomicReference<String> content) throws Exception {
        Path generated = classDir(project()).resolve("gen.txt");
        assertTrue(compiles(config));
        assertFalse(compiles(config));

        content.set("2");
        assertTrue(compiles(config));
        assertEquals("2", Files.readString(generated));
        assertFalse(compiles(config));

        content.set(null);
        assertTrue(compiles(config));
        assertFalse(Files.exists(generated));
        assertTrue(Files.exists(classDir(project()).resolve("A.class")));
        assertFalse(compiles(config));
    }

    @Test
    void run_compilerOptionAddedByAction_recompilesOnlyWhenItChanges() throws Exception {
        writeSources();
        AtomicReference<String> option = new AtomicReference<>("-g:none");
        Consumer<JkProject> config = project -> project.compilation.preCompileActions.append("custom",
                () -> project.compilation.addJavaCompilerOptions(option.get()));
        assertTrue(compiles(config));
        assertFalse(compiles(config));
        option.set("-g");
        assertTrue(compiles(config));
        assertFalse(compiles(config));
    }

    @Test
    void run_customPreCompileActionAndFailedCompilation_compilesAgain() throws Exception {
        writeSources();
        Consumer<JkProject> config = project ->
                project.compilation.preCompileActions.append("custom", () -> {});
        compiles(config);
        write("src/main/java/B.java", "public class B { not java }");
        assertThrows(IllegalStateException.class, () -> compiles(config));
        assertThrows(IllegalStateException.class, () -> compiles(config));

        // Back to the sources of the first build, whose fingerprint must be gone
        write("src/main/java/B.java", "public class B { }");
        assertTrue(compiles(config));
        assertTrue(Files.exists(classDir(project()).resolve("B.class")));
        assertFalse(compiles(config));
    }

    @Test
    void run_customPreCompileActionFails_compilesAgain() throws Exception {
        writeSources();
        AtomicBoolean fail = new AtomicBoolean();
        Consumer<JkProject> config = project -> project.compilation.preCompileActions.append("custom", () -> {
            if (fail.get()) {
                throw new IllegalStateException("custom failure");
            }
        });
        compiles(config);
        fail.set(true);
        assertThrows(IllegalStateException.class, () -> compiles(config));
        fail.set(false);
        assertTrue(compiles(config));
        assertTrue(Files.exists(classDir(project()).resolve("A.class")));
    }

    @Test
    void run_sourceModifiedWhileCompiling_isCompiledByNextBuild() throws Exception {
        writeSources();
        AtomicBoolean modify = new AtomicBoolean(true);
        Consumer<JkProject> config = project -> {
            project.compilation.preCompileActions.append("custom", () -> {});
            Runnable compile = project.compilation.compileActions.getRunnable(0);
            project.compilation.compileActions.replaceOrAppend(JkProjectCompilation.JAVA_SOURCES_COMPILE_ACTION, () -> {
                compile.run();
                if (modify.getAndSet(false)) {
                    write(baseDir.resolve("src/main/java/B.java"), "public class B { int late; }");
                }
            });
        };
        assertTrue(compiles(config));
        assertTrue(compiles(config));
        assertEquals("late", loadedFieldName("B"));
        assertFalse(compiles(config));
    }

    @Test
    void run_postCompileActionWithCustomPreCompileAction_alwaysRecompiles() throws Exception {
        writeSources();
        Consumer<JkProject> config = project -> {
            project.compilation.preCompileActions.append("custom", () -> {});
            project.compilation.postCompileActions.append("custom-post", () -> {});
        };
        assertTrue(compiles(config));
        assertTrue(compiles(config));
    }

    @Test
    void run_preCompileActionAddingPostCompileAction_alwaysRunsPostCompileAction() throws Exception {
        writeSources();
        Consumer<JkProject> noPostAction = project ->
                project.compilation.preCompileActions.append("custom", () -> {});
        AtomicInteger postRuns = new AtomicInteger();
        Consumer<JkProject> addsPostAction = project -> project.compilation.preCompileActions.append("custom", () ->
                project.compilation.postCompileActions.append("custom-post", postRuns::incrementAndGet));
        assertTrue(compiles(noPostAction));
        assertFalse(compiles(noPostAction));

        assertTrue(compiles(addsPostAction));
        assertEquals(1, postRuns.get());
        assertTrue(compiles(addsPostAction));
        assertEquals(2, postRuns.get());

        // The classes may have been changed by the post-compile action
        assertTrue(compiles(noPostAction));
    }

    @Test
    void run_javaCompilationNoLongerSkipped_compiles() throws Exception {
        writeSources();
        JkProject project = project();
        project.compilation.setSkipJavaCompilation(true);
        project.compilation.run();
        assertFalse(Files.exists(classDir(project).resolve("A.class")));

        project().compilation.run();
        assertTrue(Files.exists(classDir(project).resolve("A.class")));
    }

    // Runs the compilation of a new project, and returns whether the Java sources were compiled
    @Test
    void run_classWrittenByPreCompileAction_isUsedByJavaSourcesOfMainAndTests() throws Exception {
        write("src/main/java/UseLib.java", "public class UseLib { String s = Lib.hello(); }");
        write("src/test/java/UseTestLib.java", "public class UseTestLib { String s = TestLib.hello() + new UseLib(); }");
        JkProject project = projectWithCompiledLibs();
        project.compilation.run();
        project.test.compilation.run();
        Path useLib = classDir(project).resolve("UseLib.class");
        assertTrue(Files.exists(testClassDir(project).resolve("UseTestLib.class")));

        // The dependencies are not changed
        assertTrue(project.compilation.dependencies.get().getEntries().isEmpty());

        // Still skipped when nothing changed
        FileTime time = Files.getLastModifiedTime(useLib);
        projectWithCompiledLibs().compilation.run();
        assertEquals(time, Files.getLastModifiedTime(useLib));

        // A class of the previous compilation is not used
        Files.delete(baseDir.resolve("src/main/java/UseLib.java"));
        write("src/main/java/Other.java", "public class Other { UseLib useLib; }");
        assertThrows(IllegalStateException.class, () -> projectWithCompiledLibs().compilation.run());
    }

    @Test
    void run_classWrittenByPreCompileActionAndProjectDeclaringProcessor_compiles() throws Exception {
        write("src/main/resources/META-INF/services/javax.annotation.processing.Processor", "MyProcessor");
        write("src/main/java/MyProcessor.java", """
                public class MyProcessor extends javax.annotation.processing.AbstractProcessor {
                    String s = Lib.hello();
                    public boolean process(java.util.Set<? extends javax.lang.model.element.TypeElement> annotations,
                            javax.annotation.processing.RoundEnvironment env) { return false; }
                }
                """);
        JkProject project = projectWithCompiledLibs();
        project.compilation.run();
        assertTrue(Files.exists(classDir(project).resolve("MyProcessor.class")));
    }

    // A pre-compile action writes a class in the class dir, as the kotlin plugin does
    private JkProject projectWithCompiledLibs() {
        JkProject project = project();
        project.compilation.preCompileActions.append("lib", () -> compileLib("Lib", classDir(project)));
        project.test.compilation.preCompileActions.append("lib", () -> compileLib("TestLib", testClassDir(project)));
        return project;
    }

    private void compileLib(String name, Path classDir) {
        Path source = baseDir.resolve("other-language/" + name + ".java");
        write(source, "public class " + name + " { public static String hello() { return \"hello\"; } }");
        int code = javax.tools.ToolProvider.getSystemJavaCompiler()
                .run(null, null, null, "-d", classDir.toString(), source.toString());
        assertEquals(0, code);
    }

    private boolean compiles(Consumer<JkProject> config) {
        JkProject project = project();
        config.accept(project);
        AtomicBoolean compiled = new AtomicBoolean();
        Runnable compile = project.compilation.compileActions.getRunnable(0);
        project.compilation.compileActions.replaceOrAppend(JkProjectCompilation.JAVA_SOURCES_COMPILE_ACTION, () -> {
            compiled.set(true);
            compile.run();
        });
        project.compilation.run();
        return compiled.get();
    }

    private String loadedFieldName(String className) throws Exception {
        URL[] urls = {classDir(project()).toUri().toURL()};
        try (URLClassLoader loader = new URLClassLoader(urls)) {
            return loader.loadClass(className).getDeclaredFields()[0].getName();
        }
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

    private void write(String relPath, String content) {
        write(baseDir.resolve(relPath), content);
    }

    private static void write(Path file, String content) {
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, content);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

}
