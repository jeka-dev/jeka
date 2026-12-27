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

package dev.jeka.core.internal.utils;

import dev.jeka.core.api.system.JkLog;

import java.io.*;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.Charset;
import java.nio.file.*;
import java.nio.file.FileSystem;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * Utility class providing convenient methods to deal with {@link java.nio.file.Path}.
 * Most of them wrap the methods of {@link Files}, throwing {@link UncheckedIOException} instead of checked
 * exceptions.
 */
public final class PathUtils {

    private PathUtils() {
        // Do nothing
    }

    /**
     * Returns a short name for displaying the specified path: the path relative to the working dir, or the
     * name of the working dir if the path stands for it.
     */
    public static String friendlyName(Path path) {
        if (path.isAbsolute()) {
            Path relPath = PathUtils.relativizeFromWorkingDir(path);
            return friendlyName(relPath);
        }
        if (path.getFileName().toString().equals("") || path.getFileName().toString().equals(".")) {
            return path.toAbsolutePath().getFileName().toString();
        }
        return path.toString();
    }

    /**
     * As {@link Path} implements <code>Iterable&lt;Path&gt;</code>, it is not obvious whether an {@link Iterable} of
     * {@link Path} was intended to be a list of paths or a single {@link Path}.
     * This method returns a new mutable list holding either the argument itself, if it is a {@link Path}, or
     * the elements of the iterable otherwise.
     */
    public static List<Path> disambiguate(Iterable<Path> paths) {
        if (paths instanceof Path) {
            Path path = (Path) paths;
            List<Path> result = new LinkedList();
            result.add(path);
            return result;
        }
        LinkedList result = new LinkedList();
        paths.forEach(result::add);
        return result;
    }

    /**
     * Returns the first of the specified paths that exists, or <code>null</code> if none. <code>null</code>
     * paths are skipped.
     */
    public static Path firstExisting(Path... paths) {
        for (int i=0; i < paths.length; i++) {
            if (paths[i] != null && Files.exists(paths[i])) {
                return paths[i];
            }
        }
        return null;
    }

    /**
     * Converts the specified URL to a {@link Path}.
     *
     * @throws IllegalArgumentException if the URL cannot be converted to a URI.
     */
    public static Path get(URL url) {
        try {
            return Paths.get(url.toURI());
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("Url " + url + " can not be turned to an URI", e);
        }
    }

    /**
     * Opens the specified zip file as a file system, creating the file if it does not exist, and returns its root.
     * Close the returned object to close the file system.
     */
    public static ZipRoot zipRoot(Path zipFile) {
        final URI uri = URI.create("jar:" + zipFile.toUri());
        final Map<String, String> env = IterableUtils.mapOf("create", "true");
        FileSystem fileSystem;
        try {
            fileSystem = existingOrNewFileSystem(uri, env);
        } catch (final IOException e) {
            throw new UncheckedIOException(e);
        } catch(Throwable e) {
            throw ThrowableUtils.unchecked(e, "Error while opening zip archive " + zipFile);
        }
        return new ZipRoot(zipFile, fileSystem.getPath("/"));
    }

    private static FileSystem existingOrNewFileSystem(URI uri, Map<String, String> env) throws IOException {
        try {
            return FileSystems.getFileSystem(uri);
        } catch (FileSystemNotFoundException e) {
            return FileSystems.newFileSystem(uri, env);  //NOSONAR : this resource will be closed along ZipRoot
        }
    }

