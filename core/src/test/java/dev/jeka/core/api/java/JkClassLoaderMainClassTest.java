package dev.jeka.core.api.java;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.ToolProvider;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JkClassLoaderMainClassTest {

    // Only public static methods named main taking a String[] count
    @Test
    void findClassesHavingMainMethod(@TempDir Path tempDir) throws Exception {
        Path src = Files.createDirectories(tempDir.resolve("src/sample"));
        Files.writeString(src.resolve("App.java"),
                "package sample; public class App { public static void main(String[] args) {} }");
        Files.writeString(src.resolve("NotStatic.java"),
                "package sample; public class NotStatic { public void main(String[] args) {} }");
        Files.writeString(src.resolve("WrongParam.java"),
                "package sample; public class WrongParam { public static void main(int arg) {} }");
        Files.writeString(src.resolve("TwoParams.java"),
                "package sample; public class TwoParams { public static void main(String[] a, String b) {} }");
        Path classes = Files.createDirectories(tempDir.resolve("classes"));
        int result = ToolProvider.getSystemJavaCompiler().run(null, null, null, "-d", classes.toString(),
                src.resolve("App.java").toString(), src.resolve("NotStatic.java").toString(),
                src.resolve("WrongParam.java").toString(), src.resolve("TwoParams.java").toString());
        assertEquals(0, result);

        try (URLClassLoader classLoader = new URLClassLoader(new URL[] {classes.toUri().toURL()}, null)) {
            assertEquals(List.of("sample.App"), JkClassLoader.of(classLoader).findClassesHavingMainMethod());
        }
    }

}
