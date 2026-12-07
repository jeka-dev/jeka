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

package dev.jeka.core.api.java;

import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.utils.JkUtilsPath;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.util.*;
import java.util.function.Predicate;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;

/**
 * Writes JAR content, ensuring valid directory entries are always created and
 * duplicated items are ignored, except service-like files, whose copies are merged:
 * <ul>
 *     <li>{@code META-INF/services/*} and {@code META-INF/spring/*.imports}: lines are merged, without duplicates.</li>
 *     <li>{@code META-INF/spring.factories}: values are merged key by key.</li>
 *     <li>{@code META-INF/spring.handlers} and {@code META-INF/spring.schemas}: contents are appended.</li>
 * </ul>
 * Merged files are written when the writer is closed.
 *
 * @author Phillip Webb
 * @author Andy Wilkinson
 * @author Jerome Angibaud
 */
 public class JkJarWriter {

    private static final int BUFFER_SIZE = 32 * 1024;

    // Without a buffer, each header field and each deflated chunk is a write system call
    private static final int OUTPUT_BUFFER_SIZE = 64 * 1024;

    private final JarOutputStream jarOutput;

    // Reused for each entry: entries are written one after the other
    private final byte[] copyBuffer = new byte[BUFFER_SIZE];

    private final Set<String> writtenEntries = new HashSet<>();

    // Contents of the service-like files, written on close
    private final Map<String, List<byte[]>> mergedEntries = new LinkedHashMap<>();

    private JkJarWriter(Path target) {
        try {
            if (target.getParent() != null) {
                JkUtilsPath.createDirectories(target.getParent());
            }
            this.jarOutput = jarOutput(Files.newOutputStream(target));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // For tests, to count the writes reaching the output
    JkJarWriter(OutputStream output) {
        try {
            this.jarOutput = jarOutput(output);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static JarOutputStream jarOutput(OutputStream output) throws IOException {
        return new JarOutputStream(new BufferedOutputStream(output, OUTPUT_BUFFER_SIZE));
    }

    /**
     * Creates a {@link JkJarWriter} writing to the specified file. Missing parent directories are created,
     * and an existing file is replaced.
     *
     * @param target
     *            the file to write
     * @throws UncheckedIOException
     *             if the file cannot be opened
     */
    public static JkJarWriter of(Path target) {
        return new JkJarWriter(target);
    }

    /**
     * Writes the specified manifest. As duplicated entries are ignored, write it first so that manifests of
     * merged jars are ignored.
     *
     * @param manifest
     *            the manifest to write
     * @throws UncheckedIOException
     *             if the manifest cannot be written
     */
    public void writeManifest(final Manifest manifest) {
        JarEntry entry = new JarEntry("META-INF/MANIFEST.MF");
        try {
            writeEntry(entry, manifest::write);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Writes all entries of the specified jar file. Nested jars are stored uncompressed.
     *
     * @param jarFile
     *            the source jar file
     * @throws UncheckedIOException
     *             if the entries cannot be written
     */
    public void writeEntries(JarFile jarFile)  {
        writeEntries(jarFile, entryName -> true);
    }

    /**
     * Writes the entries of the specified jar file whose name matches the specified filter. Nested jars are stored
     * uncompressed.
     *
     * @param jarFile
     *            the source jar file
     * @param entryNameFilter
     *            the filter on entry names, as <code>META-INF/MANIFEST.MF</code>
     * @throws UncheckedIOException
     *             if the entries cannot be written
     */
    public void writeEntries(JarFile jarFile, Predicate<String> entryNameFilter)  {
        Enumeration<JarEntry> entries = jarFile.entries();
        while (entries.hasMoreElements()) {
            JarEntry entry = entries.nextElement();
            if (!entryNameFilter.test(entry.getName())) {
                continue;
            }
            try {
                boolean nestedArchive;
                try (ZipHeaderPeekInputStream inputStream = new ZipHeaderPeekInputStream(jarFile.getInputStream(entry))) {
                    nestedArchive = inputStream.hasZipHeader() && entry.getMethod() != ZipEntry.STORED;
                    if (nestedArchive) {
                        new CrcAndSize(inputStream).setupStoredEntry(entry);  // consumes the stream
                    } else {
                        writeEntry(entry, new InputStreamEntryWriter(inputStream, false, copyBuffer));
                    }
                }
                if (nestedArchive) {
                    try (ZipHeaderPeekInputStream inputStream =
                                 new ZipHeaderPeekInputStream(jarFile.getInputStream(entry))) {
                        writeEntry(entry, new InputStreamEntryWriter(inputStream, false, copyBuffer));
                    }
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }

    /**
     * Writes the files of the specified directory matching the specified matcher, as entries named after
     * their path relative to the directory.
     */
    public void writeEntries(Path dir, PathMatcher matcher) {
        JkPathTree.of(dir).andMatcher(matcher).stream()
                .excludeDirectories()
                .relativizeFromRoot()
                .forEach(file -> {
                    try (InputStream is = JkUtilsPath.newInputStream(dir.resolve(file))) {
                        this.writeEntry(entryName(file), is);
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                });
    }

    // Jar entry names always use '/', whatever the separator of the file system (e.g. '\\' on Windows).
    static String entryName(Path relativePath) {
        StringJoiner joiner = new StringJoiner("/");
        relativePath.forEach(element -> joiner.add(element.toString()));
        return joiner.toString();
    }

    /**
     * Writes an entry. The {@code inputStream} is closed once the entry has
     * been written.
     *
     * @param entryName
     *            The name of the entry
     * @param inputStream
     *            The stream from which the entry's data can be read
     * @throws UncheckedIOException
     *             if the write fails
     */
    public void writeEntry(String entryName, InputStream inputStream) {
        JarEntry entry = new JarEntry(entryName);
        try {
            writeEntry(entry, new InputStreamEntryWriter(inputStream, true, copyBuffer));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Writes the merged service-like files, then closes the writer.
     *
     * @throws UncheckedIOException
     *             if the file cannot be closed
     */
    public void close() {
        try {
            for (Map.Entry<String, List<byte[]>> mergedEntry : mergedEntries.entrySet()) {
                byte[] content = merge(mergedEntry.getKey(), mergedEntry.getValue());
                this.writtenEntries.add(mergedEntry.getKey());
                this.jarOutput.putNextEntry(new JarEntry(mergedEntry.getKey()));
                this.jarOutput.write(content);
                this.jarOutput.closeEntry();
            }
            mergedEntries.clear();
            this.jarOutput.close();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Perform the actual write of a {@link JarEntry}. All other {@code write}
     * method delegate to this one.
     * 
     * @param entry
     *            the entry to write
     * @param entryWriter
     *            the entry writer or {@code null} if there is no content
     * @throws IOException
     *             in case of I/O errors
     */
    private void writeEntry(JarEntry entry, EntryWriter entryWriter) throws IOException {
        String parent = entry.getName();
        if (parent.endsWith("/")) {
            parent = parent.substring(0, parent.length() - 1);
        }
        if (parent.lastIndexOf("/") != -1) {
            parent = parent.substring(0, parent.lastIndexOf("/") + 1);
            if (!parent.isEmpty()) {
                writeEntry(new JarEntry(parent), null);
            }
        }

        if (entryWriter != null && mergeKind(entry.getName()) != MergeKind.NONE) {
            ByteArrayOutputStream content = new ByteArrayOutputStream();
            entryWriter.write(content);
            mergedEntries.computeIfAbsent(entry.getName(), key -> new ArrayList<>()).add(content.toByteArray());
            return;
        }
        if (this.writtenEntries.add(entry.getName())) {
            this.jarOutput.putNextEntry(entry);
            if (entryWriter != null) {
                entryWriter.write(this.jarOutput);
            }
            this.jarOutput.closeEntry();
        }
    }

    private enum MergeKind {
        NONE, LINES, PROPERTIES, APPEND
    }

    private static MergeKind mergeKind(String entryName) {
        String name = entryName.replace('\\', '/');
        if (name.startsWith("META-INF/services/") && !name.endsWith("/")
                && name.indexOf('/', "META-INF/services/".length()) == -1) {
            return MergeKind.LINES;
        }
        if (name.startsWith("META-INF/spring/") && name.endsWith(".imports")) {
            return MergeKind.LINES;
        }
        if (name.equals("META-INF/spring.factories")) {
            return MergeKind.PROPERTIES;
        }
        if (name.equals("META-INF/spring.handlers") || name.equals("META-INF/spring.schemas")) {
            return MergeKind.APPEND;
        }
        return MergeKind.NONE;
    }

    private static byte[] merge(String entryName, List<byte[]> contents) throws IOException {
        if (contents.size() == 1) {
            return contents.get(0);
        }
        StringBuilder result = new StringBuilder();
        MergeKind mergeKind = mergeKind(entryName);
        if (mergeKind == MergeKind.LINES) {
            Set<String> lines = new LinkedHashSet<>();
            for (byte[] content : contents) {
                new String(content, StandardCharsets.UTF_8).lines()
                        .map(String::trim)
                        .filter(line -> !line.isEmpty() && !line.startsWith("#"))
                        .forEach(lines::add);
            }
            lines.forEach(line -> result.append(line).append('\n'));
        } else if (mergeKind == MergeKind.PROPERTIES) {
            Map<String, Set<String>> values = new LinkedHashMap<>();
            for (byte[] content : contents) {
                Properties properties = new Properties();
                properties.load(new InputStreamReader(new ByteArrayInputStream(content), StandardCharsets.ISO_8859_1));
                new TreeSet<>(properties.stringPropertyNames()).forEach(key ->
                        Arrays.stream(properties.getProperty(key).split(","))
                                .map(String::trim)
                                .filter(value -> !value.isEmpty())
                                .forEach(value -> values.computeIfAbsent(key, k -> new LinkedHashSet<>()).add(value)));
            }
            values.forEach((key, keyValues) ->
                    result.append(key).append('=').append(String.join(",", keyValues)).append('\n'));
        } else {
            ByteArrayOutputStream appended = new ByteArrayOutputStream();
            for (byte[] content : contents) {
                appended.write(content);
                if (content.length > 0 && content[content.length - 1] != '\n') {
                    appended.write('\n');
                }
            }
            return appended.toByteArray();
        }
        return result.toString().getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Interface used to write jar entry data.
     */
    private interface EntryWriter {

        /**
         * Write entry data to the specified output stream.
         * 
         * @param outputStream
         *            the destination for the data
         * @throws IOException
         *             in case of I/O errors
         */
        void write(OutputStream outputStream) throws IOException;

    }

    /**
     * {@link EntryWriter} that writes content from an {@link InputStream}.
     */
    private static class InputStreamEntryWriter implements EntryWriter {

        private final InputStream inputStream;

        private final boolean close;

        private final byte[] buffer;

        InputStreamEntryWriter(InputStream inputStream, boolean close, byte[] buffer) {
            this.inputStream = inputStream;
            this.close = close;
            this.buffer = buffer;
        }

        // No flush here: it would write the output buffer to the file at each entry
        @Override
        public void write(OutputStream outputStream) throws IOException {
            int bytesRead = -1;
            while ((bytesRead = this.inputStream.read(buffer)) != -1) {
                outputStream.write(buffer, 0, bytesRead);
            }
            if (this.close) {
                this.inputStream.close();
            }
        }

    }

    /**
     * {@link InputStream} that can peek ahead at zip header bytes.
     */
    private static class ZipHeaderPeekInputStream extends FilterInputStream {

        private static final byte[] ZIP_HEADER = { 0x50, 0x4b, 0x03, 0x04 };

        private final byte[] header;

        private ByteArrayInputStream headerStream;

        protected ZipHeaderPeekInputStream(InputStream in) throws IOException {
            super(in);
            this.header = new byte[4];
            int len = in.read(this.header);
            this.headerStream = new ByteArrayInputStream(this.header, 0, len);
        }

        @Override
        public int read() throws IOException {
            int read = (this.headerStream == null ? -1 : this.headerStream.read());
            if (read != -1) {
                this.headerStream = null;
                return read;
            }
            return super.read();
        }

        @Override
        public int read(byte[] b) throws IOException {
            return read(b, 0, b.length);
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int read = (this.headerStream == null ? -1 : this.headerStream.read(b, off, len));
            if (read != -1) {
                this.headerStream = null;
                return read;
            }
            return super.read(b, off, len);
        }

        public boolean hasZipHeader() {
            return Arrays.equals(this.header, ZIP_HEADER);
        }
    }

    /**
     * Data holder for CRC and Size.
     */
    private static class CrcAndSize {

        private final CRC32 crc = new CRC32();

        private long size;

        CrcAndSize(InputStream inputStream) throws IOException {
            load(inputStream);
        }

        private void load(InputStream inputStream) throws IOException {
            byte[] buffer = new byte[BUFFER_SIZE];
            int bytesRead;
            while ((bytesRead = inputStream.read(buffer)) != -1) {
                this.crc.update(buffer, 0, bytesRead);
                this.size += bytesRead;
            }
        }

        void setupStoredEntry(JarEntry entry) {
            entry.setSize(this.size);
            entry.setCompressedSize(this.size);
            entry.setCrc(this.crc.getValue());
            entry.setMethod(ZipEntry.STORED);
        }
    }

}