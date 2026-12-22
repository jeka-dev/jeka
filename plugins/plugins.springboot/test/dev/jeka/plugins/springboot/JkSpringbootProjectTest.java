package dev.jeka.plugins.springboot;

import dev.jeka.core.api.project.JkProject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JkSpringbootProjectTest {

    @TempDir
    Path dir;

    private JkProject project;

    @BeforeEach
    void setUp() {
        project = JkProject.of().setBaseDir(dir);
    }

    // Spring fails on '@PathVariable long id' when the class file doesn't hold the parameter names
    @Test
    void configure_compiledClasses_holdParameterNames() throws Exception {
        write("src/main/java/app/Controller.java", "package app; public class Controller { public void get(long id) {} }");
        write("src/test/java/app/Helper.java", "package app; public class Helper { public void check(long expected) {} }");

        JkSpringbootProject.of(project).configure();
        project.compilation.run();
        project.test.compilation.run();

        assertEquals("id", parameterName(project.compilation.layout.resolveClassDir(), "app.Controller"));
        assertEquals("expected", parameterName(project.test.compilation.layout.resolveClassDir(), "app.Helper"));
    }

    @Test
    void configure_optionAlreadySet_notAddedTwice() {
        project.compilation.addJavaCompilerOptions("-Xlint:none", "-parameters");

        JkSpringbootProject.of(project).configure();

        assertEquals(List.of("-Xlint:none", "-parameters"), project.compilation.getExtraJavaCompilerOptions());
        assertEquals(List.of("-parameters"), project.test.compilation.getExtraJavaCompilerOptions());
    }

    private void write(String path, String content) throws IOException {
        Path file = dir.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }

    private static String parameterName(Path classDir, String className) throws Exception {
        try (URLClassLoader classLoader = new URLClassLoader(new URL[] {classDir.toUri().toURL()}, null)) {
            Method method = classLoader.loadClass(className).getDeclaredMethods()[0];
            return method.getParameters()[0].getName();
        }
    }

}
