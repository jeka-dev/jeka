package dev.jeka.core.api.java;

import dev.jeka.core.internal.java.JarWriter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import java.util.zip.ZipEntry;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class JkJarWriterNestedArchiveTest {

    // A nested archive is copied uncompressed (stored), as expected by nested jar loaders
    @Test
    void writeEntries_fromJar_nestedArchiveIsStored(@TempDir Path tempDir) throws IOException {
        byte[] innerJar = jarBytes("inner.txt", "inner content");
        Path sourceJar = tempDir.resolve("source.jar");
        try (OutputStream out = Files.newOutputStream(sourceJar); JarOutputStream jar = new JarOutputStream(out)) {
            JarEntry nested = new JarEntry("lib/inner.jar");
            nested.setMethod(ZipEntry.DEFLATED);
            jar.putNextEntry(nested);
            jar.write(innerJar);
            jar.closeEntry();
            jar.putNextEntry(new JarEntry("plain.txt"));
            jar.write("plain".getBytes());
            jar.closeEntry();
        }
        Path result = tempDir.resolve("result.jar");
        JarWriter writer = JarWriter.of(result);
        try (JarFile jarFile = new JarFile(sourceJar.toFile())) {
            writer.writeEntries(jarFile);
        }
        writer.close();

        try (JarFile jarFile = new JarFile(result.toFile())) {
            JarEntry nested = jarFile.getJarEntry("lib/inner.jar");
            assertEquals(ZipEntry.STORED, nested.getMethod());
            assertArrayEquals(innerJar, jarFile.getInputStream(nested).readAllBytes());
            assertEquals("plain", new String(jarFile.getInputStream(jarFile.getJarEntry("plain.txt")).readAllBytes()));
        }
    }

    private static byte[] jarBytes(String entryName, String content) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (JarOutputStream jar = new JarOutputStream(baos)) {
            jar.putNextEntry(new JarEntry(entryName));
            jar.write(content.getBytes());
            jar.closeEntry();
        }
        return baos.toByteArray();
    }

}
