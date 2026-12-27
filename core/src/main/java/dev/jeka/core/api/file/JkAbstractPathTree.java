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

import dev.jeka.core.internal.function.StreamDecorator;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.internal.utils.PathUtils;
import dev.jeka.core.internal.utils.SystemUtils;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

import static java.nio.file.StandardWatchEventKinds.*;

/**
 * Provides a view on the files and sub-folders of a directory or of a zip file. A
 * <code>JkPathTree</code> may have include/exclude filters to select the files it contains.<br/>
 * The files <i>contained</i> in a {@link JkAbstractPathTree} are all the files of its root directory
 * and subdirectories that match its filter.
 *
 * @param <T> The concrete type, returned by the fluent methods.
 *
 * @author Jerome Angibaud
 */
public abstract class JkAbstractPathTree<T extends JkAbstractPathTree<T>> {

    protected final Supplier<Path> rootSupplier;

    private final JkPathMatcher matcher;

    /**
     * Creates a tree whose root is given lazily by the specified supplier, and filtered by the specified matcher.
     */
    protected JkAbstractPathTree(Supplier<Path> rootSupplier, JkPathMatcher matcher) {
        this.rootSupplier = rootSupplier;
        this.matcher = matcher;
    }

    /**
     * Creates an instance of the concrete type with the specified root and matcher. Subclasses override it
     * so that the fluent methods return their own type.
     */
    protected abstract T newInstance(Supplier<Path> pathSupplier, JkPathMatcher pathMatcher);

    /**
     * Returns a copy of this tree with the specified root, keeping the same matcher.
     */
    protected T withRoot(Path newRoot) {
        return newInstance(() -> newRoot, this.matcher);
    }

    /**
     * Returns the root directory. For a zip archive, it returns a directory entry within the archive.
     */
    public Path getRoot() {
        return rootSupplier.get();
    }

    /**
     * Returns the filter defined on this {@link JkAbstractPathTree}, never <code>null</code>.
     */
    public JkPathMatcher getMatcher() {
        return matcher;
    }

    /**
     * Returns <code>true</code> if this tree has a filter other than {@link JkPathMatcher#ACCEPT_ALL}.
     */
    public boolean  hasFilter() {
        return matcher != JkPathMatcher.ACCEPT_ALL;
    }

    // ------------------------------- functional ---------------------------------

    private Predicate<Path> excludeRootFilter() {
        return path -> !path.equals(getRoot());
    }

    private Function<Path, Path> relativePathFunction() {
        return path ->  getRoot().relativize(path);
    }

    /**
     * A decorator of <code>Stream&lt;Path&gt;</code> providing operations specific to path trees.
     */
    public class JkPathTreeStream extends StreamDecorator<Path> {

        private JkPathTreeStream(Stream<Path> stream) {
            super(stream);
        }

        /**
         * Transforms the paths to paths relative to the root dir of the tree.
         */
        public JkPathTreeStream relativizeFromRoot() {
            return new JkPathTreeStream(map(relativePathFunction()));
        }

        /**
         * Removes directories from the stream.
         */
        public JkPathTreeStream excludeDirectories() {
            return new JkPathTreeStream(this.filter(path -> !Files.isDirectory(path)));
        }
    }

    // ------------------------- check exists --------------------------------------

    /**
     * Returns <code>true</code> if the root directory exists.
     */
    public boolean exists() {
        return Files.exists(getRoot());
    }

    /**
     * Creates the root directory if it does not exist.
     */
    public T createIfNotExists() {
        if (!Files.exists(getRoot())) {
            PathUtils.createDirectories(getRoot());
        }
        return (T) this;
    }


    // ----------------------- iterate over files ---------------------------------------------------

    /**
     * Returns a stream of the paths of this tree that match its filter. The result contains folders,
     * including the root if it matches. Returns an empty stream if the root does not exist.
     * <p>
     * The tree is traversed using a <i>depth-first</i> algorithm.
     * <p>
     * The returned paths are <b>not</b> relative to the root of this tree.
     * <p>
     * The returned stream provides means to keep only files, and to transform paths to
     * paths relative to the root dir.
     *
     * @param options Options used to walk the file tree, such as {@link FileVisitOption#FOLLOW_LINKS}.
     */
    public JkPathTreeStream stream(FileVisitOption ...options) {
        if(!exists()) {
            return new JkPathTreeStream(Stream.of());
        }
        final JkPathMatcher pathMatcher = JkPathMatcher.of(this.matcher);
        Path root = getRoot().toString().isEmpty() ? Paths.get(".") : getRoot();
        Stream<Path> pathSteam = PathUtils.walk(root, options)
                .filter(path -> pathMatcher.matches(root.relativize(path)));
        return new JkPathTreeStream(pathSteam);
    }

