package dev.jeka.core.api.java;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarInputStream;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/*
 * The jar is written through a buffer: without it, each header field and each deflated chunk of each entry
 * is a write system call.
 */
class JkJarWriterBufferTest {

    private static final int ENTRY_COUNT = 300;

    @TempDir
    Path tempDir;

    @Test
    void write_manyEntries_reachesTheOutputInFewWrites_withSameContent() throws IOException {
        Random random = new Random(42);
        Map<String, byte[]> jarEntries = new TreeMap<>();
        for (int i = 0; i < ENTRY_COUNT; i++) {
            jarEntries.put("com/example/p" + (i % 10) + "/C" + i + ".class", randomBytes(random, 700));
        }
        jarEntries.put("big.bin", randomBytes(random, 300_000));   // larger than the buffers
        jarEntries.put("empty.txt", new byte[0]);
        jarEntries.put("META-INF/services/com.example.Plugin", "com.example.A\n".getBytes(StandardCharsets.UTF_8));
        Path sourceJar = jar(jarEntries);
        Path classDir = tempDir.resolve("classes");
        Map<String, byte[]> dirEntries = new TreeMap<>();
        for (int i = 0; i < 20; i++) {
            dirEntries.put("app/D" + i + ".class", randomBytes(random, 2000));
        }
        dirEntries.put("META-INF/services/com.example.Plugin", "com.example.B\n".getBytes(StandardCharsets.UTF_8));
        for (Map.Entry<String, byte[]> entry : dirEntries.entrySet()) {
            Path file = classDir.resolve(entry.getKey());
            Files.createDirectories(file.getParent());
            Files.write(file, entry.getValue());
        }
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        manifest.getMainAttributes().put(Attributes.Name.MAIN_CLASS, "app.D0");
        CountingOutputStream output = new CountingOutputStream();

        JkJarWriter writer = new JkJarWriter(output);
        writer.writeManifest(manifest);
        writer.writeEntries(classDir, path -> true);
        try (JarFile jarFile = new JarFile(sourceJar.toFile())) {
            writer.writeEntries(jarFile);
        }
        writer.writeEntry("extra.txt", new ByteArrayInputStream("extra".getBytes(StandardCharsets.UTF_8)));
        writer.close();

        // Same content as what was given
        Map<String, byte[]> expected = new TreeMap<>(jarEntries);
        expected.putAll(dirEntries);
        expected.put("extra.txt", "extra".getBytes(StandardCharsets.UTF_8));
        expected.put("META-INF/services/com.example.Plugin",
                "com.example.B\ncom.example.A\n".getBytes(StandardCharsets.UTF_8));
        assertTrue(output.closed, "The output is closed with the writer");
        byte[] jarBytes = output.bytes.toByteArray();
        Map<String, byte[]> actual = new TreeMap<>();
        try (JarInputStream jarInput = new JarInputStream(new ByteArrayInputStream(jarBytes))) {
            assertEquals("app.D0", jarInput.getManifest().getMainAttributes().getValue(Attributes.Name.MAIN_CLASS));
            for (JarEntry entry = jarInput.getNextJarEntry(); entry != null; entry = jarInput.getNextJarEntry()) {
                if (!entry.isDirectory()) {
                    actual.put(entry.getName(), jarInput.readAllBytes());
                }
            }
        }
        assertEquals(expected.keySet(), actual.keySet());
        for (Map.Entry<String, byte[]> entry : expected.entrySet()) {
            assertArrayEquals(entry.getValue(), actual.get(entry.getKey()), entry.getKey());
        }

        // Unbuffered, each entry takes several writes: more than 1000 here
        assertTrue(jarBytes.length > 500_000, "Jar size: " + jarBytes.length);
        assertTrue(output.writes < ENTRY_COUNT / 4,
                output.writes + " writes reached the output, for " + expected.size() + " entries and "
                        + jarBytes.length + " bytes");
    }

    private static byte[] randomBytes(Random random, int size) {
        byte[] result = new byte[size];
        random.nextBytes(result);
        return result;
    }

    private Path jar(Map<String, byte[]> entries) throws IOException {
        Path jar = tempDir.resolve("source.jar");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                out.putNextEntry(new JarEntry(entry.getKey()));
                out.write(entry.getValue());
                out.closeEntry();
            }
        }
        return jar;
    }

    private static class CountingOutputStream extends OutputStream {

        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        int writes;

        boolean closed;

        @Override
        public void write(int b) {
            writes++;
            bytes.write(b);
        }

        @Override
        public void write(byte[] b, int off, int len) {
            writes++;
            bytes.write(b, off, len);
        }

        @Override
        public void close() {
            closed = true;
        }
    }

}
