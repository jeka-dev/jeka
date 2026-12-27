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

package dev.jeka.core.internal.utils;

import dev.jeka.core.api.file.JkPathSequence;
import dev.jeka.core.api.java.JkClassLoader;

import java.io.Console;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * Utility class to deal with the underlying system: OS, console, processor, threads.
 *
 * @author Jerome Angibaud
 */
public final class SystemUtils {

    private static final String OS_NAME_PROP = "os.name";
    private static final String GENERIC = "generic";

    private SystemUtils() {
    }

    /**
     * <code>true</code> if the underlying system is Windows.
     */
    public static final boolean IS_WINDOWS = isWindows();

    /**
     * <code>true</code> if the underlying system is macOS.
     */
    public static final boolean IS_MACOS = isMacos();

    /**
     * <code>true</code> if the underlying system is Linux.
     */
    public static final boolean IS_LINUX = isLinux();

    /**
     * The console attached to a terminal, or <code>null</code> if the standard streams are redirected.
     */
    public static final Console CONSOLE = terminalConsole();

    /**
     * <code>true</code> if symbols such as '⏱' or '✓' can be printed. On Windows, this needs an output in UTF-8, and a
     * terminal whose font has these symbols, as Windows Terminal: the classic console shows squares.
     */
    public static final boolean SYMBOLS_SUPPORTED = supportsSymbols(IS_WINDOWS, System.getProperty("stdout.encoding"),
            CONSOLE != null, System.getenv());

    private static final Class UNSAFE_CLASS = JkClassLoader.ofCurrent().findClass("sun.misc.Unsafe").orElse(null);

    /**
     * Returns the specified symbol if it can be printed, otherwise the specified text.
     */
    public static String symbolOr(String symbol, String text) {
        return symbolOr(SYMBOLS_SUPPORTED, symbol, text);
    }

    // Non-private for testing.
    static String symbolOr(boolean supported, String symbol, String text) {
        return supported ? symbol : text;
    }

    // Non-private for testing.
    static boolean supportsSymbols(boolean windows, String outputEncoding, boolean terminal, Map<String, String> env) {
        if (!windows) {
            return true;
        }
        if (!"UTF-8".equalsIgnoreCase(outputEncoding)) {
            return false;
        }
        return !terminal  // Redirected, with an encoding chosen explicitly: an IDE
                || env.containsKey("WT_SESSION")         // Windows Terminal
                || env.containsKey("TERM_PROGRAM")       // VS Code and others
                || env.containsKey("TERMINAL_EMULATOR"); // JetBrains IDEs
    }

