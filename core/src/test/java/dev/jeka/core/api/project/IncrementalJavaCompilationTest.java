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

package dev.jeka.core.api.project;

import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.system.JkLog;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/** The 'full' project always compiles everything: each incremental compilation must give the same classes. */
class IncrementalJavaCompilationTest {

    private static final Set<String> ALL = Set.of("A", "B", "C", "D", "E", "F", "G", "H");

    @TempDir
    Path dir;

    private final Map<Path, FileTime> marked = new HashMap<>();

    private Consumer<JkProject> config = project -> { };

    // C -> B -> A, D -> A, by the constant only; the others are on their own
    @BeforeEach
    void writeSources() {
        write("A", "public class A { public static final int X = 1; public int a() { return 1; } }");
        write("B", "public class B { public A get() { return new A(); } }");
        write("C", "public class C { Object c(B b) { return b.get().a(); } }");
        write("D", "public class D { int d = A.X; }");
        for (String name : List.of("E", "F", "G", "H")) {
            write(name, "public class " + name + " { }");
        }
        assertCompiled(ALL);
    }

    @Test
    void leafChanged_compilesItOnly() {
        write("C", "public class C { Object c(B b) { return b.get().a() + 1; } }");
        assertCompiled(Set.of("C"));
        assertCompiled(Set.of());
        write("E", "public class E { int e; class Nested { } Runnable r = new Runnable() { public void run() { } }; }");
        assertCompiled(Set.of("E"));
        write("E", "public class E { }");
        assertCompiled(Set.of("E"));  // classes of the nested ones are removed
    }

    // C uses A without naming it. D holds the value of the constant.
    @Test
    void usedClassChanged_compilesIndirectDependentsAndConstantUsers() {
        write("H", "public class H { A a; }");
        assertCompiled(Set.of("H"));
        write("H", "public class H { }");
        assertCompiled(Set.of("H"));
        write("A", "public class A { public static final int X = 2; public long a() { return 1; } }");
        assertCompiled(Set.of("A", "B", "C", "D"));
    }

    @Test
    void dependencyAdded_isFollowed() {
        write("E", "public class E { F f; }");
        assertCompiled(Set.of("E"));
        write("F", "public class F { int f; }");
        assertCompiled(Set.of("E", "F"));
    }

    @Test
    void sourceAddedOrDeleted_compilesEverything() throws IOException {
        write("I", "public class I { }");
        assertCompiled(Set.of("A", "B", "C", "D", "E", "F", "G", "H", "I"));
        for (String project : List.of("full", "incremental")) {
            Files.delete(dir.resolve(project).resolve("src/main/java/p/I.java"));
        }
        assertCompiled(ALL);
        assertFalse(Files.exists(classDir("incremental").resolve("p/I.class")));
    }

    @Test
    void topLevelClassAdded_compilesEverything() {
        write("E", "public class E { } class Other { }");
        assertCompiled(ALL);
        write("E", "public class E { int i; } class Other { }");
        assertCompiled(Set.of("E"));
    }

    @Test
    void failure_thenFixed_compilesEverything() {
        write("A", "public class A { public static final int X = 1; }");
        assertFalse(compile("full"));
        assertFalse(compile("incremental"));
        assertFalse(compile("incremental"));
        write("A", "public class A { public static final int X = 1; public int a() { return 3; } }");
        assertCompiled(ALL);
    }

    @Test
    void unusedImportOfRemovedMember_fails() {
        write("E", "import static p.F.*; import p.F.Nested; public class E { }");
        write("F", "public class F { public static class Nested { } }");
        assertCompiled(Set.of("E", "F"));
        write("F", "public class F { }");
        assertFalse(compile("full"));
        assertFalse(compile("incremental"));
    }

    @Test
    void classModifiedByAnotherTool_compilesEverything() throws IOException {
        Files.delete(classDir("incremental").resolve("p/G.class"));
        write("E", "public class E { int e; }");
        assertCompiled(ALL);
    }

    @Test
    void optionChangedOrNotHandled_compilesEverything() {
        config = project -> project.compilation.addJavaCompilerOptions("-parameters");
        assertCompiled(ALL);
        write("E", "public class E { int e; }");
        assertCompiled(Set.of("E"));
        config = project -> project.compilation.addJavaCompilerOptions("-Xdoclint");
        write("E", "public class E { int e2; }");
        assertCompiled(ALL);
        write("E", "public class E { int e3; }");
        assertCompiled(ALL);
    }

    @Test
    void sourceNamesOff_compilesEverything() {
        config = project -> project.compilation.addJavaCompilerOptions("-g:none");
        assertCompiled(ALL);
        write("E", "public class E { int e; }");
        assertCompiled(ALL);
    }

