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

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * What JeKa reads from a class file without loading it: access flags, name, superclass and, unless only the header
 * is read, the methods and the class-level annotations. Not part of the public API: it may change without notice.
 */
public final class JkInternalClassFile {

    /** Access flag of public classes and methods. */
    public static final int ACC_PUBLIC = 0x0001;

    /** Access flag of static methods. */
    public static final int ACC_STATIC = 0x0008;

    private static final int ACC_INTERFACE = 0x0200;

    private static final int ACC_ABSTRACT = 0x0400;

    private static final int ACC_ANNOTATION = 0x2000;

    private static final int ACC_MODULE = 0x8000;

    private static final int ACC_PRIVATE = 0x0002;

    private static final int MAGIC = 0xCAFEBABE;

    // Class file major version of Java 25, the first whose launcher implements JEP 512
    private static final int JAVA_25_MAJOR_VERSION = 69;

    private static final String MAIN_WITH_ARGS = "([Ljava/lang/String;)V";

    private static final String MAIN_WITHOUT_ARGS = "()V";

    private final String internalName;

    private final String superInternalName;

    private final int accessFlags;

    private final int majorVersion;

    private final List<Method> methods;

    private final List<String> annotationNames;

    private JkInternalClassFile(String internalName, String superInternalName, int accessFlags, int majorVersion,
                                List<Method> methods, List<String> annotationNames) {
        this.internalName = internalName;
        this.superInternalName = superInternalName;
        this.accessFlags = accessFlags;
        this.majorVersion = majorVersion;
        this.methods = methods;
        this.annotationNames = annotationNames;
    }

    /**
     * Reads the access flags, the name and the superclass of the specified class file bytes. Methods and
     * annotations are not read. Returns <code>null</code> if the bytes are not a readable class file.
     */
    public static JkInternalClassFile readHeader(byte[] bytes) {
        return read(bytes, false);
    }

    /**
     * Reads the specified class file bytes, methods and class-level annotations included. Returns <code>null</code>
     * if the bytes are not a readable class file.
     */
    public static JkInternalClassFile read(byte[] bytes) {
        return read(bytes, true);
    }

    /** Returns the class name, with '/' separators, as <code>org/acme/Foo$Bar</code>. */
    public String getInternalName() {
        return internalName;
    }

    /** Returns the fully qualified class name, as <code>org.acme.Foo$Bar</code>. */
    public String getClassName() {
        return internalName.replace('/', '.');
    }

    /**
     * Returns the superclass name, with '/' separators, as <code>java/lang/Object</code>. It is <code>null</code>
     * only for <code>java.lang.Object</code> itself and <code>module-info</code>.
     */
    public String getSuperInternalName() {
        return superInternalName;
    }

    /** Returns the access flags of the class. */
    public int getAccessFlags() {
        return accessFlags;
    }

    /** Returns the class file major version, as 65 for Java 21 or 69 for Java 25. */
    public int getMajorVersion() {
        return majorVersion;
    }

    /** Returns <code>true</code> if the class is public. */
    public boolean isPublic() {
        return (accessFlags & ACC_PUBLIC) != 0;
    }

    /** Returns <code>true</code> if this is neither an interface, an annotation, a module nor an abstract class. */
    public boolean isConcreteClass() {
        return (accessFlags & (ACC_INTERFACE | ACC_ABSTRACT | ACC_ANNOTATION | ACC_MODULE)) == 0;
    }

    /** Returns the methods declared by the class. Empty if only the header has been read. */
    public List<Method> getMethods() {
        return methods;
    }

    /**
     * Returns the fully qualified names of the annotations of the class, runtime-visible or not. Annotations
     * inherited from superclasses are not included. Empty if only the header has been read.
     */
    public List<String> getAnnotationNames() {
        return annotationNames;
    }

    /**
     * Returns <code>true</code> if the class declares <code>public static void main(String[])</code>.
     */
    public boolean hasMainMethod() {
        return methods.stream().anyMatch(method -> "main".equals(method.name)
                && MAIN_WITH_ARGS.equals(method.descriptor)
                && (method.accessFlags & (ACC_PUBLIC | ACC_STATIC)) == (ACC_PUBLIC | ACC_STATIC));
    }

