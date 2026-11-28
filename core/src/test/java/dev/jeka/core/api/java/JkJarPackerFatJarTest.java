/*
 * Copyright 2014-2024  the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *       https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 *  limitations under the License.
 */

package dev.jeka.core.api.java;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class JkJarPackerFatJarTest {

    private static final String SERVICE = "META-INF/services/com.example.Plugin";

    private static final String IMPORTS =
            "META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports";

    private static final String FACTORIES = "META-INF/spring.factories";

    private static final String HANDLERS = "META-INF/spring.handlers";

    @TempDir
    Path tempDir;

    @Test
    void makeFatJar_mergesServiceLikeFilesOfAllJars() throws IOException {
        Path jar1 = jar("lib1.jar",
                SERVICE, "# comment\ncom.example.A\n",
                IMPORTS, "com.example.AutoConfig1",   // no trailing newline
                FACTORIES, "k1=com.example.F1\nk2=com.example.G1\n",
                HANDLERS, "http\\://a=com.example.HandlerA",
                "META-INF/LICENSE", "license 1",
                "com/example/A.class", "a");
        Path dir = tempDir.resolve("classes");
        Files.createDirectories(dir.resolve("META-INF/services"));
        Files.write(dir.resolve(SERVICE), "com.example.B\ncom.example.A\n".getBytes(StandardCharsets.UTF_8));
        Path jar2 = jar("lib2.jar",
                IMPORTS, "com.example.AutoConfig2\n",
                FACTORIES, "k1=com.example.F2,\\\n  com.example.F1\n",
                HANDLERS, "http\\://b=com.example.HandlerB\n",
                "META-INF/LICENSE", "license 2");
        Path fatJar = tempDir.resolve("fat.jar");

        JkJarPacker.makeFatJar(Arrays.asList(jar1, dir, jar2), fatJar);

        try (JarFile jarFile = new JarFile(fatJar.toFile())) {
            assertEquals(Arrays.asList("com.example.A", "com.example.B"), lines(jarFile, SERVICE));
            assertEquals(Arrays.asList("com.example.AutoConfig1", "com.example.AutoConfig2"),
                    lines(jarFile, IMPORTS));
            Properties factories = new Properties();
            factories.load(new StringReader(content(jarFile, FACTORIES)));
            assertEquals("com.example.F1,com.example.F2", factories.getProperty("k1"));
            assertEquals("com.example.G1", factories.getProperty("k2"));
            Properties handlers = new Properties();
            handlers.load(new StringReader(content(jarFile, HANDLERS)));
            assertEquals("com.example.HandlerA", handlers.getProperty("http://a"));
            assertEquals("com.example.HandlerB", handlers.getProperty("http://b"));

            // Other duplicates: the first one wins, as before
            assertEquals("license 1", content(jarFile, "META-INF/LICENSE"));
            assertEquals("a", content(jarFile, "com/example/A.class"));
            assertEquals(1, jarFile.stream().filter(entry -> entry.getName().equals(SERVICE)).count());
            assertNotNull(jarFile.getEntry("META-INF/services/"));
        }
    }

    @Test
    void makeFatJar_keepsAServiceFileFoundOnceAsIs() throws IOException {
        String content = "# header\ncom.example.A\n";
        Path jar = jar("lib.jar", SERVICE, content);
        Path fatJar = tempDir.resolve("fat.jar");

        JkJarPacker.makeFatJar(Arrays.asList(jar), fatJar);

        try (JarFile jarFile = new JarFile(fatJar.toFile())) {
            assertEquals(content, content(jarFile, SERVICE));
        }
    }

    private Path jar(String name, String... namesAndContents) throws IOException {
        Path jar = tempDir.resolve(name);
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            for (int i = 0; i < namesAndContents.length; i += 2) {
                out.putNextEntry(new JarEntry(namesAndContents[i]));
                out.write(namesAndContents[i + 1].getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
            }
        }
        return jar;
    }

    private static String content(JarFile jarFile, String entryName) throws IOException {
        JarEntry entry = jarFile.getJarEntry(entryName);
        assertNotNull(entry, entryName + " not found");
        return new String(jarFile.getInputStream(entry).readAllBytes(), StandardCharsets.UTF_8);
    }

    private static List<String> lines(JarFile jarFile, String entryName) throws IOException {
        return content(jarFile, entryName).lines()
                .map(String::trim)
                .filter(line -> !line.isEmpty() && !line.startsWith("#"))
                .collect(Collectors.toList());
    }

}
