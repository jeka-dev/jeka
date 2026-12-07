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

package dev.jeka.core.api.java;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.ToolProvider;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class JkInternalClassFileTest {

    @TempDir
    Path dir;

    @Test
    void read_allKindsOfConstantsMethodsAndAnnotations() throws Exception {
        Path classes = compile(Map.of(
                "org/acme/Visible.java", "package org.acme; import java.lang.annotation.*;\n"
                        + "@Retention(RetentionPolicy.RUNTIME) public @interface Visible {\n"
                        + "  String s() default \"\"; int i() default 0; long l() default 0; double d() default 0;\n"
                        + "  Class<?> c() default Object.class; ElementType e() default ElementType.TYPE;\n"
                        + "  String[] a() default {}; Invisible n() default @Invisible; char ch() default 'x';\n"
                        + "  boolean z() default false; byte b() default 0; short sh() default 0; float f() default 0; }",
                "org/acme/Invisible.java", "package org.acme; import java.lang.annotation.*;\n"
                        + "@Retention(RetentionPolicy.CLASS) public @interface Invisible { String[] value() default {}; }",
                "org/acme/Rich.java", "package org.acme;\n"
                        + "@Visible(s = \"text é \\u2603\", i = 123456, l = 1234567890123L, d = 3.14, c = String.class,\n"
                        + "    e = java.lang.annotation.ElementType.FIELD, a = {\"x\", \"y\"}, n = @Invisible({\"z\"}),\n"
                        + "    ch = 'q', z = true, b = 1, sh = 2, f = 2.5f)\n"
                        + "@Invisible\n"
                        + "@Deprecated\n"
                        + "public class Rich extends java.util.ArrayList<String> implements Runnable, Cloneable {\n"
                        + "  static final long L = 1234567890123L; static final double D = 3.14159;\n"
                        + "  @Visible long l = System.nanoTime(); double d = Math.random();\n"
                        + "  String s = \"text\"; Runnable r = () -> System.out.println(s + l + d);\n"
                        + "  java.util.function.Supplier<String> m = String::new;\n"
                        + "  record Point(int x, int y) {}\n"
                        + "  enum Color { RED, GREEN }\n"
                        + "  public void run() {}\n"
                        + "  @Visible Object sw(Object o) { return switch (o) { case Point p -> p.x(); default -> \"\" + o; }; }\n"
                        + "  public static void main(String... args) {}\n"
                        + "}\n"));

        JkInternalClassFile classFile = read(classes.resolve("org/acme/Rich.class"));

        assertEquals("org/acme/Rich", classFile.getInternalName());
        assertEquals("org.acme.Rich", classFile.getClassName());
        assertEquals("java/util/ArrayList", classFile.getSuperInternalName());
        assertTrue(classFile.isPublic());
        assertTrue(classFile.isConcreteClass());
        assertTrue(classFile.hasMainMethod());
        assertEquals(List.of("org.acme.Visible", "java.lang.Deprecated", "org.acme.Invisible"),
                classFile.getAnnotationNames().stream().sorted((a, b) -> order(a) - order(b))
                        .collect(Collectors.toList()));
        List<String> methods = classFile.getMethods().stream().map(Object::toString).collect(Collectors.toList());
        assertTrue(methods.contains("run()V"), methods.toString());
        assertTrue(methods.contains("sw(Ljava/lang/Object;)Ljava/lang/Object;"), methods.toString());

        JkInternalClassFile annotation = read(classes.resolve("org/acme/Visible.class"));
        assertFalse(annotation.isConcreteClass());
        assertEquals(List.of("java.lang.annotation.Retention"), annotation.getAnnotationNames());
        assertEquals("java/lang/Record", read(classes.resolve("org/acme/Rich$Point.class")).getSuperInternalName());
    }

    @Test
    void readHeader_noMethodNorAnnotation() throws Exception {
        Path classes = compile(Map.of("App.java",
                "@Deprecated public class App { public static void main(String[] args) {} }"));

        JkInternalClassFile header = JkInternalClassFile.readHeader(Files.readAllBytes(classes.resolve("App.class")));

        assertEquals("App", header.getClassName());
        assertEquals("java/lang/Object", header.getSuperInternalName());
        assertTrue(header.getMethods().isEmpty());
        assertTrue(header.getAnnotationNames().isEmpty());
    }

    @Test
    void hasMainMethod_onlyPublicStaticVoidWithStringArray() throws Exception {
        Path classes = compile(Map.of(
                "A.java", "public class A { public static void main(String[] args) {} }",
                "B.java", "public class B { public void main(String[] args) {} }",
                "C.java", "public class C { static void main(String[] args) {} }",
                "D.java", "public class D { public static int main(String[] args) { return 0; } }",
                "E.java", "public class E { public static void main(String arg) {} }"));

        assertTrue(read(classes.resolve("A.class")).hasMainMethod());
        for (String name : List.of("B", "C", "D", "E")) {
            assertFalse(read(classes.resolve(name + ".class")).hasMainMethod(), name);
        }
    }

    // JEP 512: class files of Java 25+ only (major version 69), so the sources are compiled then marked as such
    @Test
    void hasJava25MainMethod_launcherRules() throws Exception {
        Path classes = compile(Map.of(
                "Instance.java", "public class Instance { void main() {} }",
                "InstanceArgs.java", "public class InstanceArgs { protected void main(String[] args) {} }",
                "PackageStatic.java", "class PackageStatic { static void main(String[] args) {} }",
                "Classic.java", "public class Classic { public static void main(String[] args) {} }",
                "NoCtor.java", "public class NoCtor { private NoCtor() {} void main() {} }",
                "AbstractInstance.java", "public abstract class AbstractInstance { void main() {} }",
                "AbstractStatic.java", "public abstract class AbstractStatic { static void main() {} }",
                "PrivateMain.java", "public class PrivateMain { private void main() {} }",
                "NotVoid.java", "public class NotVoid { int main() { return 0; } }",
                "ArgsFirst.java", "public class ArgsFirst { private ArgsFirst() {}"
                        + " void main(String[] a) {} static void main() {} }"));

        for (String name : List.of("Instance", "InstanceArgs", "PackageStatic", "Classic", "AbstractStatic")) {
            assertTrue(readAsJava25(classes, name).hasJava25MainMethod(), name);
            assertFalse(read(classes.resolve(name + ".class")).hasJava25MainMethod(), name + " compiled for Java 21");
        }

        // The launcher takes main(String[]) first: here an instance method without usable constructor
        for (String name : List.of("NoCtor", "AbstractInstance", "PrivateMain", "NotVoid", "ArgsFirst")) {
            assertFalse(readAsJava25(classes, name).hasJava25MainMethod(), name);
        }
        assertTrue(readAsJava25(classes, "Classic").hasMainMethod());
        assertFalse(readAsJava25(classes, "Instance").hasMainMethod());
    }

    // Needs a Java 25+ compiler, as for a compact source file 'void main() {}'
    @Test
    void hasJava25MainMethod_compactSourceFile() throws Exception {
        assumeTrue(Runtime.version().feature() >= 25, "Needs a Java 25+ compiler");
        Path sourceDir = Files.createDirectories(dir.resolve("compact-src"));
        Path classDir = Files.createDirectories(dir.resolve("compact-classes"));
        Path source = Files.writeString(sourceDir.resolve("Hello.java"), "void main() { IO.println(\"hi\"); }");
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null,
                "--release", "25", "-d", classDir.toString(), source.toString()));

        JkInternalClassFile classFile = read(classDir.resolve("Hello.class"));

        assertFalse(classFile.isPublic());
        assertTrue(classFile.hasJava25MainMethod());
    }

    @Test
    void read_notAClassFile_null() {
        assertNull(JkInternalClassFile.read("not a class".getBytes(StandardCharsets.UTF_8)));
        assertNull(JkInternalClassFile.read(new byte[] {(byte) 0xCA, (byte) 0xFE, (byte) 0xBA, (byte) 0xBE, 0, 0}));
        assertNull(JkInternalClassFile.readHeader(new byte[0]));
    }

    // All the classes of the running JeKa, compiled by its build, are readable
    @Test
    void read_allCoreClasses() throws Exception {
        Path core = Path.of(JkInternalClassFile.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        if (!Files.isDirectory(core)) {
            return;
        }
        List<Path> classFiles;
        try (Stream<Path> files = Files.walk(core)) {
            classFiles = files.filter(path -> path.toString().endsWith(".class")).collect(Collectors.toList());
        }
        assertTrue(classFiles.size() > 500, "Only " + classFiles.size() + " classes in " + core);
        List<String> unreadable = new ArrayList<>();
        for (Path classFile : classFiles) {
            if (JkInternalClassFile.read(Files.readAllBytes(classFile)) == null) {
                unreadable.add(core.relativize(classFile).toString());
            }
        }
        assertEquals(List.of(), unreadable);
        assertTrue(read(core.resolve("dev/jeka/core/tool/Main.class")).hasMainMethod());
    }

    private static int order(String annotationName) {
        return List.of("org.acme.Visible", "java.lang.Deprecated", "org.acme.Invisible").indexOf(annotationName);
    }

    // Reads the class as if compiled for Java 25: same bytes but the major version
    static JkInternalClassFile readAsJava25(Path classDir, String className) throws IOException {
        byte[] bytes = Files.readAllBytes(classDir.resolve(className + ".class"));
        bytes[6] = 0;
        bytes[7] = 69;
        JkInternalClassFile result = JkInternalClassFile.read(bytes);
        assertNotNull(result, className);
        assertEquals(69, result.getMajorVersion());
        return result;
    }

    private static JkInternalClassFile read(Path classFile) throws IOException {
        JkInternalClassFile result = JkInternalClassFile.read(Files.readAllBytes(classFile));
        assertNotNull(result, classFile.toString());
        return result;
    }

    private Path compile(Map<String, String> sources) throws IOException {
        Path sourceDir = dir.resolve("src");
        Path classDir = Files.createDirectories(dir.resolve("classes"));
        List<String> args = new ArrayList<>(List.of("-d", classDir.toString()));
        for (Map.Entry<String, String> source : sources.entrySet()) {
            Path file = sourceDir.resolve(source.getKey());
            Files.createDirectories(file.getParent());
            Files.writeString(file, source.getValue());
            args.add(file.toString());
        }
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, args.toArray(new String[0])),
                "Compilation failed");
        return classDir;
    }

}