    /**
     * Returns <code>true</code> if the <code>java</code> launcher of Java 25 and later can launch this class with a
     * main method it declares, as JEP 512 allows: a non-private <code>void main(String[])</code>, or else
     * <code>void main()</code>, static or instance. An instance method needs a concrete class with a non-private
     * no-argument constructor. Classic <code>public static void main(String[])</code> methods qualify too.
     * <p>
     * Only class files compiled for Java 25 or later qualify: in older code, a method named <code>main</code> is not
     * necessarily an entry point. Inherited main methods are not considered.
     */
    public boolean hasJava25MainMethod() {
        if (majorVersion < JAVA_25_MAJOR_VERSION
                || (accessFlags & (ACC_INTERFACE | ACC_ANNOTATION | ACC_MODULE)) != 0) {
            return false;
        }
        Method main = nonPrivateMethod("main", MAIN_WITH_ARGS);
        if (main == null) {
            main = nonPrivateMethod("main", MAIN_WITHOUT_ARGS);
        }
        if (main == null) {
            return false;
        }
        if ((main.accessFlags & ACC_STATIC) != 0) {
            return true;
        }
        return isConcreteClass() && nonPrivateMethod("<init>", MAIN_WITHOUT_ARGS) != null;
    }

    private Method nonPrivateMethod(String name, String descriptor) {
        return methods.stream()
                .filter(method -> name.equals(method.name) && descriptor.equals(method.descriptor))
                .filter(method -> (method.accessFlags & ACC_PRIVATE) == 0)
                .findFirst()
                .orElse(null);
    }

    @Override
    public String toString() {
        return getClassName();
    }

    /**
     * A method declared in a class file.
     */
    public static final class Method {

        private final String name;

        private final String descriptor;

        private final int accessFlags;

        Method(String name, String descriptor, int accessFlags) {
            this.name = name;
            this.descriptor = descriptor;
            this.accessFlags = accessFlags;
        }

        /** Returns the method name. */
        public String getName() {
            return name;
        }

        /** Returns the method descriptor, as <code>([Ljava/lang/String;)V</code>. */
        public String getDescriptor() {
            return descriptor;
        }

        /** Returns the access flags of the method. */
        public int getAccessFlags() {
            return accessFlags;
        }

        @Override
        public String toString() {
            return name + descriptor;
        }
    }

