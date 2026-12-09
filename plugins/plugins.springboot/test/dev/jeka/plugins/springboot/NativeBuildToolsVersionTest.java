package dev.jeka.plugins.springboot;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class NativeBuildToolsVersionTest {

    // Excerpt of spring-boot-dependencies 4.2.0
    @Test
    void fromBomPom_readsTheProperty(@TempDir Path tempDir) throws Exception {
        Path pom = tempDir.resolve("spring-boot-dependencies-4.2.0.pom");
        Files.writeString(pom, """
                <project>
                  <modelVersion>4.0.0</modelVersion>
                  <groupId>org.springframework.boot</groupId>
                  <artifactId>spring-boot-dependencies</artifactId>
                  <version>4.2.0</version>
                  <packaging>pom</packaging>
                  <properties>
                    <logback.version>1.5.21</logback.version>
                    <native-build-tools-plugin.version>1.1.18</native-build-tools-plugin.version>
                  </properties>
                </project>
                """);

        assertEquals("1.1.18", NativeBuildToolsVersion.fromBomPom(pom));
    }

    @Test
    void fromBomPom_noProperty_returnsNull(@TempDir Path tempDir) throws Exception {
        Path pom = tempDir.resolve("bom.pom");
        Files.writeString(pom, "<project><modelVersion>4.0.0</modelVersion><properties/></project>");

        assertNull(NativeBuildToolsVersion.fromBomPom(pom));
    }

}
