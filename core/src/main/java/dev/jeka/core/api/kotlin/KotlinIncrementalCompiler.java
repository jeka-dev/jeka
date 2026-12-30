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

package dev.jeka.core.api.kotlin;

import dev.jeka.core.api.file.JkPathSequence;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.system.JkLocator;

import java.io.IOException;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Compiles only the Kotlin sources affected by the changes made since the last compilation, with the Build Tools API of
 * Kotlin, in the JVM of JeKa.
 * <p>
 * This API is experimental and comes with each version of the compiler: it is called by reflection, and any problem is an
 * exception, for the caller to compile everything with the regular compiler.
 */
final class KotlinIncrementalCompiler {

    static final String COORDINATES = "org.jetbrains.kotlin:kotlin-build-tools-impl:";

    private static final String API = "org.jetbrains.kotlin.buildtools.api.";

    private static final String COMPILATION = API + "jvm.operations.JvmCompilationOperation";

    private static final String SNAPSHOTTING = API + "jvm.operations.JvmClasspathSnapshottingOperation";

    private static final String INCREMENTAL_OPTIONS = API + "BaseIncrementalCompilationConfiguration";

    private static final String BUILDER = "$Builder";

    private static final String BUILD = "build";

    private static final String TOOLCHAINS_TYPE = "KotlinToolchains";

    private static final String JVM_TOOLCHAIN_TYPE = "jvm.JvmPlatformToolchain";

    private final ClassLoader classLoader;

    private final String version;

    private final Object toolchains;

    private final Object jvmToolchain;

    private final StringBuilder messages = new StringBuilder();

    /**
     * @param success <code>false</code> if the sources have errors.
     * @param messages the errors and warnings of the compiler.
     */
    record Outcome(boolean success, String messages) {
    }

    KotlinIncrementalCompiler(ClassLoader classLoader, String version) throws ReflectiveOperationException {
        this.classLoader = classLoader;
        this.version = version;
        this.toolchains = type(TOOLCHAINS_TYPE).getMethod("loadImplementation", ClassLoader.class)
                .invoke(null, classLoader);
        this.jvmToolchain = call(type(TOOLCHAINS_TYPE), toolchains, "getToolchain", type(JVM_TOOLCHAIN_TYPE));
    }

    ClassLoader classLoader() {
        return classLoader;
    }

    /**
     * Compiles the sources to the specified directory, which must be the one of the last compilation, unchanged since.
     *
     * @param options the compiler options, without output directory nor sources.
     * @param workDir where the state of the last compilation is kept.
     */
    Outcome compile(List<String> options, List<Path> sources, JkPathSequence classpath, Path classDir, Path workDir)
            throws ReflectiveOperationException, IOException {
        Class<?> builderType = classLoader.loadClass(COMPILATION + BUILDER);
        try (AutoCloseable session = (AutoCloseable) call(type(TOOLCHAINS_TYPE), toolchains, "createBuildSession")) {
            List<Path> snapshots = snapshots(session, classpath, workDir.resolve("snapshots"));
            Object builder = call(type(JVM_TOOLCHAIN_TYPE), jvmToolchain, "jvmCompilationOperationBuilder",
                    sources, classDir);
            Object arguments = call(builderType, builder, "getCompilerArguments");
            call(type("arguments.CommonToolArguments" + BUILDER), arguments, "applyArgumentStrings", options);

            Object changes = classLoader.loadClass(API + "SourcesChanges$ToBeCalculated").getField("INSTANCE").get(null);
            Path caches = Files.createDirectories(workDir.resolve("caches"));
            Object configuration = call(builderType, builder, "snapshotBasedIcConfigurationBuilder",
                    caches, changes, snapshots);
            Class<?> configurationType = type("jvm.JvmSnapshotBasedIncrementalCompilationConfiguration" + BUILDER);
            // After an error, the classes and the state are those of the last success
            set(configurationType, configuration, INCREMENTAL_OPTIONS, "BACKUP_CLASSES", true);
            set(configurationType, configuration, INCREMENTAL_OPTIONS, "KEEP_IC_CACHES_IN_MEMORY", true);
            set(builderType, builder, COMPILATION, "INCREMENTAL_COMPILATION",
                    call(configurationType, configuration, BUILD));
            set(builderType, builder, API + "BaseCompilationOperation", "COMPILER_MESSAGE_RENDERER",
                    proxy("CompilerMessageRenderer", (proxy, method, args) -> render(args)));

            Object result = call(type(TOOLCHAINS_TYPE + "$BuildSession"), session, "executeOperation",
                    call(builderType, builder, BUILD),
                    call(type(TOOLCHAINS_TYPE), toolchains, "createInProcessExecutionPolicy"),
                    proxy("KotlinLogger", (proxy, method, args) -> log(method, args)));
            return switch (((Enum<?>) result).name()) {
                case "COMPILATION_SUCCESS" -> new Outcome(true, takeMessages());
                case "COMPILATION_ERROR" -> new Outcome(false, takeMessages());
                default -> throw new IllegalStateException(result + "\n" + takeMessages());
            };
        } catch (ReflectiveOperationException | IOException | RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException(e);  // from close()
        }
    }