    private static JkInternalClassFile read(byte[] bytes, boolean full) {
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            if (in.readInt() != MAGIC) {
                return null;
            }
            in.readUnsignedShort();  // minor version
            int majorVersion = in.readUnsignedShort();
            ConstantPool constantPool = ConstantPool.read(in);
            if (constantPool == null) {
                return null;
            }
            int accessFlags = in.readUnsignedShort();
            String name = constantPool.className(in.readUnsignedShort());
            int superIndex = in.readUnsignedShort();
            String superName = superIndex == 0 ? null : constantPool.className(superIndex);
            if (name == null) {
                return null;
            }
            if (!full) {
                return new JkInternalClassFile(name, superName, accessFlags, majorVersion, Collections.emptyList(),
                        Collections.emptyList());
            }
            in.skipBytes(2 * in.readUnsignedShort());  // interfaces
            readMembers(in, constantPool);  // fields
            List<Method> methods = readMembers(in, constantPool);
            List<String> annotationNames = readClassAnnotationNames(in, constantPool);
            return new JkInternalClassFile(name, superName, accessFlags, majorVersion,
                    Collections.unmodifiableList(methods), Collections.unmodifiableList(annotationNames));
        } catch (IOException | RuntimeException e) {
            return null;  // truncated or malformed
        }
    }

    // Reads fields or methods, as they have the same structure
    private static List<Method> readMembers(DataInputStream in, ConstantPool constantPool) throws IOException {
        int count = in.readUnsignedShort();
        List<Method> result = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int accessFlags = in.readUnsignedShort();
            String name = constantPool.utf8(in.readUnsignedShort());
            String descriptor = constantPool.utf8(in.readUnsignedShort());
            skipAttributes(in);
            result.add(new Method(name, descriptor, accessFlags));
        }
        return result;
    }

    private static void skipAttributes(DataInputStream in) throws IOException {
        int count = in.readUnsignedShort();
        for (int i = 0; i < count; i++) {
            in.readUnsignedShort();  // name
            skipFully(in, in.readInt());
        }
    }

    private static List<String> readClassAnnotationNames(DataInputStream in, ConstantPool constantPool)
            throws IOException {
        List<String> result = new ArrayList<>();
        int count = in.readUnsignedShort();
        for (int i = 0; i < count; i++) {
            String attributeName = constantPool.utf8(in.readUnsignedShort());
            int length = in.readInt();
            if ("RuntimeVisibleAnnotations".equals(attributeName)
                    || "RuntimeInvisibleAnnotations".equals(attributeName)) {
                byte[] attribute = new byte[length];
                in.readFully(attribute);
                readAnnotationNames(new DataInputStream(new ByteArrayInputStream(attribute)), constantPool, result);
            } else {
                skipFully(in, length);
            }
        }
        return result;
    }

    private static void readAnnotationNames(DataInputStream in, ConstantPool constantPool, List<String> result)
            throws IOException {
        int annotationCount = in.readUnsignedShort();
        for (int i = 0; i < annotationCount; i++) {
            String descriptor = constantPool.utf8(in.readUnsignedShort());
            if (descriptor != null && descriptor.startsWith("L") && descriptor.endsWith(";")) {
                result.add(descriptor.substring(1, descriptor.length() - 1).replace('/', '.'));
            }
            skipElementValuePairs(in);
        }
    }

    private static void skipElementValuePairs(DataInputStream in) throws IOException {
        int pairCount = in.readUnsignedShort();
        for (int i = 0; i < pairCount; i++) {
            in.readUnsignedShort();  // element name
            skipElementValue(in);
        }
    }

    private static void skipElementValue(DataInputStream in) throws IOException {
        int tag = in.readUnsignedByte();
        switch (tag) {
            case 'B': case 'C': case 'D': case 'F': case 'I': case 'J': case 'S': case 'Z': case 's': case 'c':
                in.readUnsignedShort();
                break;
            case 'e':  // enum: type name and constant name
                in.skipBytes(4);
                break;
            case '@':  // nested annotation
                in.readUnsignedShort();
                skipElementValuePairs(in);
                break;
            case '[':
                int valueCount = in.readUnsignedShort();
                for (int i = 0; i < valueCount; i++) {
                    skipElementValue(in);
                }
                break;
            default:
                throw new IllegalStateException("Unknown element value tag " + tag);
        }
    }

    private static void skipFully(DataInputStream in, long length) throws IOException {
        if (length < 0) {
            throw new IOException("Negative length " + length);
        }
        long remaining = length;
        while (remaining > 0) {
            int skipped = in.skipBytes((int) Math.min(remaining, Integer.MAX_VALUE));
            if (skipped <= 0) {
                throw new IOException("Unexpected end of class file");
            }
            remaining -= skipped;
        }
    }

    private static final class ConstantPool {

        private final String[] utf8s;

        private final int[] classNameIndexes;

        private ConstantPool(String[] utf8s, int[] classNameIndexes) {
            this.utf8s = utf8s;
            this.classNameIndexes = classNameIndexes;
        }

        static ConstantPool read(DataInputStream in) throws IOException {
            int count = in.readUnsignedShort();
            String[] utf8s = new String[count];
            int[] classNameIndexes = new int[count];
            int i = 1;
            while (i < count) {
                int tag = in.readUnsignedByte();
                int entrySlots = 1;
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
                        entrySlots = 2;
                        break;
                    default:
                        return null;
                }
                i += entrySlots;
            }
            return new ConstantPool(utf8s, classNameIndexes);
        }

        String utf8(int index) {
            return utf8s[index];
        }

        String className(int classIndex) {
            return utf8s[classNameIndexes[classIndex]];
        }
    }

}
