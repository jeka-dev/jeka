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

import dev.jeka.core.api.file.JkPathTreeSet;
import dev.jeka.core.api.system.JkLogTestAccess;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

/** What is shown when kotlinc fails, with a script standing for it. */
@DisabledOnOs(OS.WINDOWS)
class JkKotlinCompilerFailureTest {

    private static final String MESSAGE = "A.kt:1:1: error: unresolved reference 'foo'.";

    @TempDir
    Path dir;

    @Test
    void compile_errorInSources_showsTheMessagesWithoutTheCommand() throws IOException {
        JkKotlinCompiler compiler = compiler(1);
        StringBuilder output = new StringBuilder();

        IllegalStateException e = assertThrows(IllegalStateException.class, () -> compile(compiler, output));

        assertTrue(output.toString().contains(MESSAGE), output.toString());
        assertFalse(output.toString().contains("some-library.jar"), output.toString());
        assertTrue(e.getMessage().startsWith("Kotlin compilation failed"), e.getMessage());
        assertFalse(e.getMessage().contains("some-library.jar"), e.getMessage());
    }

    @Test
    void compile_failureOfTheCompiler_showsTheCommand() throws IOException {
        JkKotlinCompiler compiler = compiler(2);
        StringBuilder output = new StringBuilder();

        IllegalStateException e = assertThrows(IllegalStateException.class, () -> compile(compiler, output));

        assertTrue(output.toString().contains(MESSAGE), output.toString());
        assertTrue(output.toString().contains("some-library.jar"), output.toString());
        assertTrue(e.getMessage().contains("exit code 2"), e.getMessage());
    }

    @Test
    void compile_withoutFailOnError_returnsFalse() throws IOException {
        assertFalse(compile(compiler(1).setFailOnError(false), new StringBuilder()));
    }

    private JkKotlinCompiler compiler(int exitCode) throws IOException {
        Path kotlinc = Files.writeString(dir.resolve("kotlinc"), """
                #!/bin/sh
                if [ "$1" = "-version" ]; then echo "info: kotlinc-jvm 2.5.0 (JRE 21)"; exit 0; fi
                echo "%s" >&2
                exit %s
                """.formatted(MESSAGE, exitCode));
        assertTrue(kotlinc.toFile().setExecutable(true));
        return JkKotlinCompiler.ofCommand(kotlinc.toString()).setLogOutput(false).setLogCommand(false);
    }

    private boolean compile(JkKotlinCompiler compiler, StringBuilder output) throws IOException {
        Path src = Files.createDirectories(dir.resolve("src"));
        Files.writeString(src.resolve("A.kt"), "val a = foo");
        JkKotlinJvmCompileSpec spec = JkKotlinJvmCompileSpec.of()
                .setSources(JkPathTreeSet.ofRoots(src))
                .setClasspath(List.of(dir.resolve("some-library.jar")))
                .setOutputDir(dir.resolve("classes"));
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        AtomicBoolean result = new AtomicBoolean();
        try {
            JkLogTestAccess.withOutput(new PrintStream(captured, true, StandardCharsets.UTF_8),
                    () -> result.set(compiler.compile(spec)));
        } finally {
            output.append(captured.toString(StandardCharsets.UTF_8));
        }
        return result.get();
    }
}
