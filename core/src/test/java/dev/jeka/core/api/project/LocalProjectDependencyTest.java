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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.jar.JarFile;

import static org.junit.jupiter.api.Assertions.*;

/** Three projects, 'app' depending on 'mid', which depends on 'lib'. Each build uses new instances, as a new command does. */
class LocalProjectDependencyTest {

    @TempDir
    Path dir;

    private Consumer<JkProject> libConfig = project -> { };

    private boolean incremental;

    @BeforeEach
    void writeSources() {
        write("lib", "Lib", "public class Lib { public int v() { return 1; } }");
        write("lib", "Other", "public class Other { }");
        write("mid", "Mid", "public class Mid { public Lib lib() { return new Lib(); } }");
        write("app", "App", "public class App { Object o = new Mid().lib().v(); }");
        write("app", "Alone", "public class Alone { }");
        write("app", "Alone2", "public class Alone2 { }");
        assertEquals(Set.of("App", "Alone", "Alone2"), compiledByApp());
    }

    @Test
    void methodBodyChanged_jarUpdated_dependersNotCompiled() throws IOException {
        byte[] before = jarEntry("lib", "p/Lib.class");
        write("lib", "Lib", "public class Lib { public int v() { return 2; } }");
        assertEquals(Set.of(), compiledByApp());
        assertFalse(Arrays.equals(before, jarEntry("lib", "p/Lib.class")));
    }

    @Test
    void nothingChanged_jarUntouched() throws IOException {
        FileTime time = Files.getLastModifiedTime(jar("lib"));
        assertEquals(Set.of(), compiledByApp());
        assertEquals(time, Files.getLastModifiedTime(jar("lib")));
    }

    @Test
    void signatureChanged_dependersCompiled() {
        write("lib", "Lib", "public class Lib { public long v() { return 1; } }");
        assertEquals(Set.of("App", "Alone", "Alone2"), compiledByApp());
        write("lib", "Lib", "public class Lib { public long w() { return 1; } }");
        assertThrows(IllegalStateException.class, this::compiledByApp);
    }

    // App uses Lib without naming it
    @Test
    void signatureChanged_incremental_onlyUsersCompiled() {
        incremental = true;
        write("app", "Alone", "public class Alone { int i; }");
        assertEquals(Set.of("App", "Alone", "Alone2"), compiledByApp());  // no state yet
        write("lib", "Lib", "public class Lib { public long v() { return 1; } }");
        assertEquals(Set.of("App"), compiledByApp());
        write("lib", "Other", "public class Other { public int i; }");
        assertEquals(Set.of(), compiledByApp());
        write("lib", "Lib", "public class Lib { }");
        assertThrows(IllegalStateException.class, this::compiledByApp);
    }

    // The runtime classpath is used to run the tests and the application, and to make fat jars
    @Test
    void runtimeClasspath_hasUpdatedJar() throws IOException {
        byte[] before = jarEntry("lib", "p/Lib.class");
        write("lib", "Lib", "public class Lib { public int v() { return 2; } }");
        assertTrue(app().pack.resolveRuntimeDependenciesAsFiles().contains(jar("lib")));
        assertFalse(Arrays.equals(before, jarEntry("lib", "p/Lib.class")));
    }

    @Test
    void fatJar_keptUntilClassesChange() throws IOException {
        Path library = dir.resolve("library.jar");
        Files.createDirectories(dir.resolve("library"));
        Files.writeString(dir.resolve("library/extra.txt"), "extra");
        JkPathTree.of(dir.resolve("library")).zipTo(library);
        libConfig = project -> {
            project.pack.setJarType(JkProjectPackaging.JarType.FAT);
            project.compilation.dependencies.add(library);
        };
        project("lib").pack.run();
        assertNotNull(jarEntry("lib", "extra.txt"));
        FileTime time = Files.getLastModifiedTime(jar("lib"));
        compiledByApp();
        assertEquals(time, Files.getLastModifiedTime(jar("lib")), "The fat jar has been replaced");

        write("lib", "Lib", "public class Lib { public int w() { return 1; } }");
        assertThrows(IllegalStateException.class, this::compiledByApp);
        project("lib").pack.run();  // makes the fat jar again
        assertNotNull(jarEntry("lib", "extra.txt"));
    }

    @Test
    void info_doesNotCompileTheOtherProjects() {
        write("lib", "Lib", "not java");
        assertFalse(app().getInfo().isEmpty());
    }

    private Set<String> compiledByApp() {
        Map<Path, FileTime> before = classTimes();
        app().compilation.run();
        Set<String> result = new TreeSet<>();
        classTimes().forEach((file, time) -> {
            if (!time.equals(before.get(file))) {
                result.add(file.getFileName().toString().replace(".class", ""));
            }
        });
        return result;
    }

    private Map<Path, FileTime> classTimes() {
        Map<Path, FileTime> result = new TreeMap<>();
        Path classDir = dir.resolve("app/jeka-output/classes");
        if (Files.isDirectory(classDir)) {
            for (Path file : JkPathTree.of(classDir).getFiles()) {
                try {
                    result.put(file, Files.getLastModifiedTime(file));
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }
        }
        return result;
    }

    private JkProject app() {
        JkProject lib = project("lib");
        JkProject mid = project("mid");
        mid.compilation.dependencies.add(lib.toDependency());
        JkProject app = project("app");
        app.compilation.dependencies.add(mid.toDependency());
        return app;
    }

    private JkProject project(String name) {
        JkProject project = JkProject.of().setBaseDir(dir.resolve(name));
        project.compilation.setIncremental(incremental);
        if (name.equals("lib")) {
            libConfig.accept(project);
        }
        return project;
    }

    private Path jar(String name) {
        return project(name).artifactLocator.getMainArtifactPath().toAbsolutePath();
    }

    private byte[] jarEntry(String name, String entry) throws IOException {
        try (JarFile jarFile = new JarFile(jar(name).toFile())) {
            return jarFile.getEntry(entry) == null ? null
                    : jarFile.getInputStream(jarFile.getEntry(entry)).readAllBytes();
        }
    }

    private void write(String project, String name, String content) {
        Path file = dir.resolve(project).resolve("src/main/java/p/" + name + ".java");
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, "package p; " + content);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

}
