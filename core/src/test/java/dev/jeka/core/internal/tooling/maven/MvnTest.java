package dev.jeka.core.internal.tooling.maven;

import org.junit.jupiter.api.Test;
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
        assertEquals("mvnw.cmd", Mvn.mvnCmd(dir, true, cmd -> true));
    }

}