    /**
     * Delegates to {@link Files#move(Path, Path, CopyOption...)}, throwing only unchecked exceptions.
     */
    public static void move(Path from, Path to, StandardCopyOption ... options) {
        try {
            Files.move(from, to, options);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Returns the content of the specified property file as a
     * {@link Properties} object.
     */
    public static Properties readPropertyFile(Path propertyFile) {
        final Properties props = new Properties();
        try (InputStream fileInputStream = Files.newInputStream(propertyFile)){
            props.load(fileInputStream);
        } catch (final Exception e) {
            throw ThrowableUtils.unchecked(e);
        }
        return props;
    }

    /**
     * Returns the URL of the specified file.
     */
    public static URL toUrl(File file) {
        try {
            return file.toURI().toURL();
        } catch (final MalformedURLException e) {
            throw new IllegalArgumentException(e);
        }
    }

    /**
     * Converts a given URL to a {@link Path} object.
     */
    public static Path fromUrl(URL url)  {
        try {
            return Paths.get(url.toURI());
        } catch (URISyntaxException e) {
            throw new RuntimeException("Cannot translate url '" + url + "' to path.", e);
        }
    }

    /**
     * A zip file and its content, opened as a file system. The content is seen as a regular
     * <code>Path</code> standing for the content root.
     */
    public static class ZipRoot implements Supplier<Path>, Closeable {

        private final Path contentRoot;

        private final Path zipFile;

        private ZipRoot(Path zipFile, Path contentRoot) {
            this.zipFile = zipFile;
            this.contentRoot = contentRoot;
        }

        /**
         * Returns the root of the content, as a path of the zip file system.
         */
        public Path get() {
            return contentRoot;
        }

        /**
         * Returns the zip file.
         */
        public Path getZipFile() {
            return zipFile;
        }

        /**
         * Returns a copy of this object whose content root is the specified path of the zip file system.
         */
        public ZipRoot withRootInsideZip(Path zipEntry) {
            return new ZipRoot(zipFile, zipEntry);
        }

        @Override
        public void close() {
            IOUtils.closeQuietly(contentRoot.getFileSystem());
        }

        @Override
        public String toString() {
            return contentRoot.toString();
        }

    }

    /**
     * Delegates to {@link Files#newInputStream(Path, OpenOption...)}, throwing only unchecked exceptions.
     */
    public static InputStream newInputStream(Path path, OpenOption... openOptions) {
        try {
            return Files.newInputStream(path, openOptions);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }


    /**
     * Converts the specified paths to {@link File}s.
     */
    public static List<File> toFiles(Collection<Path> paths) {
        final List<File> result = new LinkedList<>();
        for (final Path path : paths) {
            result.add(path.toFile());
        }
        return result;
    }

    /**
     * Converts the specified paths to {@link File}s.
     */
    public static File[] toFiles(Path ... paths) {
        final File[] result = new File[paths.length];
        for (int i = 0; i<paths.length; i++) {
            result[i] = paths[i].toFile();
        }
        return result;
    }

    /**
     * Converts the specified files to {@link Path}s.
     */
    public static Path[] toPaths(File ... files) {
        final Path[] result = new Path[files.length];
        for (int i = 0; i<files.length; i++) {
            result[i] = files[i].toPath();
        }
        return result;
    }

    /**
     * Converts the specified files to {@link Path}s.
     */
    public static List<Path> toPaths(Iterable<File> files) {
        final List<Path> result = new LinkedList<>();
        for (final File file : files) {
            result.add(file.toPath());
        }
        return result;
    }

    /**
     * Delegates to {@link Files#isSameFile(Path, Path)}, throwing only unchecked exceptions.
     *
     * @throws IllegalArgumentException if one of the files does not exist.
     */
    public static boolean isSameFile(Path path1, Path path2) {
        AssertUtils.argument(Files.exists(path1), "path1 does not exist");
        AssertUtils.argument(Files.exists(path2), "path2 does not exist");
        try {
            return Files.isSameFile(path1, path2);
        } catch (final IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Delegates to {@link Files#createTempFile(String, String, FileAttribute[])}, throwing only unchecked exceptions.
     */
    public static Path createTempFile(String prefix, String extension, FileAttribute ... fileAttributes) {
        try {
            return Files.createTempFile(prefix, extension, fileAttributes);
        } catch (final IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Delegates to {@link Files#readAllLines(Path)}, throwing only unchecked exceptions.
     */
    public static List<String> readAllLines(Path path) {
        try {
            return Files.readAllLines(path);
        } catch (final IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Delegates to {@link Files#lines(Path, Charset)}, throwing only unchecked exceptions. Close the returned
     * stream once used.
     */
    public static Stream<String> lines(Path file, Charset charset) {
        try {
            return Files.lines(file, charset);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }


    /**
     * Delegates to {@link Files#readAllBytes(Path)}, throwing only unchecked exceptions.
     */
    public static byte[] readAllBytes(Path path) {
        try {
            return Files.readAllBytes(path);
        } catch (final IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Deletes the specified file or directory, recursively. Does nothing if it does not exist.
     *
     * @param ignoreDeleteError If <code>true</code>, files that cannot be deleted are skipped and logged at debug
     *                          level; otherwise an {@link UncheckedIOException} is thrown.
     */
    public static void deleteQuietly(Path path, boolean ignoreDeleteError) {
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {  // The content of a linked directory is not ours
            listDirectChildren(path).forEach(sub -> deleteQuietly(sub, ignoreDeleteError));
        }
        try {
            deleteEvenIfReadOnly(path);
        } catch (IOException e) {
            if (ignoreDeleteError) {
                JkLog.debug("Cannot delete " + path + ". Cause : " + e.getMessage());
            } else {
                throw new UncheckedIOException(e);
            }

        }
    }

    // Windows refuses to delete a read-only file, as those that git creates in '.git/objects'
    private static void deleteEvenIfReadOnly(Path path) throws IOException {
        try {
            Files.delete(path);
        } catch (AccessDeniedException e) {
            if (!isOnWindowsDisk(path)) {
                throw e;
            }
            Files.setAttribute(path, "dos:readonly", false, LinkOption.NOFOLLOW_LINKS);
            Files.delete(path);
        }
    }

    private static boolean isOnWindowsDisk(Path path) {
        return SystemUtils.IS_WINDOWS && path.getFileSystem() == FileSystems.getDefault();
    }

    /**
     * Same as {@link Files#delete(Path)}, throwing only unchecked exceptions. On Windows, also deletes read-only files,
     * and waits up to 2 seconds for a file used by another program, as an antivirus scanning it.
     */
    public static void deleteFile(Path path) {
        int retries = isOnWindowsDisk(path) ? 10 : 0;
        while (true) {
            try {
                deleteEvenIfReadOnly(path);
                return;
            } catch (NoSuchFileException | DirectoryNotEmptyException e) {
                throw new UncheckedIOException(e);
            } catch (IOException e) {
                if (retries-- == 0) {
                    throw new UncheckedIOException(e);
                }
                LockSupport.parkNanos(Duration.ofMillis(200).toNanos());
            }
        }
    }

    /**
     * Delegates to {@link Files#deleteIfExists(Path)}, throwing only unchecked exceptions.
     */
    public static void deleteIfExists(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (final IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Same as {@link #deleteIfExists(Path)}, but never fails: if the file cannot be deleted, it is scheduled for
     * deletion at JVM exit.
     */
    public static void deleteIfExistsSafely(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (final IOException e) {
            path.toFile().deleteOnExit();
            JkLog.verbose("Cannot delete %s. Cause : %s", path, e.getMessage());
        }
    }

    /**
     * Delegates to {@link Files#createFile(Path, FileAttribute[])}, throwing only unchecked exceptions.
     */
    public static void createFile(Path path, FileAttribute<?>... attrs) {
        try {
            Files.createFile(path, attrs);
        } catch (final IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Creates the specified file, and its parent directories if needed. Does nothing if the file already exists.
     */
    public static void createFileSafely(Path path, FileAttribute<?>... attrs) {
        if (Files.exists(path)) {
            return;
        }
        try {
            Path parentDir = path.getParent();
            if (parentDir != null && !Files.exists(parentDir)) {
                Files.createDirectories(parentDir);
            }
            Files.createFile(path, attrs);
        } catch (FileAlreadyExistsException e) {
            JkLog.warn("File %s already exists", path); // Oddly happens time to time
        } catch (final IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Delegates to {@link Files#write(Path, byte[], OpenOption...)}, throwing only unchecked exceptions.
     */
    public static void write(Path path, byte[] bytes, OpenOption ... options) {
        try {
            Files.write(path, bytes, options);
        } catch (final IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Returns the path of a resource, as found by {@link Class#getResource(String)}. The resource must be a file
     * of the file system, not an entry of a jar.
     *
     * @param clazz The class used to find the resource.
     * @param resourceName The name of the resource, relative to the class package unless it starts with '/'.
     * @throws IllegalArgumentException if the resource cannot be found.
     */
    public static Path getResourceAsPath(Class<?> clazz, String resourceName) {
        URL url = clazz.getResource(resourceName);
        AssertUtils.argument(url != null, "%s", "Resource not found: " + resourceName);
        try {
            String urlPath = url.toURI().getPath();
            if (SystemUtils.IS_WINDOWS && urlPath.startsWith("/")) {
                urlPath = urlPath.substring(1);
            }
            return Paths.get(urlPath);
        } catch (URISyntaxException e) {
            throw new RuntimeException("Cannot read resource " + resourceName, e);
        }
    }

    /**
     * Delegates to {@link Files#createTempDirectory(String, FileAttribute[])}, throwing only unchecked exceptions.
     */
    public static Path createTempDirectory(String prefix, FileAttribute ... fileAttributes) {
        try {
            return Files.createTempDirectory(prefix, fileAttributes);
        } catch (final IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Delegates to {@link Files#newDirectoryStream(Path, DirectoryStream.Filter)}, throwing only unchecked
     * exceptions.
     */
    public static DirectoryStream<Path> newDirectoryStream(Path root, DirectoryStream.Filter<Path> filter) {
        try {
            return Files.newDirectoryStream(root, filter);
        } catch (final IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Returns the direct children (files and directories) of the specified directory.
     */
    public static List<Path> listDirectChildren(Path path) {
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(path)) {
            List<Path> result = new LinkedList<>();
            for (Path child : stream) {
                result.add(child);
            }
            return result;
        } catch (final IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Delegates to {@link Files#createDirectories(Path, FileAttribute[])}, throwing only unchecked exceptions.
     */
    public static void createDirectories(Path path, FileAttribute<?>... attrs) {
        try {
            Files.createDirectories(path, attrs);
        } catch (final IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Delegates to {@link Files#copy(Path, Path, CopyOption...)}, throwing only unchecked exceptions.
     */
    public static void copy(Path source, Path target, CopyOption ...copyOptions) {
        try {
            Files.copy(source, target, copyOptions);
        } catch (final IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Delegates to {@link Files#copy(InputStream, Path, CopyOption...)}, throwing only unchecked exceptions.
     */
    public static void copy(InputStream source, Path target, CopyOption ...copyOptions) {
        try {
            Files.copy(source, target, copyOptions);
        } catch (final IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Returns the URL of the specified path.
     */
    public static URL toUrl(Path path) {
        try {
            return path.toUri().toURL();
        } catch (final MalformedURLException e) {
            throw new IllegalArgumentException(e);
        }
    }

    /**
     * Delegates to {@link Files#walk(Path, FileVisitOption...)}, throwing only unchecked exceptions.
     */
    public static Stream<Path> walk(Path path, FileVisitOption ...options) {
        try {
            return Files.walk(path, options);
        } catch (final IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Delegates to {@link Files#walk(Path, int, FileVisitOption...)}, throwing only unchecked exceptions.
     */
    public static Stream<Path> walk(Path path, int deep, FileVisitOption ...options) {
        try {
            return Files.walk(path, deep, options);
        } catch (final IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Delegates to {@link Files#walkFileTree(Path, FileVisitor)}, throwing only unchecked exceptions.
     */
    public static void walkFileTree(Path path, FileVisitor<Path> visitor) {
        try {
            Files.walkFileTree(path, visitor);
        } catch (final IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Copies the content of the source directory into the target directory. The root of the source directory is
     * not created as an entry of the target directory.
     *
     * @param pathMatcher Filter on the paths relative to the source directory.
     * @return The number of copied files.
     */
    public static int copyDirContent(Path sourceDir, Path targetDir, PathMatcher pathMatcher, CopyOption ... copyOptions)  {
        final CopyDirVisitor visitor = new CopyDirVisitor(sourceDir, targetDir, pathMatcher, copyOptions);
        createDirectories(targetDir);
        walkFileTree(sourceDir, visitor);
        return visitor.count;
    }

    /**
     * Returns the number of files contained in the specified directory, recursively, counting up to the specified
     * max. If the effective count is greater than max, returns <code>max + 1</code>: the traversal stops as soon
     * as the count exceeds max.
     *
     * @param includeDirectories Whether sub-directories are counted too.
     * @param pathMatcher Filter on the paths relative to the directory.
     */
    public static int childrenCount(Path dir, int max, boolean includeDirectories, PathMatcher pathMatcher)  {
        final CountFileVisitor visitor = new CountFileVisitor(dir, max, includeDirectories, pathMatcher);
        walkFileTree(dir, visitor);
        return visitor.count;
    }

    /**
     * Returns the specified path relative to the working dir. Returns the specified path itself
     * if it is already relative, or if it cannot be made relative to the working dir.
     */
    public static Path relativizeFromWorkingDir(Path path) {
        return path.isAbsolute() ? relativizeIfPossible(Paths.get("").toAbsolutePath(), path) : path;
    }

    /**
     * Returns <code>other</code> relative to <code>dir</code>, or <code>other</code> itself when it can't be made
     * relative to it: when they don't have the same root, as paths on different drives on Windows.
     * {@link Path#relativize(Path)} throws an exception in this case.
     */
    public static Path relativizeIfPossible(Path dir, Path other) {
        if (!Objects.equals(dir.getRoot(), other.getRoot())) {
            return other;
        }
        return dir.relativize(other);
    }

    /**
     * Returns the specified path relative to the working dir. Returns the specified path itself
     * if it is already relative. Note that the <code>referent</code> argument is currently ignored: the path is
     * made relative to the working dir, not to it.
     */
    public static Path relativizeFromDirIfAbsolute(Path referent, Path pathToRelativize) {
        return pathToRelativize.isAbsolute() ?
                relativizeIfPossible(Paths.get("").toAbsolutePath(), pathToRelativize) : pathToRelativize;
    }

    private static class CopyDirVisitor extends SimpleFileVisitor<Path> {

        CopyDirVisitor(Path fromDir, Path toDir, PathMatcher pathMatcher, CopyOption ... options) {
            this.fromDir = fromDir;
            this.toDir = toDir;
            this.options = options;
            this.pathMatcher = pathMatcher;
        }

        private final Path fromDir;
        private final Path toDir;
        private final PathMatcher pathMatcher;
        private final CopyOption[] options;
        int count;


        @Override
        public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
            final Path sourceRelativePath = fromDir.relativize(dir);
            if (!pathMatcher.matches(sourceRelativePath)) {
                return FileVisitResult.CONTINUE;
            }
            final Path relativePath = toDir.getFileSystem().getPath(toDir.toString(), sourceRelativePath.toString());
            Files.createDirectories(relativePath);
            return FileVisitResult.CONTINUE;
        }

        @Override
        public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
            Path relativePath = fromDir.relativize(file);
            if (!pathMatcher.matches(relativePath)) {
                return FileVisitResult.CONTINUE;
            }
            final Path target = toDir.getFileSystem().getPath(toDir.toString(), relativePath.toString()); // necessary to deal with both regular file system and zip
            if (target.getParent() != null) {
                Files.createDirectories(target.getParent());
            }
            Files.copy(file, target , options);
            count ++;
            return FileVisitResult.CONTINUE;
        }
    }

    private static class CountFileVisitor extends SimpleFileVisitor<Path> {

        private final Path fromPath;
        private final boolean includeDirectories;
        private final int countMax;
        private int count;
        private final PathMatcher pathMatcher;


        CountFileVisitor(Path fromPath, int countMax , boolean includeDirectories, PathMatcher pathMatcher) {
            this.fromPath = fromPath;
            this.countMax = countMax;
            this.includeDirectories = includeDirectories;
            this.pathMatcher = pathMatcher;
        }

        @Override
        public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
            final Path sourceRelativePath = fromPath.relativize(dir);
            if (!pathMatcher.matches(sourceRelativePath)) {
                return FileVisitResult.CONTINUE;
            }
            if (includeDirectories && !fromPath.equals(dir)) {
                count ++;
            }
            if (count > countMax) {
                return FileVisitResult.TERMINATE;
            }
            return FileVisitResult.CONTINUE;
        }

        @Override
        public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
            Path relativePath = fromPath.relativize(file);
            if (!pathMatcher.matches(relativePath)) {
                return FileVisitResult.CONTINUE;
            }
            count ++;
            if (count > countMax) {
                return FileVisitResult.TERMINATE;
            }
            return FileVisitResult.CONTINUE;
        }
    }

    /**
     * Returns the last modification time of the specified file, in milliseconds since epoch, or an empty optional
     * if it cannot be read.
     *
     * @throws IllegalArgumentException if the file does not exist.
     */
    public static Optional<Long> getLastModifiedTime(Path path, LinkOption ...options) {
        AssertUtils.argument(Files.exists(path), "%s", "File " + path + " not found.");
        try {
            return Optional.of(Files.getLastModifiedTime(path, options).toMillis());
        } catch (IOException e) {
            JkLog.warn("Cannot get last modified time of file " + path + ".");
            return Optional.empty();
        }
    }

    /**
     * Delegates to {@link Files#size(Path)}, throwing only unchecked exceptions.
     */
    public static long size(Path path) {
        try {
            return Files.size(path);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Sets the last modification time of the specified file to now. Does nothing if the file does not exist.
     */
    public static void touch(Path path) {
        if (Files.exists(path)) {
            try {
                Files.setLastModifiedTime(path, FileTime.from(Instant.now()));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }

    /**
     * Delegates to {@link Path#register(WatchService, WatchEvent.Kind[])}, throwing only unchecked exceptions.
     */
    public static WatchKey register(Path dir, WatchService watchService, WatchEvent.Kind<?>... watchEventKinds) {
        try {
            return dir.register(watchService, watchEventKinds);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Moves the specified directory, with its content, to the target path: the content is copied, replacing
     * existing files, then the source directory is deleted. Works across file stores.
     */
    public static void moveDir(Path source, Path target) {
        // First, copy all contents from source to target directory
        walkFileTree(source, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                Path targetDir = target.resolve(source.relativize(dir));
                if (!Files.exists(targetDir)) {
                    Files.createDirectories(targetDir);
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.copy(file, target.resolve(source.relativize(file)), StandardCopyOption.REPLACE_EXISTING);
                return FileVisitResult.CONTINUE;
            }
        });

        // Then, delete the original directory and its contents
        walkFileTree(source, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                Files.delete(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }

}
