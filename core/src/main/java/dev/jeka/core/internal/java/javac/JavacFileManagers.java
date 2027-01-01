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

package dev.jeka.core.internal.java.javac;

import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.internal.utils.SystemUtils;

import javax.tools.JavaCompiler;
import javax.tools.StandardJavaFileManager;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Keeps the file managers of javac between the compilations of a build: they hold the libraries and the classes of the JDK
 * opened, which most modules have in common.
 * <p>
 * A file manager remembers the options of the previous compilation, so it is only used again with the same ones, except
 * those that each compilation sets: classpath and output directories. It is used by one thread at a time.
 */
public final class JavacFileManagers {

    private static final String JAVAC = "com.sun.tools.javac.api.JavacTool";

    private static final Set<String> CLASSPATH_OPTIONS = Set.of("-cp", "-classpath", "--class-path");

    private static final Set<String> PROCESSOR_PATH_OPTIONS = Set.of("-processorpath", "--processor-path");

    private static final Set<String> OUTPUT_OPTIONS = Set.of("-d", "-s");

    // They read other files, which are not checked here
    private static final List<String> EXCLUDED_OPTION_PREFIXES = List.of("-p", "--module", "--patch-module", "--upgrade",
            "--system", "-sourcepath", "--source-path", "-Xbootclasspath", "-extdirs", "-endorseddirs", "-Xplugin", "@",
            "-J", "-h");

    // Enough for the modules compiled in parallel
    private static final int MAX_IDLE = Math.max(2, Runtime.getRuntime().availableProcessors());

    private static final List<Entry> IDLE = new ArrayList<>();

    private JavacFileManagers() {
    }

    /**
     * Runs the specified compilation with a file manager.
     *
     * @param compilation returns <code>true</code> if it succeeds. Its argument is <code>null</code> when the compiler must
     *                    create the file manager.
     */
    public static boolean compile(JavaCompiler compiler, List<String> options,
                                  Function<StandardJavaFileManager, Boolean> compilation) {
        List<String> key = new ArrayList<>();
        List<Path> classpath = new ArrayList<>();
        if (!JAVAC.equals(compiler.getClass().getName()) || !readOptions(options, key, classpath)) {
            return compilation.apply(null);
        }
        Entry entry = take(key);
        if (entry == null) {
            entry = new Entry(key, compiler.getStandardFileManager(null, null, null), new HashMap<>());
        }
        boolean success = false;
        try {
            entry.addFiles(classpath);  // before they are read
            success = compilation.apply(entry.fileManager);
        } finally {
            if (success && entry.isReusable()) {
                giveBack(entry);
            } else {
                entry.close();
            }
        }
        return success;
    }

    /**
     * Closes the file managers holding the specified file. To call before modifying or deleting it.
     */
    public static void release(Path file) {
        Path path = normalize(file);
        List<Entry> toClose = new ArrayList<>();
        synchronized (IDLE) {
            IDLE.removeIf(entry -> entry.files.containsKey(path) && toClose.add(entry));
        }
        toClose.forEach(Entry::close);
    }

    // Returns false if the file manager can't be shared with these options
    private static boolean readOptions(List<String> options, List<String> key, List<Path> classpath) {
        for (int i = 0; i < options.size(); i++) {
            String option = options.get(i);
            if (isExcluded(option)) {
                return false;
            }
            key.add(option);
            if (PROCESSOR_PATH_OPTIONS.contains(option) && i + 1 < options.size()) {
                addPaths(options.get(i + 1), classpath);  // the path is also a part of the key
            }
            boolean classpathOption = CLASSPATH_OPTIONS.contains(option);
            if ((classpathOption || OUTPUT_OPTIONS.contains(option)) && i + 1 < options.size()) {
                i++;  // NOSONAR: skips the value
                if (classpathOption) {
                    addPaths(options.get(i), classpath);
                }
            }
        }
        // Otherwise javac uses the current classpath, or writes along with the sources
        return key.contains("-d") && key.stream().anyMatch(CLASSPATH_OPTIONS::contains);
    }

    private static boolean isExcluded(String option) {
        return !option.startsWith("-parameters") && !option.startsWith("-proc")
                && EXCLUDED_OPTION_PREFIXES.stream().anyMatch(option::startsWith);
    }

    private static void addPaths(String value, List<Path> paths) {
        for (String item : value.split(File.pathSeparator)) {
            if (!item.isEmpty()) {
                paths.add(normalize(Path.of(item)));
            }
        }
    }

    private static Entry take(List<String> key) {
        List<Entry> toClose = new ArrayList<>();
        Entry result = null;
        synchronized (IDLE) {
            for (Entry entry : List.copyOf(IDLE)) {
                if (!entry.key.equals(key)) {
                    continue;
                }
                IDLE.remove(entry);
                if (entry.isUpToDate()) {
                    result = entry;
                    break;
                }
                toClose.add(entry);
            }
        }
        toClose.forEach(Entry::close);
        return result;
    }

    private static void giveBack(Entry entry) {
        Entry toClose = null;
        synchronized (IDLE) {
            IDLE.add(entry);
            if (IDLE.size() > MAX_IDLE) {
                toClose = IDLE.remove(0);
            }
        }
        if (toClose != null) {
            toClose.close();
        }
    }

    private static Path normalize(Path path) {
        return path.toAbsolutePath().normalize();
    }

    /**
     * @param files state of the files of the classpaths when they were first opened. Directories are not held opened.
     */
    private record Entry(List<String> key, StandardJavaFileManager fileManager, Map<Path, String> files) {

        void addFiles(List<Path> classpath) {
            for (Path path : classpath) {
                if (!Files.isDirectory(path)) {
                    files.computeIfAbsent(path, Entry::state);
                }
            }
        }

        boolean isUpToDate() {
            return files.entrySet().stream().allMatch(file -> file.getValue().equals(state(file.getKey())));
        }

        // Windows can't replace nor delete an opened file: only those of the cache, which don't change, are kept opened
        boolean isReusable() {
            Path cache = normalize(JkLocator.getCacheDir());
            return !SystemUtils.IS_WINDOWS || files.keySet().stream().allMatch(file -> file.startsWith(cache));
        }

        void close() {
            try {
                fileManager.close();
            } catch (IOException e) {  // NOSONAR: nothing more to do with it
                // The files are closed by the end of the JVM
            }
        }

        private static String state(Path file) {
            try {
                BasicFileAttributes attributes = Files.readAttributes(file, BasicFileAttributes.class);
                return attributes.size() + " " + attributes.lastModifiedTime() + " " + attributes.fileKey();
            } catch (IOException e) {
                return "missing";
            }
        }
    }

}
