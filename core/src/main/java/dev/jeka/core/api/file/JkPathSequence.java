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

package dev.jeka.core.api.file;

import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.internal.utils.*;

import java.io.*;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.*;
import java.util.stream.Collectors;
import java.util.zip.ZipFile;

/**
 * An ordered sequence of file paths (folders or archives), such as a classpath. Each path is called an <i>entry</i>.<br/>
 * Instances of this class are immutable.
 *
 * @author Jerome Angibaud
 */
public final class JkPathSequence implements Iterable<Path>, Serializable {

    private static final long serialVersionUID = 1L;

    private static final String WILD_CARD = "*";

    private final transient List<Path> entries;  // Serialized through SerializedForm

    // ----- Constructors & factory methods --------------------------------

    private JkPathSequence(Collection<Path> entries) {
        super();
        this.entries = Collections.unmodifiableList(IterableUtils.listOf(entries));
    }

    /**
     * Creates a <code>JkPathSequence</code> from an <code>Iterable</code> of paths or from a single path.
     * @param paths The paths to include. As {@link Path} implements <code>Iterable&lt;Path&gt;</code>, this argument
     *              can be a single {@link Path}: it is then taken as a list holding only this path.
     */
    public static JkPathSequence of(Iterable<Path> paths) {
        return new JkPathSequence(PathUtils.disambiguate(paths));
    }

    /**
     * Creates an empty <code>JkPathSequence</code>.
     */
    public static JkPathSequence of() {
        return new JkPathSequence(Collections.emptyList());
    }

    /**
     * Reads the file at the specified path and returns the path sequence it contains.
     * The file content is expected to have been written by {@link JkPathSequence#writeTo}.
     *
     * @throws UncheckedIOException if the file does not exist.
     */
    public static JkPathSequence readFrom(Path path) {
        return JkPathSequence.ofPathString(JkPathFile.of(path).readAsString());
    }

    /**
     * Same as {@link #readFrom} but returns an empty {@link JkPathSequence} if the file does not exist.
     */
    public static JkPathSequence readFromQuietly(Path path) {
        if (!Files.exists(path)) {
            return JkPathSequence.of();
        }
        return JkPathSequence.ofPathString(JkPathFile.of(path).readAsString());
    }

    /**
     * Creates a <code>JkPathSequence</code> from a string of paths separated with the platform path separator
     * (';' on Windows, ':' on Unix). Blank items are ignored.
     */
    public static JkPathSequence ofPathString(String pathString) {
        List<Path> paths = Arrays.stream(pathString.split(File.pathSeparator))
                .filter(item -> !StringUtils.isBlank(item))
                .map(Paths::get)
                .collect(Collectors.toList());
        return JkPathSequence.of(paths);
    }

    /**
     * Creates a <code>JkPathSequence</code> from a base directory and a string of paths separated with the platform
     * path separator (';' on Windows, ':' on Unix). Relative paths are resolved against the base directory.
     */
    public static JkPathSequence of(Path baseDir, String relativePathsAsString) {
        final String[] paths = relativePathsAsString.split(File.pathSeparator);
        final List<Path> result = new LinkedList<>();
        for (final String path : paths) {
            Path file = Paths.get(path);
            if (!file.isAbsolute()) {
                file = baseDir.resolve(path);
            }
            result.add(file);
        }
        return of(result);
    }

    /**
     * Creates a <code>JkPathSequence</code> from the specified entries.
     */
    public static JkPathSequence of(Path path1, Path path2, Path... others) {
        return JkPathSequence.of(IterableUtils.listOf2orMore(path1, path2, others));
    }

    /**
     * Returns the classpath of the current JVM, as given by
     * <code>System.getProperty("java.class.path")</code>. Entries ending with '*' are expanded to the jars of
     * their folder.
     */
    public static JkPathSequence ofSysPropClassPath() {
        final List<Path> files = new LinkedList<>();
        final String classpath = System.getProperty("java.class.path");
        final String[] classpathEntries = classpath.split(File.pathSeparator);
        for (final String classpathEntry : classpathEntries) {
            files.addAll(resolveWildCard(classpathEntry));
        }
        return JkPathSequence.of(files);
    }

