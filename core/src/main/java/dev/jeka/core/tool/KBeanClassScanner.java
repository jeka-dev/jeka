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

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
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

    private static final int MAGIC = 0xCAFEBABE;

    private static final int ACC_INTERFACE = 0x0200;

    private static final int ACC_ABSTRACT = 0x0400;

    private static final int ACC_MODULE = 0x8000;

    // Internal name -> header, for the classes of the scanned dirs and the superclasses read from the class loader
    private final Map<String, Header> headers = new HashMap<>();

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
        List<Header> candidates = new ArrayList<>();
        for (Path classDir : classDirs) {
            for (Path classFile : classFiles(classDir)) {
                Header header = readHeader(classFile);
                if (header != null) {
                    scanner.headers.putIfAbsent(header.name, header);
                    candidates.add(header);
                }
            }
        }
        return candidates.stream()
                .filter(header -> header.isConcreteClass())
                .filter(header -> scanner.extendsKBean(header.name))
                .map(header -> header.name.replace('/', '.'))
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
            Header header = header(current);
            if (header == null || header.superName == null) {
                return false;
            }
            String superName = header.superName;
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

    private Header header(String className) {
        if (headers.containsKey(className)) {
            return headers.get(className);
        }
        Header result = null;
        if (superclassLoader != null) {
            try (InputStream inputStream = superclassLoader.getResourceAsStream(className + ".class")) {
                if (inputStream != null) {
                    result = readHeader(inputStream.readAllBytes());
                }
            } catch (IOException e) {
                result = null;  // unreadable: not followed, as a missing class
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

    private static Header readHeader(Path classFile) {
        try {
            return readHeader(Files.readAllBytes(classFile));
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + classFile, e);
        }
    }

    /*
     * Reads the access flags, the name and the superclass name of a class file, skipping its constant pool.
     * Returns null if the bytes are not a class file.
     */
    // non-private for testing
    static Header readHeader(byte[] bytes) {
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            if (in.readInt() != MAGIC) {
                return null;
            }
            in.readUnsignedShort();  // minor version
            in.readUnsignedShort();  // major version
            int constantCount = in.readUnsignedShort();
            String[] utf8s = new String[constantCount];
            int[] classNameIndexes = new int[constantCount];
            for (int i = 1; i < constantCount; i++) {
                int tag = in.readUnsignedByte();
                switch (tag) {
                    case 1:  // Utf8
                        utf8s[i] = in.readUTF();
                        break;
                    case 7:  // Class
                        classNameIndexes[i] = in.readUnsignedShort();
                        break;
                    case 8: case 16: case 19: case 20:  // String, MethodType, Module, Package
                        in.skipBytes(2);
                        break;
                    case 15:  // MethodHandle
                        in.skipBytes(3);
                        break;
                    case 3: case 4: case 9: case 10: case 11: case 12: case 17: case 18:
                        in.skipBytes(4);  // Integer, Float, refs, NameAndType, Dynamic, InvokeDynamic
                        break;
                    case 5: case 6:  // Long, Double: take two entries
                        in.skipBytes(8);
                        i++;
                        break;
                    default:
                        return null;
                }
            }
            int accessFlags = in.readUnsignedShort();
            String name = utf8s[classNameIndexes[in.readUnsignedShort()]];
            int superIndex = in.readUnsignedShort();
            String superName = superIndex == 0 ? null : utf8s[classNameIndexes[superIndex]];
            return name == null ? null : new Header(name, superName, accessFlags);
        } catch (IOException | RuntimeException e) {
            return null;  // truncated or malformed
        }
    }

    static final class Header {

        final String name;

        final String superName;

        final int accessFlags;

        Header(String name, String superName, int accessFlags) {
            this.name = name;
            this.superName = superName;
            this.accessFlags = accessFlags;
        }

        boolean isConcreteClass() {
            return (accessFlags & (ACC_INTERFACE | ACC_ABSTRACT | ACC_MODULE)) == 0;
        }
    }

}
