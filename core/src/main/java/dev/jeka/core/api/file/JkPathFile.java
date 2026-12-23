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
import dev.jeka.core.internal.utils.IOUtils;
import dev.jeka.core.internal.utils.PathUtils;
import dev.jeka.core.internal.utils.StringUtils;
import dev.jeka.core.internal.utils.ThrowableUtils;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFilePermission;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * A path standing for a file (not a directory). This class provides methods relevant for files only:
 * reading, writing, copying, checksums, permissions...
 * <p>
 * Immutable: it wraps a path. Its methods act on the file system and return this object.
 */
public final class JkPathFile {

    private final Path path;

    private JkPathFile(Path path) {
        this.path = path;
    }

    /**
     * Creates a {@link JkPathFile} instance from the specified path. The file does not need to exist.
     *
     * @throws IllegalArgumentException if the path is an existing directory.
     */
    public static JkPathFile of(Path path) {
        if (Files.isDirectory(path)) {
            throw new IllegalArgumentException(path + " is a directory");
        }
        return new JkPathFile(path);
    }

    /**
     * @see #of(Path)
     */
    public static JkPathFile of(String path) {
        return of(Paths.get(path));
    }

    /**
     * Creates a {@link JkPathFile} from the specified URL, which must stand for a location on a file system
     * (e.g. a <code>file:</code> URL).
     */
    public static JkPathFile of(URL url) {
        try {
            return of(Paths.get(url.toURI()));
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException(e);
        }
    }

    /**
     * Creates a temporary file and returns it wrapped in a <code>JkPathFile</code>.
     */
    public static JkPathFile ofTemp(String prefix, String extension, FileAttribute... fileAttributes) {
        Path tempFile = PathUtils.createTempFile(prefix, extension, fileAttributes);
        return of(tempFile);
    }

    /**
     * Returns the underlying path.
     */
    public Path get() {
        return path;
    }


    /**
     * Creates an empty file at this location, with its missing parent directories, if no file exists there yet.
     */
    public JkPathFile createIfNotExists() {
        if (!Files.exists(path)) {
            if (path.getParent() != null) {
                PathUtils.createDirectories(path.getParent());
            }
            try {
                Files.createFile(path);
            } catch (FileAlreadyExistsException e) {
                // Ignore if file already exist. We observed that it can happen in despite the initial check
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }

        }
        return this;
    }

