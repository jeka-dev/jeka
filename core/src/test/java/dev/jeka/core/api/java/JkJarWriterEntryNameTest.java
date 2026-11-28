package dev.jeka.core.api.java;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JkJarWriterEntryNameTest {

    @Test
    void entryName_usesSlashes() {
        assertEquals("a/b/C.class", JkJarWriter.entryName(Paths.get("a", "b", "C.class")));
        assertEquals("C.class", JkJarWriter.entryName(Paths.get("C.class")));
    }

    @Test
    void writeEntries_fromDir_entryNamesUseSlashes(@TempDir Path tempDir) throws IOException {
        Path classDir = tempDir.resolve("classes");
        Files.createDirectories(classDir.resolve("a/b"));
        Files.writeString(classDir.resolve("a/b/C.class"), "x");
        Path jar = tempDir.resolve("result.jar");

        JkJarWriter writer = JkJarWriter.of(jar);
        writer.writeEntries(classDir, path -> true);
        writer.close();

        try (JarFile jarFile = new JarFile(jar.toFile())) {
            List<String> names = Collections.list(jarFile.entries()).stream().map(JarEntry::getName).toList();
            assertTrue(names.contains("a/"), names.toString());
            assertTrue(names.contains("a/b/"), names.toString());
            assertTrue(names.contains("a/b/C.class"), names.toString());
        }
    }

}
