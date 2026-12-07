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

import dev.jeka.core.api.system.JkLocator;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class KBeanClassScannerTest {

    private static final Path CORE = coreEntry();

    @TempDir
    Path dir;

    @Test
    void find_concreteSubclassesOfKBean_inTheClassDir() throws Exception {
        Path classes = compile("src", null, Map.of(
                "Direct.java", "public class Direct extends dev.jeka.core.tool.KBean {}",
                "org/acme/Indirect.java", "package org.acme; public class Indirect extends Direct2 {}",
                "org/acme/Direct2.java", "package org.acme; class Direct2 extends dev.jeka.core.tool.KBean {}",
                "org/acme/Base.java", "package org.acme; public abstract class Base extends dev.jeka.core.tool.KBean {}",
                "org/acme/FromAbstract.java", "package org.acme; public class FromAbstract extends Base {}",
                "org/acme/Outer.java", "package org.acme; public class Outer {"
                        + " public static class Inner extends dev.jeka.core.tool.KBean {} }",
                "org/acme/NotKBean.java", "package org.acme; public class NotKBean extends java.util.ArrayList<String> {}",
                "org/acme/Plain.java", "package org.acme; public class Plain {}",
                "org/acme/Api.java", "package org.acme; public interface Api {}"));

        List<String> result = KBeanClassScanner.find(List.of(classes), null);

        assertEquals(List.of("Direct", "org.acme.Direct2", "org.acme.FromAbstract", "org.acme.Indirect",
                "org.acme.Outer$Inner"), result);
    }

    @Test
    void find_superclassFromAJar_followedThroughTheClassLoader() throws Exception {
        Path pluginClasses = compile("plugin", null, Map.of(
                "org/plugin/PluginBaseKBean.java",
                "package org.plugin; public class PluginBaseKBean extends dev.jeka.core.tool.KBean {}",
                "org/plugin/Helper.java", "package org.plugin; public class Helper {}"));
        Path pluginJar = jar(pluginClasses, "plugin.jar");
        Path classes = compile("src", pluginJar, Map.of(
                "MyKBean.java", "public class MyKBean extends org.plugin.PluginBaseKBean {}",
                "MyHelper.java", "public class MyHelper extends org.plugin.Helper {}"));

        try (URLClassLoader loader = new URLClassLoader(new URL[] {pluginJar.toUri().toURL()},
                ClassLoader.getPlatformClassLoader())) {
            assertEquals(List.of("MyKBean"), KBeanClassScanner.find(List.of(classes), loader));
        }

        // Superclass not found: not a KBean, without error
        assertEquals(List.of(), KBeanClassScanner.find(List.of(classes), null));
    }

    @Test
    void find_severalDirs_missingDirIgnored() throws Exception {
        Path first = compile("first", null, Map.of("A.java", "public class A extends dev.jeka.core.tool.KBean {}"));
        Path second = compile("second", null, Map.of("B.java", "public class B extends A {}"));

        assertEquals(List.of("A", "B"),
                KBeanClassScanner.find(List.of(dir.resolve("missing"), first, second), null));
    }

    @Test
    void readHeader_classWithAllKindsOfConstants() throws Exception {
        Path classes = compile("src", null, Map.of(
                "org/acme/Rich.java", "package org.acme;\n"
                        + "public class Rich extends dev.jeka.core.tool.KBean {\n"
                        + "  static final long L = 1234567890123L; static final double D = 3.14159;\n"
                        + "  static final float F = 2.5f; static final int I = 123456;\n"
                        + "  long l = System.nanoTime(); double d = Math.random();\n"
                        + "  String s = \"text é \\u2603\";\n"
                        + "  Runnable r = () -> System.out.println(s + l + d);\n"
                        + "  java.util.function.Supplier<String> m = String::new;\n"
                        + "  record Point(int x, int y) {}\n"
                        + "  enum Color { RED, GREEN }\n"
                        + "  Object sw(Object o) { return switch (o) { case Point p -> p.x(); default -> \"\" + o; }; }\n"
                        + "}\n"));

        KBeanClassScanner.Header header = KBeanClassScanner.readHeader(
                Files.readAllBytes(classes.resolve("org/acme/Rich.class")));

        assertNotNull(header);
        assertEquals("org/acme/Rich", header.name);
        assertEquals("dev/jeka/core/tool/KBean", header.superName);
        assertTrue(header.isConcreteClass());
        KBeanClassScanner.Header record = KBeanClassScanner.readHeader(
                Files.readAllBytes(classes.resolve("org/acme/Rich$Point.class")));
        assertEquals("java/lang/Record", record.superName);
    }

    @Test
    void readHeader_notAClassFile_null() {
        assertNull(KBeanClassScanner.readHeader("not a class".getBytes(StandardCharsets.UTF_8)));
        assertNull(KBeanClassScanner.readHeader(new byte[] {(byte) 0xCA, (byte) 0xFE, (byte) 0xBA, (byte) 0xBE, 0, 0}));
        assertNull(KBeanClassScanner.readHeader(new byte[0]));
    }

    // Reads all the classes of the running JeKa, compiled by its build, and finds the KBeans it declares
    @Test
    void find_coreClasses_sameAsDeclaredKBeans() throws Exception {
        Assumptions.assumeTrue(Files.isDirectory(CORE), "JeKa core is not a class dir: " + CORE);
        try (Stream<Path> files = Files.walk(CORE)) {
            for (Path classFile : files.filter(path -> path.toString().endsWith(".class")).collect(Collectors.toList())) {
                assertNotNull(KBeanClassScanner.readHeader(Files.readAllBytes(classFile)), classFile.toString());
            }
        }
        List<String> declared = new ArrayList<>(KBeanDeclarations.read(List.of(CORE), CORE));
        Collections.sort(declared);

        assertEquals(declared, KBeanClassScanner.find(List.of(CORE), null));
    }

    private Path compile(String name, Path extraClasspath, Map<String, String> sources) throws IOException {
        Path sourceDir = dir.resolve("src-" + name);
        Path classDir = Files.createDirectories(dir.resolve("classes-" + name));
        List<String> args = new ArrayList<>(List.of("-d", classDir.toString(), "-cp",
                CORE + (extraClasspath == null ? "" : File.pathSeparator + extraClasspath)
                        + File.pathSeparator + dir.resolve("classes-first")));
        for (Map.Entry<String, String> source : sources.entrySet()) {
            Path file = sourceDir.resolve(source.getKey());
            Files.createDirectories(file.getParent());
            Files.writeString(file, source.getValue());
            args.add(file.toString());
        }
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertEquals(0, compiler.run(null, null, null, args.toArray(new String[0])), "Compilation failed");
        return classDir;
    }

    private Path jar(Path classDir, String name) throws IOException {
        Path jar = dir.resolve(name);
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar));
             Stream<Path> files = Files.walk(classDir)) {
            for (Path file : files.filter(Files::isRegularFile).collect(Collectors.toList())) {
                out.putNextEntry(new JarEntry(classDir.relativize(file).toString().replace('\\', '/')));
                out.write(Files.readAllBytes(file));
                out.closeEntry();
            }
        }
        return jar;
    }

    private static Path coreEntry() {
        try {
            return Path.of(URI.create(KBean.class.getProtectionDomain().getCodeSource().getLocation().toString()));
        } catch (RuntimeException e) {
            return JkLocator.getJekaJarPath();
        }
    }

}