    /**
     * Copies this file to the specified location, replacing all occurrences of the map keys with their
     * values. Keys can be any string, such as '${my.key.1}' or '[myKey]'.
     *
     * @return This file (not the copy).
     */
    public JkPathFile copyReplacingTokens(Path to, Map<String, String> tokens, Charset charset) {
        JkPathFile.of(to).createIfNotExists();
        if (tokens.isEmpty()) {
            PathUtils.copy(path, to, StandardCopyOption.REPLACE_EXISTING);
            return this;
        }
        try (Stream<String> stream = Files.lines(path, charset)) {
            List<String> result = stream.map(line -> interpolated(line, tokens))
                .collect(Collectors.toList());
            Files.write(to, result, charset, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING,
                    StandardOpenOption.WRITE);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return this;
    }

    /**
     * Copies this file to the specified directory. If the specified directory does not exist, it is created.
     */
    public JkPathFile copyToDir(Path dir, CopyOption ... options) {
        // As a string: the file may be in another file system than the directory, such as a zip
        Path target = dir.resolve(this.path.getFileName().toString());
        if (!Files.exists(dir)) {
            PathUtils.createDirectories(dir);
        }
        PathUtils.copy(this.path, target, options);
        return this;
    }

    /**
     * Moves this file to the specified location.
     * @param to The destination file path, not its parent directory.
     * @return The {@link JkPathFile} standing for the destination.
     */
    public JkPathFile move(Path to, CopyOption ... options) {
        try {
            Files.move(path, to, options);
            return JkPathFile.of(to);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Copies the content of the specified URL into this file, replacing its previous content.
     * The file is created if it does not exist, with its parent directories. If the URL cannot be opened, the file is
     * left as it was.
     */
    public JkPathFile fetchContentFrom(URL url) {
        PathUtils.createDirectories(path.toAbsolutePath().getParent());
        IOUtils.copyUrlToFile(url, this.path);
        return this;
    }

    /**
     * Same as {@link #fetchContentFrom(URL)}, taking the URL as a string.
     * @see #fetchContentFrom(URL)
     */
    public JkPathFile fetchContentFrom(String urlString) {
        return fetchContentFrom(IOUtils.toUrl(urlString));
    }

    /**
     * Returns <code>true</code> if a file already exists at this location.
     */
    public boolean exists() {
        return Files.exists(path);
    }

    /**
     * Deletes this file if it exists.
     */
    public JkPathFile deleteIfExists() {
        if (exists()) {
            PathUtils.deleteFile(this.path);
        }
        return this;
    }

    /**
     * Returns the checksum of this file content for the specified algorithm, as a hexadecimal string.
     * Use it to skip work when an input file is unchanged; for directories, see {@link JkPathTree#checksum(String)}.
     * @param algorithm Hashing algorithm, such as MD5 or SHA-256.
     * @throws IllegalStateException if the file does not exist.
     */
    public String checksum(String algorithm) {
        assertExist();
        try (final InputStream is = Files.newInputStream(path)) {
            final MessageDigest md = MessageDigest.getInstance(algorithm);
            md.reset();
            updateDigest(md);
            final byte[] bytes = md.digest();
            return StringUtils.toHexString(bytes);
        } catch (final Exception e) {
            throw ThrowableUtils.unchecked(e);
        }
    }

    /**
     * Writes the specified bytes to this file, as {@link Files#write(Path, byte[], OpenOption...)} does.
     * Missing parent directories are created.
     */
    public JkPathFile write(byte[] bytes, OpenOption ... options) {
        Path parent = path.getParent();
        if (parent != null && !Files.exists(parent)) {
            PathUtils.createDirectories(parent);
        }
        PathUtils.write(path, bytes, options);
        return this;
    }

    /**
     * Writes the specified string to this file, encoded in UTF-8.
     * @see #write(byte[], OpenOption...)
     */
    public JkPathFile write(String contentUtf8, OpenOption ... options) {
        return write(contentUtf8.getBytes(StandardCharsets.UTF_8), options);
    }

    /**
     * Returns the content of this file as a string, decoded from UTF-8.
     */
    public String readAsString() {
        return new String(PathUtils.readAllBytes(path), StandardCharsets.UTF_8);
    }

    /**
     * Returns the lines of this file, decoded from UTF-8.
     */
    public List<String> readAsLines() {
        return Arrays.stream(readAsString().split("\r?\n")).collect(Collectors.toList());
    }

    /**
     * Creates a sibling file holding the checksum of this file for each specified algorithm. Each checksum file is
     * named after this file, with the lower-cased algorithm name as extra extension (e.g. <code>my.jar.sha1</code>).
     */
    public JkPathFile createChecksumFiles(String ... algorithms) {
        assertExist();
        for (String algorithm : algorithms) {
            final String fileName = this.path.getFileName().toString() + "." + algorithm.toLowerCase();
            JkPathFile.of(path.resolveSibling(fileName)).deleteIfExists().write(
                    this.checksum(algorithm).getBytes(StandardCharsets.US_ASCII));
        }
        return this;
    }

    /**
     * Adds execute permissions on this file for the specified classes of users. On a file system that does not
     * support POSIX permissions (e.g. on Windows), it only logs a warning.
     */
    public JkPathFile setPosixExecPermissions(boolean owner, boolean group, boolean other) {
        assertExist();
        Set<PosixFilePermission> perms = null;
        try {
            perms = Files.getPosixFilePermissions(this.path);
            if (owner) perms.add(PosixFilePermission.OWNER_EXECUTE);
            if (group) perms.add(PosixFilePermission.GROUP_EXECUTE);
            if (other) perms.add(PosixFilePermission.OTHERS_EXECUTE);
            Files.setPosixFilePermissions(this.path, perms);
        } catch (UnsupportedOperationException e) {
            JkLog.warn("Can not set POSIX permissions to file " + this.path);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return this;
    }

    /**
     * Adds execute permissions on this file for owner, group and others.
     * @see #setPosixExecPermissions(boolean, boolean, boolean)
     */
    public JkPathFile setPosixExecPermissions() {
        return setPosixExecPermissions(true, true, true);
    }

    /**
     * Sets the last modified time of the underlying file to the current time.
     *
     * @throws UncheckedIOException if the file does not exist.
     */
    public JkPathFile touch()  {
        try {
            Files.setLastModifiedTime(this.path, FileTime.from(Instant.now()));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return this;
    }

    void updateDigest(MessageDigest messageDigest) {
        assertExist();
        try (final InputStream is = Files.newInputStream(path)) {
            final byte[] buf = new byte[2048];
            int len;
            while ((len = is.read(buf)) != -1) {
                messageDigest.update(buf, 0, len);
            }
        } catch (final IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String interpolated(String original, Map<String, String> tokenValues) {
        boolean changed = false;
        String result = original;
        for(Map.Entry<String, String> entry : tokenValues.entrySet()) {
            String newResult = result.replace(entry.getKey(), entry.getValue());
            if (!newResult.equals(result)) {
                changed = true;
                result = newResult;
            }
        }
        if (changed) {
            return interpolated(result, tokenValues);
        }
        return result;
    }

    /**
     * Throws an {@link IllegalStateException} if this file does not exist.
     */
    public void assertExist() {
        if (!this.exists()) {
            throw new IllegalStateException("File " + this.path.toAbsolutePath().normalize() + " does not exist.");
        }
    }

    /**
     * Returns the extension of the file name, without the dot, or <code>null</code> if the name has no dot.
     */
    public String getExtension() {
        String filename = path.getFileName().toString();
        int index = filename.lastIndexOf(".");
        if (index < 0) {
            return null;
        }
        return  filename.substring(index + 1);
    }



    /**
     * Writes a copy of this file to the specified target, converting Windows line endings (CRLF) to Unix ones (LF).
     */
    public void dos2Unix(Path target) {
        try (Stream<String> lines = Files.lines(path);
             BufferedWriter writer = Files.newBufferedWriter(target)) {

            lines.forEach(line -> {
                try {
                    writer.write(line.replace("\r", ""));
                    writer.write("\n");
                } catch (IOException | UncheckedIOException e) {
                    throw unchecked("Error while dos2unix file " + path, e);
                }
            });
        } catch (IOException | UncheckedIOException e) {
            throw unchecked("Error while dos2unix file " + path, e);
        }
    }

    @Override
    public String toString() {
        return path.toString();
    }

    private static UncheckedIOException unchecked(String message, Exception cause) {
        if (cause instanceof IOException) {
            return new UncheckedIOException(message, (IOException) cause);
        }
        if (cause instanceof UncheckedIOException) {
            return new UncheckedIOException(message, ((UncheckedIOException) cause).getCause());
        }
        throw new IllegalStateException();
    }
}
