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

package dev.jeka.core.api.java;

import dev.jeka.core.api.system.JkLog;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.function.Predicate;
import java.util.jar.Attributes;
import java.util.jar.JarFile;
import java.util.jar.Manifest;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/*
 * Reads the class files of class loader entries, without loading the classes. Backs the class searches of
 * JkClassLoader.
 */
final class ClassFiles {

    // Not searched for main classes, as with the former ClassGraph implementation
    private static final List<String> MAIN_REJECTED_PACKAGES = List.of(
            "java", "javax", "com.sun", "org.apache", "org.bouncycastle",
            "org.springframework", "org.commonmark", "org.antlr", "org.objectiveweb.asm",
            "org.aspectj", "com.google.api.client", "com.google.common", "org.h2", "org.hibernate",
            "jakarta.activation", "jakarta.persistence", "org.glassfish.jaxb", "org.junit.platform",
            "org.junit.jupiter", "org.apache.logging", "io.micrometer", "org.mockito", "_shaded");

    private static final String SHADED_PACKAGE = "._shaded";

    private static final String INHERITED = "java.lang.annotation.Inherited";

    private ClassFiles() {
    }

    /*
     * Names of the classes declaring 'public static void main(String[])', in the class dirs of the class loader
     * (its parents and its jars are not searched), sorted: the public classes having one, else the non-public ones,
     * else the classes compiled for Java 25 or later having a main method that its launcher accepts (JEP 512).
     */
    static List<String> findClassesHavingMainMethod(ClassLoader classLoader) {
        List<JkInternalClassFile> classFiles = read(ownEntries(classLoader), false).stream()
                .filter(classFile -> !isInRejectedPackage(classFile.getClassName()))
                .collect(Collectors.toList());
        List<JkInternalClassFile> mainClasses = classFiles.stream()
                .filter(JkInternalClassFile::hasMainMethod)
                .collect(Collectors.toList());
        List<String> publicOnes = mainClasses.stream()
                .filter(JkInternalClassFile::isPublic)
                .map(JkInternalClassFile::getClassName)
                .collect(Collectors.toList());
        if (!publicOnes.isEmpty()) {
            return publicOnes;
        }
        if (!mainClasses.isEmpty()) {
            return mainClasses.stream().map(JkInternalClassFile::getClassName).collect(Collectors.toList());
        }
        return classFiles.stream()
                .filter(JkInternalClassFile::hasJava25MainMethod)
                .map(JkInternalClassFile::getClassName)
                .collect(Collectors.toList());
    }

    /*
     * Names of the public classes of the class loader entries (dirs and jars, not its parents) whose annotation
     * names match the predicate, sorted.
     */
    static List<String> findClassesMatchingAnnotations(ClassLoader classLoader,
                                                       Predicate<List<String>> annotationNamePredicate) {
        List<JkInternalClassFile> classFiles = read(ownEntries(classLoader), true);
        Map<String, JkInternalClassFile> byInternalName = new HashMap<>();
        classFiles.forEach(classFile -> byInternalName.put(classFile.getInternalName(), classFile));
        return classFiles.stream()
                .filter(JkInternalClassFile::isPublic)
                .filter(classFile -> annotationNamePredicate.test(annotationNames(classFile, byInternalName)))
                .map(JkInternalClassFile::getClassName)
                .collect(Collectors.toList());
    }

    /*
     * The annotations of the class, plus those of its superclasses whose type is annotated with @Inherited. Only
     * the superclasses and annotation types found in the same entries are known.
     */
    private static List<String> annotationNames(JkInternalClassFile classFile,
                                                Map<String, JkInternalClassFile> byInternalName) {
        List<String> result = new ArrayList<>(classFile.getAnnotationNames());
        Set<String> visited = new HashSet<>();
        JkInternalClassFile current = byInternalName.get(classFile.getSuperInternalName());
        while (current != null && visited.add(current.getInternalName())) {
            for (String annotationName : current.getAnnotationNames()) {
                JkInternalClassFile annotationType = byInternalName.get(annotationName.replace('.', '/'));
                if (annotationType != null && annotationType.getAnnotationNames().contains(INHERITED)
                        && !result.contains(annotationName)) {
                    result.add(annotationName);
                }
            }
            current = current.getSuperInternalName() == null ? null
                    : byInternalName.get(current.getSuperInternalName());
        }
        return result;
    }

    /*
     * The existing jars and dirs of the class loader and its parents, parents first, including the 'Class-Path'
     * entries of jar manifests.
     */
    static List<Path> classpath(ClassLoader classLoader) {
        List<List<Path>> entriesPerLoader = new ArrayList<>();
        for (ClassLoader current = classLoader; current != null; current = current.getParent()) {
            entriesPerLoader.add(ownEntries(current));
        }
        Collections.reverse(entriesPerLoader);
        Set<Path> result = new LinkedHashSet<>();
        entriesPerLoader.forEach(entries -> entries.forEach(entry -> addWithManifestClasspath(entry, result)));
        return new ArrayList<>(result);
    }

    // The existing entries of the class loader itself: its URLs, or the application class path
    private static List<Path> ownEntries(ClassLoader classLoader) {
        List<Path> result = new ArrayList<>();
        if (classLoader instanceof URLClassLoader) {
            for (URL url : ((URLClassLoader) classLoader).getURLs()) {
                Path path = toPath(url);
                if (path != null) {
                    result.add(path);
                }
            }
        } else if (classLoader == ClassLoader.getSystemClassLoader()) {
            result.addAll(classPathEntries(System.getProperty("java.class.path", "")));
        }
        return result.stream()
                .filter(Files::exists)
                .map(path -> path.toAbsolutePath().normalize())
                .distinct()
                .collect(Collectors.toList());
    }

