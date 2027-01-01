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


import dev.jeka.core.api.depmanagement.JkRepo;
import dev.jeka.core.api.depmanagement.JkRepoSet;
import dev.jeka.core.api.file.JkPathFile;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.file.JkPathTreeSet;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.*;

/** With the real compilers: each incremental compilation must give the classes of a full one. */
class JkKotlinIncrementalIT {

    private static final String KOTLIN = "2.5.0";

    @TempDir
    Path dir;

    private final List<String> plugins = new ArrayList<>();

    private String version = KOTLIN;

    private List<Path> libs = List.of();

    @BeforeEach
    void setUp() throws IOException {
        write("A.kt", "class A { fun a() = 1 }");
        write("B.kt", "class B { fun b() = A().a() }");
        write("C.kt", "class C { fun c() = J().j() }");
        write("J.java", "public class J { public int j() { return 1; } }");
    }

    @AfterEach
    void tearDown() {
        System.clearProperty(JkKotlinCompiler.INCREMENTAL_OPTION);
    }

    @Test
    void firstSupportedVersion_compilesTheAffectedFilesOnly() throws IOException {
        version = "2.4.0";
        change_compilesTheAffectedFilesOnly();
    }

    @Test
    void change_compilesTheAffectedFilesOnly() throws IOException {
        assertEquals(Set.of("A.class", "B.class", "C.class"), compile());
        assertEquals(Set.of(), compile());

        write("A.kt", "class A { fun a() = 1 + 1 }");
        assertEquals(Set.of("A.class"), compile());

        write("A.kt", "class A { fun a() = \"text\" }");
        assertEquals(Set.of("A.class", "B.class"), compile());

        write("J.java", "public class J { public String j() { return null; } }");
        assertTrue(compile().contains("C.class"));
    }

    @Test
    void fileAddedThenDeleted_isFollowed() throws IOException {
        compile();
        write("D.kt", "class D : Exception()\nfun d() = B()");
        assertEquals(Set.of("D.class", "DKt.class"), compile());
        Files.delete(dir.resolve("src/D.kt"));
        assertEquals(Set.of(), compile());
        assertFalse(Files.exists(dir.resolve("classes/D.class")));
    }

    @Test
    void error_isReportedThenFixedIncrementally() throws IOException {
        compile();
        write("A.kt", "class A { fun a() = \"text\" }");
        write("B.kt", "class B { fun b(): Int = A().a() }");
        assertThrows(IllegalStateException.class, this::compile);
        assertThrows(IllegalStateException.class, this::compile);
        write("B.kt", "class B { fun b(): String = A().a() }");
        assertEquals(Set.of("A.class", "B.class"), compile());
    }

    @Test
    void libraryChanged_compilesTheFilesUsingIt() throws IOException {
        Path lib = Files.createDirectories(dir.resolve("lib"));
        libs = List.of(lib);
        compileLib(lib, "class Lib { fun lib() = 1 }");
        write("A.kt", "class A { fun a() = Lib().lib() }");
        compile();
        compileLib(lib, "class Lib { fun lib() = 2 }");
        assertEquals(Set.of(), compile());
        compileLib(lib, "class Lib { fun lib() = 2L }");
        assertTrue(compile().contains("A.class"));
    }

    @Test
    void optionsOrClassesChanged_compilesEverything() throws IOException {
        compile();
        Files.writeString(dir.resolve("cache/classes/A.class"), "broken");
        assertEquals(3, compile().size());
        plugins.add("org.jetbrains.kotlin:kotlin-allopen-compiler-plugin");
        assertEquals(3, compile().size());
        assertEquals(Set.of(), compile());
    }

    // As an agent which runs the tests in a copy of the project, with its output directory, after a change. A build has
    // relative paths, the same in the copy, but the compiler remembers the absolute path of the classes: it would leave
    // the outdated ones of the copy, and delete those of the original.
    @Test
    void copyOfTheProject_compilesEverything() throws Exception {
        Path original = Files.createDirectories(dir.resolve("original"));
        Files.writeString(Files.createDirectories(original.resolve("src")).resolve("Top.kt"), "fun top() = 1");
        Files.writeString(original.resolve("src/UseTop.kt"), "fun useTop() = top()");
        assertEquals(0, buildIn(original));
        Path copy = dir.resolve("copy");
        JkPathTree.of(original).copyTo(copy);
        Files.writeString(copy.resolve("src/Top.kt"), "fun top() = 1\nfun other() = 2");

        assertEquals(0, buildIn(copy));
        assertTrue(Files.exists(original.resolve("cache/classes/TopKt.class")));
    }

    private static int buildIn(Path project) throws Exception {
        return new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", System.getProperty("java.class.path"), Build.class.getName())
                .directory(project.toFile()).inheritIO().start().waitFor();
    }

