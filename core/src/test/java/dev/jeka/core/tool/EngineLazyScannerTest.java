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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/*
 * Loading ClassGraph (resolving its jar, creating its class loader) costs startup time: KBean discovery must not
 * do it when there is nothing to scan.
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
        assertNull(cachedScannerField().get(null), "ClassGraph scanner loaded while there was nothing to scan");
    }

    @Test
    void resolveKBeans_withJekaSrc_classpathScannerLoaded() throws Exception {
        Path source = baseDir.resolve("jeka-src/Hello.java");
        Files.createDirectories(source.getParent());
        writeKBean(source);

        KBeanResolution resolution = Engine.of(true, baseDir, JkRepoSet.ofLocal(), JkDependencySet.of())
                .resolveKBeans();

        assertTrue(resolution.allKbeanClassNames.contains("Hello"), resolution.allKbeanClassNames.toString());
        assertNotNull(cachedScannerField().get(null));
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
