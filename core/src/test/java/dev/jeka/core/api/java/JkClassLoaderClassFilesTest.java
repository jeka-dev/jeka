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
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

// The class searches of JkClassLoader read class files, without loading classes
class JkClassLoaderClassFilesTest {

    private static final String SPRING_BOOT_APP = "org.springframework.boot.autoconfigure.SpringBootApplication";

    @TempDir
    Path dir;

    @Test
    void findClassesHavingMainMethod_publicOnesSorted_rejectedPackagesSkipped_jarsAndParentsIgnored()
            throws Exception {
        Path parentClasses = compile("parent", Map.of(
                "p/ParentMain.java", "package p; public class ParentMain { public static void main(String[] a) {} }"));
        Path jarClasses = compile("jar", Map.of(
                "j/JarMain.java", "package j; public class JarMain { public static void main(String[] a) {} }"));
        Path jar = jar(jarClasses, "lib.jar", null);
        Path classes = compile("app", Map.of(
                "z/Zeta.java", "package z; public class Zeta { public static void main(String[] a) {} }",
                "a/Alpha.java", "package a; public class Alpha { public static void main(String[] a) {} }",
                "a/Hidden.java", "package a; class Hidden { public static void main(String[] a) {} }",
                "org/apache/Tool.java", "package org.apache; public class Tool { public static void main(String[] a) {} }",
                "x/_shaded/Lib.java", "package x._shaded; public class Lib { public static void main(String[] a) {} }",
                "a/Outer.java", "package a; public class Outer { public static class Inner {"
                        + " public static void main(String[] a) {} } }"));

        try (URLClassLoader parent = new URLClassLoader(urls(parentClasses), null);
             URLClassLoader loader = new URLClassLoader(urls(classes, jar), parent)) {
            assertEquals(List.of("a.Alpha", "a.Outer$Inner", "z.Zeta"),
                    JkClassLoader.of(loader).findClassesHavingMainMethod());
        }
    }

    @Test
    void findClassesHavingMainMethod_noPublicOne_nonPublicOnesReturned() throws Exception {
        Path classes = compile("app", Map.of(
                "a/Hidden.java", "package a; class Hidden { public static void main(String[] a) {} }",
                "a/Plain.java", "package a; public class Plain {}"));

        try (URLClassLoader loader = new URLClassLoader(urls(classes), null)) {
            assertEquals(List.of("a.Hidden"), JkClassLoader.of(loader).findClassesHavingMainMethod());
        }
    }

    // JEP 512 main methods, only taken when no class has a classic one, and only in Java 25+ class files
    @Test
    void findClassesHavingMainMethod_java25MainMethods_fallback() throws Exception {
        Path classes = compile("app", Map.of(
                "a/Instance.java", "package a; public class Instance { void main() {} }",
                "a/PackageStatic.java", "package a; class PackageStatic { static void main(String[] args) {} }",
                "a/Old.java", "package a; public class Old { void main() {} }",
                "a/Plain.java", "package a; public class Plain {}"));
        markJava25(classes.resolve("a/Instance.class"));
        markJava25(classes.resolve("a/PackageStatic.class"));

        try (URLClassLoader loader = new URLClassLoader(urls(classes), null)) {
            assertEquals(List.of("a.Instance", "a.PackageStatic"),
                    JkClassLoader.of(loader).findClassesHavingMainMethod());
        }

        // A classic main method prevails
        Path classic = compile("classic", Map.of(
                "b/Classic.java", "package b; class Classic { public static void main(String[] args) {} }"));
        try (URLClassLoader loader = new URLClassLoader(urls(classes, classic), null)) {
            assertEquals(List.of("b.Classic"), JkClassLoader.of(loader).findClassesHavingMainMethod());
        }
    }

    @Test
    void findClassesMatchingAnnotations_publicClassesOfDirsAndJars_inheritedAnnotationsIncluded() throws Exception {
        Path annotationClasses = compile("ann", Map.of(
                "org/springframework/boot/autoconfigure/SpringBootApplication.java",
                "package org.springframework.boot.autoconfigure; import java.lang.annotation.*;\n"
                        + "@Retention(RetentionPolicy.RUNTIME) @Inherited public @interface SpringBootApplication {}",
                "a/Marker.java", "package a; import java.lang.annotation.*;\n"
                        + "@Retention(RetentionPolicy.RUNTIME) public @interface Marker {}"));
        Path jar = jar(compile("jar", Map.of(
                "j/JarApp.java", "package j; @org.springframework.boot.autoconfigure.SpringBootApplication"
                        + " public class JarApp {}"), annotationClasses), "app.jar", null);
        Path classes = compile("app", Map.of(
                "a/App.java", "package a; @org.springframework.boot.autoconfigure.SpringBootApplication"
                        + " public class App { public static void main(String[] args) {} }",
                "a/SubApp.java", "package a; public class SubApp extends App {}",
                "a/Hidden.java", "package a; @org.springframework.boot.autoconfigure.SpringBootApplication"
                        + " class Hidden {}",
                "a/Marked.java", "package a; @Marker public class Marked {}",
                "a/SubMarked.java", "package a; public class SubMarked extends Marked {}"), annotationClasses);

        try (URLClassLoader loader = new URLClassLoader(urls(classes, annotationClasses, jar), null)) {
            JkClassLoader jkClassLoader = JkClassLoader.of(loader);
            assertEquals(List.of("a.App", "a.SubApp", "j.JarApp"),
                    jkClassLoader.findClassesMatchingAnnotations(names -> names.contains(SPRING_BOOT_APP)));

            // @Marker is not @Inherited
            assertEquals(List.of("a.Marked"),
                    jkClassLoader.findClassesMatchingAnnotations(names -> names.contains("a.Marker")));
        }
    }

