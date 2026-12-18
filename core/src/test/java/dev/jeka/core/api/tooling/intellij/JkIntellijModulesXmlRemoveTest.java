package dev.jeka.core.api.tooling.intellij;

import dev.jeka.core.internal.tooling.intellij.IntellijModulesXml;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JkIntellijModulesXmlRemoveTest {

    @Test
    void removeIfNeeded_addedIml_isRemoved(@TempDir Path tempDir) throws Exception {
        Path baseDir = tempDir.toRealPath();
        Path iml = baseDir.resolve("my-module.iml");
        IntellijModulesXml modulesXml = IntellijModulesXml.of(baseDir).createIfAbsentOrInvalid();
        modulesXml.addImlIfNeeded(iml);
        Path modulesXmlFile = baseDir.resolve(".idea/modules.xml");
        assertTrue(Files.readString(modulesXmlFile).contains("my-module.iml"));

        modulesXml.removeIfNeeded(iml);
        assertFalse(Files.readString(modulesXmlFile).contains("my-module.iml"));
    }

}
