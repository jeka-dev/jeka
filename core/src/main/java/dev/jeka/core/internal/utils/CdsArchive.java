/*
 * Copyright 2014-2026  the original author or authors.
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

import com.sun.management.HotSpotDiagnosticMXBean;

import javax.management.JMException;
import javax.management.ObjectName;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.io.StringWriter;
import java.lang.management.ManagementFactory;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Creates the CDS archive (Class Data Sharing) from which the next JVMs of JeKa start faster: it holds the classes of
 * JeKa and of javac, already parsed.
 * <p>
 * The launcher scripts choose its location, one per JDK, next to the JeKa jar. When it doesn't exist yet, they start the
 * JVM with <code>-XX:+RecordDynamicDumpInfo</code> and give this location in the {@link #PATH_PROPERTY} system property.
 */
public final class CdsArchive {

    /** System property holding the path of the archive to create. Not set when there is nothing to create. */
    public static final String PATH_PROPERTY = "jeka.internal.cds.archive";

    // The launchers look for this file: they don't ask again for an archive that this JDK can't create
    static final String FAILED_SUFFIX = ".failed";

    private static final String ARCHIVE_SUFFIX = ".jsa";

    // Two JDKs, each with two versions of Kotlin
    private static final int MAX_ARCHIVES = 6;

    // In the base directory. The launchers read it: it holds the end of the name of the archive that suits this project
    static final String PROFILE_FILE = ".jeka-work/cds-profile";

    // Not in the name given by the launchers, which have no such character
    private static final String PROFILE_SEPARATOR = "+";

    private static volatile boolean compiled;

    private static volatile boolean compiledInProcess;

    private static volatile String profile;

    private CdsArchive() {
    }

    /**
     * Notifies that Java sources have been compiled successfully: this run is a real build, whose classes are worth
     * archiving.
     */
    public static void notifyCompilation(boolean inProcess) {
        compiled = true;
        if (inProcess) {
            compiledInProcess = true;
        }
    }

    /**
     * Notifies that Kotlin sources have been compiled successfully in this JVM, by the specified compiler. Its thousands of
     * classes go in an archive of their own, which the projects using the same compiler share.
     *
     * @param compiler Name and version of the compiler.
     */
    public static synchronized void notifyKotlinCompilation(String compiler) {
        if (profile == null) {
            profile = PROFILE_SEPARATOR + compiler.replaceAll("[^a-zA-Z0-9._-]", "_");
        }
    }

