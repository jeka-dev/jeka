package dev.jeka.core.internal.utils;

import com.sun.management.HotSpotDiagnosticMXBean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.PrintStream;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CdsArchiveTest {

    @Test
    void deleteOldest_keepsLatestArchives(@TempDir Path dir) throws Exception {
        for (int i = 1; i <= 8; i++) {
            Path archive = Files.createFile(dir.resolve("jdk" + i + ".jsa"));
            Files.setLastModifiedTime(archive, FileTime.fromMillis(i * 10_000L));
        }
        Files.createFile(dir.resolve("other.txt"));
        CdsArchive.deleteOldest(dir);
        for (int i = 1; i <= 8; i++) {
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
    void createIfRequested_notRequested_doesNothing(@TempDir Path dir) {
        CdsArchive.notifyCompilation(true);
        assertNull(System.getProperty(CdsArchive.PATH_PROPERTY));
        assertNull(CdsArchive.createIfRequested(dir));
    }

    // The tests run from a class directory
    @Test
    void createIfRequested_notRunFromJar_createsNothing(@TempDir Path dir) throws Exception {
        CdsArchive.notifyCompilation(false);
        System.setProperty(CdsArchive.PATH_PROPERTY, dir.resolve("jdk.jsa").toString());
        try {
            assertNotNull(CdsArchive.createIfRequested(dir));
        } finally {
            System.clearProperty(CdsArchive.PATH_PROPERTY);
        }
        assertFalse(Files.exists(dir.resolve("jdk.jsa")));
    }

    @Test
    void isUsableByNextRuns_jarOlderThanJvm(@TempDir Path dir) throws Exception {
        Path jar = Files.createFile(dir.resolve("jeka.jar"));
        long jarTime = 1_000_000_000_000L;
        Files.setLastModifiedTime(jar, FileTime.fromMillis(jarTime));
        assertTrue(CdsArchive.isUsableByNextRuns(jar, jarTime + 1000, null));
        assertTrue(CdsArchive.isUsableByNextRuns(jar, jarTime + 1000, " "));
        assertFalse(CdsArchive.isUsableByNextRuns(jar, jarTime - 1000, null));  // jar replaced during the run
        assertFalse(CdsArchive.isUsableByNextRuns(dir, jarTime + 1000, null));  // class directory
    }

    @Test
    void isUsableByNextRuns_jekaOpts_dependsOnCompressedOops(@TempDir Path dir) throws Exception {
        Path jar = Files.createFile(dir.resolve("jeka.jar"));
        boolean compressedOops = Boolean.parseBoolean(ManagementFactory
                .getPlatformMXBean(HotSpotDiagnosticMXBean.class).getVMOption("UseCompressedOops").getValue());
        assertEquals(compressedOops, CdsArchive.isUsableByNextRuns(jar, Long.MAX_VALUE, "-Xmx1g"));
    }

    @Test
    void install_readOnlyFile_replacesArchive(@TempDir Path dir) throws Exception {
        Path archive = Files.writeString(dir.resolve("jdk.jsa"), "old");
        Path temp = Files.writeString(dir.resolve("jdk.jsa.tmp"), "new");
        assertTrue(temp.toFile().setReadOnly());  // as the JVM creates it
        CdsArchive.install(temp, archive, 0);
        assertEquals("new", Files.readString(archive));
        assertTrue(Files.isWritable(archive));
        assertEquals(List.of("jdk.jsa"), fileNames(dir));
    }

    // A directory with content can't be replaced, as an archive in use on Windows
    @Test
    void install_archiveCannotBeReplaced_failsOnlyIfOutdated(@TempDir Path dir) throws Exception {
        Path archive = Files.createDirectory(dir.resolve("jdk.jsa"));
        Files.createFile(archive.resolve("content"));
        Path temp = Files.createFile(dir.resolve("jdk.jsa.tmp"));
        assertDoesNotThrow(() -> CdsArchive.install(temp, archive, 0));
        assertThrows(IOException.class, () -> CdsArchive.install(temp, archive, Long.MAX_VALUE));
    }

    @Test
    void archiveToCreate_kotlinCompiled_hasItsOwnArchive(@TempDir Path dir) {
        Path java = dir.resolve("jdk-21.0.1-amd64.jsa");
        Path kotlin = dir.resolve("jdk-21.0.1-amd64+kotlin-2.5.0.jsa");
        Path otherKotlin = dir.resolve("jdk-21.0.1-amd64+kotlin-2.4.0.jsa");

        assertEquals(java, CdsArchive.archiveToCreate(java, null));
        assertEquals(kotlin, CdsArchive.archiveToCreate(java, "+kotlin-2.5.0"));
        assertEquals(kotlin, CdsArchive.archiveToCreate(kotlin, "+kotlin-2.5.0"));
        assertEquals(kotlin, CdsArchive.archiveToCreate(otherKotlin, "+kotlin-2.5.0"));
        assertNull(CdsArchive.archiveToCreate(kotlin, null));  // it would miss the compiler
    }

    @Test
    void writeProfile_replacesPreviousOne(@TempDir Path dir) throws Exception {
        Path file = dir.resolve(CdsArchive.PROFILE_FILE);
        CdsArchive.writeProfile(dir, "+kotlin-2.4.0");
        assertEquals("+kotlin-2.4.0", Files.readString(file));
        CdsArchive.writeProfile(dir, "+kotlin-2.5.0");
        assertEquals("+kotlin-2.5.0", Files.readString(file));
    }

    @Test
    void writeProfile_dirCannotBeCreated_doesNothing(@TempDir Path dir) throws Exception {
        Path file = Files.createFile(dir.resolve("file"));
        assertDoesNotThrow(() -> CdsArchive.writeProfile(file, "+kotlin-2.5.0"));
    }

    private static List<String> fileNames(Path dir) throws IOException {
        try (Stream<Path> files = Files.list(dir)) {
            return files.map(file -> file.getFileName().toString()).collect(Collectors.toList());
        }
    }

}
