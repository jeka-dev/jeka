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

import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.file.JkPathTreeSet;
import dev.jeka.core.api.java.JkJavaCompileSpec;
import dev.jeka.core.api.java.JkJavaCompilerToolChain;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.internal.utils.PathUtils;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * Finds the sources to compile after a change: the changed ones, and all those depending on them, directly or not.
 * <p>
 * A source depends on another one when its text holds the name of one of its top-level classes. That finds too many
 * dependencies rather than too few. The class files wouldn't be enough: javac leaves no trace there of the constants it
 * inlines, nor of the unused imports, which must still compile. A source can also use a class that it doesn't
 * name, as the type of an expression, but only through a source that names it: hence all the indirect dependents.
 * <p>
 * The classes of the directories of the classpath, as the production ones for the tests, are followed the same way, by
 * their {@link ClasspathAbi ABI}. Not followed: a jar whose API refers to a class of these directories.
 * <p>
 * The state of the previous compilation is stored in a file: the ABI of the classpath and, for each source, its checksum, its class files, the top-level
 * classes it declares and the ones it names. Without a valid state, or in a case which is not handled, everything must be
 * compiled.
 */
final class IncrementalJavaCompilation {

    private static final String FORMAT = "2";

    private static final String CLASS_EXT = ".class";

    private static final Set<String> OPTIONS_WITH_VALUE = Set.of("-encoding", "-source", "--source", "-target", "--target",
            "--release", "-cp", "-classpath", "--class-path", "-d", "-s");

    private static final Set<String> OPTIONS = Set.of("-parameters", "-nowarn", "-deprecation", "-verbose", "-proc:none",
            "--enable-preview", "-g", "-Werror");

    private final Path stateFile;

    private final Path classDir;

    private final JkJavaCompileSpec spec;

    private final String environment;

    private final ClasspathAbi classpath;

    private final Map<Path, Source> sources = new TreeMap<>();

    /**
     * @param environment what the compilation depends on, except the sources and the content of the classes of the classpath
     */
    IncrementalJavaCompilation(Path stateFile, JkJavaCompileSpec spec, String environment,
                               ClasspathAbi classpath) {
        this.stateFile = stateFile;
        this.classDir = spec.getOutputDir();
        this.spec = spec;
        this.environment = environment;
        this.classpath = classpath;
    }

    /**
     * Returns <code>true</code> if the compilation is one of those handled. Annotation processors are checked by the caller.
     */
    static boolean isApplicable(JkJavaCompileSpec spec) {
        List<String> options = spec.getOptions();
        for (int i = 0; i < options.size(); i++) {
            String option = options.get(i);
            if (OPTIONS_WITH_VALUE.contains(option)) {
                i++;  // NOSONAR: skips the value
            } else if (!OPTIONS.contains(option) && !option.startsWith("-g:") && !option.startsWith("-Xlint")) {
                JkLog.verbose("Incremental compilation: not used with option %s.", option);
                return false;
            }
        }
        return true;
    }

    /**
     * Returns the sources to compile. The set is empty when no source is affected by the changes.
     *
     * @return empty if all the sources must be compiled.
     */
    Optional<Set<Path>> findSourcesToCompile() {
        Map<String, String> previousGroups = new HashMap<>();
        Map<Path, Source> previous = readState(previousGroups);
        if (previous.isEmpty()) {
            return all("no usable state of the previous compilation");
        }
        Set<Path> files = new TreeSet<>(sourceFiles().keySet());
        if (!files.equals(previous.keySet())) {
            return all("a source was added or deleted");
        }
        Set<Path> changed = new TreeSet<>();
        for (Path file : files) {
            byte[] content = read(file);
            Source source = previous.get(file);
            if (!source.checksum.equals(CompilationFingerprint.checksum(content))) {
                if (source.declared.isEmpty() || !isPlain(file)) {
                    return all(file + " changed");
                }
                changed.add(file);
            }
            sources.put(file, source);
        }
        int changedCount = changed.size();
        Set<String> changedGroups = new TreeSet<>();
        classpath.groups().forEach((name, digest) -> {
            if (!digest.equals(previousGroups.get(name))) {
                changedGroups.add(name);
            }
        });
        if (changedCount == 0 && changedGroups.isEmpty()) {
            return all("the change is unknown");
        }
        Set<String> affectedGroups = classpath.withDependents(changedGroups);
        sources.forEach((file, source) -> {
            if (source.used.stream().anyMatch(affectedGroups::contains)) {
                changed.add(file);
            }
        });
        Set<Path> result = withDependents(changed);
        if (result.size() * 2 > files.size()) {
            return all("more than half of the sources are affected");
        }
        JkLog.verbose("Incremental compilation: %s sources and %s classes of the classpath changed, "
                + "%s sources to compile out of %s.", changedCount, changedGroups.size(), result.size(), files.size());
        return Optional.of(result);
    }

