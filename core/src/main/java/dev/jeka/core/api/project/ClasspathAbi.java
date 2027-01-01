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

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.Manifest;

/**
 * What javac sees of a classpath: the {@link ClassAbi ABI} of the classes of its directories, and the attributes of its jars.
 * The other files of the directories are ignored, except Java sources: javac also looks for them there. The jars of the
 * other projects of the build are read as directories.
 * <p>
 * The classes are grouped by simple name of top-level class, whatever their package: sources are linked to them by the names
 * they hold.
 */
final class ClasspathAbi {

    private static final String CLASS_EXT = ".class";

    // Each module depending on another one reads its jar
    private static final Map<Path, JarAbi> JARS = new ConcurrentHashMap<>();

    private final CompilationFingerprint structure = CompilationFingerprint.of();

    private final Map<String, CompilationFingerprint> contents = new TreeMap<>();

    private final Map<String, Set<String>> words = new HashMap<>();

    private final Set<Path> projectJars;

    private ClasspathAbi(Set<Path> projectJars) {
        this.projectJars = projectJars;
    }

    /**
     * @param projectJars the jars to read, as absolute paths. The others only change when their version does.
     */
    static ClasspathAbi read(Iterable<Path> classpath, Iterable<Path> modulePath, Set<Path> projectJars) {
        ClasspathAbi result = new ClasspathAbi(projectJars);
        result.structure.addText("path", "class");
        classpath.forEach(result::addEntry);
        result.structure.addText("path", "module");
        modulePath.forEach(result::addEntry);
        return result;
    }

    /**
     * Digest of all.
     */
    String digest() {
        CompilationFingerprint result = CompilationFingerprint.of().addText("structure", structure.get());
        contents.forEach((name, content) -> result.addText(name, content.get()));
        return result.get();
    }

    /**
     * Digest of all but the content of the groups: it changes when a top-level class is added or removed.
     */
    String structureDigest() {
        return structure.get();
    }

    /**
     * Digests of the groups, by name.
     */
    Map<String, String> groups() {
        Map<String, String> result = new TreeMap<>();
        contents.forEach((name, content) -> result.put(name, content.get()));
        return result;
    }

    /**
     * Returns the specified groups, and those whose ABI refers to them, directly or not: a source can use a class that it
     * doesn't name, but only through the ABI of a class that it names.
     */
    Set<String> withDependents(Set<String> groups) {
        Map<String, Set<String>> users = new HashMap<>();
        words.forEach((user, names) -> names.stream()
                .filter(contents::containsKey)
                .forEach(name -> users.computeIfAbsent(name, key -> new HashSet<>()).add(user)));
        Set<String> result = new TreeSet<>(groups);
        Deque<String> toVisit = new ArrayDeque<>(groups);
        while (!toVisit.isEmpty()) {
            for (String user : users.getOrDefault(toVisit.pop(), Set.of())) {
                if (result.add(user)) {
                    toVisit.push(user);
                }
            }
        }
        return result;
    }

    private void addEntry(Path entry) {
        Path path = entry.toAbsolutePath().normalize();
        if (projectJars.contains(path) && path.toString().endsWith(".jar") && Files.isRegularFile(path)) {
            addJar(path);
            return;
        }
        if (!Files.isDirectory(path)) {
            structure.addClasspath("file", List.of(path));
            return;
        }
        structure.addText("dir", path);
        Map<String, Path> classFiles = new TreeMap<>();
        for (Path file : JkPathTree.of(path).getFiles()) {
            String name = path.relativize(file).toString().replace('\\', '/');
            if (name.endsWith(CLASS_EXT)) {
                classFiles.put(name.substring(0, name.length() - CLASS_EXT.length()), file);
            } else if (name.endsWith(".java")) {
                structure.addText(name, CompilationFingerprint.checksum(content(file)));
            }
        }
        classFiles.forEach((name, file) ->
                readClass(name, content(file), classFiles.keySet()).forEach(this::add));
    }

    private void addJar(Path path) {
        structure.addText("jar", path);
        String state = CompilationFingerprint.of().addFileAttributes("jar", List.of(path)).get();
        JarAbi jarAbi = JARS.get(path);
        if (jarAbi == null || !jarAbi.state.equals(state)) {
            jarAbi = new JarAbi(state, readJar(path));
            JARS.put(path, jarAbi);
        }
        jarAbi.items.forEach(this::add);
    }

    private static List<Item> readJar(Path path) {
        List<Item> result = new ArrayList<>();
        Map<String, byte[]> classFiles = new TreeMap<>();
        try (JarFile jar = new JarFile(path.toFile(), false)) {
            Manifest manifest = jar.getManifest();
            if (manifest != null) {  // what javac reads of it
                for (String name : List.of("Class-Path", "Automatic-Module-Name", "Multi-Release")) {
                    result.add(Item.ofStructure(name, manifest.getMainAttributes().getValue(name)));
                }
            }
            for (JarEntry entry : Collections.list(jar.entries())) {
                String name = entry.getName();
                if (name.endsWith(CLASS_EXT) || name.endsWith(".java")) {
                    byte[] content = jar.getInputStream(entry).readAllBytes();
                    if (name.endsWith(CLASS_EXT)) {
                        classFiles.put(name.substring(0, name.length() - CLASS_EXT.length()), content);
                    } else {
                        result.add(Item.ofStructure(name, CompilationFingerprint.checksum(content)));
                    }
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        classFiles.forEach((name, content) -> result.addAll(readClass(name, content, classFiles.keySet())));
        return result;
    }

    private static List<Item> readClass(String name, byte[] content, Set<String> allNames) {
        Optional<ClassAbi.Abi> abi = ClassAbi.read(content);
        if (abi.isEmpty() || name.endsWith("package-info")) {  // can affect any source
            return List.of(Item.ofStructure(name, CompilationFingerprint.checksum(content)));
        }
        if (abi.get().isEmpty()) {  // a local class: it can come and go
            return List.of();
        }
        String topLevel = JavaNames.prefixes(name).stream().filter(allNames::contains).findFirst().orElse(name);
        String group = topLevel.substring(topLevel.lastIndexOf('/') + 1);
        Item item = new Item(group, name, CompilationFingerprint.checksum(abi.get().bytes()), abi.get().names());
        return topLevel.equals(name) ? List.of(Item.ofStructure("class", name), item) : List.of(item);
    }

    private void add(Item item) {
        if (item.group == null) {
            structure.addText(item.name, item.value);
            return;
        }
        contents.computeIfAbsent(item.group, key -> CompilationFingerprint.of()).addText(item.name, item.value);
        words.computeIfAbsent(item.group, key -> new HashSet<>()).addAll(item.words);
    }

    private static byte[] content(Path file) {
        try {
            return Files.readAllBytes(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * What a class or another file adds to the ABI.
     *
     * @param group <code>null</code> for the structure.
     */
    private record Item(String group, String name, String value, Set<String> words) {

        static Item ofStructure(String name, String value) {
            return new Item(null, name, value, Set.of());
        }
    }

    private record JarAbi(String state, List<Item> items) {
    }

}
