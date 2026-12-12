package dev.jeka.core.api.scaffold;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JkScaffoldShellScriptsTest {

    @TempDir
    Path jekaHomeDir;

    @TempDir
    Path baseDir;

    @BeforeEach
    void setUp() throws IOException {
        Assumptions.assumeTrue(jekaHomeDir.getFileSystem().supportedFileAttributeViews().contains("posix"));
        Path installedShell = Files.writeString(jekaHomeDir.resolve("jeka"), "#!/bin/bash\n");
        Files.setPosixFilePermissions(installedShell, PosixFilePermissions.fromString("rwxrwxrwx"));
    }

    @Test
    void createShellScripts_installedScriptWritableByAll_copyHasScriptMode() throws IOException {
        JkScaffold.createShellScripts(jekaHomeDir, baseDir, true);

        assertEquals("rwxr-xr-x", mode(baseDir.resolve("jeka")));
        assertEquals("rwxrwxrwx", mode(jekaHomeDir.resolve("jeka")));  // The installed script is left as is
    }

    @Test
    void createShellScripts_existingScriptReplaced_copyHasScriptMode() throws IOException {
        Path existing = Files.writeString(baseDir.resolve("jeka"), "#!/bin/bash\n# old\n");
        Files.setPosixFilePermissions(existing, PosixFilePermissions.fromString("rw-rw-rw-"));

        JkScaffold.createShellScripts(jekaHomeDir, baseDir, true);

        assertEquals("rwxr-xr-x", mode(baseDir.resolve("jeka")));
        assertEquals("#!/bin/bash\n", Files.readString(baseDir.resolve("jeka")));
    }

    private static String mode(Path file) throws IOException {
        return PosixFilePermissions.toString(Files.getPosixFilePermissions(file));
    }

}