    // --------------------------- cleaning ----------------------------------------

    /**
     * Returns a <code>JkPathSequence</code> identical to this one but without duplicates.
     * When a path appears more than once, only its first occurrence is kept.
     */
    public JkPathSequence withoutDuplicates() {
        final List<Path> files = new LinkedList<>();
        for (final Path file : this.entries) {
            if (!files.contains(file)) {
                files.add(file);
            }
        }
        return new JkPathSequence(files);
    }

    /**
     * Returns a <code>JkPathSequence</code> with the same entries, each one normalized
     * (see {@link Path#normalize()}).
     */
    public JkPathSequence normalized() {
        return JkPathSequence.of(entries.stream().map(Path::normalize).collect(Collectors.toList()));
    }

    // -------------------------- iterate -----------------------------------------

    /**
     * Returns the entries of this sequence as an unmodifiable list.
     */
    public List<Path> toList() {
        return entries;
    }

    /**
     * Returns the entry at the specified index.
     */
    public Path getElement(int index) {
        return entries.get(index);
    }

    /**
     * Returns <code>true</code> if this sequence has no entry.
     */
    public boolean isEmpty() {
        return entries.isEmpty();
    }

    @Override
    public Iterator<Path> iterator() {
        return entries.iterator();
    }

    // ------------------------------ withers and adders ------------------------------------

    /**
     * @see #andPrepend(Iterable)
     */
    public JkPathSequence andPrepend(Path path1, Path path2, Path... entries) {
        return andPrepend(IterableUtils.listOf2orMore(path1, path2, entries));
    }

    /**
     * Returns a <code>JkPathSequence</code> made of the specified entries followed by the sequence entries of this object.
     *
     * @param paths The paths to prepend. As {@link Path} implements <code>Iterable&lt;Path&gt;</code>, this argument
     *              can be a single {@link Path}: it is then taken as a list holding only this path.
     */
    public JkPathSequence andPrepend(Iterable<Path> paths) {
        final List<Path> result = PathUtils.disambiguate(paths);
        result.addAll(entries);
        return new JkPathSequence(result);
    }

    /**
     * @see #and(Iterable)
     */
    public JkPathSequence and(Path path1, Path path2, Path... others) {
        return and(IterableUtils.listOf2orMore(path1, path2, others));
    }

    /**
     * Returns a <code>JkPathSequence</code> made of, in the order, the entries of this
     * one plus the specified ones.
     */
    public JkPathSequence and(Iterable<Path> otherEntries) {
        final List<Path> result = PathUtils.disambiguate(otherEntries);
        result.addAll(0, entries);
        return new JkPathSequence(result);
    }

    // --------------- Misc ------------------------

    /**
     * Returns an identical path sequence but replacing relative paths with absolute paths resolved from the
     * specified base directory.
     */
    public JkPathSequence resolvedTo(Path baseDir) {
        return JkPathSequence.of(entries.stream()
                .map(baseDir::resolve)
                .collect(Collectors.toList()));
    }

    /**
     * Returns an identical path sequence but with each path made relative to the working directory, when possible.
     */
    public JkPathSequence relativizeFromWorkingDir() {
        return JkPathSequence.of(entries.stream()
                .map(PathUtils::relativizeFromWorkingDir)
                .collect(Collectors.toList()));
    }

    /**
     * Returns the paths joined with ';' on Windows and ':' on Unix.
     */
    public String toPath() {
        return String.join(File.pathSeparator, entries.stream()
                .map(Path::toString)
                .collect(Collectors.toList()));
    }

    /**
     * Returns the paths joined with ':', whatever the platform.
     */
    public String toColonSeparatedPath() {
        return String.join(":", entries.stream().map(Path::toString).collect(Collectors.toList()));
    }

