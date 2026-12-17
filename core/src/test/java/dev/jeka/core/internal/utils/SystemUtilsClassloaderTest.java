package dev.jeka.core.internal.utils;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SystemUtilsClassloaderTest {

    @Test
    void classloaderEntries_dirWithSpaces_isDecoded(@TempDir Path tempDir) throws Exception {
        Path dir = Files.createDirectories(tempDir.resolve("dir with space"));
        try (URLClassLoader classLoader = new URLClassLoader(new URL[] {dir.toUri().toURL()}, null)) {
            List<Path> entries = SystemUtils.classloaderEntries(classLoader);
            assertEquals(1, entries.size());
            assertEquals(dir.toRealPath(), entries.get(0).toRealPath());
        }
    }

}
