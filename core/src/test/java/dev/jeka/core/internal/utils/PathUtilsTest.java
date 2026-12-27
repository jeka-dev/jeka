package dev.jeka.core.internal.utils;

import dev.jeka.core.api.file.JkPathMatcher;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URL;
import java.nio.file.*;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

public class PathUtilsTest {

    @Test
    void testCopyDir() throws Exception {
        final URL sampleFileUrl = PathUtilsTest.class
                .getResource("samplefolder/subfolder/sample.txt");
        final Path source = Paths.get(sampleFileUrl.toURI()).getParent().getParent();
        Files.createDirectories(source.resolve("emptyfolder"));   // git won't copy empty dir
        final Path target = Files.createTempDirectory("copydirtest");
        PathUtils.copyDirContent(source, target, path -> true, StandardCopyOption.REPLACE_EXISTING);
        System.out.println(target);
        assertTrue(Files.exists(target.resolve("subfolder/sample.txt")));
        assertTrue(Files.exists(target.resolve("emptyfolder")));
        assertTrue(Files.isDirectory(target.resolve("emptyfolder")));

        final Path subfolder = Paths.get(sampleFileUrl.toURI()).getParent();
        final Path target2 = Files.createTempDirectory("copydirtest");
        PathUtils.copyDirContent(subfolder, target2, path -> true, StandardCopyOption.REPLACE_EXISTING);
        System.out.println(target2);
        assertTrue(Files.exists(target2.resolve("sample.txt")));

        // Test copy with matcher
        final Path target3 = Files.createTempDirectory("copydirtest");
        PathMatcher pathMatcher = JkPathMatcher.of(false, "subfolder/**");
        PathUtils.copyDirContent(source, target3, pathMatcher, StandardCopyOption.REPLACE_EXISTING);
        assertFalse(Files.exists(target3.resolve("subfolder/sample.txt")));

        final Path target4 = Files.createTempDirectory("copydirtest");
        pathMatcher = JkPathMatcher.of(false, "subfolder/**", "subfolder");
        PathUtils.copyDirContent(source, target4, pathMatcher, StandardCopyOption.REPLACE_EXISTING);
        assertFalse(Files.exists(target4.resolve("subfolder")));
    }

    @Test
    void testZipRoot() throws IOException {
        Path zipFile = Paths.get("toto.zip");
        Files.deleteIfExists(zipFile);
        PathUtils.ZipRoot zipRoot = PathUtils.zipRoot(zipFile);  // create the zip file if needed
        assertTrue(Files.exists(zipRoot.get()));
        Files.deleteIfExists(zipFile);
        Path dirWithSpaces = Files.createTempDirectory("folder name with space");
        Path otherPath = dirWithSpaces.resolve("toto.zip");
        System.out.println(otherPath.toUri());
        PathUtils.zipRoot(otherPath);
    }



    @Test
    void relativizeIfPossible_sameRoot_relative() {
        Path dir = Paths.get("").toAbsolutePath();
        assertEquals(Paths.get("a", "b"), PathUtils.relativizeIfPossible(dir, dir.resolve("a/b")));
    }

    // A relative path has no root: on any OS, it can't be relative to an absolute dir
    @Test
    void relativizeIfPossible_otherRoot_returnsPathItself() {
        Path dir = Paths.get("").toAbsolutePath();
        Path relative = Paths.get("a", "b");
        assertEquals(relative, PathUtils.relativizeIfPossible(dir, relative));
    }

    @Test
    void relativizeFromWorkingDir_absoluteOrRelative_ok() {
        Path workingDir = Paths.get("").toAbsolutePath();
        assertEquals(Paths.get("x"), PathUtils.relativizeFromWorkingDir(workingDir.resolve("x")));
        assertEquals(Paths.get("y"), PathUtils.relativizeFromWorkingDir(Paths.get("y")));
        assertEquals(Paths.get("x"), PathUtils.relativizeFromDirIfAbsolute(workingDir, workingDir.resolve("x")));
        assertEquals(Paths.get("y"), PathUtils.relativizeFromDirIfAbsolute(workingDir, Paths.get("y")));
    }

    // Path.relativize throws "'other' has different root" for paths on different drives
    @Test
    void relativizeIfPossible_otherDrive_returnsPathItself() {
        assumeTrue(SystemUtils.IS_WINDOWS, "Drives exist on Windows only");
        Path otherDrive = Paths.get("Q:\\some\\dir");
        assertEquals(otherDrive, PathUtils.relativizeIfPossible(Paths.get("C:\\work"), otherDrive));
        assertEquals(otherDrive, PathUtils.relativizeFromWorkingDir(otherDrive));
    }

    // Git creates read-only files in '.git/objects'. Windows refuses to delete them.
    @Test
    void deleteQuietly_readOnlyFile_deletesDir(@TempDir Path tempDir) throws IOException {
        Path dir = Files.createDirectories(tempDir.resolve("clone/objects"));
        assertTrue(Files.createFile(dir.resolve("pack")).toFile().setReadOnly());

        PathUtils.deleteQuietly(tempDir.resolve("clone"), false);

        assertFalse(Files.exists(tempDir.resolve("clone")));
    }

    @Test
    void deleteQuietly_linkToDir_keepsItsContent(@TempDir Path tempDir) throws IOException {
        assumeFalse(SystemUtils.IS_WINDOWS, "Creating a link needs a privilege on Windows");
        Path target = Files.createFile(Files.createDirectories(tempDir.resolve("target")).resolve("file"));
        Path dir = Files.createDirectories(tempDir.resolve("clone"));
        Files.createSymbolicLink(dir.resolve("link"), target.getParent());

        PathUtils.deleteQuietly(dir, false);

        assertFalse(Files.exists(dir));
        assertTrue(Files.exists(target));
    }

}
