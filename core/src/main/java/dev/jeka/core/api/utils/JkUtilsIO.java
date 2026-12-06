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

package dev.jeka.core.api.utils;

import java.io.*;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipFile;

/**
 * Utility class for dealing with inputs/outputs.
 *
 * @author Jerome Angibaud
 */
public final class JkUtilsIO {

    private JkUtilsIO() {
    }

    /**
     * Creates a print stream discarding everything written to it.
     */
    public static PrintStream nopPrintStream() {
        return new PrintStream(nopOutputStream());
    }

    /**
     * Creates an output stream discarding everything written to it.
     */
    public static OutputStream nopOutputStream() {
        return new OutputStream() {

            @Override
            public void write(int paramInt) throws IOException {
                // Do nothing
            }
        };
    }

    /**
     * Same as {@link URL#URL(String)} but throwing only unchecked exceptions.
     */
    public static URL toUrl(String url) {
        try {
            return new URL(url);
        } catch (MalformedURLException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Same as {@link URI#toURL()} but throwing only unchecked exceptions.
     */
    public static URL toUrl(URI uri) {
        try {
            return uri.toURL();
        } catch (MalformedURLException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Returns <code>true</code> if the protocol of the specified URL is http or https.
     */
    public static boolean isHttpOrHttps(URL url) {
        String protocol = url.getProtocol();
        return "http".equals(protocol) || "https".equals(protocol);
    }

    /**
     * Converts the specified URL string into a {@link URI}.
     *
     * @throws IllegalArgumentException if the string is not a valid URL.
     */
    public static URI toUri(String uri) {
        try {
            return new URL(uri).toURI();
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException(e);
        } catch (MalformedURLException e) {
            throw new IllegalArgumentException(e);
        }
    }

    /**
     * Closes the specified closeable objects, ignoring <code>null</code> ones and any exception.
     */
    public static void closeQuietly(Closeable... closeables) {
        for (final Closeable closeable : closeables) {
            try {
                if (closeable != null) {
                    closeable.close();
                }
            } catch (final Exception e) {
                // Ignored
            }
        }
    }

    /**
     * Closes the specified object if it is {@link Closeable}, ignoring any exception.
     */
    public static void closeIfClosable(Object closeable) {
        if (closeable != null && closeable instanceof  Closeable) {
            try {
                ((Closeable)closeable).close();
            } catch (final Exception e) {
                // Ignored
            }
        }
    }

    /**
     * Closes the specified closeable objects, ignoring <code>null</code> ones.
     *
     * @throws UncheckedIOException if closing fails.
     */
    public static void closeOrFail(Closeable... closeables) {
        for (final Closeable closeable : closeables) {
            try {
                if (closeable != null) {
                    closeable.close();
                }
            } catch (final IOException e) {
                throw new UncheckedIOException("Cannot close " + closeable, e);
            }
        }
    }

    /**
     * Same as {@link FileInputStream} constructor but throwing unchecked
     * exceptions.
     */
    public static FileInputStream inputStream(File file) {
        try {
            return new FileInputStream(file);
        } catch (final FileNotFoundException e) {
            throw new UncheckedIOException("File " + file + " not found.", e);
        }
    }

    /**
     * Same as {@link FileOutputStream} constructor but throwing an {@link IllegalArgumentException} instead of
     * {@link FileNotFoundException}.
     */
    public static FileOutputStream outputStream(File file, boolean append) {
        try {
            return new FileOutputStream(file, append);
        } catch (final FileNotFoundException e) {
            throw new IllegalArgumentException("File " + file + " not found.", e);
        }
    }

    /**
     * Same as {@link URL#openStream()} but throwing only unchecked exceptions.
     */
    public static InputStream inputStream(URL file) {
        try {
            return file.openStream();
        } catch (final IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Equivalent to {@link InputStream#read()} but throwing only unchecked
     * exceptions.
     */
    public static int read(InputStream inputStream) {
        try {
            return inputStream.read();
        } catch (final IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Returns the content of the specified input stream, line by line, decoded with the default charset.
     */
    public static List<String> readAsLines(InputStream in) {
        final List<String> result = new LinkedList<>();
        final BufferedReader reader = new BufferedReader(new InputStreamReader(in));
        String line;
        try {
            while ((line = reader.readLine()) != null) {
                result.add(line);
            }
        } catch (final IOException e) {
            throw new UncheckedIOException(e);
        }
        return result;
    }

    /**
     * Returns the content of the given URL as a string, decoded with the default charset. Lines are joined with the
     * system line separator.
     */
    public static String read(URL url) {
        try (InputStream is =  url.openStream()){
            return readAsString(is);
        } catch (final IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Returns the content of the given input stream as a single string, decoded with the default charset.
     * Lines are joined with the system line separator, and the last line break is dropped.
     */
    public static String readAsString(InputStream in) {
        final BufferedReader reader = new BufferedReader(new InputStreamReader(in));
        final StringBuilder out = new StringBuilder();
        final String newLine = System.getProperty("line.separator");
        String line;
        boolean firstTime = true;
        try {
            while ((line = reader.readLine()) != null) {
                if (!firstTime) {
                    out.append(newLine);
                }
                out.append(line);
                firstTime = false;
            }
        } catch (final IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toString();
    }

    /**
     * Closes the specified zip files. Despite its name, this method is not quiet: it throws an
     * {@link UncheckedIOException} if closing fails.
     */
    public static void closeQuietly(ZipFile... zipFiles) {
        for (final ZipFile zipFile : zipFiles) {
            try {
                zipFile.close();
            } catch (final IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }

    /**
     * Copies the content of a URL to a file of the specified cache dir, named after the last segment of the URL
     * path, and returns this file. If the file already exists, the URL is not read and the file is returned as is.
     *
     * @param report The stream to report on, or <code>null</code> for no report.
     */
    public static Path copyUrlContentToCacheFile(URL url, PrintStream report, Path cacheDir) {
        final String name = JkUtilsString.substringAfterLast(url.getPath(), "/");
        final Path result = cacheDir.resolve(name);
        if (Files.exists(result)) {
            if (report != null) {
                report.println("Url " + url.toExternalForm() + " transformed to file by reading existing cached file "
                        + result);
            }
            return result;
        }
        JkUtilsPath.createFileSafely(result);
        if (report != null) {
            report.println("Url " + url.toExternalForm() + " transformed to file by creating file "
                    + result);
        }
        copyUrlToFile(url, result);
        return result;
    }

    /**
     * Copies the content of the given URL to the specified file, replacing its content.
     */
    public static void copyUrlToFile(URL url, Path file) {
        if (!Files.exists(file)) {
            JkUtilsPath.createFile(file);
        }
        try (OutputStream fileOutputStream = Files.newOutputStream(file);
                final InputStream inputStream = url.openStream()){
            copy(inputStream, fileOutputStream);
        } catch (final IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Same as {@link #copyUrlToFile(URL, Path)}, with the URL given as a string.
     */
    public static void copyUrlToFile(String url, Path file) {
        copyUrlToFile(JkUtilsIO.toUrl(url), file);
    }

    /**
     * Copies the content of the given input stream to the specified output stream. Neither stream is closed.
     */
    public static void copy(InputStream in, OutputStream out) {
        final byte[] buf = new byte[1024];
        int len;
        try {
            while ((len = in.read(buf)) > 0) {
                out.write(buf, 0, len);
                out.flush();
            }
        } catch (final IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Same as {@link OutputStream#write(byte[])} but throwing only unchecked exceptions.
     */
    public static void write(OutputStream outputStream, byte[] bytes) {
        try {
            outputStream.write(bytes);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Same as {@link OutputStream#flush()} but throwing only unchecked exceptions.
     */
    public static void flush(OutputStream outputStream) {
        try {
            outputStream.flush();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        ;
    }

    /**
     * Serializes the specified object to the specified file, replacing its content.
     */
    public static void serialize(Object object, Path file) {
        try (OutputStream out = Files.newOutputStream(file)){
            serialize(object, out);
        } catch (final IOException e) {
            throw new UncheckedIOException("File must exist.", e);
        }
    }

    /**
     * Serializes the specified object to the specified output stream, then closes it.
     */
    public static void serialize(Object object, OutputStream outputStream) {
        try {
            final OutputStream buffer = new BufferedOutputStream(outputStream);
            try (ObjectOutput output = new ObjectOutputStream(buffer)) {
                output.writeObject(object);
            }
        } catch (final IOException e) {
            throw new UncheckedIOException("Error while serializing " + object, e);
        }
    }

    /**
     * Deserializes the content of the specified file to a Java object.
     */
    public static <T> T deserialize(Path file) {
        try {
            return deserialize(Files.newInputStream(file));
        } catch (final IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Deserializes the content of the specified input stream to a Java object, then closes the stream.
     * Classes are loaded with the class loader of this class.
     */
    public static <T> T deserialize(InputStream inputStream) {
        return deserialize(inputStream, JkUtilsIO.class.getClassLoader());
    }

    /**
     * Deserializes the content of the specified input stream to a Java object whose classes are loaded with the
     * specified class loader, then closes the stream.
     */
    public static <T> T deserialize(InputStream inputStream, final ClassLoader classLoader) {
        try (final InputStream buffer = new BufferedInputStream(inputStream)) {
            final ObjectInput input = new ObjectInputStream(buffer) {

                @Override
                protected Class<?> resolveClass(ObjectStreamClass desc) throws IOException, ClassNotFoundException {

                    final String name = desc.getName();
                    try {
                        return Class.forName(name, false, classLoader);
                    } catch (final ClassNotFoundException ex) {
                        final Class<?> cl = primClasses.get(name);
                        if (cl != null) {
                            return cl;
                        } else {
                            throw ex;
                        }
                    }

                }

            };
            return (T) input.readObject();
        } catch (final IOException | ClassNotFoundException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Clones the specified object by serializing it, then deserializing it with classes loaded from the
     * specified class loader.
     */
    @SuppressWarnings("unchecked")
    public static <T> T cloneBySerialization(Object objectToClone, ClassLoader targetClassLoader) {
        final ByteArrayOutputStream arrayOutputStream = new ByteArrayOutputStream();
        serialize(objectToClone, arrayOutputStream);
        final byte[] bytes = arrayOutputStream.toByteArray();
        final ByteArrayInputStream bin = new ByteArrayInputStream(bytes);
        return deserialize(bin, targetClassLoader);
    }

    /**
     * Creates and starts a {@link JkStreamGobbler} copying the specified input stream to the specified output
     * streams.
     *
     * @param process The process producing the input stream: the gobbler stops shortly after it dies.
     */
    public static JkStreamGobbler newStreamGobbler(Process process, InputStream is, OutputStream ... outputStreams) {
        return new JkStreamGobbler(process, is, outputStreams);
    }

    /**
     * Runs a thread copying all data from an input stream to output streams. The thread is started when the
     * instance is created. It stops when the input stream ends, at most 5 seconds after the process producing it
     * dies, or when {@link #stop()} is called.
     */
    public static final class JkStreamGobbler {

        private final InnerRunnable innerRunnable;

        private final Thread thread;

        private JkStreamGobbler(Process process, InputStream is, OutputStream... outputStreams) {
            this.innerRunnable = new InnerRunnable(process, is, outputStreams);
            thread = new Thread(innerRunnable);
            thread.start();
        }

        /**
         * Asks the thread to stop. It stops once its current read returns.
         */
        public void stop() {
            this.innerRunnable.stop.set(true);
        }

        /**
         * Waits for the thread to end.
         */
        public void join() {
            try {
                thread.join();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }

        private static class InnerRunnable implements Runnable {

            private final InputStream in;

            private final OutputStream[] outs;

            private final AtomicBoolean stop = new AtomicBoolean(false);

            // This runnable must stop when the process dies.
            private final Process process;

            // Time given to read the remaining output, once the process is dead.
            // It's bounded, cause a descendant process may hold the stream open.
            private static final long DRAIN_TIMEOUT_MS = 5000;

            private long lastCheckAliveTs = 0;

            private long deadTs = -1;

            private InnerRunnable(Process process, InputStream is, OutputStream[] outputStreams) {
                this.in = is;
                this.outs = outputStreams;
                this.process = process;
            }

            @Override
            public void run() {
                // Copy raw bytes, as decoding then writing chars one by one corrupts non-ASCII ones.
                try (InputStream is = in) {
                    byte[] buffer = new byte[8192];
                    while (!stop.get() && shouldContinue()) {
                        int count = is.read(buffer);
                        if (count == -1) {
                            break;
                        }
                        for (OutputStream out : outs) {
                            out.write(buffer, 0, count);
                            out.flush();
                        }
                    }
                } catch (final IOException e) {
                    throw new UncheckedIOException(e);
                }
            }

            // A dead process may have left some output to read, so we can't stop as soon as it dies.
            // Avoid checking for process alive at every round.
            private boolean shouldContinue() {
                long ts = System.currentTimeMillis();
                if (deadTs >= 0) {
                    return ts - deadTs < DRAIN_TIMEOUT_MS;
                }
                if ((ts - lastCheckAliveTs) >= 1000) {
                    lastCheckAliveTs = ts;
                    if (!process.isAlive()) {
                        deadTs = ts;
                    }
                }
                return true;
            }
        }
    }

    /* table mapping primitive type names to corresponding class objects */
    private static final HashMap<String, Class<?>> primClasses = new HashMap<>(8, 1.0F);

    static {
        primClasses.put("boolean", boolean.class);
        primClasses.put("byte", byte.class);
        primClasses.put("char", char.class);
        primClasses.put("short", short.class);
        primClasses.put("int", int.class);
        primClasses.put("long", long.class);
        primClasses.put("float", float.class);
        primClasses.put("double", double.class);
        primClasses.put("void", void.class);
    }

}