    @Test
    void resourceChangedOrDeleted_isFollowed() throws IOException {
        Path resource = dir.resolve("incremental/src/main/resources/res.txt");
        Files.createDirectories(resource.getParent());
        Files.writeString(resource, "1");
        assertTrue(compile("incremental"));
        write("E", "public class E { int e; }");
        assertCompiled(Set.of("E"));
        assertEquals("1", Files.readString(classDir("incremental").resolve("res.txt")));
        Files.delete(resource);
        assertTrue(compile("incremental"));
        assertFalse(Files.exists(classDir("incremental").resolve("res.txt")));
    }

    @Test
    void testSources() {
        for (String name : List.of("ATest", "BTest", "CTest")) {
            write("test", name, "class " + name + " { " + name.charAt(0) + " tested; }");
        }
        JkProject project = project("incremental");
        project.compilation.run();
        project.test.compilation.run();
        write("test", "CTest", "class CTest { C tested; int i; }");
        Path classes = project.test.compilation.layout.resolveClassDir();
        mark(classes);
        project = project("incremental");
        project.compilation.run();
        project.test.compilation.run();
        assertEquals(Set.of("CTest"), recentClasses(classes));

        write("test", "DTest", "class DTest { D tested; }");
        write("test", "ETest", "class ETest { E tested; }");
        write("test", "FTest", "class FTest { F tested; }");
        write("test", "GTest", "class GTest { G tested; }");
        assertTestsCompiled(Set.of("ATest", "BTest", "CTest", "DTest", "ETest", "FTest", "GTest"));  // sources added
        write("E", "public class E { public int e; }");
        assertTestsCompiled(Set.of("ETest"));
        write("H", "public class H { public int h; }");
        assertTestsCompiled(Set.of());  // no test uses it
        write("A", "public class A { public static final int X = 1; public int a() { return 1; } public int b; }");
        assertTestsCompiled(Set.of("ATest", "BTest", "CTest"));  // C gives access to B, which gives access to A; D doesn't
        write("I", "public class I { }");
        assertTestsCompiled(Set.of("ATest", "BTest", "CTest", "DTest", "ETest", "FTest", "GTest"));
    }

    private void assertTestsCompiled(Set<String> expected) {
        for (String name : List.of("full", "incremental")) {
            JkProject project = project(name);
            Path classes = project.test.compilation.layout.resolveClassDir();
            mark(classes);
            project.compilation.run();
            project.test.compilation.run();
            if (name.equals("incremental")) {
                assertEquals(expected, recentClasses(classes));
            }
        }
        assertEquals(testClasses("full"), testClasses("incremental"));
    }

    private String testClasses(String name) {
        return JkPathTree.of(project(name).test.compilation.layout.resolveClassDir()).checksum("SHA-256");
    }

    // The test holds the return type of 'a' in its class file, though it doesn't name A
    @Test
    void testUsingClassThroughAnotherOne_isCompiled() {
        for (String name : List.of("E", "F", "G")) {
            write("test", name + "Test", "class " + name + "Test { " + name + " tested; }");
        }
        write("test", "BTest", "class BTest { Object o = new B().get().a(); }");
        assertTestsCompiled(Set.of("BTest", "ETest", "FTest", "GTest"));
        write("A", "public class A { public static final int X = 1; public long a() { return 1; } }");
        assertTestsCompiled(Set.of("BTest"));
    }

    // Tests reach the production classes through several others. Changes can break them.
    @Test
    void randomChanges_sameTestClassesAsFullCompilation() {
        Random random = new Random(11);
        int count = 12;
        String[] sources = new String[count];
        for (int i = 0; i < count; i++) {
            sources[i] = "public class R" + i + " { public static final int X = 1; public int m() { return 1; } "
                    + "public R" + i / 2 + " next() { return null; } }";
            write("R" + i, sources[i]);
            write("test", "R" + i + "Test", "class R" + i + "Test { Object a = R" + i + ".X; "
                    + "Object b = new R" + i + "().next().next().m(); }");
        }
        assertTrue(compileTests("full") && compileTests("incremental"));
        int successes = 0;
        for (int round = 0; round < 60; round++) {
            int i = random.nextInt(count);
            String source = randomClass(i, random);
            write("R" + i, source);
            boolean success = compileTests("full");
            assertEquals(success, compileTests("incremental"), "round " + round);
            if (success) {
                successes++;
                sources[i] = source;
                assertEquals(testClasses("full"), testClasses("incremental"), "round " + round);
            } else {
                write("R" + i, sources[i]);
                assertTrue(compileTests("full") && compileTests("incremental"));
            }
        }
        assertTrue(successes > 20, "Only " + successes);
    }

