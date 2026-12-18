package dev.jeka.core.internal.tooling.eclipse;

import dev.jeka.core.api.project.JkIdeSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EclipseGeneratedSourcesTest {

    @TempDir
    Path baseDir;

    @Test
    void generate_includesTheGeneratedSourceDirs_asOptional() {
        // As the R classes of an Android project, not generated yet
        Path generated = baseDir.resolve("jeka-output/generated-sources/java/android-r");
        JkIdeSupport ideSupport = JkIdeSupport.of(baseDir).setGeneratedSourceDirs(List.of(generated, generated));
        String classpath = EclipseClasspathGenerator.of(ideSupport).generate();
        String entry = "<classpathentry kind=\"src\" path=\"jeka-output/generated-sources/java/android-r\">";
        assertTrue(classpath.contains(entry), classpath);
        assertTrue(classpath.contains("<attribute name=\"optional\" value=\"true\"/>"), classpath);
        assertEquals(1, classpath.split("android-r", -1).length - 1, classpath);
    }

}