    /** Compiles the project of the current directory. */
    static class Build {

        public static void main(String[] args) {
            JkKotlinCompiler compiler = JkKotlinCompiler.ofJvm(JkRepoSet.of(JkRepo.ofMavenCentral()), KOTLIN)
                    .setLogCommand(false);
            compiler.compile(JkKotlinJvmCompileSpec.of()
                    .setSources(JkPathTreeSet.ofRoots(Path.of("src")))
                    .setClasspath(List.of(compiler.getStdLib()))
                    .setOutputDir(Path.of("classes"))
                    .setCacheDir(Path.of("cache")));
        }
    }

    @Test
    void severalPlugins_areSupported() throws IOException {
        plugins.add("org.jetbrains.kotlin:kotlin-allopen-compiler-plugin");
        plugins.add("org.jetbrains.kotlin:kotlin-noarg-compiler-plugin");
        compile();
        write("A.kt", "class A { fun a() = 3 }");
        assertEquals(Set.of("A.class"), compile());
    }

    @Test
    void turnedOff_compilesEverything() throws IOException {
        System.setProperty(JkKotlinCompiler.INCREMENTAL_OPTION, "false");
        compile();
        write("A.kt", "class A { fun a() = 3 }");
        assertEquals(3, compile().size());
        assertFalse(Files.exists(dir.resolve("cache/incremental")));

        System.clearProperty(JkKotlinCompiler.INCREMENTAL_OPTION);
        assertEquals(Set.of(), compile());
        write("A.kt", "class A { fun a() = 4 }");
        assertEquals(3, compile().size());
        write("A.kt", "class A { fun a() = 5 }");
        assertEquals(Set.of("A.class"), compile());
    }

    @Test
    void brokenState_compilesEverything() throws IOException {
        compile();
        for (Path file : JkPathTree.of(dir.resolve("cache/incremental/caches")).getFiles()) {
            Files.writeString(file, "broken");
        }
        write("A.kt", "class A { fun a() = 6 }");
        assertTrue(compile().contains("A.class"));
    }

    private void write(String name, String content) throws IOException {
        Files.writeString(Files.createDirectories(dir.resolve("src")).resolve(name), content);
    }

    private JkKotlinCompiler compiler() {
        JkKotlinCompiler result = JkKotlinCompiler.ofJvm(JkRepoSet.of(JkRepo.ofMavenCentral()), version)
                .setLogCommand(false).setLogOutput(false);
        plugins.forEach(result::addPlugin);
        return result;
    }

    private JkKotlinJvmCompileSpec spec(Path outputDir) {
        List<Path> classpath = new ArrayList<>(libs);
        classpath.add(compiler().getStdLib());
        return JkKotlinJvmCompileSpec.of()
                .setSources(JkPathTreeSet.ofRoots(dir.resolve("src")))
                .setClasspath(classpath)
                .setOutputDir(outputDir);
    }

    private void compileLib(Path lib, String content) throws IOException {
        Path source = Files.createDirectories(dir.resolve("lib-src")).resolve("Lib.kt");
        Files.writeString(source, content);
        compiler().compile(spec(lib).setSources(JkPathTreeSet.ofRoots(source.getParent())));
    }

    // Compiles as a build does, checks the classes against a full compilation, and returns those written by the compiler
    private Set<String> compile() throws IOException {
        Path cache = dir.resolve("cache/classes");
        FileTime past = FileTime.fromMillis(1_000_000_000_000L);
        if (Files.isDirectory(cache)) {
            for (Path file : JkPathTree.of(cache).getFiles()) {
                Files.setLastModifiedTime(file, past);
            }
        }
        JkPathTree.of(dir.resolve("classes")).createIfNotExists().deleteContent();
        assertTrue(compiler().compile(spec(dir.resolve("classes")).setCacheDir(dir.resolve("cache"))));
        JkPathTree.of(dir.resolve("full")).createIfNotExists().deleteContent();
        assertTrue(compiler().compile(spec(dir.resolve("full"))));
        assertEquals(classes("full"), classes("classes"));
        Set<String> written = new TreeSet<>();
        for (Path file : JkPathTree.of(cache).getFiles()) {
            if (file.toString().endsWith(".class") && !Files.getLastModifiedTime(file).equals(past)) {
                written.add(file.getFileName().toString());
            }
        }
        return written;
    }

    private Map<String, String> classes(String name) {
        Map<String, String> result = new LinkedHashMap<>();
        for (Path file : JkPathTree.of(dir.resolve(name)).getFiles()) {
            if (file.toString().endsWith(".class")) {
                result.put(file.getFileName().toString(),
                        JkPathFile.of(file).checksum("SHA-256"));
            }
        }
        return result;
    }
}