    /**
     * Removes the class files of the specified sources, and returns the spec to compile these sources only.
     */
    JkJavaCompileSpec prepare(Set<Path> toCompile) {
        deleteState();
        for (Path file : toCompile) {
            sources.get(file).classes.forEach(name -> PathUtils.deleteIfExists(classDir.resolve(name)));
        }
        List<JkPathTree> trees = spec.getSources().toList().stream()
                .map(tree -> tree.andMatcher(path -> toCompile.contains(normalize(tree.getRoot().resolve(path)))))
                .collect(Collectors.toList());
        JkJavaCompileSpec result = spec.copy();
        result.setSources(JkPathTreeSet.of(trees));
        result.setClasspath(spec.getClasspath().andPrepend(List.of(classDir)));
        return result;
    }

    /**
     * Stores the state after the compilation of the specified sources.
     *
     * @param checksums the checksums of the sources, computed before their compilation.
     * @return <code>false</code> if other sources may be affected, so that everything must be compiled.
     */
    boolean complete(Set<Path> compiled, Map<Path, String> checksums) {
        Set<String> known = new HashSet<>();
        sources.forEach((file, source) -> {
            if (!compiled.contains(file)) {
                known.addAll(source.classes);
            }
        });
        Map<Path, Source> updated = readSources(compiled, known);
        if (updated == null) {
            return false;
        }
        for (Map.Entry<Path, Source> entry : updated.entrySet()) {
            // A new class can hide another one of the same name, in sources that didn't depend on this one
            if (!entry.getValue().declared.equals(sources.get(entry.getKey()).declared)) {
                JkLog.verbose("Incremental compilation: the classes declared by %s changed.", entry.getKey());
                return false;
            }
        }
        sources.putAll(updated);
        return writeState(checksums);
    }

    /**
     * Stores the state after a full compilation.
     */
    void completeFull(Map<Path, String> checksums) {
        sources.clear();
        Map<Path, Source> all = readSources(checksums.keySet(), Set.of());
        if (all != null) {
            sources.putAll(all);
            writeState(checksums);
        }
    }

    /**
     * Returns the checksums of the sources. To call before the compilation: a source can change meanwhile.
     */
    Map<Path, String> checksums() {
        Map<Path, String> result = new TreeMap<>();
        sourceFiles().keySet().forEach(file -> result.put(file, CompilationFingerprint.checksum(read(file))));
        return result;
    }

    void deleteState() {
        PathUtils.deleteIfExists(stateFile);
    }

    private static Optional<Set<Path>> all(String reason) {
        JkLog.verbose("Incremental compilation: everything is compiled, as %s.", reason);
        return Optional.empty();
    }

    private Set<Path> withDependents(Set<Path> changed) {
        Map<String, Set<Path>> users = new HashMap<>();
        sources.forEach((file, source) ->
                source.used.forEach(name -> users.computeIfAbsent(name, key -> new HashSet<>()).add(file)));
        Set<Path> result = new TreeSet<>(changed);
        Deque<Path> toVisit = new ArrayDeque<>(changed);
        while (!toVisit.isEmpty()) {
            for (String name : sources.get(toVisit.pop()).declared) {
                for (Path user : users.getOrDefault(name, Set.of())) {
                    if (result.add(user)) {
                        toVisit.push(user);
                    }
                }
            }
        }
        return result;
    }

    // Absolute path of the sources, with their path in the source folder
    private Map<Path, String> sourceFiles() {
        Map<Path, String> result = new TreeMap<>();
        for (JkPathTree tree : spec.getSources().andMatcher(JkJavaCompilerToolChain.JAVA_SOURCE_MATCHER).toList()) {
            for (Path file : tree.getFiles()) {
                result.put(normalize(file), unixPath(tree.getRoot().relativize(file)));
            }
        }
        return result;
    }

