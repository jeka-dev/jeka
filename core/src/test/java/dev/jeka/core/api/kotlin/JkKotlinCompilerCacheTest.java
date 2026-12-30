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
 * limitations under the License.
 */

package dev.jeka.core.api.kotlin;

import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.file.JkPathTreeSet;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** When the compiler runs, with a script standing for it: it writes a class with the number of its runs. */
@DisabledOnOs(OS.WINDOWS)
class JkKotlinCompilerCacheTest {

    @TempDir
    Path dir;

    private Path source;

    private Path jar;

    private JkKotlinCompiler compiler;

    @BeforeEach
    void setUp() throws IOException {
        source = Files.writeString(Files.createDirectories(dir.resolve("src")).resolve("A.kt"), "class A");
        jar = Files.writeString(dir.resolve("lib.jar"), "jar");
        Path kotlinc = Files.writeString(dir.resolve("kotlinc"), """
                #!/bin/sh
                if [ "$1" = "-version" ]; then echo "info: kotlinc-jvm 2.5.0 (JRE 21)"; exit 0; fi
                echo run >> %1$s/runs.txt
                while [ "$1" != "-d" ]; do shift; done
                if grep -q error %1$s/src/A.kt; then exit 1; fi
                wc -l < %1$s/runs.txt | tr -d ' ' > "$2/A.class"
                """.formatted(dir));
        assertTrue(kotlinc.toFile().setExecutable(true));
        compiler = JkKotlinCompiler.ofCommand(kotlinc.toString()).setLogOutput(false).setLogCommand(false);
    }

    @Test
    void unchanged_takesTheClassesFromTheCache() throws IOException {
        assertEquals("1", compile());
        assertEquals("1", compile());
        assertEquals(1, runs());
    }

    @Test
    void anyInputChanged_compiles() throws IOException {
        compile();
        Files.writeString(source, "class A { }");
        assertEquals("2", compile());

        Files.writeString(jar, "another jar");
        assertEquals("3", compile());

        compiler.addOption("-Werror");
        assertEquals("4", compile());

        Files.writeString(source.resolveSibling("B.kt"), "class B");
        assertEquals("5", compile());
        Files.delete(source.resolveSibling("B.kt"));
        assertEquals("6", compile());
        assertEquals("6", compile());
    }

    @Test
    void failure_isNotKept() throws IOException {
        compile();
        Files.writeString(source, "error");
        assertThrows(IllegalStateException.class, this::compile);
        assertThrows(IllegalStateException.class, this::compile);
        assertEquals(3, runs());
        Files.writeString(source, "class A");
        assertEquals("4", compile());
    }

    @Test
    void cacheModified_compiles() throws IOException {
        compile();
        Files.writeString(dir.resolve("cache/classes/A.class"), "broken");
        assertEquals("2", compile());
    }

    @Test
    void withoutCacheDir_alwaysCompiles() {
        compiler.compile(spec());
        compiler.compile(spec());
        assertEquals(2, runs());
    }

    private int runs() {
        try {
            return Files.readAllLines(dir.resolve("runs.txt")).size();
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private JkKotlinJvmCompileSpec spec() {
        return JkKotlinJvmCompileSpec.of()
                .setSources(JkPathTreeSet.ofRoots(dir.resolve("src")))
                .setClasspath(List.of(jar))
                .setOutputDir(dir.resolve("classes"));
    }

    // As a build does: in an output directory emptied before
    private String compile() throws IOException {
        JkPathTree.of(dir.resolve("classes")).createIfNotExists().deleteContent();
        assertTrue(compiler.compile(spec().setCacheDir(dir.resolve("cache"))));
        return Files.readString(dir.resolve("classes/A.class")).trim();
    }
}
