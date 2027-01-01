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

package dev.jeka.core.api.project;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * Reads the ABI of a class file: what javac can see of it when it compiles another class. Two class files with the
 * same ABI are interchangeable for the classes compiled against them.
 * <p>
 * Left out: method bodies, static initializers, private methods, synthetic members, and debug information. Private fields
 * are kept when the class has a supertype, as they can hide a field that it declares.
 * <p>
 * An attribute which is not known may change what javac does: the class file has then no ABI, and must be compared by
 * content.
 */
final class ClassAbi {

    private static final int ACC_PRIVATE = 0x0002;

    private static final int ACC_BRIDGE = 0x0040;

    private static final int ACC_SYNTHETIC = 0x1000;

    // They say nothing to the classes compiled against this one
    private static final Set<String> IGNORED_ATTRIBUTES = Set.of("Code", "SourceFile", "SourceDebugExtension",
            "NestHost", "NestMembers", "BootstrapMethods", "Synthetic");

    private final DataInputStream in;

    private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();

    private final DataOutputStream out = new DataOutputStream(bytes);

    // Constants by index: String for text, Integer, Long, Float or Double for numbers, Ref to another constant
    private Object[] constants;

    // Simple names of the classes found in the ABI, among other words
    private final Set<String> names = new HashSet<>();

    private String className;

    private boolean local;

    private ClassAbi(byte[] classFile) {
        this.in = new DataInputStream(new ByteArrayInputStream(classFile));
    }

    /**
     * Returns the ABI of the specified class file. It is empty for a local or anonymous class, which no other source file
     * can use.
     *
     * @return empty if the ABI can't be told from the content.
     */
    static Optional<Abi> read(byte[] classFile) {
        ClassAbi abi = new ClassAbi(classFile);
        try {
            abi.readClass();
        } catch (IOException | RuntimeException e) {  // unknown attribute, or not a valid class file
            return Optional.empty();
        }
        return Optional.of(abi.local ? new Abi(new byte[0], Set.of()) : new Abi(abi.bytes.toByteArray(), abi.names));
    }

    /**
     * Returns the name of the source file of the specified class file, without its folder.
     *
     * @return empty if the class file doesn't tell it.
     */
    static Optional<String> readSourceName(byte[] classFile) {
        ClassAbi abi = new ClassAbi(classFile);
        try {
            return Optional.ofNullable(abi.findSourceName());
        } catch (IOException | RuntimeException e) {  // not a valid class file
            return Optional.empty();
        }
    }

    private String findSourceName() throws IOException {
        in.skipNBytes(8);  // magic number and version
        readConstants();
        in.skipNBytes(6);  // access, class and superclass
        in.skipNBytes(2L * in.readUnsignedShort());  // interfaces
        for (int kind = 0; kind < 2; kind++) {       // fields, then methods
            int count = in.readUnsignedShort();
            for (int i = 0; i < count; i++) {
                in.skipNBytes(6);
                skipAttributes();
            }
        }
        int count = in.readUnsignedShort();
        for (int i = 0; i < count; i++) {
            String name = constant();
            int length = in.readInt();
            if (name.equals("SourceFile")) {
                return constant();
            }
            in.skipNBytes(length);
        }
        return null;
    }

    private void readClass() throws IOException {
        if (in.readInt() != 0xCAFEBABE) {
            throw new IOException("Not a class file");
        }
        out.writeInt(in.readInt());  // version
        readConstants();
        int access = in.readUnsignedShort();
        out.writeShort(access);
        className = constant();
        write(className);
        String superName = constant();
        write(superName);
        int interfaceCount = copyShort();
        for (int i = 0; i < interfaceCount; i++) {
            copyConstant();
        }
        boolean hasSupertype = interfaceCount > 0 || !"java/lang/Object".equals(superName);
        readMembers(hasSupertype);
        readMembers(false);
        readAttributes();
        if (in.read() != -1) {
            throw new IOException("Unexpected content");
        }
    }