    @Test
    void getClasspath_parentsFirst_manifestClassPathFollowed_missingEntriesSkipped() throws Exception {
        Path parentDir = Files.createDirectories(dir.resolve("parent-classes"));
        Path referenced = jar(Files.createDirectories(dir.resolve("empty")), "referenced.jar", null);
        Path withManifest = jar(Files.createDirectories(dir.resolve("empty2")), "with-manifest.jar",
                "referenced.jar missing.jar");
        Path childDir = Files.createDirectories(dir.resolve("child-classes"));

        try (URLClassLoader parent = new URLClassLoader(urls(parentDir), null);
             URLClassLoader child = new URLClassLoader(urls(childDir, withManifest, dir.resolve("absent.jar")),
                     parent)) {
            List<Path> expected = Stream.of(parentDir, childDir, withManifest, referenced)
                    .map(path -> path.toAbsolutePath().normalize())
                    .collect(Collectors.toList());
            assertEquals(expected, JkClassLoader.of(child).getClasspath().toList());
        }
    }

    @Test
    void getClasspath_systemClassLoader_javaClassPathEntries() {
        List<Path> classpath = JkClassLoader.of(ClassLoader.getSystemClassLoader()).getClasspath().toList();
        Path location = Path.of(System.getProperty("java.class.path").split(java.io.File.pathSeparator)[0])
                .toAbsolutePath().normalize();
        assertTrue(!Files.exists(location) || classpath.contains(location), classpath.toString());
    }

    private Path compile(String name, Map<String, String> sources, Path... classpath) throws IOException {
        Path sourceDir = dir.resolve("src-" + name);
        Path classDir = Files.createDirectories(dir.resolve("classes-" + name));
        List<String> args = new ArrayList<>(List.of("-d", classDir.toString()));
        if (classpath.length > 0) {
            args.add("-cp");
            args.add(Stream.of(classpath).map(Path::toString)
                    .collect(Collectors.joining(java.io.File.pathSeparator)));
        }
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

    private Path jar(Path classDir, String name, String manifestClassPath) throws IOException {
        Path jar = dir.resolve(name);
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        if (manifestClassPath != null) {
            manifest.getMainAttributes().put(Attributes.Name.CLASS_PATH, manifestClassPath);
        }
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar), manifest);
             Stream<Path> files = Files.walk(classDir)) {
            for (Path file : files.filter(Files::isRegularFile).collect(Collectors.toList())) {
                out.putNextEntry(new JarEntry(classDir.relativize(file).toString().replace('\\', '/')));
                out.write(Files.readAllBytes(file));
                out.closeEntry();
            }
        }
        return jar;
    }

    // Same bytes, but marked as compiled for Java 25
    private static void markJava25(Path classFile) throws IOException {
        byte[] bytes = Files.readAllBytes(classFile);
        bytes[6] = 0;
        bytes[7] = 69;
        Files.write(classFile, bytes);
    }

    private static URL[] urls(Path... paths) throws IOException {
        URL[] result = new URL[paths.length];
        for (int i = 0; i < paths.length; i++) {
            result[i] = paths[i].toUri().toURL();
        }
        return result;
    }

    @Test
    void classPathEntries_wildcard_expandsToJarsOfDir() throws IOException {
        Path boot = Files.createDirectories(dir.resolve("boot"));
        Files.writeString(boot.resolve("b.jar"), "");
        Files.writeString(boot.resolve("a.JAR"), "");
        Files.writeString(boot.resolve("notes.txt"), "");
        Files.createDirectories(boot.resolve("sub.jar"));
        Path classes = dir.resolve("classes");

        List<Path> entries = ClassFiles.classPathEntries(String.join(java.io.File.pathSeparator,
                boot + java.io.File.separator + "*", "", classes.toString()));

        assertEquals(List.of(boot.resolve("a.JAR"), boot.resolve("b.jar"), classes), entries);
    }

    @Test
    void classPathEntries_wildcardOfMissingDir_empty() {
        assertEquals(List.of(), ClassFiles.classPathEntries(dir.resolve("missing") + java.io.File.separator + "*"));
    }

}
