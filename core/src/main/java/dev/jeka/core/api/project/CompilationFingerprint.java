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
import dev.jeka.core.api.file.JkPathTreeSet;
import dev.jeka.core.internal.utils.PathUtils;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Computes digests to tell if a compilation, or the creation of the main jar, is up to date: one for its inputs
 * (sources, resources, classpath, options...), one for its output. Both are stored in a file after the work;
 * the next run can skip it when they still match.
 * <p>
 * File trees are digested with {@link JkPathTree#checksum(String)}: that is the public API to use for
 * similar checks, e.g. to skip a source generation when its inputs are unchanged.
 */
final class CompilationFingerprint {

    private static final String ALGORITHM = "SHA-256";

    private static final String MISSING = "<missing>";

    // Digested in get(): a MessageDigest is not thread-safe, so it is not kept in a field.
    private final List<String> parts = new ArrayList<>();

    private CompilationFingerprint() {
    }

    static CompilationFingerprint of() {
        return new CompilationFingerprint();
    }

    CompilationFingerprint addText(String label, Object value) {
        update(label);
        update(String.valueOf(value));
        return this;
    }

    /**
     * Adds the location of the specified trees, and the checksum of their files (relative paths and contents).
     * Content is used, rather than timestamps, as generated files may be rewritten identically on each run.
     */
    CompilationFingerprint addTreeContents(String label, JkPathTreeSet trees) {
        update(label);
        for (JkPathTree tree : trees.toList()) {
            update(tree.getRoot().toAbsolutePath().normalize().toString());
            update(tree.exists() ? tree.checksum(ALGORITHM) : MISSING);
        }
        return this;
    }

    /**
     * Adds the entries of the specified classpath. Directories are digested on their content,
     * files (jars) on their path, size and last-modified time.
     */
    CompilationFingerprint addClasspath(String label, Iterable<Path> entries) {
        update(label);
        for (Path entry : entries) {
            Path path = entry.toAbsolutePath().normalize();
            update(path.toString());
            if (Files.isDirectory(path)) {
                addTreeContents("dir", JkPathTreeSet.ofRoots(path));
            } else if (Files.exists(path)) {
                updateAttributes(path);
            } else {
                update(MISSING);
            }
        }
        return this;
    }

    /**
     * Same as {@link #addClasspath(String, Iterable)}, but the class files of the directories are digested on their
     * {@link ClassAbi ABI}. The other files are ignored, except Java sources: javac also looks for them there.
     */
    CompilationFingerprint addClasspathAbi(String label, Iterable<Path> entries) {
        update(label);
        for (Path entry : entries) {
            Path path = entry.toAbsolutePath().normalize();
            if (!Files.isDirectory(path)) {
                addClasspath("file", List.of(path));
                continue;
            }
            update(path.toString());
            for (Path relPath : sortedRelativeFiles(JkPathTree.of(path))) {
                addAbi(path, relPath);
            }
        }
        return this;
    }

    /**
     * Adds the relative paths, sizes and last-modified times of the files of the specified dir.
     */
    CompilationFingerprint addTreeAttributes(String label, Path dir) {
        update(label);
        if (!Files.isDirectory(dir)) {
            update(MISSING);
            return this;
        }
        JkPathTree tree = JkPathTree.of(dir);
        for (Path relPath : sortedRelativeFiles(tree)) {
            update(relPath.toString());
            updateAttributes(dir.resolve(relPath));
        }
        return this;
    }

    /**
     * Adds the paths, sizes and last-modified times of the specified files.
     */
    CompilationFingerprint addFileAttributes(String label, Iterable<Path> files) {
        update(label);
        for (Path file : files) {
            update(file.toString());
            updateAttributes(file);
        }
        return this;
    }

    static String checksum(byte[] content) {
        return HexFormat.of().formatHex(newDigest().digest(content));
    }

    String get() {
        MessageDigest digest = newDigest();
        for (String part : parts) {
            digest.update(part.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0);
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    // The first line holds the input digest, the second the output one. A third one can hold the input digest based on
    // the ABI of the classpath.
    static List<String> read(Path file) {
        if (!Files.isRegularFile(file)) {
            return List.of();
        }
        try {
            return Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (IOException | UncheckedIOException e) {
            return List.of();
        }
    }

    static void write(Path file, String... digests) {
        PathUtils.createDirectories(file.getParent());
        try {
            Files.write(file, Arrays.asList(digests), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static void delete(Path file) {
        PathUtils.deleteIfExists(file);
    }

    private static List<Path> sortedRelativeFiles(JkPathTree tree) {
        return tree.getFiles().stream().map(tree.getRoot()::relativize).sorted().collect(Collectors.toList());
    }

    private void addAbi(Path dir, Path relPath) {
        String name = relPath.toString();
        if (!name.endsWith(".class") && !name.endsWith(".java")) {
            return;
        }
        byte[] content;
        try {
            content = Files.readAllBytes(dir.resolve(relPath));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        byte[] abi = name.endsWith(".class") ? ClassAbi.read(content).orElse(content) : content;
        if (abi.length > 0) {  // empty for a local class: it can come and go
            update(name);
            update(checksum(abi));
        }
    }

    private static MessageDigest newDigest() {
        try {
            return MessageDigest.getInstance(ALGORITHM);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private void update(String text) {
        parts.add(text);
    }

    private void updateAttributes(Path file) {
        try {
            BasicFileAttributes attributes = Files.readAttributes(file, BasicFileAttributes.class);
            update(attributes.size() + ":" + attributes.lastModifiedTime().toMillis());
        } catch (IOException e) {
            update("<unreadable>");
        }
    }

}
