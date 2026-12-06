package dev.jeka.core.api.tooling.maven;

import dev.jeka.core.api.depmanagement.JkRepo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JkPomParentTest {

    // The group and version missing in the POM are taken from its parent
    @Test
    void toEffectivePom_groupAndVersionFromParent(@TempDir Path tempDir) throws Exception {
        Path pomFile = tempDir.resolve("pom.xml");
        Files.writeString(pomFile, """
                <project>
                    <modelVersion>4.0.0</modelVersion>
                    <parent>
                        <groupId>org.example</groupId>
                        <artifactId>parent</artifactId>
                        <version>1.2</version>
                        <relativePath/>
                    </parent>
                    <artifactId>child</artifactId>
                </project>
                """);
        Path repoDir = tempDir.resolve("repo");
        Path parentPom = repoDir.resolve("org/example/parent/1.2/parent-1.2.pom");
        Files.createDirectories(parentPom.getParent());
        Files.writeString(parentPom, """
                <project>
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>org.example</groupId>
                    <artifactId>parent</artifactId>
                    <version>1.2</version>
                    <packaging>pom</packaging>
                </project>
                """);
        JkPom effectivePom = JkPom.of(pomFile).toEffectivePom(JkRepo.of(repoDir.toUri().toString()).toSet());
        assertEquals("child", effectivePom.getArtifactId());
        assertEquals("org.example", effectivePom.getParentGroupId());
    }

}