    /**
     * Same as {@link #stream(FileVisitOption...)} but using a <i>breadth-first</i>
     * traversal algorithm.
     */
    public JkPathTreeStream streamBreadthFirst() {
        if(!exists()) {
            return new JkPathTreeStream(Stream.of());
        }
        final JkPathMatcher pathMatcher = JkPathMatcher.of(this.matcher);
        Path root = getRoot().toString().isEmpty() ? Paths.get(".") : getRoot();
        Stream<Path> pathSteam = breadthFirstTraversal(getRoot())
                .filter(path -> pathMatcher.matches(root.relativize(path)));
        return new JkPathTreeStream(pathSteam);
    }



    /**
     * Returns the paths returned by {@link #stream(FileVisitOption...)}, excluding directories.
     */
    public List<Path> getFiles() {
        try (Stream<Path> stream = stream()) {
            return stream
                    .filter(JkPathMatcher.ofNoDirectory().toPredicate())
                    .collect(Collectors.toList());
        }
    }


    // ---------------------- Navigate -----------------------------------------------------------



    /**
     * Returns a tree whose root is the specified path, relative to the root of this tree.
     * The returned tree keeps the filter of this tree.
     *
     * @throws IllegalArgumentException if the specified path exists and is not a directory.
     */
    public T goTo(String relativePath) {
        final Path path = getRoot().resolve(relativePath).normalize();
        if (Files.exists(path) && !Files.isDirectory(path)) {
            throw new IllegalArgumentException(getRoot() + "/" + relativePath + " is not a directory");
        }
        return withRoot(path);
    }

    /**
     * Assuming the root folder is relative, returns an identical {@link JkAbstractPathTree}
     * whose root is <code>[specified new root]/[former root]</code>.
     */
    public T resolvedTo(Path newRoot) {
        final Path path = newRoot.resolve(getRoot()).normalize();
        return withRoot(path);
    }

    /**
     * Returns the specified relative path resolved against the root of this tree.
     */
    public Path get(String relativePath) {
        return getRoot().resolve(relativePath);
    }

    // ----------------------- Write in ----------------------------------------------------------------


    /**
     * Copies the content of the specified directory to the root of this tree. The directory itself is not copied.
     */
    public T importDir(Path dirToCopy, CopyOption... copyOptions) {
        return importTree(JkPathTree.of(dirToCopy), copyOptions);
    }

    /**
     * Copies the files of the specified tree to the root of this one, creating the root if needed.
     * The structure of the specified tree is preserved.
     * The root of the specified tree itself is not part of the copied content.
     */
    public T importTree(JkAbstractPathTree<?> tree, CopyOption... copyOptions) {
        createIfNotExists();
        if (tree.exists()) {
            tree.stream()
                    .filter(excludeRootFilter())
                    .forEach(object -> {
                        Path path = (Path) object;
                        Path target = this.getRoot().resolve(tree.getRoot().relativize(path).toString());
                        if (Files.isDirectory(path)) {
                            PathUtils.createDirectories(target);
                        } else {
                            PathUtils.copy(path, target, copyOptions);
                        }
                    });
        }
        return (T) this;
    }

    /**
     * Copies the specified files to the root of this tree, keeping their file names. The copy is not recursive.
     */
    public T importFiles(Iterable<Path> files, CopyOption ... copyOptions) {
        createIfNotExists();
        Iterable<Path> paths = PathUtils.disambiguate(files);
        for (final Path file : paths) {
            // As a string: the file may be in another file system than this tree, such as a zip
            PathUtils.copy(file, getRoot().resolve(file.getFileName().toString()), copyOptions);
        }
        return (T) this;
    }

    /**
     * Copies the specified file to the specified path, relative to the root of this tree. Missing parent
     * directories are created.
     */
    public T importFile(Path src, String targetName, StandardCopyOption ... copyOptions) {
        createIfNotExists();
        Path parentTarget = getRoot().resolve(targetName).getParent();
        if (parentTarget != null && !Files.exists(parentTarget)) {
            PathUtils.createDirectories(parentTarget);
        }
        PathUtils.copy(src, getRoot().resolve(targetName), copyOptions);
        return (T) this;
    }