    /**
     * Creates the archive if the launcher asked for it and if this run compiled Java or Kotlin sources. Tells the launcher
     * which archive suits the project. Never fails: JeKa works without the archive.
     *
     * @return The reason why the archive couldn't be created, or <code>null</code>.
     */
    public static String createIfRequested(Path baseDir) {
        if (profile != null) {
            writeProfile(baseDir, profile);
        }
        String path = System.getProperty(PATH_PROPERTY);
        if (path == null || path.isEmpty() || !compiled && profile == null) {
            return null;
        }
        Path archive = archiveToCreate(Paths.get(path).toAbsolutePath(), profile);
        if (archive == null) {
            return null;
        }
        try {
            Path jar = Paths.get(CdsArchive.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            if (!isUsableByNextRuns(jar, jvmStart(), System.getenv("JEKA_OPTS"))) {
                return "the JeKa jar or the memory settings of this run differ from those of the next runs";
            }
        } catch (IOException | URISyntaxException | RuntimeException | LinkageError e) {
            return e.toString();
        }
        return create(archive, !compiledInProcess);
    }

    // The launcher asks for the archive of the last build of the project: this one may have compiled nothing in Kotlin, or
    // with another version.
    static Path archiveToCreate(Path requested, String profile) {
        String name = requested.getFileName().toString();
        int separator = name.indexOf(PROFILE_SEPARATOR);
        if (profile == null) {
            return separator < 0 ? requested : null;
        }
        String prefix = separator < 0 ? name.substring(0, name.length() - ARCHIVE_SUFFIX.length())
                : name.substring(0, separator);
        Path archive = requested.resolveSibling(prefix + profile + ARCHIVE_SUFFIX);

        // The launcher has found the requested one missing or outdated, not this one
        return archive.equals(requested) || !isUpToDate(archive) ? archive : null;
    }

    private static boolean isUpToDate(Path archive) {
        try {
            Path jar = Paths.get(CdsArchive.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            return archive.toFile().lastModified() > jar.toFile().lastModified();
        } catch (URISyntaxException e) {
            return false;
        }
    }

    static void writeProfile(Path baseDir, String profile) {
        Path file = baseDir.resolve(PROFILE_FILE);
        try {
            if (!Files.exists(file) || !Files.readString(file).equals(profile)) {
                Files.createDirectories(file.getParent());
                Files.writeString(file, profile);
            }
        } catch (IOException e) {  // NOSONAR: read-only project, its next builds are just slower

        }
    }

    // Returns the reason of the failure, or null
    static String create(Path archive, boolean loadCompiler) {
        try {
            Files.createDirectories(archive.getParent());
            if (loadCompiler) {
                loadCompilerClasses(archive.getParent());
            }
            dumpTo(archive);
            deleteOldest(archive.getParent());
            return null;
        } catch (IOException | JMException | RuntimeException | LinkageError e) {
            markAsFailed(archive);
            return e.toString();
        }
    }

    // The JVM ignores an archive created from another jar, as when JeKa builds itself, or without compressed oops, as
    // with JEKA_OPTS=-Xmx40g
    static boolean isUsableByNextRuns(Path jar, long jvmStart, String jekaOpts) throws IOException {
        if (!Files.isRegularFile(jar) || Files.getLastModifiedTime(jar).toMillis() >= jvmStart) {
            return false;
        }
        if (jekaOpts == null || jekaOpts.isBlank()) {
            return true;
        }
        HotSpotDiagnosticMXBean hotSpot = ManagementFactory.getPlatformMXBean(HotSpotDiagnosticMXBean.class);
        return Boolean.parseBoolean(hotSpot.getVMOption("UseCompressedOops").getValue());
    }

    private static long jvmStart() {
        return ManagementFactory.getRuntimeMXBean().getStartTime();
    }

    // Same as 'jcmd <pid> VM.cds dynamic_dump <file>', from inside the JVM.
    // Written aside, then moved: another JeKa may start, or create the same archive, at the same time.
    private static void dumpTo(Path archive) throws IOException, JMException {
        Path temp = archive.resolveSibling(archive.getFileName() + "." + ProcessHandle.current().pid() + ".tmp");
        try {
            String result = dump(temp);
            if (!Files.exists(temp)) {
                throw new IOException(result);
            }
            install(temp, archive, jvmStart());
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    static void install(Path temp, Path archive, long jvmStart) throws IOException {
        temp.toFile().setWritable(true);  // NOSONAR: Windows neither replaces nor deletes a read-only file
        try {
            Files.move(temp, archive, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {

            // Windows doesn't replace the archive that another JeKa has just created, once it is in use
            if (archive.toFile().lastModified() < jvmStart) {
                throw e;
            }
        }
    }

    // The JDK prints a message on the standard output, whatever the logging options
    private static String dump(Path file) throws JMException {
        PrintStream stdout = System.out;  // NOSONAR: put back below, nothing is printed
        System.setOut(new PrintStream(OutputStream.nullOutputStream()));
        try {
            Object result = ManagementFactory.getPlatformMBeanServer().invoke(
                    new ObjectName("com.sun.management:type=DiagnosticCommand"),
                    "vmCds",
                    new Object[] {new String[] {"dynamic_dump", file.toString()}},
                    new String[] {String[].class.getName()});
            return String.valueOf(result).trim();
        } finally {
            System.setOut(stdout);
        }
    }

    // When the build only compiled with the javac of another JDK, the archive would miss the compiler for all the
    // projects using this JeKa.
    static void loadCompilerClasses(Path workDir) throws IOException {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            return;
        }
        String code = "import java.util.*; import java.util.stream.*;\n"
                + "class Sample { enum Kind { A, B } record Item(String name, Kind kind) {}\n"
                + "  List<String> names(List<Item> items) {\n"
                + "    return items.stream().filter(item -> item.kind() == Kind.A).map(Item::name)"
                + ".collect(Collectors.toList()); } }";
        JavaFileObject source = new SimpleJavaFileObject(URI.create("string:///Sample.java"), JavaFileObject.Kind.SOURCE) {
            @Override
            public CharSequence getCharContent(boolean ignoreEncodingErrors) {
                return code;
            }
        };
        Path classDir = Files.createTempDirectory(workDir, "javac");
        try {
            compiler.getTask(new StringWriter(), null, diagnostic -> { },
                    List.of("-proc:none", "-d", classDir.toString()), null, List.of(source)).call();
        } finally {
            deleteDir(classDir);
        }
    }

    private static void deleteDir(Path dir) throws IOException {
        try (Stream<Path> files = Files.walk(dir)) {
            files.sorted(Comparator.reverseOrder()).forEach(file -> file.toFile().delete());  // NOSONAR: temp files
        }
    }

    // One archive per JDK build: those of the JDKs no longer used would stay forever
    static void deleteOldest(Path dir) throws IOException {
        List<Path> archives;
        try (Stream<Path> files = Files.list(dir)) {
            archives = files.filter(file -> file.getFileName().toString().endsWith(ARCHIVE_SUFFIX))
                    .sorted(Comparator.comparing((Path file) -> file.toFile().lastModified()).reversed())
                    .collect(Collectors.toList());
        }
        for (Path file : archives.subList(Math.min(MAX_ARCHIVES, archives.size()), archives.size())) {
            file.toFile().delete();  // NOSONAR: on Windows, an archive in use can't be deleted. The next creation does it.
        }
    }

    private static void markAsFailed(Path archive) {
        try {
            Files.writeString(archive.resolveSibling(archive.getFileName() + FAILED_SUFFIX), "");
        } catch (IOException e) {  // NOSONAR: read-only distribution, nothing more to do

        }
    }

}