    /**
     * Returns the paths one per line, each prefixed with the specified margin.
     */
    public String toPathMultiLine(String margin) {
        return String.join("\n", entries.stream().map(path -> margin + path.toString()).collect(Collectors.toList()));
    }

    /**
     * Returns the entries as a set, keeping their order.
     */
    public Set<Path> toSet() {
        return new LinkedHashSet<>(this.entries);
    }

    /**
     * Returns the entries as an array of URLs.
     */
    public URL[] toUrls() {
        List<URL> urls = entries.stream().map(PathUtils::toUrl).collect(Collectors.toList());
        return urls.toArray(new URL[0]);
    }

    /**
     * Returns <code>true</code> if at least one entry does not exist on the file system.
     */
    public boolean hasNonExisting() {
        return this.entries.stream().anyMatch(path -> !Files.exists(path));
    }

    /**
     * Returns the entries that do not exist on the file system.
     */
    public List<Path> getNonExistingFiles() {
        return this.entries.stream().filter(path -> !Files.exists(path)).collect(Collectors.toList());
    }

    /**
     * Returns the first entry (folder or jar) of this sequence containing the specified class, or an empty optional
     * if none does.
     *
     * @param className The fully qualified name of the class.
     */
    public Optional<Path> findEntryContainingClass(String className) {
        return Optional.ofNullable(entryContainingClassOrNull(className));
    }

    private Path entryContainingClassOrNull(String className) {
        final String path = toFilePath(className);
        for (final Path file : entries) {
            if (!Files.exists(file)) {
                continue;
            }
            if (Files.isDirectory(file)) {
                if (Files.exists(file.resolve(path))) {
                    return file;
                }
            } else {
                final ZipFile zipFile = ZipUtils.getZipFile(file.toFile());
                if (zipFile.getEntry(path) != null) {
                    IOUtils.closeQuietly(zipFile);
                    return file;
                }
                IOUtils.closeQuietly(zipFile);
            }
        }
        return null;
    }

    /**
     * Writes this sequence to the specified file, replacing its content. The file can be read back with
     * {@link #readFrom(Path)}.
     */
    public void writeTo(Path path) {
        JkPathFile.of(path).createIfNotExists().write(toPath(), StandardOpenOption.TRUNCATE_EXISTING);
    }

    @Override
    public String toString() {
        return toPath();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        final JkPathSequence paths = (JkPathSequence) o;
        return entries.equals(paths.entries);
    }

    @Override
    public int hashCode() {
        return entries.hashCode();
    }

    // Serialized as a SerializedForm: Path is not serializable, and setting the final field on reading would need
    // reflection, which JDK 26 warns about (JEP 500).
    private Object writeReplace() {
        return new SerializedForm(PathUtils.toFiles(entries));
    }

    private void readObject(ObjectInputStream ois) throws InvalidObjectException {
        throw new InvalidObjectException("A JkPathSequence is read from its SerializedForm.");
    }

    private static final class SerializedForm implements Serializable {

        private static final long serialVersionUID = 1L;

        private final List<File> files;

        SerializedForm(List<File> files) {
            this.files = new ArrayList<>(files);
        }

        private Object readResolve() {
            return JkPathSequence.of(PathUtils.toPaths(files));
        }
    }

    private static List<Path> resolveWildCard(String candidatePath) {
        final List<Path> result = new LinkedList<>();
        if (candidatePath.endsWith(WILD_CARD)) {
            final String candidateFolder = StringUtils.substringBeforeFirst(candidatePath, WILD_CARD);
            final Path parent = Paths.get(candidateFolder);
            if (!Files.exists(parent)) {
                JkLog.verbose("File %s does not exist : classpath entry %s will be ignored.", parent, candidateFolder);
            } else {
                result.addAll(JkPathTree.of(parent).andMatching(true,"**.jar").getFiles());
            }
        } else {
            result.add(Paths.get(candidatePath));
        }
        return result;
    }

    private static String toFilePath(String className) {
        return className.replace('.', '/').concat(".class");
    }

}
