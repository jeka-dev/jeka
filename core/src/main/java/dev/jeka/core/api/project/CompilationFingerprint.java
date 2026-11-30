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
import dev.jeka.core.api.utils.JkUtilsPath;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Computes digests to tell if a compilation is up to date: one for its inputs (sources, resources,
 * classpath, options...), one for its output dir. Both are stored in a file after a compilation;
 * the next compilation can be skipped when they still match.
 */
final class CompilationFingerprint {

    private final MessageDigest digest;

    private CompilationFingerprint() {
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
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
     * Adds the relative paths and the content of the files of the specified trees.
     * Content is used, rather than timestamps, as generated files may be rewritten identically on each run.
     */
    CompilationFingerprint addTreeContents(String label, JkPathTreeSet trees) {
        update(label);
        for (JkPathTree tree : trees.toList()) {
            update(tree.getRoot().toAbsolutePath().normalize().toString());
            if (!tree.exists()) {
                update("<missing>");
                continue;
            }
            for (Path relPath : sortedRelativeFiles(tree)) {
                update(relPath.toString());
                updateContent(tree.getRoot().resolve(relPath));
            }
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
                update("<missing>");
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
            update("<missing>");
            return this;
        }
        JkPathTree tree = JkPathTree.of(dir);
        for (Path relPath : sortedRelativeFiles(tree)) {
            update(relPath.toString());
            updateAttributes(dir.resolve(relPath));
        }
        return this;
    }

    String get() {
        return HexFormat.of().formatHex(digest.digest());
    }

    // The first line holds the input digest, the second the output one.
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

    static void write(Path file, String inputDigest, String outputDigest) {
        JkUtilsPath.createDirectories(file.getParent());
        try {
            Files.write(file, Arrays.asList(inputDigest, outputDigest), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static void delete(Path file) {
        JkUtilsPath.deleteIfExists(file);
    }

    private static List<Path> sortedRelativeFiles(JkPathTree tree) {
        try (Stream<Path> stream = tree.getRelativeFiles().stream()) {
            return stream.sorted().collect(Collectors.toList());
        }
    }

    private void update(String text) {
        digest.update(text.getBytes(StandardCharsets.UTF_8));
        digest.update((byte) 0);
    }

    private void updateContent(Path file) {
        byte[] buffer = new byte[8192];
        try (InputStream is = Files.newInputStream(file)) {
            int read;
            while ((read = is.read(buffer)) != -1) {
                digest.update(buffer, 0, read);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        digest.update((byte) 0);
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
