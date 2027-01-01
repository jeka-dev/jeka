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


import dev.jeka.core.api.file.JkPathSequence;
import dev.jeka.core.api.file.JkPathTreeSet;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.ToolProvider;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The compiler in the JVM of JeKa, with a class standing for it: it writes the number of its runs since it was loaded. */
class JkKotlinCompilerInProcessTest {

    @TempDir
    Path dir;

    private Path source;

    private JkKotlinCompiler compiler;

    @BeforeEach
    void setUp() throws IOException {
        source = Files.writeString(Files.createDirectories(dir.resolve("src")).resolve("A.kt"), "class A");
        Path java = Files.writeString(dir.resolve("K2JVMCompiler.java"), """
                package org.jetbrains.kotlin.cli.jvm;
                import java.nio.file.*;
                import java.util.*;
                public class K2JVMCompiler {
                    static int runs;
                    public enum ExitCode {
                        OK(0), COMPILATION_ERROR(1), INTERNAL_ERROR(2);
                        private final int code;
                        ExitCode(int code) { this.code = code; }
                        public int getCode() { return code; }
                    }
                    public ExitCode exec(java.io.PrintStream err, String... args) throws Exception {
                        if (Thread.currentThread().getContextClassLoader() != getClass().getClassLoader()) return ExitCode.INTERNAL_ERROR;
                        List<String> all = Arrays.asList(args);
                        String source = Files.readString(Paths.get(all.get(all.size() - 1)));
                        if (source.equals("crash")) throw new IllegalStateException("crashed");
                        if (source.equals("internal")) return ExitCode.INTERNAL_ERROR;
                        if (source.equals("error")) { err.println("A.kt:1:1: error"); return ExitCode.COMPILATION_ERROR; }
                        Path out = Files.createDirectories(Paths.get(all.get(all.indexOf("-d") + 1)));
                        Files.writeString(out.resolve("A.class"), "" + ++runs);
                        return ExitCode.OK;
                    }
                }
                """);
        Path classes = Files.createDirectories(dir.resolve("compiler"));
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, "-d", classes.toString(), java.toString()));
        compiler = newCompiler();
    }


    @Test
    void severalCompilations_loadTheCompilerOnce() throws IOException {
        ClassLoader before = Thread.currentThread().getContextClassLoader();
        assertEquals("1", compile(compiler));
        assertEquals("2", compile(newCompiler()));
        assertSame(before, Thread.currentThread().getContextClassLoader());
    }

    @Test
    void error_fails() throws IOException {
        Files.writeString(source, "error");
        assertThrows(IllegalStateException.class, () -> compile(compiler));
        assertFalse(compiler.setFailOnError(false).compile(spec()));
    }

    @Test
    void crash_tellsTheCause() throws IOException {
        Files.writeString(source, "crash");
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> compile(compiler));
        assertEquals("crashed", e.getCause().getMessage());
    }

    @Test
    void internalError_fails() throws IOException {
        Files.writeString(source, "internal");
        assertThrows(IllegalStateException.class, () -> compile(compiler));
    }

    @Test
    void jarsWithoutCompiler_tellsTheVersion() throws IOException {
        Path empty = Files.createDirectories(dir.resolve("empty"));
        JkKotlinCompiler broken = JkKotlinCompiler.ofJars(JkPathSequence.of(empty), "2.5.0").setLogCommand(false);
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> compile(broken));
        assertEquals("Cannot run the Kotlin compiler 2.5.0", e.getMessage());
    }

    @Test
    void codeCacheOfJvmLimitedToC1_isNotEnough() {
        assertFalse(JkKotlinCompiler.isEnoughCodeCache(48L * 1024 * 1024));
        assertTrue(JkKotlinCompiler.isEnoughCodeCache(240L * 1024 * 1024));
        assertTrue(JkKotlinCompiler.isEnoughCodeCache(JkKotlinCompiler.jvmOption("OptionOfAnotherJvm")));
    }

    // The class standing for the compiler has no main method
    @Test
    void turnedOff_runsAnotherJvm() {
        System.setProperty("jeka.kotlin.compiler.inProcess", "false");
        try {
            assertThrows(IllegalStateException.class, () -> compile(compiler));
        } finally {
            System.clearProperty("jeka.kotlin.compiler.inProcess");
        }
    }

    private JkKotlinCompiler newCompiler() {
        return JkKotlinCompiler.ofJars(JkPathSequence.of(dir.resolve("compiler")), "2.5.0").setLogOutput(true).setLogCommand(false);
    }

    private JkKotlinJvmCompileSpec spec() {
        return JkKotlinJvmCompileSpec.of()
                .setSources(JkPathTreeSet.ofRoots(dir.resolve("src")))
                .setClasspath(List.of())
                .setOutputDir(dir.resolve("classes"));
    }

    private String compile(JkKotlinCompiler compiler) throws IOException {
        assertTrue(compiler.compile(spec()));
        return Files.readString(dir.resolve("classes/A.class"));
    }
}