    private void readConstants() throws IOException {
        constants = new Object[in.readUnsignedShort()];
        int i = 1;
        while (i < constants.length) {
            int tag = in.readUnsignedByte();
            switch (tag) {
                case 1 -> constants[i] = in.readUTF();
                case 3 -> constants[i] = in.readInt();
                case 4 -> constants[i] = in.readFloat();
                case 5 -> constants[i] = in.readLong();
                case 6 -> constants[i] = in.readDouble();
                case 7, 8, 16, 19, 20 -> constants[i] = new Ref(in.readUnsignedShort());
                case 9, 10, 11, 12, 17, 18 -> in.readInt();   // used by the code only
                case 15 -> in.skipNBytes(3);                  // used by the code only
                default -> throw new IOException("Unknown constant " + tag);
            }
            i += tag == 5 || tag == 6 ? 2 : 1;  // long and double take two entries
        }
    }

    private void readMembers(boolean keepPrivate) throws IOException {
        int count = in.readUnsignedShort();
        for (int i = 0; i < count; i++) {
            int access = in.readUnsignedShort();
            String name = constant();
            String descriptor = constant();
            boolean synthetic = (access & ACC_SYNTHETIC) != 0 && (access & ACC_BRIDGE) == 0;
            boolean isPrivate = (access & ACC_PRIVATE) != 0;
            if (synthetic || name.equals("<clinit>") || isPrivate) {
                if (isPrivate && !synthetic && keepPrivate) {
                    write("private");
                    write(name);
                }
                skipAttributes();
                continue;
            }
            write("member");
            out.writeShort(access);
            write(name);
            write(descriptor);
            readAttributes();
        }
        write("end");
    }

    private void skipAttributes() throws IOException {
        int count = in.readUnsignedShort();
        for (int i = 0; i < count; i++) {
            in.readUnsignedShort();
            in.skipNBytes(in.readInt());
        }
    }

    private void readAttributes() throws IOException {
        int count = in.readUnsignedShort();
        for (int i = 0; i < count; i++) {
            String name = constant();
            int length = in.readInt();
            if (IGNORED_ATTRIBUTES.contains(name)) {
                in.skipNBytes(length);
            } else if (name.equals("EnclosingMethod")) {
                local = true;
                in.skipNBytes(length);
            } else if (name.equals("InnerClasses")) {
                readInnerClasses();
            } else {
                write(name);
                readAttribute(name);
            }
        }
        write("end");
    }

    private void readAttribute(String name) throws IOException {
        switch (name) {
            case "Deprecated" -> {
                // its name says it all
            }
            case "Signature", "ConstantValue" -> copyConstant();
            case "Exceptions", "PermittedSubclasses" -> repeat(copyShort(), this::copyConstant);
            case "MethodParameters" -> repeat(copyByte(), () -> {
                copyConstant();
                copyShort();
            });
            case "Record" -> repeat(copyShort(), () -> {
                copyConstant();
                copyConstant();
                readAttributes();
            });
            case "AnnotationDefault" -> copyElementValue();
            case "RuntimeVisibleAnnotations", "RuntimeInvisibleAnnotations" ->
                    repeat(copyShort(), this::copyAnnotation);
            case "RuntimeVisibleParameterAnnotations", "RuntimeInvisibleParameterAnnotations" ->
                    repeat(copyByte(), () -> repeat(copyShort(), this::copyAnnotation));
            case "RuntimeVisibleTypeAnnotations", "RuntimeInvisibleTypeAnnotations" ->
                    repeat(copyShort(), this::copyTypeAnnotation);
            default -> throw new IOException("Unknown attribute " + name);
        }
    }

