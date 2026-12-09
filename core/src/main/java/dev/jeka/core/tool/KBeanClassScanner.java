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

import dev.jeka.core.api.java.JkInternalClassFile;
import dev.jeka.core.api.system.JkLog;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Finds the KBean classes of class dirs (as <code>jeka-src-classes</code>) by reading the header of their class
 * files: no class is loaded, and no library is needed.
 * <p>
 * A class is a KBean if it is concrete and its superclass chain reaches {@link KBean}. Superclasses found outside the
 * scanned dirs (e.g. a KBean of a plugin) are read from the specified class loader.
 */
final class KBeanClassScanner {

    private static final String KBEAN = KBean.class.getName().replace('.', '/');

    private static final String OBJECT = "java/lang/Object";

    // Internal name -> header, for the classes of the scanned dirs and the superclasses read from the class loader
    private final Map<String, JkInternalClassFile> headers = new HashMap<>();

    // Internal name -> whether it extends KBean
    private final Map<String, Boolean> extendsKBean = new HashMap<>();

    private final ClassLoader superclassLoader;

    private KBeanClassScanner(ClassLoader superclassLoader) {
        this.superclassLoader = superclassLoader;
    }

    /**
     * Returns the fully qualified names of the KBean classes of the specified class dirs, sorted.
     *
     * @param superclassLoader Class loader to read the superclasses that are not in the class dirs. Can be null:
     *                         these superclasses are then not followed.
     */
    static List<String> find(Iterable<Path> classDirs, ClassLoader superclassLoader) {
        KBeanClassScanner scanner = new KBeanClassScanner(superclassLoader);
        List<JkInternalClassFile> candidates = new ArrayList<>();
        for (Path classDir : classDirs) {
            for (Path classFile : classFiles(classDir)) {
                JkInternalClassFile header = readHeader(classFile);
                if (header != null) {
                    scanner.headers.putIfAbsent(header.getInternalName(), header);
                    candidates.add(header);
                }
            }
        }
        return candidates.stream()
                .filter(JkInternalClassFile::isConcreteClass)
                .filter(header -> scanner.extendsKBean(header.getInternalName()))
                .map(JkInternalClassFile::getClassName)
                .distinct()
                .sorted()
                .collect(Collectors.toList());
    }

    private boolean extendsKBean(String className) {
        Boolean known = extendsKBean.get(className);
        if (known != null) {
            return known;
        }
        boolean result = computeExtendsKBean(className);
        extendsKBean.put(className, result);
        return result;
    }

    private boolean computeExtendsKBean(String className) {
        Set<String> visited = new HashSet<>();
        String current = className;
        while (visited.add(current)) {
            JkInternalClassFile header = header(current);
            if (header == null || header.getSuperInternalName() == null) {
                return false;
            }
            String superName = header.getSuperInternalName();
            if (KBEAN.equals(superName)) {
                return true;
            }
            if (OBJECT.equals(superName) || isJdkClass(superName)) {
                return false;
            }
            Boolean known = extendsKBean.get(superName);
            if (known != null) {
                return known;
            }
            current = superName;
        }
        return false;  // cycle in malformed class files
    }

    private JkInternalClassFile header(String className) {
        if (headers.containsKey(className)) {
            return headers.get(className);
        }
        JkInternalClassFile result = null;
        if (superclassLoader != null) {
            try (InputStream inputStream = superclassLoader.getResourceAsStream(className + ".class")) {
                if (inputStream != null) {
                    result = JkInternalClassFile.readHeader(inputStream.readAllBytes());
                }
            } catch (IOException e) {
                JkLog.debug("Class %s unreadable: not followed, as a missing class (%s)", className, e.getMessage());
            }
        }
        headers.put(className, result);
        return result;
    }

    // The JDK classes never extend KBean: no need to read them
    private static boolean isJdkClass(String internalName) {
        return internalName.startsWith("java/") || internalName.startsWith("javax/")
                || internalName.startsWith("jdk/") || internalName.startsWith("sun/");
    }

    private static List<Path> classFiles(Path classDir) {
        if (!Files.isDirectory(classDir)) {
            return Collections.emptyList();
        }
        try (Stream<Path> paths = Files.walk(classDir)) {
            return paths
                    .filter(path -> path.getFileName().toString().endsWith(".class"))
                    .filter(Files::isRegularFile)
                    .collect(Collectors.toList());
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot list the class files of " + classDir, e);
        }
    }

    private static JkInternalClassFile readHeader(Path classFile) {
        try {
            return JkInternalClassFile.readHeader(Files.readAllBytes(classFile));
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + classFile, e);
        }
    }

}
