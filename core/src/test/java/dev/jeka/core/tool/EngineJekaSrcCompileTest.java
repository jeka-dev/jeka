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

package dev.jeka.core.tool;

import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.api.depmanagement.JkDependencySet;
import dev.jeka.core.api.depmanagement.JkRepoSet;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.tools.ToolProvider;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Compilation of jeka-src into .jeka-work/jeka-src-classes.
 */
class EngineJekaSrcCompileTest {

    @TempDir
    Path baseDir;

    private BehaviorSettings initialSettings;

    @BeforeEach
    void setUp() {
        initialSettings = BehaviorSettings.INSTANCE;
        BehaviorSettings.INSTANCE = BehaviorSettings.ofDefault();
    }

    @AfterEach
    void tearDown() {
        BehaviorSettings.INSTANCE = initialSettings;
    }

    @Test
    void compile_renamedSource_oldClassRemoved() throws IOException {
        Path dir = baseDir.toRealPath();
        Path classDir = dir.resolve(JkLocator.JEKA_SRC_CLASSES_DIR);
        write(dir.resolve("jeka-src/_dev/test/OldTest.java"), "package _dev.test; class OldTest {}");
        write(dir.resolve("jeka-src/res-old.txt"), "old");
        newEngine(dir).resolveClassPaths();
        assertTrue(Files.exists(classDir.resolve("_dev/test/OldTest.class")));
        assertTrue(Files.exists(classDir.resolve("res-old.txt")));

        // Rename the class and the resource
        Files.delete(dir.resolve("jeka-src/_dev/test/OldTest.java"));
        Files.delete(dir.resolve("jeka-src/res-old.txt"));
        write(dir.resolve("jeka-src/_dev/test/NewTest.java"), "package _dev.test; class NewTest {}");
        write(dir.resolve("jeka-src/res-new.txt"), "new");
        newEngine(dir).resolveClassPaths();

        assertTrue(Files.exists(classDir.resolve("_dev/test/NewTest.class")));
        assertTrue(Files.exists(classDir.resolve("res-new.txt")));
        assertFalse(Files.exists(classDir.resolve("_dev/test/OldTest.class")),
                "Class of the deleted source is still in " + classDir);
        assertFalse(Files.exists(classDir.resolve("res-old.txt")),
                "Deleted resource is still in " + classDir);
    }

    // A classpath file deleted by hand makes jeka-src recompile and writes it again, instead of failing every run
    @Test
    void compile_missingClasspathFile_recreated() throws IOException {
        Path dir = baseDir.toRealPath();
        write(dir.resolve("jeka.properties"), "");
        write(dir.resolve("jeka-src/_dev/test/SomeTest.java"), "package _dev.test; class SomeTest {}");
        newEngine(dir).resolveClassPaths();
        Path classpathFile = dir.resolve(JkLocator.JEKA_WORK_PATH).resolve("jeka-src-classpath.txt");
        assertTrue(Files.exists(classpathFile));

        Files.delete(classpathFile);
        assertDoesNotThrow(() -> newEngine(dir).resolveClassPaths());
        assertTrue(Files.exists(classpathFile), "Not written again: " + classpathFile);
    }

    // Spring finds the name of '@PathVariable long id' this way
    @Test
    void compile_parameterNamesKept() throws Exception {
        Path dir = baseDir.toRealPath();
        write(dir.resolve("jeka.properties"), "");
        write(dir.resolve("jeka-src/app/Controller.java"),
                "package app; public class Controller { public void get(long id) {} }");
        newEngine(dir).resolveClassPaths();
        assertEquals("id", parameterName(dir));

        // Classes compiled by a former version of JeKa, without the option, are compiled again
        Path source = dir.resolve("jeka-src/app/Controller.java");
        Path classDir = dir.resolve(JkLocator.JEKA_SRC_CLASSES_DIR);
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, "-d", classDir.toString(),
                source.toString()));
        assertEquals("arg0", parameterName(dir));
        Path hashFile = dir.resolve(JkLocator.JEKA_WORK_PATH).resolve("jeka-src-hash.txt");
        String hash = Files.readString(hashFile);
        Files.writeString(hashFile, hash.substring(0, hash.lastIndexOf(':')));
        newEngine(dir).resolveClassPaths();
        assertEquals("id", parameterName(dir));
    }

    private static String parameterName(Path dir) throws Exception {
        URL[] urls = {dir.resolve(JkLocator.JEKA_SRC_CLASSES_DIR).toUri().toURL()};
        try (URLClassLoader loader = new URLClassLoader(urls, null)) {
            return loader.loadClass("app.Controller").getMethod("get", long.class).getParameters()[0].getName();
        }
    }

    // A new engine for each run: Engine.of returns the same one for a base dir, within a JVM
    private static Engine newEngine(Path dir) {
        try {
            Constructor<Engine> constructor = Engine.class.getDeclaredConstructor(
                    boolean.class, Path.class, JkRepoSet.class, JkDependencySet.class);
            constructor.setAccessible(true);
            return constructor.newInstance(true, dir, JkRepoSet.ofLocal(), JkDependencySet.of());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void write(Path file, String content) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }
}
