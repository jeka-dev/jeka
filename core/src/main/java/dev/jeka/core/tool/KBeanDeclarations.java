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

package dev.jeka.core.tool;

import dev.jeka.core.api.system.JkException;
import dev.jeka.core.internal.java.JarPacker;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Reads the KBean classes that the jars (or class dirs) of the JeKa classpath declare in their
 * <code>META-INF/jeka-kbeans</code> file. The classes of these entries are not scanned: an entry without this file
 * provides no KBean.
 * <p>
 * The file has the format of <code>META-INF/services</code> files: UTF-8 text, one fully qualified class name per
 * line; '#' starts a comment and blank lines are ignored.
 * <p>
 * An entry can't declare a KBean having the name of a KBean of JeKa core (as <code>project</code>): it could
 * otherwise replace it.
 */
final class KBeanDeclarations {

    /**
     * Location, in a jar, of the file declaring the KBeans it provides.
     */
    static final String LOCATION = JarPacker.KBEAN_DECLARATION_ENTRY;

    private KBeanDeclarations() {
    }

    /**
     * Returns the KBean class names declared by the specified classpath entries, in classpath order and without
     * duplicates.
     *
     * @param classpath The jars or class dirs to read the declarations from.
     * @param coreEntry The jar (or class dir) of JeKa core, whose KBeans can't be shadowed.
     * @throws JkException if an entry declares a KBean having the name of a core KBean.
     */
    static List<String> read(Iterable<Path> classpath, Path coreEntry) {
        Path normalizedCoreEntry = normalize(coreEntry);
        Map<Path, List<String>> declarations = new LinkedHashMap<>();
        for (Path entry : classpath) {
            declarations.computeIfAbsent(normalize(entry), KBeanDeclarations::readEntry);
        }
        List<String> coreClassNames = declarations.computeIfAbsent(normalizedCoreEntry,
                KBeanDeclarations::readEntry);
        if (coreClassNames.isEmpty()) {
            throw new IllegalStateException("No KBean declared in " + LOCATION + " of JeKa core: " + coreEntry);
        }
        checkCoreKBeansNotShadowed(declarations, normalizedCoreEntry);
        Set<String> result = new LinkedHashSet<>();
        declarations.values().forEach(result::addAll);
        return new ArrayList<>(result);
    }

    /**
     * Returns the jars or class dirs holding a KBean declaration file, among the entries visible from the
     * specified class loader.
     */
    static List<Path> entriesHavingDeclaration(ClassLoader classLoader) {
        List<Path> result = new ArrayList<>();
        try {
            Enumeration<URL> urls = classLoader.getResources(LOCATION);
            while (urls.hasMoreElements()) {
                Path entry = entryOf(urls.nextElement());
                if (entry != null) {
                    result.add(entry);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return result;
    }

    // non-private for testing
    static List<String> parse(String content) {
        List<String> result = new ArrayList<>();
        for (String line : content.split("\\R")) {
            int commentIndex = line.indexOf('#');
            String className = (commentIndex < 0 ? line : line.substring(0, commentIndex)).trim();
            if (!className.isEmpty()) {
                result.add(className);
            }
        }
        return result;
    }

    private static void checkCoreKBeansNotShadowed(Map<Path, List<String>> declarations, Path coreEntry) {
        Map<String, String> coreKBeansByName = new HashMap<>();
        declarations.get(coreEntry).forEach(className -> coreKBeansByName.put(KBean.name(className), className));
        Set<String> coreClassNames = new HashSet<>(coreKBeansByName.values());
        for (Map.Entry<Path, List<String>> declaration : declarations.entrySet()) {
            for (String className : declaration.getValue()) {
                String coreClassName = coreKBeansByName.get(KBean.name(className));
                if (coreClassName != null && !coreClassNames.contains(className)) {
                    throw new JkException("KBean %s, declared in %s of %s, has the name '%s' of the JeKa core " +
                                    "KBean %s. A KBean can't replace a core KBean: rename it.",
                            className, LOCATION, declaration.getKey(), KBean.name(className), coreClassName);
                }
            }
        }
    }

    private static List<String> readEntry(Path entry) {
        if (Files.isDirectory(entry)) {
            Path file = entry.resolve(LOCATION);
            if (!Files.isRegularFile(file)) {
                return Collections.emptyList();
            }
            try {
                return parse(Files.readString(file, StandardCharsets.UTF_8));
            } catch (IOException e) {
                throw new UncheckedIOException("Cannot read " + file, e);
            }
        }
        if (!Files.isRegularFile(entry)) {
            return Collections.emptyList();
        }
        try (ZipFile zipFile = new ZipFile(entry.toFile())) {
            ZipEntry zipEntry = zipFile.getEntry(LOCATION);
            if (zipEntry == null) {
                return Collections.emptyList();
            }
            try (InputStream inputStream = zipFile.getInputStream(zipEntry)) {
                return parse(new String(inputStream.readAllBytes(), StandardCharsets.UTF_8));
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + LOCATION + " in " + entry, e);
        }
    }

    // Returns the jar or class dir of a resource URL as jar:file:/a/b.jar!/META-INF/jeka-kbeans, or null.
    private static Path entryOf(URL url) {
        try {
            if ("jar".equals(url.getProtocol())) {
                String spec = url.toString();
                String jarUri = spec.substring("jar:".length(), spec.lastIndexOf("!/"));
                return Paths.get(new URI(jarUri));
            }
            if ("file".equals(url.getProtocol())) {
                Path file = Paths.get(url.toURI());
                return file.getParent().getParent();  // <entry>/META-INF/jeka-kbeans
            }
        } catch (URISyntaxException | RuntimeException e) {
            return null;
        }
        return null;
    }

    private static Path normalize(Path path) {
        return path.toAbsolutePath().normalize();
    }

}
