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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.net.URI;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class ClassAbiTest {

    private static final String BASE = """
            import java.util.*;
            public class A extends Base implements Comparable<A> {
                public static final int CONST = 1;
                protected List<String> names;
                private int hidden;
                public A(int i) { }
                @Deprecated public String hello(String name) throws java.io.IOException { return "hello"; }
                public int compareTo(A other) { return 0; }
                public static class Nested { }
                public record Point(int x, int y) { }
                public @interface Info { int value() default 1; }
            }
            class Base { public int field; }
            """;

    @TempDir
    Path dir;

    private int count;

    @Test
    void bodyChanged_sameAbi() throws IOException {
        assertSame("return \"hello\";", "int l = name.length(); return \"bye\" + l;");
        assertSame("return \"hello\";", "Runnable r = () -> System.out.println(name); r.run(); return name;");
        assertSame("return \"hello\";", "return new Object() { public String toString() { return name; } }.toString();");
        assertSame("return \"hello\";", "class Local { } return new Local().toString();");
        assertSame("return \"hello\";", "assert name != null; return name;");
        assertSame("return \"hello\";", "for (Map.Entry<String, String> e : new HashMap<String, String>().entrySet()) "
                + "return e.getKey(); return \"\";");
        assertSame("return \"hello\";", "return switch (Thread.State.valueOf(name)) { case NEW -> \"n\"; default -> \"\"; };");
    }

    @Test
    void privateMethodOrStaticInitializerOrLinesChanged_sameAbi() throws IOException {
        assertSame("public A(int i)", "private void secret(long l) { } public A(int i)");
        assertSame("public A(int i)", "static { System.out.println(1); } public A(int i)");
        assertSame("public A(int i)", "\n\n // comment\n public A(int i)");
        assertSame("private int hidden;", "private long hidden = 3;");
    }

    @Test
    void visibleChange_otherAbi() throws IOException {
        assertOther("CONST = 1", "CONST = 2");
        assertOther("static final int CONST", "static int CONST");
        assertOther("List<String> names", "List<Integer> names");
        assertOther("protected List", "public List");
        assertOther("hello(String name)", "hello(Object name)");
        assertOther("hello(String name) throws java.io.IOException", "hello(String name)");
        assertOther("@Deprecated public", "public");
        assertOther("@Deprecated public", "@Deprecated(forRemoval = true) public");
        assertOther("public String hello", "String hello");
        assertOther("public String hello", "public final String hello");
        assertOther("public String hello", "public <T extends Number> String hello");
        assertOther("public class A extends Base", "public final class A extends Base");
        assertOther("extends Base ", "");
        assertOther("implements Comparable<A>", "implements Comparable<A>, java.io.Serializable");
        assertOther("public static class Nested", "protected static class Nested");
        assertOther("class Nested { }", "class Nested { public int i; }");
        assertOther("int x, int y", "int x, long y");
        assertOther("default 1", "default 2");
        assertOther("public int field", "public long field");
        assertOther("public A(int i)", "void added() { } public A(int i)");
        assertOther("public A(int i)", "private A(int i)");
    }

    // 'new A(1).field' no longer compiles
    @Test
    void privateFieldHidingInheritedOne_otherAbi() throws IOException {
        assertOther("private int hidden;", "private int hidden; private int field;");
    }

    @Test
    void typeAnnotations() throws IOException {
        String annotated = """
                import java.lang.annotation.*;
                import java.util.*;
                @Target(ElementType.TYPE_USE) @interface N { int value() default 0; }
                class A<@N T extends @N Object & @N Runnable> extends @N Object implements @N Runnable {
                    Map<String, @N(1) List<? extends @N String @N []>> field;
                    <U extends @N Object> @N String m(@N A<T> this, @N String s) throws @N Exception {
                        @N String l = (@N String) s; return l;
                    }
                    public void run() { }
                }
                """;
        assertEquals(abi(annotated), abi(annotated.replace("return l;", "return null;")));
        assertNotEquals(abi(annotated), abi(annotated.replace("@N(1)", "@N(2)")));
    }

    @Test
    void sealedAndEnum() throws IOException {
        String source = "sealed interface S permits P, Q { } final class P implements S { } final class Q implements S { } "
                + "enum E { X { int v() { return 1; } }, Y; int v() { return 0; } }";
        assertEquals(abi(source), abi(source.replace("return 1", "return 2")));
        assertNotEquals(abi(source), abi(source.replace("X {", "Z, X {")));
    }

    @Test
    void moduleInfoOrInvalidContent_noAbi() throws IOException {
        compile("module-info", "module m { }", "one");
        assertTrue(ClassAbi.read(Files.readAllBytes(dir.resolve("one/module-info.class"))).isEmpty());
        assertTrue(ClassAbi.read(new byte[] {1, 2, 3}).isEmpty());
    }

    @Test
    void jdkClasses_haveAnAbi() throws IOException {
        Path javaBase = FileSystems.getFileSystem(URI.create("jrt:/")).getPath("modules/java.base/java");
        try (Stream<Path> files = Files.walk(javaBase)) {
            for (Path file : files.filter(path -> path.toString().endsWith(".class")).toList()) {
                assertTrue(ClassAbi.read(Files.readAllBytes(file)).isPresent(), file.toString());
            }
        }
    }

    @Test
    void names_holdTheClassesReferredTo() throws IOException {
        Path classes = compile("A", """
                import java.util.*;
                class LA { } class P1 { static class In { } } class P2 { } class P3 { } class P4 extends Exception { }
                class P5 { } class P6 { } @interface P7 { Class<?> value(); } class P8 { } interface P9 { }
                class A<T extends P9> extends P1 {
                    long a(int i, LA la) { return 1; }
                    P1.In[] b; Map<String, List<P2>> c; void d(P3... p) throws P4 { }
                    @P7(P5.class) void e() { P6 body; new P8(); }
                }
                """, "names");
        Set<String> names = ClassAbi.read(Files.readAllBytes(classes.resolve("A.class"))).orElseThrow().names();
        assertTrue(names.containsAll(List.of("LA", "P1", "P2", "P3", "P4", "P5", "P7", "P9")), names.toString());
        assertFalse(names.contains("P6") || names.contains("P8"), names.toString());
    }

    private void assertSame(String target, String replacement) throws IOException {
        assertEquals(abi(BASE), abi(replace(target, replacement)), replacement);
    }

    private void assertOther(String target, String replacement) throws IOException {
        assertNotEquals(abi(BASE), abi(replace(target, replacement)), replacement);
    }

    private static String replace(String target, String replacement) {
        assertTrue(BASE.contains(target), target);
        return BASE.replace(target, replacement);
    }

    private Map<String, String> abi(String source) throws IOException {
        Path classes = compile("A", source, "c" + count++);
        Map<String, String> result = new TreeMap<>();
        try (Stream<Path> files = Files.list(classes)) {
            for (Path file : files.toList()) {
                byte[] abi = ClassAbi.read(Files.readAllBytes(file)).orElseThrow().bytes();
                if (abi.length > 0) {
                    result.put(file.getFileName().toString(), HexFormat.of().formatHex(abi));
                }
            }
        }
        return result;
    }

    private Path compile(String name, String source, String output) throws IOException {
        Path classes = Files.createDirectories(dir.resolve(output));
        Path file = Files.createDirectories(dir.resolve(output + "-src")).resolve(name + ".java");
        Files.writeString(file, source);
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertTrue(compiler.getTask(null, null, null, List.of("-g", "-proc:none", "-d", classes.toString()), null,
                compiler.getStandardFileManager(null, null, null).getJavaFileObjects(file)).call(), source);
        return classes;
    }

}
