package dev.jeka.plugins.osgi;

import dev.jeka.core.api.depmanagement.JkModuleId;
import dev.jeka.core.api.project.JkProject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.jar.Attributes;
import java.util.jar.JarFile;

import static org.junit.jupiter.api.Assertions.*;

class JkOsgiTest {

    @TempDir
    Path baseDir;

    @Test
    void defaultSymbolicName_isGroupDotName() {
        assertEquals("com.acme.lib", JkOsgi.defaultSymbolicName(JkModuleId.of("com.acme:lib")));
    }

    @Test
    void configure_projectPacked_jarHasOsgiHeaders() throws Exception {
        writeSources();
        JkProject project = project("!com.acme.internal.*,com.acme.*");
        project.pack.setMainClass("com.acme.api.Api");
        project.pack.run();

        Attributes attributes = mainAttributes(jar(project));
        assertEquals("com.acme.lib", attributes.getValue("Bundle-SymbolicName"));
        assertEquals("1.2.0.SNAPSHOT", attributes.getValue("Bundle-Version"));
        String exportPackage = attributes.getValue("Export-Package");
        assertTrue(exportPackage.contains("com.acme.api"), exportPackage);
        assertFalse(exportPackage.contains("com.acme.internal"), exportPackage);
        assertEquals("com.acme.api.Api", attributes.getValue("Main-Class"), "JeKa headers are kept");
        assertNull(attributes.getValue("Bnd-LastModified"), "No extra header by default");
    }

    @Test
    void configure_unchangedInputs_jarNotProcessedAgain() throws Exception {
        writeSources();
        JkProject project = project("com.acme.*");
        project.pack.run();
        FileTime jarTime = Files.getLastModifiedTime(jar(project));

        project("com.acme.*").pack.run();
        assertEquals(jarTime, Files.getLastModifiedTime(jar(project)));

        JkProject changed = project("com.acme.api");
        changed.pack.run();
        assertEquals("com.acme.api", mainAttributes(jar(changed)).getValue("Export-Package"));
    }

    private JkProject project(String exportPackage) {
        JkProject project = JkProject.of().setBaseDir(baseDir)
                .setModuleId("com.acme:lib")
                .setVersion("1.2.0-SNAPSHOT");
        JkOsgi.of(project.dependencyResolver)
                .setInstruction("Export-Package", exportPackage)
                .configure(project);
        return project;
    }

    private static Path jar(JkProject project) {
        return project.artifactLocator.getMainArtifactPath();
    }

    private static Attributes mainAttributes(Path jar) throws IOException {
        try (JarFile jarFile = new JarFile(jar.toFile())) {
            return jarFile.getManifest().getMainAttributes();
        }
    }

    private void writeSources() throws IOException {
        write("src/main/java/com/acme/api/Api.java",
                "package com.acme.api; public class Api { public static void main(String[] args) { "
                        + "com.acme.internal.Impl.run(); } }");
        write("src/main/java/com/acme/internal/Impl.java",
                "package com.acme.internal; public class Impl { public static void run() { } }");
    }

    private void write(String relPath, String content) throws IOException {
        Path file = baseDir.resolve(relPath);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }

}