    // What the compiler needs to know of each classpath entry, to find the sources affected when it changes. Those of
    // the libraries are shared by all the projects. The others change often: only the last ones are kept.
    private List<Path> snapshots(Object session, JkPathSequence classpath, Path localDir)
            throws ReflectiveOperationException, IOException {
        Path cacheDir = JkLocator.getCacheDir().toAbsolutePath().normalize();
        Path sharedDir = Files.createDirectories(cacheDir.resolve("kotlin-snapshots").resolve(version));
        Files.createDirectories(localDir);
        List<Path> result = new ArrayList<>();
        Set<Path> used = new HashSet<>();
        for (Path entry : classpath) {
            Path path = entry.toAbsolutePath().normalize();
            if (!Files.exists(path)) {
                continue;
            }
            boolean library = path.startsWith(cacheDir) && Files.isRegularFile(path);
            Path snapshot = (library ? sharedDir : localDir).resolve(path.getFileName() + "-" + key(path) + ".snapshot");
            if (!Files.exists(snapshot)) {
                createSnapshot(session, path, library ? "CLASS_LEVEL" : "CLASS_MEMBER_LEVEL", snapshot);
            }
            result.add(snapshot);
            used.add(snapshot);
        }
        for (Path file : JkPathTree.of(localDir).getFiles()) {
            if (!used.contains(file)) {
                Files.deleteIfExists(file);
            }
        }
        return result;
    }

    private void createSnapshot(Object session, Path entry, String granularity, Path target)
            throws ReflectiveOperationException, IOException {
        Class<?> builderType = classLoader.loadClass(SNAPSHOTTING + BUILDER);
        Object builder = call(type(JVM_TOOLCHAIN_TYPE), jvmToolchain, "classpathSnapshottingOperationBuilder", entry);
        Object level = Arrays.stream(type("jvm.ClassSnapshotGranularity").getEnumConstants())
                .filter(constant -> ((Enum<?>) constant).name().equals(granularity))
                .findFirst().orElseThrow();
        set(builderType, builder, SNAPSHOTTING, "GRANULARITY", level);
        Object snapshot = call(type(TOOLCHAINS_TYPE + "$BuildSession"), session, "executeOperation",
                call(builderType, builder, BUILD));
        // Another build may write the same one
        Path temp = Files.createTempFile(target.getParent(), "snapshot", ".tmp");
        try {
            call(type("jvm.ClasspathEntrySnapshot"), snapshot, "saveSnapshot", temp);
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    // Jars are identified by their size and date, as for the Java compilation
    private static String key(Path entry) throws IOException {
        String content = Files.isDirectory(entry) ? JkPathTree.of(entry).checksum("SHA-256")
                : Files.size(entry) + " " + Files.getLastModifiedTime(entry).toMillis();
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest((entry + " " + content).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 12);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    // ------------------------------ Messages, as kotlinc writes them

    private synchronized Object log(Method method, Object[] args) {
        switch (method.getName()) {
            case "error", "warn" -> messages.append(args[0]).append('\n');
            case "isDebugEnabled" -> {
                return false;
            }
            case "hashCode" -> {
                return System.identityHashCode(this);
            }
            case "equals" -> {
                return false;
            }
            case "toString" -> {
                return "JeKa logger";
            }
            default -> {
                // Progress of the compilation
            }
        }
        return null;
    }

    private synchronized String takeMessages() {
        String result = messages.toString();
        messages.setLength(0);
        return result;
    }

    // render(severity, message, location)
    private Object render(Object[] args) throws ReflectiveOperationException {
        if (args == null || args.length < 3) {
            return args == null ? "JeKa renderer" : false;  // toString, equals
        }
        String text = ((Enum<?>) args[0]).name().toLowerCase(Locale.ROOT) + ": " + args[1];
        Object location = args[2];
        if (location == null) {
            return text;
        }
        Class<?> type = type("CompilerMessageRenderer$SourceLocation");
        int column = (int) call(type, location, "getColumn");
        StringBuilder result = new StringBuilder(relativePath((String) call(type, location, "getPath")));
        int line = (int) call(type, location, "getLine");
        if (line > 0) {
            result.append(':').append(line).append(':').append(column);
        }
        result.append(": ").append(text);
        Object content = call(type, location, "getLineContent");
        if (content != null && column > 0) {
            result.append('\n').append(content).append('\n').append(" ".repeat(column - 1)).append('^');
        }
        return result.toString();
    }

    private static String relativePath(String path) {
        Path file = Paths.get(path).toAbsolutePath().normalize();
        Path workingDir = Paths.get("").toAbsolutePath();
        return file.startsWith(workingDir) ? workingDir.relativize(file).toString() : path;
    }

    // ------------------------------ Reflection

    private Class<?> type(String name) throws ClassNotFoundException {
        return classLoader.loadClass(API + name);
    }

    private Object proxy(String type, InvocationHandler handler) throws ClassNotFoundException {
        return Proxy.newProxyInstance(classLoader, new Class<?>[] {type(type)}, handler);
    }

    // Sets an option, declared as a constant of the specified class
    private void set(Class<?> builderType, Object builder, String optionsClass, String option, Object value)
            throws ReflectiveOperationException {
        call(builderType, builder, "set", classLoader.loadClass(optionsClass).getField(option).get(null), value);
    }

    // Through the interface: the class implementing it may not be accessible
    private static Object call(Class<?> type, Object target, String name, Object... args)
            throws ReflectiveOperationException {
        for (Method method : type.getMethods()) {
            if (method.getName().equals(name) && accepts(method.getParameterTypes(), args)) {
                try {
                    return method.invoke(target, args);
                } catch (InvocationTargetException e) {
                    throw new IllegalStateException(name + " failed: " + e.getCause(), e.getCause());
                }
            }
        }
        throw new NoSuchMethodException(type.getName() + "." + name);
    }

    private static boolean accepts(Class<?>[] types, Object[] args) {
        if (types.length != args.length) {
            return false;
        }
        for (int i = 0; i < types.length; i++) {
            if (!types[i].isInstance(args[i])) {
                return false;
            }
        }
        return true;
    }

}
