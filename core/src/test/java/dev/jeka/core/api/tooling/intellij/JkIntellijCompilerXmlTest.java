package dev.jeka.core.api.tooling.intellij;

import dev.jeka.core.internal.tooling.intellij.IntellijCompilerXml;
import dev.jeka.core.api.system.JkLocator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

class JkIntellijCompilerXmlTest {

    // With var paths, processors in the JeKa cache are referenced through a variable
    @Test
    void processorPath_inCache_usesVariable(@TempDir Path tempDir) throws Exception {
        Files.createDirectories(tempDir.resolve(".idea"));
        Path processor = JkLocator.getJekaRepositoryCacheDir().resolve("org/example/proc.jar");
        IntellijCompilerXml compilerXml = IntellijCompilerXml.ofProjectDir(tempDir)
                .setProcessorPath(List.of(processor))
                .handleProcessors(true)
                .setUseVarPath(true);
        compilerXml.updateFile();
        String content = Files.readString(compilerXml.getFilePath());
        assertTrue(content.contains("$JEKA_CACHE_DIR$/maven-repo"), content);
    }

}
