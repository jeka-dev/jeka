package dev.jeka.core.internal.utils;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CdsArchiveTest {

    @Test
    void deleteOldest_keepsLatestArchives(@TempDir Path dir) throws Exception {
        for (int i = 1; i <= 6; i++) {
            Path archive = Files.createFile(dir.resolve("jdk" + i + ".jsa"));
            Files.setLastModifiedTime(archive, FileTime.fromMillis(i * 10_000L));
        }
        Files.createFile(dir.resolve("other.txt"));
        CdsArchive.deleteOldest(dir);
        for (int i = 1; i <= 6; i++) {
            assertEquals(i > 2, Files.exists(dir.resolve("jdk" + i + ".jsa")), "jdk" + i);
        }
        assertTrue(Files.exists(dir.resolve("other.txt")));
    }

}
