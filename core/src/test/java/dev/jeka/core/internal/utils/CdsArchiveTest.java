package dev.jeka.core.internal.utils;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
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

    // The JVM of the tests runs without -XX:+RecordDynamicDumpInfo, so it refuses to create an archive
    @Test
    void create_jvmRefuses_leavesOnlyFailureMarker(@TempDir Path dir) throws Exception {
        PrintStream stdout = System.out;
        Path archive = dir.resolve("cds/jdk.jsa");

        String failure = CdsArchive.create(archive, true);

        assertNotNull(failure);
        assertSame(stdout, System.out);
        assertEquals(List.of("jdk.jsa" + CdsArchive.FAILED_SUFFIX), fileNames(archive.getParent()));
    }

    @Test
    void create_dirCannotBeCreated_returnsFailure(@TempDir Path dir) throws Exception {
        Path file = Files.createFile(dir.resolve("file"));
        assertNotNull(CdsArchive.create(file.resolve("jdk.jsa"), false));
        assertEquals(List.of("file"), fileNames(dir));
    }

    @Test
    void loadCompilerClasses_leavesNoFile(@TempDir Path dir) throws Exception {
        CdsArchive.loadCompilerClasses(dir);
        assertEquals(List.of(), fileNames(dir));
    }

    @Test
    void createIfRequested_notRequested_doesNothing() {
        CdsArchive.notifyCompilation(true);
        assertNull(System.getProperty(CdsArchive.PATH_PROPERTY));
        assertNull(CdsArchive.createIfRequested());
    }

    // The tests run from a class directory
    @Test
    void createIfRequested_notRunFromJar_createsNothing(@TempDir Path dir) throws Exception {
        CdsArchive.notifyCompilation(false);
        System.setProperty(CdsArchive.PATH_PROPERTY, dir.resolve("jdk.jsa").toString());
        try {
            assertNotNull(CdsArchive.createIfRequested());
        } finally {
            System.clearProperty(CdsArchive.PATH_PROPERTY);
        }
        assertFalse(Files.exists(dir.resolve("jdk.jsa")));
    }

    private static List<String> fileNames(Path dir) throws IOException {
        try (Stream<Path> files = Files.list(dir)) {
            return files.map(file -> file.getFileName().toString()).collect(Collectors.toList());
        }
    }

}