    /**
     * Deletes the files and folders of this tree that match its filter. The root is kept, and so are
     * folders that are not empty after the deletion.
     * <p>
     * On Windows, read-only files are deleted too, as on other systems, and a file used by another program is waited for
     * up to 2 seconds. The deletion fails if the file is still in use.
     */
    public T deleteContent() {
        if (!Files.exists(getRoot())) {
            return (T) this;
        }
        PathUtils.walkFileTree(getRoot(), new SimpleFileVisitor<Path>() {

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                return visitFile(file);
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException exc) {
                return visitDir(dir);
            }

            private FileVisitResult visitFile(Path path) {
                if (matcher.matches(getRoot().relativize(path))) {
                    PathUtils.deleteFile(path);
                }
                return FileVisitResult.CONTINUE;
            }

            private FileVisitResult visitDir(Path path) {
                if (!PathUtils.isSameFile(getRoot(), path) && matcher.matches(getRoot().relativize(path))
                        && PathUtils.listDirectChildren(path).isEmpty()) {
                    PathUtils.deleteFile(path);
                }
                return FileVisitResult.CONTINUE;
            }

        });
        return (T) this;
    }

    /**
     * Deletes the root directory of this tree, with all its content, whatever the filter.
     * Does nothing if the root does not exist.
     * <p>
     * On Windows, read-only files are deleted too, as on other systems, and a file used by another program is waited for
     * up to 2 seconds. The deletion fails if the file is still in use.
     */
    public T deleteRoot() {
        if (!Files.exists(getRoot())) {
            return (T) this;
        }
        withMatcher(JkPathMatcher.ACCEPT_ALL).deleteContent();
        PathUtils.deleteFile(getRoot());
        return (T) this;
    }

    /**
     * Same as {@link #deleteRoot()}.
     */
    public T deleteRootIfExists() {
        if (Files.exists(getRoot())) {
            deleteRoot();
        }
        return (T) this;
    }

    // ----------------------- Write out ----------------------------------------------------------------

    /**
     * Zips the content of this tree to the specified destination file. If the destination file
     * already exists, the content of this tree is added to the archive, replacing the entries having the same path.
     */
    public T zipTo(Path destination) {
        if (destination.getParent() != null) {
            PathUtils.createDirectories(destination.getParent());
        }
        try (Stream<Path> stream = this.stream();
             PathUtils.ZipRoot zipRoot = PathUtils.zipRoot(destination)) {

            stream.filter(excludeRootFilter()).forEach(path -> {
                Path zipEntry = zipRoot.get().resolve(getRoot().relativize(path).toString());
                if (!Files.exists(zipEntry) || !Files.isDirectory(zipEntry)) {
                    PathUtils.createDirectories(zipEntry.getParent());
                    PathUtils.copy(path, zipEntry, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
                }
            });
        }
        return (T) this;
    }

    /**
     * Copies the files of this {@link JkAbstractPathTree} to the specified directory, keeping their relative paths.
     * The destination directory is created if needed.
     *
     * @return This object, as {@link JkPathTreeSet#copyTo(Path, CopyOption...)}.
     */
    @SuppressWarnings("unchecked")
    public T copyTo(Path destinationDir, CopyOption ... copyOptions) {
        if (!Files.exists(destinationDir)) {
            PathUtils.createDirectories(destinationDir);
        }
        PathUtils.copyDirContent(getRoot(), destinationDir, matcher, copyOptions);
        return (T) this;
    }

    /**
     * Copies a single file of this {@link JkAbstractPathTree} to the specified directory, keeping its file name.
     * @param sourcePath The path of the source file, relative to the root of this tree.
     */
    public void copyFile(String sourcePath, Path destinationDir, CopyOption ... copyOptions) {
        if (!Files.exists(destinationDir)) {
            PathUtils.createDirectories(destinationDir);
        }
        Path source = get(sourcePath);
        Path dest = destinationDir.getFileSystem().getPath(destinationDir + "/" + source.getFileName());
        PathUtils.copy(source, dest, copyOptions);
    }

    // ------------------------- Filter ----------------------------------------------

    /**
     * Returns a copy of this {@link JkAbstractPathTree} whose filter is the current one combined (logical AND) with
     * the specified matcher.
     */
    public T andMatcher(PathMatcher pathMatcher) {
        return withMatcher(this.matcher.and(pathMatcher));
    }

    /**
     * Returns a copy of this {@link JkAbstractPathTree} with its matcher replaced by the specified one.
     */
    public T withMatcher(PathMatcher pathMatcher) {
        return newInstance(rootSupplier, pathMatcher instanceof JkPathMatcher jkPathMatcher ? jkPathMatcher
                : JkPathMatcher.of(pathMatcher));
    }

    /**
     * Returns a copy of this {@link JkAbstractPathTree} with its filter restricted by the specified glob patterns.
     *
     * @param positive If <code>true</code>, keeps only paths matching one of the patterns; if <code>false</code>,
     *                 excludes paths matching any of the patterns.
     */
    public T andMatching(boolean positive, String... globPatterns) {
        return andMatching(positive, Arrays.asList(globPatterns));
    }

    /**
     * Shorthand to <code>andMatching(true, globPatterns...)</code>.
     */
    public T andMatching(String... globPatterns) {
        return andMatching(true, globPatterns);
    }

    /**
     * @see #andMatching(boolean, String...)
     */
    public T andMatching(boolean positive, Iterable<String> globPatterns) {
        return andMatcher(JkPathMatcher.of(positive, this.getRoot().getFileSystem(), globPatterns));
    }

    // ------------------------ Misc ---------------------------------------

    /**
     * Counts the files of this {@link JkAbstractPathTree}, up to the specified max count.
     * If the effective count is greater than max count, this method returns <code>max count + 1</code>.
     * The traversal stops as soon as the count exceeds max.
     *
     * @param includeDirectories If <code>true</code>, directories are counted too.
     */
    public int count(int max, boolean includeDirectories) {
        if (!exists()) {
            return 0;
        }
        return PathUtils.childrenCount(getRoot(), max, includeDirectories, this.matcher);
    }

    /**
     * Returns <code>true</code> if this tree contains at least one file (directories excluded).
     */
    public boolean containFiles() {
        return count(1, false) > 0;
    }


    @Override
    public String toString() {
        return this.hasFilter() ? rootSupplier.get().toString() + ":" + matcher : rootSupplier.get().toString();
    }

    /**
     * Watches the changes of the files of this tree. This method blocks: every <code>millis</code>
     * milliseconds, it collects the file system changes and, if there are any, passes them to the specified consumer.
     * @param millis Time to wait between two collections of file changes.
     * @param run Loop condition: this method returns once it is <code>false</code>.
     * @param fileChangeConsumer The consumer invoked on file changes.
     */
    public void watch(long millis, AtomicBoolean run, Consumer<List<FileChange>> fileChangeConsumer)  {
        try(WatchService watchService = FileSystems.getDefault().newWatchService()) {
            List<WatchKey> watchKeys = getWatchKeys(watchService);
            while (run.get()) {
                SystemUtils.sleep(millis);
                List<FileChange> fileChanges = getFileChanges(watchService, watchKeys);
                if (!fileChanges.isEmpty()) {
                    JkLog.verbose("File change detected : %s", fileChanges);
                    fileChangeConsumer.accept(fileChanges);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Same as {@link #watch(long, AtomicBoolean, Consumer)} but running the specified runnable on file changes.
     */
    public void watch(long millis, AtomicBoolean run, Runnable runnable) {
        watch(millis, run, cf -> runnable.run());
    }

    /**
     * Same as {@link #watch(long, AtomicBoolean, Runnable)} but running indefinitely.
     */
    public void watch(long millis, Runnable runnable) {
        watch(millis, new AtomicBoolean(true), cf -> runnable.run());
    }

    List<FileChange> getFileChanges(WatchService watchService, List<WatchKey> watchKeys) {
        List<FileChange> fileChanges = new LinkedList<>();
        for (ListIterator<WatchKey> it = watchKeys.listIterator(); it.hasNext();) {
            WatchKey watchKey = it.next();
            if (!watchKey.isValid()) {
                it.remove();
                continue;
            }
            for (WatchEvent<?> watchEvent : watchKey.pollEvents()) {
                Path dir = (Path) watchKey.watchable();
                Path filePath = dir.resolve((Path) watchEvent.context());
                if (Files.isDirectory(filePath) && ENTRY_CREATE.equals(watchEvent.kind())) {
                    it.add(
                            PathUtils.register(filePath, watchService, ENTRY_CREATE, ENTRY_DELETE, ENTRY_MODIFY));
                    JkLog.verbose("Watch directory %s", filePath);
                }
                Path relPath = this.getRoot().relativize(filePath);

                // We don't want to add dir change (only file change)
                // if a file is deleted, it must be notified. We have no mean to check if it is a dir or file
                // when deleted so we notify for all delete event.
                if (this.matcher.matches(relPath) && (!Files.exists(filePath) || !Files.isDirectory(filePath))) {
                    FileChange fileChange = new FileChange(watchEvent.kind(), filePath);
                    fileChanges.add(fileChange);
                }
            }
        }
        return fileChanges;
    }

    // Watches every directory of the tree, as directories created later are: the matcher filters the file changes,
    // and a directory path can't be matched against file patterns.
    List<WatchKey> getWatchKeys(WatchService watchService) {
        return PathUtils.walk(this.getRoot(), FileVisitOption.FOLLOW_LINKS)
                .filter(Files::isDirectory)
                .map(dir -> PathUtils.register(dir, watchService, ENTRY_CREATE, ENTRY_DELETE, ENTRY_MODIFY))
                .collect(Collectors.toCollection(LinkedList::new));
    }

    /**
     * Computes the checksum of the files of this tree: their paths relative to the root, and their contents.
     * Files excluded by the matcher are ignored. Renaming, adding, removing or modifying a file changes the checksum;
     * the root location and the file timestamps don't. A non-existing root gives the checksum of an empty tree.
     * <p>
     * Use it to <b>skip work when its inputs are unchanged</b> (up-to-date check, incremental build, caching), e.g.
     * a source generator in a plugin: store the checksum of the inputs in the <code>.jeka-work</code> dir of the
     * base dir after the work, and skip the work while the checksum is the same and the outputs are present.
     * <pre>{@code
     * JkPathFile stamp = JkPathFile.of(baseDir.resolve(".jeka-work/my-generator.checksum"));
     * String checksum = JkPathTree.of(specDir).checksum("SHA-256") + generatorVersion + options;
     * boolean upToDate = stamp.exists() && checksum.equals(stamp.readAsString()) && Files.exists(outputDir);
     * if (!upToDate) {
     *     stamp.deleteIfExists();   // no stamp left if generation fails
     *     generate();
     *     stamp.write(checksum);
     * }
     * }</pre>
     * Files are digested in path order, so the result is the same on every run for the same content.
     *
     * @param algorithm algorithm used to produce checksum, such as MD5 or SHA-256.
     * @return the checksum, encoded in Base64.
     * @see JkPathTreeSet#checksum(String)
     * @see JkPathFile#checksum(String)
     */
    public String checksum(String algorithm) {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance(algorithm);
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException(e);
        }
        updateDigest(digest);
        return Base64.getEncoder().encodeToString(digest.digest());
    }

    /**
     * A change of a file detected by {@link #watch(long, AtomicBoolean, Consumer)}.
     */
    public static class FileChange {

        private final WatchEvent.Kind kind;

        private final Path path;

        FileChange(WatchEvent.Kind kind, Path path) {
            this.kind = kind;
            this.path = path;
        }

        /**
         * Returns the kind of change: creation, deletion or modification.
         */
        public WatchEvent.Kind getKind() {
            return kind;
        }

        /**
         * Returns the path of the changed file.
         */
        public Path getPath() {
            return path;
        }

        @Override
        public String toString() {
            return kind.name() + " : " + path;
        }
    }

    // Files are sorted, as the file system lists them in no guaranteed order. Paths and contents are separated
    // by a 0 byte, so that a path suffix moved into the content, or the reverse, gives another digest.
    void updateDigest(MessageDigest messageDigest) {
        if (!exists()) {
            return;
        }
        List<String> relPaths = this.getFiles().stream()
                .map(relativePathFunction())
                .map(relPath -> relPath.toString().replace('\\', '/'))
                .sorted()
                .collect(Collectors.toList());
        for (String relPath : relPaths) {
            messageDigest.update(relPath.getBytes(StandardCharsets.UTF_8));
            messageDigest.update((byte) 0);
            JkPathFile.of(this.getRoot().resolve(relPath)).updateDigest(messageDigest);
            messageDigest.update((byte) 0);
        }
    }


    private static Stream<Path> breadthFirstTraversal(Path root) {
        Queue<Path> queue = new ArrayDeque<>();
        queue.offer(root);

        Spliterator<Path> spliterator = new Spliterators.AbstractSpliterator<Path>(
                Long.MAX_VALUE, Spliterator.ORDERED) {
            @Override
            public boolean tryAdvance(java.util.function.Consumer<? super Path> action) {
                Path current = queue.poll();
                if (current == null) {
                    return false; // Signal to stop generating elements
                }
                try {
                    if (Files.isDirectory(current)) {
                        // Files.list holds the directory open until the stream is closed
                        try (Stream<Path> children = Files.list(current)) {
                            children.forEach(queue::offer);
                        }
                    }
                } catch (IOException e) {
                    JkLog.warn("Cannot list %s: %s", current, e.getMessage());
                }
                action.accept(current);
                return true;
            }
        };

        return StreamSupport.stream(spliterator, false);
    }

}
