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

package dev.jeka.core.api.kotlin;

import dev.jeka.core.api.file.JkPathSequence;
import dev.jeka.core.api.file.JkPathTreeSet;
import dev.jeka.core.api.java.JkJavaVersion;
import dev.jeka.core.internal.utils.SystemUtils;

import java.io.File;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Settings of a Kotlin compilation for the JVM: sources, output dir, classpath, target JVM version, encoding,
 * and any other option supported by the Kotlin compiler. The settings are stored as command-line options.
 */
public final class JkKotlinJvmCompileSpec {

    /**
     * Option name for the source version.
     */
    public static final String SOURCE_OPTS = "-source";

    /**
     * Option name for the target JVM version.
     */
    public static final String TARGET_OPTS = "-jvm-target";

    /**
     * Option name for the annotation processors.
     */
    public static final String PROCESSOR_OPTS = "-processor";

    /**
     * Option name for the source encoding.
     */
    public static  final String ENCODING_OPTS = "-encoding";

    private static final String CLASSPATH_OPTS = "-cp";

    private static final String OUTPUT_DIR_OPTS = "-d";

    private final List<String> options = new LinkedList<>();

    private JkPathTreeSet sources = JkPathTreeSet.of();

    private Path cacheDir;

    private JkKotlinJvmCompileSpec() {
    }

    /**
     * Creates an empty compilation spec.
     */
    public static JkKotlinJvmCompileSpec of() {
        return new JkKotlinJvmCompileSpec();
    }

    /**
     * Returns the settings as command-line options of the Kotlin compiler, sources excepted.
     * The returned list is the internal mutable one.
     */
    public List<String> getOptions() {
        return this.options;
    }

    // ------------ Output dir ------------------------

    /**
     * Returns the directory where the compiled classes are written, or <code>null</code> if not set.
     */
    public Path getOutputDir() {
        final String path = findValueAfter( OUTPUT_DIR_OPTS);
        return path == null ? null : Paths.get(path);
    }

    /**
     * Sets the directory where the compiled classes are written.
     */
    public JkKotlinJvmCompileSpec setOutputDir(Path outputDir) {
        return addOptions(OUTPUT_DIR_OPTS, outputDir.toString());
    }

    // ------- Java version & encoding ----------------


    /**
     * Returns the target JVM version, or <code>null</code> if not set.
     */
    public JkJavaVersion getTargetVersion() {
        final String rawResult = getNextValue(TARGET_OPTS);
        if (rawResult == null) {
            return null;
        }
        return JkJavaVersion.of(rawResult);
    }

    /**
     * Sets the target JVM version of the compiled classes. Does nothing if <code>null</code> is passed.
     */
    public JkKotlinJvmCompileSpec setTargetVersion(JkJavaVersion version) {
        if (version == null) {
            return this;
        }
        String versionString = version.toString();
        if (versionString.equals("8")) {
            versionString = "1.8";
        }
        return setOption(TARGET_OPTS, versionString);
    }

    /**
     * Returns the source encoding, or <code>null</code> if not set.
     */
    public String getEncoding() {
        return getNextValue(ENCODING_OPTS);
    }

    /**
     * Sets the source encoding (e.g. UTF-8). Does nothing if <code>null</code> is passed: the default
     * platform encoding is then used.
     */
    public JkKotlinJvmCompileSpec setEncoding(String encoding) {
        if (encoding == null) {
            return this;
        }
        return setOption(ENCODING_OPTS, encoding);
    }

    // ----------------- cache -----------------------------------------

    /**
     * Returns the directory keeping the result of the compilation, or <code>null</code> if not set.
     */
    public Path getCacheDir() {
        return cacheDir;
    }

    /**
     * Sets a directory where the result of the compilation is kept, for this compilation only. The next one takes the
     * classes from there, without running the compiler, if nothing changed: sources, classpath, options, plugins and
     * version of the compiler. Default is <code>null</code>: the compiler always runs.
     */
    public JkKotlinJvmCompileSpec setCacheDir(Path cacheDir) {
        this.cacheDir = cacheDir;
        return this;
    }

    // ----------------- source files -----------------------------------------

    /**
     * Replaces the sources with the result of the specified function applied to the current sources.
     */
    public JkKotlinJvmCompileSpec setSources(Function<JkPathTreeSet, JkPathTreeSet> modifier) {
        return setSources(modifier.apply(this.sources));
    }

