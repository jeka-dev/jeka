package dev.jeka.core.api.java.embedded.classgraph;

import dev.jeka.core.tool.KBean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.net.URI;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ClassGraphClasspathScannerTest {

    @TempDir
    Path tempDir;

    @Test
    void findClassesExtending_skipsShadedPackages() throws Exception {
        Path classDir = compile(
                "org/acme/AcmeKBean.java", "package org.acme; public class AcmeKBean extends dev.jeka.core.tool.KBean {}",
                "org/acme/_shaded/com/lib/LibKBean.java",
                "package org.acme._shaded.com.lib; public class LibKBean extends dev.jeka.core.tool.KBean {}",
                "_shaded/com/lib/RootKBean.java",
                "package _shaded.com.lib; public class RootKBean extends dev.jeka.core.tool.KBean {}");

        try (URLClassLoader classLoader = new URLClassLoader(new java.net.URL[] {classDir.toUri().toURL()},
                ClassLoader.getPlatformClassLoader())) {
            List<String> kbeans = ClassGraphClasspathScanner.of()
                    .findClassesExtending(classLoader, KBean.class, true, true, true);
            assertEquals(List.of("org.acme.AcmeKBean"), kbeans);
        }
    }

    private Path compile(String... pathsAndSources) throws IOException {
        Path srcDir = Files.createDirectories(tempDir.resolve("src"));
        Path classDir = Files.createDirectories(tempDir.resolve("classes"));
        String[] args = new String[pathsAndSources.length / 2 + 4];
        args[0] = "-d";
        args[1] = classDir.toString();
        args[2] = "-cp";
        args[3] = Path.of(URI.create(KBean.class.getProtectionDomain().getCodeSource().getLocation().toString()))
                .toString();
        for (int i = 0; i < pathsAndSources.length; i += 2) {
            Path file = srcDir.resolve(pathsAndSources[i]);
            Files.createDirectories(file.getParent());
            Files.writeString(file, pathsAndSources[i + 1]);
            args[4 + i / 2] = file.toString();
        }
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertEquals(0, compiler.run(null, null, null, args));
        return classDir;
    }

}
