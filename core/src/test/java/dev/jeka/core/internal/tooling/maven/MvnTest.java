package dev.jeka.core.internal.tooling.maven;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MvnTest {

    @Test
    void mvnCmd_noMavenNorWrapper_failsWithClearMessage(@TempDir Path dir) {
        IllegalStateException unix = assertThrows(IllegalStateException.class,
                () -> Mvn.mvnCmd(dir, false, cmd -> false));
        assertTrue(unix.getMessage().startsWith("This command needs Maven"), unix.getMessage());

        IllegalStateException windows = assertThrows(IllegalStateException.class,
                () -> Mvn.mvnCmd(dir, true, cmd -> false));
        assertTrue(windows.getMessage().contains(dir.toAbsolutePath().normalize().toString()), windows.getMessage());
    }

    @Test
    void mvnCmd_mavenInPath_isUsed(@TempDir Path dir) {
        assertEquals("mvn", Mvn.mvnCmd(dir, false, "mvn"::equals));
        assertEquals("mvn.cmd", Mvn.mvnCmd(dir, true, "mvn.cmd"::equals));
    }

    @Test
    void mvnCmd_wrapperPresent_isPreferred(@TempDir Path dir) throws Exception {
        Files.createFile(dir.resolve("mvnw"));
        Files.createFile(dir.resolve("mvnw.cmd"));
        assertEquals("./mvnw", Mvn.mvnCmd(dir, false, cmd -> true));
        assertEquals(dir.resolve("mvnw.cmd").toAbsolutePath().normalize().toString(),
                Mvn.mvnCmd(dir, true, cmd -> true));
    }

    // The tests don't run in the directory of the wrapper, as 'jeka -r' doesn't
    @Test
    @EnabledOnOs(OS.WINDOWS)
    void exec_windowsWrapperOfAnotherDir_runs(@TempDir Path tempDir) throws Exception {
        Path dir = Files.createDirectory(tempDir.resolve("my project"));
        Files.writeString(dir.resolve("mvnw.cmd"), "@echo %*> maven-args.txt\r\n");

        Mvn.of(dir).addParams("clean", "package").exec();

        assertEquals("clean package", Files.readString(dir.resolve("maven-args.txt")).trim());
    }

}