    /**
     * Sets the sources to compile. Trees having the same root are merged.
     */
    public JkKotlinJvmCompileSpec setSources(JkPathTreeSet sources) {
        this.sources = sources.mergeDuplicateRoots();
        return this;
    }

    /**
     * Returns all source files to be compiled.
     */
    public JkPathTreeSet getSources() {
        return sources;
    }


    // ------------------ classpath --------------------------------

    /**
     * Sets the classpath used for compilation.
     */
    public JkKotlinJvmCompileSpec setClasspath(Iterable<Path> files) {
        String classpath = JkPathSequence.of(files).normalized().toPath();
        if (SystemUtils.IS_WINDOWS) {
            classpath = '"' + classpath + '"';
        }
        return this.setOption(CLASSPATH_OPTS, classpath);
    }

    /**
     * Returns the classpath used for compilation, or an empty sequence if not set.
     */
    public JkPathSequence getClasspath() {
        Iterator<String> it = options.iterator();
        String value = null;
        while (it.hasNext() && value == null) {
            String option = it.next();
            if (option.equals(CLASSPATH_OPTS) && it.hasNext()) {
                value = it.next();
            }
        }
        if (value == null) {
            return JkPathSequence.of();
        }
        if (value.startsWith("\"")) {
            value = value.substring(1);
        }
        if (value.endsWith("\"")) {
            value = value.substring(0, value.length()-1);
        }
        return JkPathSequence.of(Arrays.asList(value.split(File.pathSeparator)).stream()
                .map(Paths::get)
                .collect(Collectors.toList()));
    }

    // ------------------ generic options -------------------------

    /**
     * Adds the specified options to pass to the compiler, as you would pass them on the
     * <code>kotlinc</code> command line. Options taking a value are passed as two items: for example,
     * the equivalent of <code>kotlinc -nowarn -cp path1</code> is "-nowarn", "-cp", "path1".
     */
    public JkKotlinJvmCompileSpec addOptions(String... options) {
        return this.addOptions(Arrays.asList(options));
    }

    /**
     * See {@link #addOptions(String...)}
     */
    public JkKotlinJvmCompileSpec addOptions(Iterable<String> options) {
        options.forEach(this.options::add);
        return this;
    }

    /**
     * Sets an option made of a name and a value (version, classpath, ...), replacing the value
     * already set for this option name, if any.
     */
    public JkKotlinJvmCompileSpec setOption(String optionName, String optionValue) {
        addOrReplace(optionName, optionValue);
        return this;
    }

    // --------------------------- Annotation processing -----------------------------------

    /**
     * Sets the annotation processors to run, instead of the ones discovered by the default service loader mechanism.
     */
    public JkKotlinJvmCompileSpec setAnnotationProcessors(String... annotationProcessorClassNames) {
        return setOption(PROCESSOR_OPTS, String.join(",", annotationProcessorClassNames));
    }

    /**
     * Disables annotation processing.
     */
    public JkKotlinJvmCompileSpec disableAnnotationProcessing() {
        return addOptions("-proc:none");
    }

    /**
     * Runs annotation processing only, without compiling.
     */
    public JkKotlinJvmCompileSpec setAnnotationProcessingOnly() {
        return addOptions("-proc:only");
    }


    // ----- options as key/values

    /**
     * Returns the value following the specified option name, or <code>null</code> if the option is not present.
     */
    public String getNextValue(String optionName) {
        return findValueAfter(optionName);
    }

    private String findValueAfter(String optionName) {
        final Iterator<String> it = options.iterator();
        while (it.hasNext()) {
            final String optionItem = it.next();
            if (optionItem.equals(optionName) && it.hasNext()) {
                return it.next();
            }
        }
        return null;
    }

    private void addOrReplace(String optionName, String value) {
        int index = options.indexOf(optionName);
        while ( index >= 0) {
            options.remove(index);
            if (index < options.size()) {
                options.remove(index);
            }
            index = options.indexOf(optionName);

        }
        options.add(optionName);
        options.add(value);
    }

    /**
     * Returns a copy of this spec.
     */
    public JkKotlinJvmCompileSpec copy() {
        JkKotlinJvmCompileSpec result = new JkKotlinJvmCompileSpec();
        result.options.addAll(this.options);
        result.sources = this.sources;
        return result;
    }

}
