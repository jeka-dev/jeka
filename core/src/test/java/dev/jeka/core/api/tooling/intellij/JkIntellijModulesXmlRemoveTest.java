package dev.jeka.core.api.tooling.intellij;

import dev.jeka.core.internal.tooling.intellij.IntellijModulesXml;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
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

    @Test
    void addImlIfNeeded_subModule_writesSlashesOnceOnEveryOs(@TempDir Path tempDir) throws Exception {
        Path baseDir = tempDir.toRealPath();
        IntellijModulesXml modulesXml = IntellijModulesXml.of(baseDir).createIfAbsentOrInvalid();

        modulesXml.addImlIfNeeded(baseDir.resolve("sub").resolve(".idea").resolve("sub.iml"));
        modulesXml.addImlIfNeeded(baseDir.resolve("sub").resolve(".idea").resolve("sub.iml"));

        String content = Files.readString(baseDir.resolve(".idea/modules.xml"));
        String entry = "fileurl=\"file://$PROJECT_DIR$/sub/.idea/sub.iml\"";
        assertTrue(content.contains(entry), content);
        assertEquals(content.indexOf("<module "), content.lastIndexOf("<module "), content);
    }

    @Test
    void addImlIfNeeded_entryWithBackslashes_isReplaced(@TempDir Path tempDir) throws Exception {
        Path baseDir = tempDir.toRealPath();
        Path modulesXmlFile = Files.createDirectories(baseDir.resolve(".idea")).resolve("modules.xml");
        String bad = "<module fileurl=\"file://$PROJECT_DIR$/sub\\.idea\\sub.iml\" filepath=\"$PROJECT_DIR$/sub\\.idea\\sub.iml\"/>";
        Files.writeString(modulesXmlFile, "<project version=\"4\"><component name=\"ProjectModuleManager\"><modules>"
                + bad + "</modules></component></project>");
        IntellijModulesXml modulesXml = IntellijModulesXml.of(baseDir);
        assertEquals("sub", modulesXml.findModuleName(baseDir.resolve("sub")));

        modulesXml.addImlIfNeeded(baseDir.resolve("sub/.idea/sub.iml"));

        String content = Files.readString(modulesXmlFile);
        assertFalse(content.contains("\\"), content);
        assertTrue(content.contains("filepath=\"$PROJECT_DIR$/sub/.idea/sub.iml\""), content);
    }

}
