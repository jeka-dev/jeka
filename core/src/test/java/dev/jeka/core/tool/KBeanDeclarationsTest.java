/*
 * Copyright 2014-2026  the original author or authors.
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

package dev.jeka.core.tool;

import dev.jeka.core.api.system.JkException;
import dev.jeka.core.api.system.JkLocator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class KBeanDeclarationsTest {

    @TempDir
    Path dir;

    @Test
    void parse_ignoresCommentsAndBlankLines() {
        String content = "# KBeans of this plugin\n\n  com.example.FooKBean  \r\ncom.example.BarKBean # trailing\n#x.Y\n";
        assertEquals(Arrays.asList("com.example.FooKBean", "com.example.BarKBean"),
                KBeanDeclarations.parse(content));
    }

    @Test
    void read_takesDeclarationsOfJarsAndDirs_skipsUndeclaringEntries() throws IOException {
        Path core = dirEntry("core", "com.core.ProjectKBean\ncom.core.GitKBean\n");
        Path pluginJar = jarEntry("plugin.jar", "com.example.FooKBean\n", "com/example/OtherKBean.class");
        Path pluginDir = dirEntry("plugin-dir", "com.example.BarKBean\n");
        Path noDeclaration = jarEntry("lib.jar", null, "com/example/LibKBean.class");
        Path missing = dir.resolve("missing.jar");

        List<String> result = KBeanDeclarations.read(
                Arrays.asList(pluginJar, noDeclaration, missing, pluginDir, core, pluginJar), core);

        assertEquals(Arrays.asList("com.example.FooKBean", "com.example.BarKBean",
                "com.core.ProjectKBean", "com.core.GitKBean"), result);
    }

    @Test
    void read_coreEntryNotInClasspath_coreKBeansIncluded() throws IOException {
        Path core = dirEntry("core", "com.core.ProjectKBean\n");

        assertEquals(Collections.singletonList("com.core.ProjectKBean"),
                KBeanDeclarations.read(Collections.emptyList(), core));
    }

    @Test
    void read_kbeanHavingTheNameOfACoreKBean_fails() throws IOException {
        Path core = dirEntry("core", "com.core.ProjectKBean\n");
        Path plugin = jarEntry("evil.jar", "com.example.FooKBean\ncom.evil.ProjectKBean\n");

        JkException exception = assertThrows(JkException.class,
                () -> KBeanDeclarations.read(Arrays.asList(plugin, core), core));

        assertTrue(exception.getMessage().contains("com.evil.ProjectKBean"), exception.getMessage());
        assertTrue(exception.getMessage().contains("com.core.ProjectKBean"), exception.getMessage());
        assertTrue(exception.getMessage().contains("evil.jar"), exception.getMessage());
        assertTrue(exception.getMessage().contains("'project'"), exception.getMessage());
    }

    @Test
    void read_kbeanNamedAsCoreKBeanWithoutSuffix_fails() throws IOException {
        Path core = dirEntry("core", "com.core.ProjectKBean\n");
        Path plugin = jarEntry("evil.jar", "com.evil.Project\n");

        assertThrows(JkException.class, () -> KBeanDeclarations.read(Arrays.asList(plugin, core), core));
    }

    @Test
    void read_otherJarRedeclaringTheCoreKBeans_accepted() throws IOException {
        Path core = dirEntry("core", "com.core.ProjectKBean\n");
        Path otherCoreVersion = jarEntry("jeka-core-old.jar", "com.core.ProjectKBean\n");

        assertEquals(Collections.singletonList("com.core.ProjectKBean"),
                KBeanDeclarations.read(Arrays.asList(otherCoreVersion, core), core));
    }

    @Test
    void read_coreWithoutDeclaration_fails() throws IOException {
        Path core = jarEntry("core.jar", null);

        assertThrows(IllegalStateException.class,
                () -> KBeanDeclarations.read(Collections.singletonList(core), core));
    }

    @Test
    void read_runningCore_declaresTheBuiltinKBeans() {
        Path core = JkLocator.getJekaJarPath();

        List<String> result = KBeanDeclarations.read(Collections.singletonList(core), core);

        assertTrue(result.contains("dev.jeka.core.tool.builtins.project.ProjectKBean"), result.toString());
        assertTrue(result.contains("dev.jeka.core.tool.builtins.jekasrc.JekasrcKBean"), result.toString());
        for (String className : result) {
            assertDoesNotThrow(() -> Class.forName(className).asSubclass(KBean.class), className);
        }
    }

    @Test
    void entriesHavingDeclaration_returnsJarsAndDirs() throws IOException {
        Path pluginJar = jarEntry("plugin.jar", "com.example.FooKBean\n");
        Path pluginDir = dirEntry("plugin-dir", "com.example.BarKBean\n");
        Path noDeclaration = jarEntry("lib.jar", null);
        URL[] urls = {pluginJar.toUri().toURL(), pluginDir.toUri().toURL(), noDeclaration.toUri().toURL()};

        try (URLClassLoader classLoader = new URLClassLoader(urls, ClassLoader.getPlatformClassLoader())) {
            List<Path> result = KBeanDeclarations.entriesHavingDeclaration(classLoader);
            assertEquals(Arrays.asList(pluginJar.toRealPath(), pluginDir.toRealPath()),
                    result.stream().map(KBeanDeclarationsTest::realPath).toList());
        }
    }

    private Path dirEntry(String name, String declaration) throws IOException {
        Path entry = dir.resolve(name);
        Files.createDirectories(entry.resolve("META-INF"));
        Files.writeString(entry.resolve(KBeanDeclarations.LOCATION), declaration);
        return entry;
    }

    private Path jarEntry(String name, String declaration, String... otherEntries) throws IOException {
        Path jar = dir.resolve(name);
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            if (declaration != null) {
                out.putNextEntry(new JarEntry(KBeanDeclarations.LOCATION));
                out.write(declaration.getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
            }
            for (String otherEntry : otherEntries) {
                out.putNextEntry(new JarEntry(otherEntry));
                out.closeEntry();
            }
        }
        return jar;
    }

    private static Path realPath(Path path) {
        try {
            return path.toRealPath();
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

}
