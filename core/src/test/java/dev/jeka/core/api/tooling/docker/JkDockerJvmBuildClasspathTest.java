package dev.jeka.core.api.tooling.docker;

import dev.jeka.core.api.file.JkPathTree;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class JkDockerJvmBuildClasspathTest {

    @Test
    void snapshotLibs_areOnClasspathFromTheirDir(@TempDir Path dir) throws Exception {
        Path classes = Files.createDirectories(dir.resolve("classes"));
        Files.write(classes.resolve("Main.class"), new byte[] {0});
        Path release = Files.write(dir.resolve("lib-1.0.jar"), new byte[] {0});
        Path snapshot = Files.write(dir.resolve("other-1.1-SNAPSHOT.jar"), new byte[] {0});
        JkDockerJvmBuild build = JkDockerJvmBuild.of()
                .setClasses(JkPathTree.of(classes))
                .setClasspath(List.of(release, snapshot))
                .setMainClass("Main");
        Path contextDir = dir.resolve("context");

        build.generateContextDir(contextDir);

        String classpath = Files.readString(contextDir.resolve("classpath.txt"));
        assertTrue(classpath.contains("/app/libs/lib-1.0.jar"), classpath);
        assertTrue(classpath.contains("/app/snapshot-libs/other-1.1-SNAPSHOT.jar"), classpath);
        assertTrue(Files.exists(contextDir.resolve("snapshot-libs/other-1.1-SNAPSHOT.jar")));
    }
}