    /*
     * The entries of a class path string. As the java launcher does, an entry whose last element is '*' stands for the
     * jars of its directory: the JeKa scripts put 'jeka-boot/*' in the class path. Entries that are not valid paths
     * are skipped.
     */
    static List<Path> classPathEntries(String classPath) {
        List<Path> result = new ArrayList<>();
        for (String entry : classPath.split(File.pathSeparator)) {
            if (entry.equals("*") || entry.endsWith("/*") || entry.endsWith(File.separator + "*")) {
                result.addAll(jarsOf(entry.substring(0, entry.length() - 1)));
            } else if (!entry.isBlank()) {
                addIfValid(entry, result);
            }
        }
        return result;
    }

    private static void addIfValid(String entry, List<Path> result) {
        try {
            result.add(Paths.get(entry));
        } catch (InvalidPathException e) {
            JkLog.debug("Class path entry %s skipped: %s", entry, e.getMessage());
        }
    }

    private static List<Path> jarsOf(String dirName) {
        Path dir;
        try {
            dir = Paths.get(dirName.isEmpty() ? "." : dirName);
        } catch (InvalidPathException e) {
            JkLog.debug("Class path entry %s* skipped: %s", dirName, e.getMessage());
            return List.of();
        }
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(dir)) {
            return files.filter(file -> file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar"))
                    .filter(Files::isRegularFile)
                    .sorted()
                    .collect(Collectors.toList());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void addWithManifestClasspath(Path entry, Set<Path> result) {
        if (!result.add(entry) || Files.isDirectory(entry)) {
            return;
        }
        try (JarFile jarFile = new JarFile(entry.toFile(), false)) {
            Manifest manifest = jarFile.getManifest();
            String classPath = manifest == null ? null
                    : manifest.getMainAttributes().getValue(Attributes.Name.CLASS_PATH);
            if (classPath == null) {
                return;
            }
            for (String item : classPath.trim().split("\\s+")) {
                Path referenced = manifestEntry(entry, item);
                if (referenced != null && Files.exists(referenced)) {
                    addWithManifestClasspath(referenced.toAbsolutePath().normalize(), result);
                }
            }
        } catch (IOException e) {
            JkLog.debug("Cannot read the manifest of %s: %s", entry, e);
        }
    }

    // 'Class-Path' items are URLs, relative to the jar location
    private static Path manifestEntry(Path jar, String item) {
        try {
            URL url = new URL(jar.toUri().toURL(), item);
            return toPath(url);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static Path toPath(URL url) {
        if (!"file".equals(url.getProtocol())) {
            return null;
        }
        try {
            return Paths.get(url.toURI());
        } catch (URISyntaxException | RuntimeException e) {
            return null;
        }
    }

    // Reads the class files of the dirs, and of the jars if asked, sorted by class name
    private static List<JkInternalClassFile> read(List<Path> entries, boolean includeJars) {
        Map<String, JkInternalClassFile> result = new TreeMap<>();
        for (Path entry : entries) {
            if (Files.isDirectory(entry)) {
                readDir(entry, result);
            } else if (includeJars) {
                readJar(entry, result);
            }
        }
        return new ArrayList<>(result.values());
    }

    private static void readDir(Path dir, Map<String, JkInternalClassFile> result) {
        try (Stream<Path> paths = Files.walk(dir)) {
            for (Path file : paths.filter(ClassFiles::isClassFile).collect(Collectors.toList())) {
                add(JkInternalClassFile.read(Files.readAllBytes(file)), result);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read the class files of " + dir, e);
        }
    }

    private static void readJar(Path jar, Map<String, JkInternalClassFile> result) {
        try (ZipFile zipFile = new ZipFile(jar.toFile())) {
            Enumeration<? extends ZipEntry> entries = zipFile.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                if (entry.isDirectory() || !name.endsWith(".class") || name.startsWith("META-INF/")) {
                    continue;
                }
                try (InputStream inputStream = zipFile.getInputStream(entry)) {
                    add(JkInternalClassFile.read(inputStream.readAllBytes()), result);
                }
            }
        } catch (IOException e) {
            JkLog.debug("Cannot read %s: %s", jar, e);
        }
    }

    private static boolean isClassFile(Path path) {
        String fileName = path.getFileName().toString();
        return fileName.endsWith(".class") && !fileName.equals("module-info.class")
                && !fileName.equals("package-info.class") && Files.isRegularFile(path);
    }

    // The first one found wins, as for class loading
    private static void add(JkInternalClassFile classFile, Map<String, JkInternalClassFile> result) {
        if (classFile != null && !classFile.getInternalName().endsWith("module-info")) {
            result.putIfAbsent(classFile.getClassName(), classFile);
        }
    }

    private static boolean isInRejectedPackage(String className) {
        int lastDot = className.lastIndexOf('.');
        String packageName = lastDot < 0 ? "" : className.substring(0, lastDot);
        if (packageName.endsWith(SHADED_PACKAGE) || packageName.contains(SHADED_PACKAGE + ".")) {
            return true;
        }
        return MAIN_REJECTED_PACKAGES.stream()
                .anyMatch(rejected -> packageName.equals(rejected) || packageName.startsWith(rejected + "."));
    }

}