    // From JDK 22, System.console() returns a console even when the standard streams are redirected
    private static Console terminalConsole() {
        Console console = System.console();
        if (console == null) {
            return null;
        }
        try {
            Method isTerminal = Console.class.getMethod("isTerminal");
            return Boolean.TRUE.equals(isTerminal.invoke(console)) ? console : null;
        } catch (NoSuchMethodException e) {
            return console;  // JDK 21: a console is always attached to a terminal
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Returns the number of columns of the terminal: the <code>COLUMNS</code> environment variable, otherwise the size
     * given by <code>stty</code> on the controlling terminal, otherwise 120.
     */
    public static int getTerminalWidth() {
        return terminalWidth(System.getenv("COLUMNS"), SystemUtils::sttySize);
    }

    // Non-private for testing. 'sttySize' supplies the output of 'stty size' ('<rows> <columns>'), or null.
    static int terminalWidth(String columnsVariable, Supplier<String> sttySize) {
        Integer columns = parsePositive(columnsVariable);
        if (columns != null) {
            return columns;
        }
        String size = sttySize.get();
        if (size != null) {
            Integer sttyColumns = parsePositive(StringUtils.substringAfterLast(size.trim(), " "));
            if (sttyColumns != null) {
                return sttyColumns;
            }
        }
        return 120;
    }

    // Runs stty from a fixed location, not looked up in the PATH. Null if unavailable.
    private static String sttySize() {
        if (IS_WINDOWS) {
            return null;
        }
        Path stty = Stream.of("/bin/stty", "/usr/bin/stty")
                .map(Paths::get)
                .filter(Files::isExecutable)
                .findFirst().orElse(null);
        if (stty == null) {
            return null;
        }
        try {
            Process process = new ProcessBuilder(stty.toString(), "size")
                    .redirectInput(new File("/dev/tty"))  // NOSONAR: the terminal of the process, not a setting
                    .redirectErrorStream(true)
                    .start();
            if (process.waitFor(2, TimeUnit.SECONDS) && process.exitValue() == 0) {
                return IOUtils.readAsString(process.getInputStream());
            }
            process.destroy();
        } catch (IOException e) {
            // No terminal size
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return null;
    }

    private static Integer parsePositive(String value) {
        if (value == null || !value.trim().matches("\\d+")) {
            return null;
        }
        int result = Integer.parseInt(value.trim());
        return result > 0 ? result : null;
    }

    private static boolean isWindows() {
        final String osName = System.getProperty(OS_NAME_PROP, GENERIC).toLowerCase(Locale.ENGLISH);
        return osName.contains("win");
    }

    private static boolean isMacos() {
        final String osName = System.getProperty(OS_NAME_PROP, GENERIC).toLowerCase(Locale.ENGLISH);
        return osName.contains("mac") || osName.contains("darwin");
    }

    private static boolean isLinux() {
        final String osName = System.getProperty(OS_NAME_PROP, GENERIC).toLowerCase(Locale.ENGLISH);
        return osName.contains("nux");
    }



    /**
     * Returns the classpath entries of the specified class loader, without those of its parents. Entries ending with
     * '*' are expanded to the jars of their folder.
     */
    public static List<Path> classloaderEntries(URLClassLoader classLoader) {
        final List<Path> result = new ArrayList<>();
        for (final URL url : classLoader.getURLs()) {
            String pathName;
            try {
                pathName = url.toURI().getPath().replace("%20", " ").trim();
            } catch (URISyntaxException e) {
                throw ThrowableUtils.unchecked(e);
            }
            String fileName = new File(pathName).getAbsolutePath();  // Paths.get() fails at interpreting /c:/local.....
            if (fileName.endsWith("*")) {
                String parent = StringUtils.substringBeforeLast(fileName, "/*");
                PathUtils.listDirectChildren(Paths.get(parent)).stream()
                        .filter(item -> item.toString().toLowerCase().endsWith(".jar"))
                        .forEach(result::add);
                continue;
            }

            result.add(Paths.get(fileName));
        }
        return result;
    }

    /**
     * Tries to disable the warning emitted by JDK 9+ on illegal reflective access, using <code>sun.misc.Unsafe</code>.
     * Does nothing if this fails.
     */
    public static void disableUnsafeWarning() {
        if (UNSAFE_CLASS == null) {
            return;
        }
        // Try to use sun.misc.Unsafe class if present
        // https://stackoverflow.com/questions/46454995/how-to-hide-warning-illegal-reflective-access-in-java-9-without-jvm-argument
        try {
            Field theUnsafe = UNSAFE_CLASS.getDeclaredField("theUnsafe");
            theUnsafe.setAccessible(true);
            Object unsafe = theUnsafe.get(null);
            Class cls = Class.forName("jdk.internal.module.IllegalAccessLogger");
            Field logger = cls.getDeclaredField("logger");
            Method staticFieldOffsetMethod = UNSAFE_CLASS.getMethod("staticFieldOffset", Field.class);
            long staticFieldOffset = (long) staticFieldOffsetMethod.invoke(unsafe, logger);
            Method putObjectVolatileMethod = UNSAFE_CLASS.getMethod("putObjectVolatile", Object.class,
                    long.class, Object.class);
            putObjectVolatileMethod.invoke(unsafe, cls, staticFieldOffset, null);

        } catch (Exception e) {
            // ignore
        }
    }

    /**
     * Same as {@link Thread#sleep(long)}, but rethrows {@link InterruptedException} as a {@link RuntimeException},
     * after restoring the interrupted status.
     */
    public static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException(e);
        }
    }

    /**
     * Same as {@link Thread#join()}, but rethrows {@link InterruptedException} as a {@link RuntimeException},
     * after restoring the interrupted status.
     */
    public static void join(Thread thread) {
        try {
            thread.join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException(e);
        }
    }

    // ------------ code borrowed from apache commons 3 --------------------------------------

    private static final Map<String, Processor> ARCH_TO_PROCESSOR;

    static {
        ARCH_TO_PROCESSOR = new HashMap<>();
        init();
    }

    private static void init() {
        initX8632Bit();
        initX8664Bit();
        initIa6432Bit();
        initIa6464Bit();
        initPpc32Bit();
        initPpc64Bit();
        initAarch64Bit();
    }

    private static void initAarch64Bit() {
        final Processor processor = new Processor(Processor.Arch.BIT_64, Processor.Type.AARCH_64);
        addProcessors(processor, "aarch64");
    }

    private static void initX8632Bit() {
        final Processor processor = new Processor(Processor.Arch.BIT_32, Processor.Type.X86);
        addProcessors(processor, "x86", "i386", "i486", "i586", "i686", "pentium");
    }

    private static void initX8664Bit() {
        final Processor processor = new Processor(Processor.Arch.BIT_64, Processor.Type.X86);
        addProcessors(processor, "x86_64", "amd64", "em64t", "universal");
    }

    private static void initIa6432Bit() {
        final Processor processor = new Processor(Processor.Arch.BIT_32, Processor.Type.IA_64);
        addProcessors(processor, "ia64_32", "ia64n");
    }

    private static void initIa6464Bit() {
        final Processor processor = new Processor(Processor.Arch.BIT_64, Processor.Type.IA_64);
        addProcessors(processor, "ia64", "ia64w");
    }

    private static void initPpc32Bit() {
        final Processor processor = new Processor(Processor.Arch.BIT_32, Processor.Type.PPC);
        addProcessors(processor, "ppc", "power", "powerpc", "power_pc", "power_rs");
    }

    private static void initPpc64Bit() {
        final Processor processor = new Processor(Processor.Arch.BIT_64, Processor.Type.PPC);
        addProcessors(processor, "ppc64", "power64", "powerpc64", "power_pc64", "power_rs64");
    }

    /**
     * Adds the given {@link Processor} with the given key {@link String} to the map.
     *
     * @param key The key as {@link String}.
     * @param processor The {@link Processor} to add.
     * @throws IllegalStateException If the key already exists.
     */
    private static void addProcessor(final String key, final Processor processor) {
        if (ARCH_TO_PROCESSOR.containsKey(key)) {
            throw new IllegalStateException("Key " + key + " already exists in processor map");
        }
        ARCH_TO_PROCESSOR.put(key, processor);
    }

    /**
     * Adds the given {@link Processor} with the given keys to the map.
     *
     * @param keys The keys.
     * @param processor The {@link Processor} to add.
     * @throws IllegalStateException If the key already exists.
     */
    private static void addProcessors(final Processor processor, final String... keys) {
        Arrays.stream(keys).forEach(e -> addProcessor(e, processor));
    }

    /**
     * Returns the processor of the current JVM, or {@code null} if it is not supported.
     * <p>
     * Important: the <code>os.arch</code> system property gives the architecture used by the JVM,
     * not the one of the operating system.
     */
    public static Processor getProcessor() {
        return getProcessor(Processor.OS_ARCH);
    }

    /**
     * Returns the processor matching the specified architecture name, or {@code null} if it is not supported.
     *
     * @param value An architecture name, as given by the {@code os.arch} system property.
     */
    public static Processor getProcessor(final String value) {
        return ARCH_TO_PROCESSOR.get(value);
    }

    /**
     * A processor, defined by its architecture (32 or 64 bits) and its type (x86, AArch64, ...).
     * Borrowed from Apache Commons Lang 3.
     */
    public static class Processor {

        /**
         * The value of the <code>os.arch</code> system property.
         */
        public static final String OS_ARCH = System.getProperty("os.arch");

        /**
         * The {@link Arch} enum defines the architecture of
         * a microprocessor. The architecture represents the bit value
         * of the microprocessor.
         * The following architectures are defined:
         * <ul>
         *     <li>32-bit</li>
         *     <li>64-bit</li>
         *     <li>Unknown</li>
         * </ul>
         */
        public enum Arch {

            /**
             * A 32-bit processor architecture.
             */
            BIT_32("32-bit"),

            /**
             * A 64-bit processor architecture.
             */
            BIT_64("64-bit"),

            /**
             * An unknown-bit processor architecture.
             */
            UNKNOWN("Unknown");

            /**
             * A label suitable for display.
             */
            private final String label;

            Arch(final String label) {
                this.label = label;
            }

            /**
             * Gets the label suitable for display.
             *
             * @return the label.
             */
            public String getLabel() {
                return label;
            }
        }

        /**
         * The {@link Type} enum defines types of a microprocessor.
         * The following types are defined:
         * <ul>
         *     <li>AArch64</li>
         *     <li>x86</li>
         *     <li>ia64</li>
         *     <li>PPC</li>
         *     <li>Unknown</li>
         * </ul>
         */
        public enum Type {

            /**
             * ARM 64-bit.
             */
            AARCH_64("AArch64"),

            /**
             * Intel x86 series of instruction set architectures.
             */
            X86("x86"),

            /**
             * Intel Itanium 64-bit architecture.
             */
            IA_64("IA-64"),

            /**
             * Apple–IBM–Motorola PowerPC architecture.
             */
            PPC("PPC"),

            /**
             * Unknown architecture.
             */
            UNKNOWN("Unknown");

            /**
             * A label suitable for display.
             */
            private final String label;

            Type(final String label) {
                this.label = label;
            }

            /**
             * Gets the label suitable for display.
             *
             * @return the label.
             */
            public String getLabel() {
                return label;
            }

        }

        private final Arch arch;
        private final Type type;

        /**
         * Constructs a {@link Processor} object with the given
         * parameters.
         *
         * @param arch The processor architecture.
         * @param type The processor type.
         */
        public Processor(final Arch arch, final Type type) {
            this.arch = arch;
            this.type = type;
        }

        /**
         * Gets the processor architecture as an {@link Arch} enum.
         * The processor architecture defines, if the processor has
         * a 32 or 64 bit architecture.
         *
         * @return A {@link Arch} enum.
         */
        public Arch getArch() {
            return arch;
        }

        /**
         * Gets the processor type as {@link Type} enum.
         * The processor type tells, for example, if the processor is an x86 or a PPC.
         *
         * @return A {@link Type} enum.
         */
        public Type getType() {
            return type;
        }

        /**
         * Tests if {@link Processor} is 32 bit.
         *
         * @return {@code true}, if {@link Processor} is {@link Arch#BIT_32}, else {@code false}.
         */
        public boolean is32Bit() {
            return Arch.BIT_32 == arch;
        }

        /**
         * Tests if {@link Processor} is 64 bit.
         *
         * @return {@code true}, if {@link Processor} is {@link Arch#BIT_64}, else {@code false}.
         */
        public boolean is64Bit() {
            return Arch.BIT_64 == arch;
        }

        /**
         * Tests if {@link Processor} is type of Aarch64.
         *
         * @return {@code true}, if {@link Processor} is {@link Type#AARCH_64}, else {@code false}.
         */
        public boolean isAarch64() {
            return Type.AARCH_64 == type;
        }

        /**
         * Tests if {@link Processor} is type of Intel Itanium.
         *
         * @return {@code true}, if {@link Processor} is {@link Type#IA_64}, else {@code false}.
         */
        public boolean isIA64() {
            return Type.IA_64 == type;
        }

        /**
         * Tests if {@link Processor} is type of Power PC.
         *
         * @return {@code true}, if {@link Processor} is {@link Type#PPC}, else {@code false}.
         */
        public boolean isPPC() {
            return Type.PPC == type;
        }

        /**
         * Tests if {@link Processor} is type of x86.
         *
         * @return {@code true}, if {@link Processor} is {@link Type#X86}, else {@code false}.
         */
        public boolean isX86() {
            return Type.X86 == type;
        }

        @Override
        public String toString() {
            final StringBuilder builder = new StringBuilder();
            builder.append(type.getLabel()).append(' ').append(arch.getLabel());
            return builder.toString();
        }

        /**
         * Returns the architecture name as used in Maven classifiers (os-maven-plugin style), e.g. "x86_64" or
         * "aarch_64".
         */
        public String toMavenArch() {
            if (type == Type.AARCH_64) {
                return "aarch_64";
            }
            if (type == Type.X86) {
                return arch == Arch.BIT_64 ? "x86_64" : "x86";
            }
            return arch.label.toLowerCase();
        }

    }

    /**
     * Returns the entries of the PATH environment variable.
     */
    public static JkPathSequence getSystemPath() {
        String pathString = System.getenv("PATH");
        return JkPathSequence.ofPathString(pathString);
    }

}
