package dev.jeka.plugins.kotlin;

import dev.jeka.core.api.project.JkProject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.atomic.AtomicInteger;

import static dev.jeka.core.api.project.JkProjectCompilation.JAVA_SOURCES_COMPILE_ACTION;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JkKotlinJvmTest {

    @Test
    void configureProject_withoutCompiler_failsClearly() {
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> JkKotlinJvm.of().configureProject(JkProject.of(), Paths.get("src"), Paths.get("test")));
        assertTrue(e.getMessage().contains("of(JkKotlinCompiler)"), e.getMessage());
    }

    @Test
    void compileJavaOnlyIfAny_compilesTheGeneratedJavaSources(@TempDir Path baseDir) {
        JkProject project = JkProject.of().setBaseDir(baseDir);
        AtomicInteger javaCompilations = new AtomicInteger();
        project.compilation.compileActions.replaceOrAppend(JAVA_SOURCES_COMPILE_ACTION,
                javaCompilations::incrementAndGet);
        JkKotlinJvm.compileJavaOnlyIfAny(project.compilation);

        // No Java source: skipped
        project.compilation.compileActions.run();
        assertEquals(0, javaCompilations.get());

        // A Java source generated before compilation, as the R class of Android: compiled
        project.compilation.addSourceGenerator("android-r", dir -> write(dir.resolve("a/R.java"), "package a;"));
        Path generated = project.compilation.getGeneratedSourceDirs().get(0);
        write(generated.resolve("a/R.java"), "package a; public final class R {}");
        project.compilation.compileActions.run();
        assertEquals(1, javaCompilations.get());
        assertEquals(java.util.List.of(JAVA_SOURCES_COMPILE_ACTION),
                project.compilation.compileActions.getRunnableNames());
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
