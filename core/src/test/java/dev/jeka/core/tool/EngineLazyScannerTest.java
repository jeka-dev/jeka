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

import dev.jeka.core.api.depmanagement.JkDependencySet;
import dev.jeka.core.api.depmanagement.JkRepoSet;
import dev.jeka.core.api.system.JkLocator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.ToolProvider;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/*
 * Loading ClassGraph (resolving its jar, creating its class loader) costs startup time: KBean discovery must not
 * do it. jeka-src classes are found by reading their class file headers.
 */
class EngineLazyScannerTest {

    private static final String CACHE_CLASS = "dev.jeka.core.api.java.JkInternalClasspathScanner$Cache";

    @TempDir
    Path baseDir;

    private Object initialScanner;

    @BeforeEach
    void resetScanner() throws Exception {
        initialScanner = cachedScannerField().get(null);
        cachedScannerField().set(null, null);
    }

    @AfterEach
    void restoreScanner() throws Exception {
        cachedScannerField().set(null, initialScanner);
    }

    @Test
    void resolveKBeans_noJekaSrc_classpathScannerNotLoaded() throws Exception {
        KBeanResolution resolution = Engine.of(true, baseDir, JkRepoSet.ofLocal(), JkDependencySet.of())
                .resolveKBeans();

        assertTrue(resolution.allKbeanClassNames.contains(
                "dev.jeka.core.tool.builtins.project.ProjectKBean"), resolution.allKbeanClassNames.toString());
        assertNull(cachedScannerField().get(null), "ClassGraph scanner loaded without jeka-src");
    }

    @Test
    void resolveKBeans_withJekaSrc_classpathScannerNotLoaded() throws Exception {
        Path source = baseDir.resolve("jeka-src/Hello.java");
        Files.createDirectories(source.getParent());
        writeKBean(source);

        KBeanResolution resolution = Engine.of(true, baseDir, JkRepoSet.ofLocal(), JkDependencySet.of())
                .resolveKBeans();

        assertTrue(resolution.allKbeanClassNames.contains("Hello"), resolution.allKbeanClassNames.toString());
        assertNull(cachedScannerField().get(null), "ClassGraph scanner loaded to find jeka-src KBeans");
    }

    // The superclass, in a jar of the classpath, is not in jeka-src: the ClassGraph scan of jeka-src missed it
    @Test
    void resolveKBeans_jekaSrcKBeanExtendingAKBeanOfAJar_found() throws Exception {
        Path pluginSource = baseDir.resolve("plugin-src/org/plugin/PluginKBean.java");
        Files.createDirectories(pluginSource.getParent());
        Files.writeString(pluginSource,
                "package org.plugin; public class PluginKBean extends dev.jeka.core.tool.KBean {}\n");
        Path pluginClasses = Files.createDirectories(baseDir.resolve("plugin-classes"));
        String coreClasspath = JkLocator.getJekaJarPath().toString();
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null,
                "-d", pluginClasses.toString(), "-cp", coreClasspath, pluginSource.toString()));
        Path pluginJar = baseDir.resolve("plugin.jar");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(pluginJar))) {
            out.putNextEntry(new JarEntry("org/plugin/PluginKBean.class"));
            out.write(Files.readAllBytes(pluginClasses.resolve("org/plugin/PluginKBean.class")));
            out.closeEntry();
        }
        Path source = baseDir.resolve("jeka-src/MyKBean.java");
        Files.createDirectories(source.getParent());
        Files.writeString(source, "public class MyKBean extends org.plugin.PluginKBean {}\n");

        KBeanResolution resolution = Engine.of(true, baseDir, JkRepoSet.ofLocal(),
                        JkDependencySet.of().andFiles(List.of(pluginJar)))
                .resolveKBeans();

        assertTrue(resolution.allKbeanClassNames.contains("MyKBean"), resolution.allKbeanClassNames.toString());
        assertFalse(resolution.allKbeanClassNames.contains("org.plugin.PluginKBean"),
                "Not declared in META-INF/jeka-kbeans: " + resolution.allKbeanClassNames);
    }

    // With -sk (IDE, JkInit), jeka-src is compiled by the IDE in its class dirs, which are scanned
    @Test
    void resolveKBeans_skipCompile_kbeanOfIdeClassDirFound() throws Exception {
        Path source = baseDir.resolve("jeka-src/IdeKBean.java");
        Files.createDirectories(source.getParent());
        Files.writeString(source, "public class IdeKBean extends dev.jeka.core.tool.KBean {}\n");
        Path ideClasses = Files.createDirectories(baseDir.resolve("ide-out"));
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null,
                "-d", ideClasses.toString(), "-cp", JkLocator.getJekaJarPath().toString(), source.toString()));
        BehaviorSettings initialSettings = BehaviorSettings.INSTANCE;
        BehaviorSettings.INSTANCE = new BehaviorSettings(null, false, false, false, true, null, false, false);
        try {
            KBeanResolution resolution = Engine.of(true, baseDir, JkRepoSet.ofLocal(),
                            JkDependencySet.of().andFiles(List.of(ideClasses)))
                    .resolveKBeans();

            assertTrue(resolution.allKbeanClassNames.contains("IdeKBean"), resolution.allKbeanClassNames.toString());
            assertNull(cachedScannerField().get(null), "ClassGraph scanner loaded to scan the IDE class dirs");
        } finally {
            BehaviorSettings.INSTANCE = initialSettings;
        }
    }

    private static void writeKBean(Path source) throws IOException {
        Files.writeString(source, "public class Hello extends dev.jeka.core.tool.KBean {}\n");
    }

    private static Field cachedScannerField() throws Exception {
        Field field = Class.forName(CACHE_CLASS).getDeclaredField("CACHED_INSTANCE");
        field.setAccessible(true);
        return field;
    }

}