    // Reads the classes of the specified sources from the class dir, given the class files of the other ones.
    // Returns null when a class file can't be linked to one of them.
    private Map<Path, Source> readSources(Collection<Path> files, Set<String> otherClasses) {
        Map<String, Path> fileByRelPath = new HashMap<>();
        Map<Path, Source> result = new TreeMap<>();
        Map<Path, String> relPaths = sourceFiles();
        for (Path file : files) {
            String relPath = relPaths.get(file);
            if (relPath == null || fileByRelPath.put(relPath, file) != null || !isPlain(file)
                    && !file.getFileName().toString().equals("package-info.java")) {
                return null;
            }
            Set<String> used = JavaNames.read(new String(read(file), encoding()));
            result.put(file, new Source("", new TreeSet<>(), new TreeSet<>(), used));
        }
        for (Path classFile : classFiles()) {
            String name = unixPath(classDir.relativize(classFile));
            if (otherClasses.contains(name)) {
                continue;
            }
            String sourceName = ClassAbi.readSourceName(read(classFile)).orElse(null);
            String packagePath = name.substring(0, name.lastIndexOf('/') + 1);
            Path file = sourceName == null ? null : fileByRelPath.get(packagePath + sourceName);
            if (file == null) {
                JkLog.verbose("Incremental compilation: not used, as the source of %s is unknown.", name);
                return null;
            }
            result.get(file).classes.add(name);
        }
        result.values().forEach(source -> source.declared.addAll(topLevelNames(source.classes)));
        return result;
    }

    private Charset encoding() {
        return spec.getEncoding() == null ? StandardCharsets.UTF_8 : Charset.forName(spec.getEncoding());
    }

    // Names of nested classes are left out: they are only used along with the name of the enclosing one, or by a source
    // that names a subclass
    private static Set<String> topLevelNames(Set<String> classes) {
        Set<String> names = classes.stream()
                .map(name -> name.substring(name.lastIndexOf('/') + 1, name.length() - CLASS_EXT.length()))
                .collect(Collectors.toSet());
        return names.stream()
                .filter(name -> JavaNames.prefixes(name).stream().noneMatch(names::contains))
                .collect(Collectors.toCollection(TreeSet::new));
    }

    private static boolean isPlain(Path file) {
        String name = file.getFileName().toString();
        return !name.equals("package-info.java") && !name.equals("module-info.java");
    }

    private Map<Path, Source> readState(Map<String, String> groups) {
        if (!Files.isRegularFile(stateFile)) {
            return Map.of();
        }
        try {
            List<String> lines = Files.readAllLines(stateFile, StandardCharsets.UTF_8);
            if (lines.size() < 4 || !lines.get(0).equals(FORMAT) || !lines.get(1).equals(environment)
                    || !lines.get(2).equals(classDirDigest())) {
                return Map.of();
            }
            Map<Path, Source> result = new TreeMap<>();
            for (String line : lines.subList(3, lines.size())) {
                String[] items = line.split("\t", -1);
                if (items.length == 2) {
                    groups.put(items[0], items[1]);
                    continue;
                }
                result.put(Path.of(items[0]), new Source(items[1], toSet(items[2]), toSet(items[3]), toSet(items[4])));
            }
            return result;
        } catch (IOException | RuntimeException e) {
            JkLog.verbose("Incremental compilation: cannot read %s: %s", stateFile, e);
            return Map.of();
        }
    }

    private boolean writeState(Map<Path, String> checksums) {
        // Only these names can make a dependency
        Map<String, String> groups = classpath.groups();
        Set<String> names = new HashSet<>(groups.keySet());
        sources.values().forEach(source -> names.addAll(source.declared));
        List<String> lines = new ArrayList<>(List.of(FORMAT, environment, classDirDigest()));
        groups.forEach((name, digest) -> lines.add(name + "\t" + digest));
        for (Map.Entry<Path, Source> entry : sources.entrySet()) {
            Source source = entry.getValue();
            source.used.retainAll(names);
            lines.add(String.join("\t", entry.getKey().toString(), checksums.get(entry.getKey()),
                    String.join("|", source.classes), String.join("|", source.declared), String.join("|", source.used)));
        }
        PathUtils.createDirectories(stateFile.getParent());
        try {
            Files.write(stateFile, lines, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return true;
    }

    // Class files modified by something else, as another version of JeKa or an IDE, make the state useless
    private String classDirDigest() {
        return CompilationFingerprint.of().addFileAttributes("classes", classFiles()).get();
    }

    private List<Path> classFiles() {
        if (!Files.isDirectory(classDir)) {
            return List.of();
        }
        return JkPathTree.of(classDir).getFiles().stream()
                .filter(file -> file.toString().endsWith(CLASS_EXT))
                .sorted()
                .collect(Collectors.toList());
    }

    private static Set<String> toSet(String items) {
        return items.isEmpty() ? new TreeSet<>() : new TreeSet<>(Arrays.asList(items.split("\\|")));
    }

    private static Path normalize(Path path) {
        return path.toAbsolutePath().normalize();
    }

    private static String unixPath(Path path) {
        return path.toString().replace('\\', '/');
    }

    private static byte[] read(Path file) {
        try {
            return Files.readAllBytes(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * @param classes  class files, as paths in the class dir
     * @param declared simple names of the top-level classes
     * @param used     names found in the text
     */
    private record Source(String checksum, Set<String> classes, Set<String> declared, Set<String> used) {
    }

}
