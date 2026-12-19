package dev.jeka.core.api.java;

import dev.jeka.core.internal.java.JarShader;
import dev.jeka.core.api.depmanagement.JkDependencySet;
import dev.jeka.core.api.depmanagement.JkRepo;
import dev.jeka.core.api.depmanagement.resolution.JkDependencyResolver;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/*
 * Shades a jar with the shader loaded as in production: ASM downloaded from Maven Central, in a dedicated class loader.
 * The test classpath holds the core classes and the jars of 'libs/compile-only', as when JeKa runs from 'bootstrap.sh':
 * ASM is there as well.
 */
class JkInternalJarShaderIT {

    // Multi-release jar having an OSGi manifest and 'META-INF/versions/9/module-info.class'
    private static final String JACKSON_CORE = "com.fasterxml.jackson.core:jackson-core:2.18.2";

    @TempDir
    Path dir;

    @Test
    void shade_withMultiReleaseOsgiDependency_relocatesAndKeepsAppManifest() throws Exception {
        Path mainJar = appJar();
        Path jacksonJar = JkDependencyResolver.of(JkRepo.ofMavenCentral().toSet())
                .resolveFiles("test", JkDependencySet.of().and(JACKSON_CORE)).get(0);
        Path outputJar = dir.resolve("shaded.jar");

        JarShader.of(JkRepo.ofMavenCentral().toSet())
                .shade(mainJar, Collections.singleton(jacksonJar), outputJar);

        try (JarFile jarFile = new JarFile(outputJar.toFile())) {
            List<String> entries = jarFile.stream().map(JarEntry::getName).collect(Collectors.toList());
            assertTrue(entries.contains("app/Main.class"), "Application class is missing");
            assertTrue(entries.contains("app/_shaded/com/fasterxml/jackson/core/JsonFactory.class"),
                    "Dependency is not relocated");
            assertFalse(entries.contains("com/fasterxml/jackson/core/JsonFactory.class"), "Dependency is not relocated");

            // Multi-release entries
            List<String> unrelocated = entries.stream()
                    .filter(entry -> entry.matches("META-INF/versions/\\d+/com/.*"))
                    .collect(Collectors.toList());
            assertEquals(List.of(), unrelocated, "Multi-release entries are not relocated");
            assertTrue(entries.stream().anyMatch(entry ->
                            entry.matches("META-INF/versions/\\d+/app/_shaded/com/fasterxml/jackson/.*\\.class")),
                    "Multi-release classes are missing");
            assertFalse(entries.stream().anyMatch(entry -> entry.endsWith("module-info.class")),
                    "module-info.class is not filtered out");

            // Manifest
            Attributes attributes = jarFile.getManifest().getMainAttributes();
            assertEquals("app.Main", attributes.getValue("Main-Class"));
            assertNull(attributes.getValue("Bundle-SymbolicName"), "Manifest has the OSGi headers of a dependency");
            assertNull(attributes.getValue("Export-Package"), "Manifest has the OSGi headers of a dependency");
        }
    }

    private Path appJar() throws IOException {
        Path source = dir.resolve("src/app/Main.java");
        Files.createDirectories(source.getParent());
        Files.writeString(source, """
                package app;
                public class Main {
                    public static void main(String[] args) {
                    }
                }
                """);
        Path classDir = dir.resolve("classes");
        Files.createDirectories(classDir);
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertEquals(0, compiler.run(null, null, null, "-d", classDir.toString(), source.toString()));

        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        manifest.getMainAttributes().put(Attributes.Name.MAIN_CLASS, "app.Main");
        Path jar = dir.resolve("app.jar");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar), manifest)) {
            out.putNextEntry(new JarEntry("app/Main.class"));
            out.write(Files.readAllBytes(classDir.resolve("app/Main.class")));
            out.closeEntry();
        }
        return jar;
    }

}
