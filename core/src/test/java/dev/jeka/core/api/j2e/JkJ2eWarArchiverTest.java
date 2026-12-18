package dev.jeka.core.api.j2e;

import dev.jeka.core.internal.j2e.J2eWarArchiver;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.file.JkZipTree;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;

class JkJ2eWarArchiverTest {

    @Test
    void generateWarFile_onExistingWar_doesNotKeepOldEntries() throws Exception {
        Path base = Files.createTempDirectory("jk-war");
        Path classDir = base.resolve("classes");
        Files.createDirectories(classDir);
        Path deleted = Files.writeString(classDir.resolve("Deleted.class"), "");
        Files.writeString(classDir.resolve("Kept.class"), "");
        Path war = base.resolve("app.war");
        J2eWarArchiver archiver = J2eWarArchiver.of()
                .setClassDir(classDir)
                .setLibs(Collections.emptyList());
        archiver.generateWarFile(war);

        Files.delete(deleted);
        archiver.generateWarFile(war);

        try (JkZipTree zipTree = JkZipTree.of(war)) {
            Assertions.assertTrue(Files.exists(zipTree.get("WEB-INF/classes/Kept.class")));
            Assertions.assertFalse(Files.exists(zipTree.get("WEB-INF/classes/Deleted.class")));
        }
        JkPathTree.of(base).deleteRoot();
    }

    @Test
    void generateWarDir_libs_areCopiedToWebInfLib() throws Exception {
        Path base = Files.createTempDirectory("jk-war");
        Path classDir = Files.createDirectories(base.resolve("classes"));
        Path lib = Files.write(base.resolve("lib.jar"), new byte[] {0});
        Path warDir = base.resolve("war");

        J2eWarArchiver.of().setClassDir(classDir).setLibs(List.of(lib)).generateWarDir(warDir);

        Assertions.assertTrue(Files.exists(warDir.resolve("WEB-INF/lib/lib.jar")));
        Assertions.assertFalse(Files.exists(warDir.resolve("lib")));
        JkPathTree.of(base).deleteRoot();
    }

}