    // It also lists the nested classes of other classes that the code uses, and the local ones: they are left out.
    // The order depends on the code.
    private void readInnerClasses() throws IOException {
        Set<String> members = new TreeSet<>();
        repeat(in.readUnsignedShort(), () -> {
            String inner = constant();
            String outer = constant();
            String name = constant();
            int access = in.readUnsignedShort();
            boolean member = outer.equals(className) || inner.equals(className) && !outer.isEmpty();
            if (member && (access & ACC_SYNTHETIC) == 0) {
                members.add(inner + " " + name + " " + access);
            }
        });
        for (String member : members) {
            write("nested");
            write(member);
        }
    }

    private void copyAnnotation() throws IOException {
        copyConstant();
        repeat(copyShort(), () -> {
            copyConstant();
            copyElementValue();
        });
    }

    private void copyElementValue() throws IOException {
        int tag = copyByte();
        switch (tag) {
            case 'e' -> {
                copyConstant();
                copyConstant();
            }
            case '@' -> copyAnnotation();
            case '[' -> repeat(copyShort(), this::copyElementValue);
            default -> copyConstant();
        }
    }

    private void copyTypeAnnotation() throws IOException {
        int target = copyByte();
        switch (target) {
            case 0x00, 0x01, 0x16 -> copyByte();
            case 0x10, 0x11, 0x12, 0x17 -> copyShort();
            case 0x13, 0x14, 0x15 -> {
                // no more information
            }
            default -> throw new IOException("Unexpected target of type annotation " + target);
        }
        repeat(copyByte(), this::copyShort);  // path in the type
        copyAnnotation();
    }

    private int copyByte() throws IOException {
        int value = in.readUnsignedByte();
        out.writeByte(value);
        return value;
    }

    private int copyShort() throws IOException {
        int value = in.readUnsignedShort();
        out.writeShort(value);
        return value;
    }

    private void copyConstant() throws IOException {
        Object value = resolve(in.readUnsignedShort());
        write(value.getClass().getSimpleName());
        write(value.toString());
    }

    private String constant() throws IOException {
        return resolve(in.readUnsignedShort()).toString();
    }

    // Index 0 stands for none, e.g. the superclass of Object
    private Object resolve(int index) throws IOException {
        if (index == 0) {
            return "";
        }
        Object constant = constantAt(index);
        if (constant instanceof Ref ref) {
            constant = constantAt(ref.index);
        }
        if (constant == null || constant instanceof Ref) {
            throw new IOException("Unexpected constant at " + index);
        }
        return constant;
    }

    private Object constantAt(int index) throws IOException {
        if (index >= constants.length) {
            throw new IOException("No constant at " + index);
        }
        return constants[index];
    }

    private void write(String text) throws IOException {
        out.writeUTF(text);
        addNames(text);
    }

    // The text can be a class name as 'p/A$B', or a descriptor or a signature as '(ILp/A<TT;>.B;)V'. In the default package,
    // nothing tells where the name starts in 'ILA': each 'L' may be the start.
    private void addNames(String text) {
        for (String word : text.split("[^\\p{javaJavaIdentifierPart}/]+")) {
            int slash = word.lastIndexOf('/');
            addName(word.substring(slash + 1));
            for (int i = word.indexOf('L'); slash < 0 && i >= 0; i = word.indexOf('L', i + 1)) {
                addName(word.substring(i + 1));
            }
        }
    }

    private void addName(String name) {
        names.add(name);
        names.addAll(JavaNames.prefixes(name));
    }

    private static void repeat(int count, Step step) throws IOException {
        for (int i = 0; i < count; i++) {
            step.run();
        }
    }

    private interface Step {
        void run() throws IOException;
    }

    /**
     * @param bytes to compare or to digest.
     * @param names holds the simple names of the classes that the ABI refers to, and other words.
     */
    record Abi(byte[] bytes, Set<String> names) {  // NOSONAR: never compared as a record

        boolean isEmpty() {
            return bytes.length == 0;
        }
    }

    private record Ref(int index) {
    }

}