    // Each class uses some of the previous ones, in several ways. Changes can break the others.
    @Test
    void randomChanges_sameClassesAsFullCompilation() {
        Random random = new Random(7);
        int count = 12;
        String[] sources = new String[count];
        for (int i = 0; i < count; i++) {
            sources[i] = "public class R" + i + " { public static final int X = 1; public int m() { return 1; } }";
            write("R" + i, sources[i]);
        }
        assertTrue(compile("full") && compile("incremental"));
        int successes = 0;
        for (int round = 0; round < 60; round++) {
            int i = random.nextInt(count);
            String source = randomClass(i, random);
            write("R" + i, source);
            boolean success = compile("full");
            assertEquals(success, compile("incremental"), "round " + round);
            if (success) {
                successes++;
                sources[i] = source;
                assertSameClasses();
            } else {
                write("R" + i, sources[i]);
                assertTrue(compile("full") && compile("incremental"));
            }
        }
        assertTrue(successes > 20, "Only " + successes);
    }

    private static String randomClass(int i, Random random) {
        String used = "R" + (i == 0 ? "0" : random.nextInt(i));
        String type = random.nextInt(6) == 0 ? "long" : "int";
        String parent = i > 0 && random.nextInt(3) == 0 ? " extends " + used : "";
        return "public class R" + i + parent + " { "
                + "public static final int X = " + random.nextInt(3) + (i == 0 ? "" : " + " + used + ".X") + "; "
                + "public " + type + " m() { return X; } "
                + "public " + used + " next() { return null; } "
                + (random.nextBoolean() ? "public static class N { } " : "")
                + (i == 0 ? "" : "int use() { return (int) next().m() + " + used + ".X; } ")
                + (i > 1 && random.nextInt(3) == 0 ? "Object o() { return next().next().m(); } " : "")
                + "}";
    }

    private void assertCompiled(Set<String> expected) {
        assertTrue(compile("full"));
        Path classes = classDir("incremental");
        mark(classes);
        assertTrue(compile("incremental"));
        assertEquals(expected.stream().sorted().toList(),
                recentClasses(classes).stream().filter(name -> !name.contains("$") && name.length() == 1).toList());
        assertSameClasses();
    }

    // Remembers the timestamps of the classes, to tell later which ones have been compiled
    private void mark(Path classes) {
        marked.clear();
        if (Files.isDirectory(classes)) {
            for (Path file : JkPathTree.of(classes).getFiles()) {
                marked.put(file, time(file));
            }
        }
    }

    private Set<String> recentClasses(Path classes) {
        Set<String> result = new TreeSet<>();
        for (Path file : JkPathTree.of(classes).getFiles()) {
            String name = file.getFileName().toString();
            if (name.endsWith(".class") && !time(file).equals(marked.get(file))) {
                result.add(name.replace(".class", ""));
            }
        }
        return result;
    }

    private static FileTime time(Path file) {
        try {
            return Files.getLastModifiedTime(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void assertSameClasses() {
        assertEquals(JkPathTree.of(classDir("full")).andMatching("**/*.class").checksum("SHA-256"),
                JkPathTree.of(classDir("incremental")).andMatching("**/*.class").checksum("SHA-256"));
    }

    private boolean compile(String name) {
        return succeeds(() -> project(name).compilation.run());
    }

    private boolean compileTests(String name) {
        return succeeds(() -> {
            JkProject project = project(name);
            project.compilation.run();
            project.test.compilation.run();
        });
    }

    private static boolean succeeds(Runnable compilation) {
        JkLog.JkState.save();  // a failure leaves the task level of the logs higher, for the next tests too
        try {
            compilation.run();
            return true;
        } catch (IllegalStateException e) {
            return false;
        } finally {
            JkLog.JkState.restore();
        }
    }

    private JkProject project(String name) {
        JkProject project = JkProject.of().setBaseDir(dir.resolve(name));
        boolean incremental = name.equals("incremental");
        project.compilation.setIncremental(incremental).setSkipIfUpToDate(incremental);
        project.test.compilation.setIncremental(incremental).setSkipIfUpToDate(incremental);
        config.accept(project);
        return project;
    }

    private Path classDir(String project) {
        return dir.resolve(project).resolve("jeka-output/classes");
    }

    private void write(String name, String content) {
        write("main", name, content);
    }

    private void write(String kind, String name, String content) {
        for (String project : List.of("full", "incremental")) {
            Path file = dir.resolve(project).resolve("src/" + kind + "/java/p/" + name + ".java");
            try {
                Files.createDirectories(file.getParent());
                Files.writeString(file, "package p; " + content);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }

}
