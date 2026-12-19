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

package dev.jeka.core.api.java;

import dev.jeka.core.api.file.JkAbstractPathTree;
import dev.jeka.core.api.file.JkPathSequence;
import dev.jeka.core.api.file.JkPathTreeSet;
import dev.jeka.core.internal.utils.PathUtils;
import dev.jeka.core.internal.utils.StringUtils;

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
 * Settings of a Java compilation: sources, output dir, classpath, source/target/release versions, encoding,
 * annotation processing, and any other option supported by the compiler. The settings are stored as
 * <code>javac</code> command-line options.
 * <p>
 * Mutable: a build-structure object, configured in place with its <code>set…</code> and <code>add…</code> methods,
 * which return this object (see {@linkplain dev.jeka.core.api the rule of the API}).
 */
public final class JkJavaCompileSpec {

    /**
     * Option name for the source version.
     */
    public static final String SOURCE_OPTS = "-source";

    /**
     * Option name for the target version.
     */
    public static final String TARGET_OPTS = "-target";

    /**
     * Option name for the release version.
     */
    public static final String RELEASE_OPTS = "--release";

    /**
     * Option name for the annotation processors.
     */
    public static final String PROCESSOR_OPTS = "-processor";

    /**
     * Option name for the annotation processor path.
     */
    public static final String PROCESSORPATH_OPTS = "-processorpath";

    /**
     * Option name for the source encoding.
     */
    public static  final String ENCODING_OPTS = "-encoding";

    private static final String CLASSPATH_OPTS = "-cp";

    private static final String MODULE_PATH_OPTS = "--module-path";

    private static final String OUTPUT_DIR_OPTS = "-d";

    private static final String GENERATED_SOURCE_OUTPUT_DIR_OPTS = "-s";

    private List<String> options = new LinkedList<>();

    private JkPathTreeSet sources = JkPathTreeSet.of();

    private JkJavaCompileSpec() {
    }

    /**
     * Creates an empty compilation spec.
     */
    public static JkJavaCompileSpec of() {
        return new JkJavaCompileSpec();
    }

    /**
     * Returns a copy of this spec. Modifying the copy does not affect this spec.
     */
    public JkJavaCompileSpec copy() {
        JkJavaCompileSpec copy = JkJavaCompileSpec.of();
        copy.sources = this.sources;
        copy.options = new LinkedList(this.options);
        return copy;
    }

    /**
     * Returns the settings as <code>javac</code> options, sources excepted, usable by
     * {@link JkJavaCompilerToolChain}. The returned list is the internal mutable one.
     */
    public List<String> getOptions() {
        return this.options;
    }

    // ------------ Output dir ------------------------

    /**
     * Returns the directory where the compiled classes are written (<code>-d</code> option), or <code>null</code>
     * if not set.
     */
    public Path getOutputDir() {
        final String path = findValueAfter(OUTPUT_DIR_OPTS);
        return path == null ? null : Paths.get(path);
    }

    /**
     * Returns the directory where annotation processors write the generated sources (<code>-s</code> option),
     * or <code>null</code> if not set.
     */
    public Path getGeneratedSourceOutputDir() {
        final String path = findValueAfter(GENERATED_SOURCE_OUTPUT_DIR_OPTS);
        return path == null ? null : Paths.get(path);
    }

    /**
     * Sets the directory where the compiled classes are written (<code>-d</code> option).
     */
    public JkJavaCompileSpec setOutputDir(Path outputDir) {
        return addOptions(OUTPUT_DIR_OPTS, outputDir.toString());
    }

    /**
     * Sets the directory where annotation processors write the generated sources (<code>-s</code> option).
     */
    public JkJavaCompileSpec setGeneratedSourceOutputDir(Path generatedSourceOutputDir) {
        return addOptions(GENERATED_SOURCE_OUTPUT_DIR_OPTS, generatedSourceOutputDir.toString());
    }

    // ------- Java version & encoding ----------------

    /**
     * Returns the value of the <code>-source</code> option, or <code>null</code> if not set.
     */
    public String getSourceVersion() {
        return getNextValue(SOURCE_OPTS);
    }

    /**
     * Returns the value of the {@link #RELEASE_OPTS} option, or <code>null</code> if not set.
     */
    public String getReleaseVersion() {
        return getNextValue(RELEASE_OPTS);
    }

    /**
     * Returns the value of the <code>-target</code> option, or <code>null</code> if not set.
     */
    public String getTargetVersion() {
        return getNextValue(TARGET_OPTS);
    }

    /**
     * Returns the minimum Java version suitable for compiling, according to the
     * <i>release</i>, <i>target</i> and <i>source</i> options, checked in this order. <p>
     * Returns <code>null</code> if none of these options is present.
     */
    public JkJavaVersion minJavaVersion() {
        String releaseArg = getReleaseVersion();
        if (!StringUtils.isBlank(releaseArg)) {
            return JkJavaVersion.of(releaseArg);
        }
        String targetArg = getTargetVersion();
        if (!StringUtils.isBlank(targetArg)) {
            return JkJavaVersion.of(targetArg);
        }
        String sourceArg = getSourceVersion();
        if (!StringUtils.isBlank(sourceArg)) {
            return JkJavaVersion.of(sourceArg);
        }
        return null;
    }

    /**
     * Sets the <code>-source</code> option.
     */
    public JkJavaCompileSpec setSourceVersion(String version) {
        return setOption(SOURCE_OPTS, version);
    }

    /**
     * Sets the <code>-target</code> option.
     */
    public JkJavaCompileSpec setTargetVersion(String version) {
        return setOption(TARGET_OPTS, version);
    }

    /**
     * Sets the {@link #RELEASE_OPTS} option.
     */
    public JkJavaCompileSpec setReleaseVersion(String version) {
        return setOption(RELEASE_OPTS, version);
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
    public JkJavaCompileSpec setEncoding(String encoding) {
        if (encoding == null) {
            return this;
        }
        return setOption(ENCODING_OPTS, encoding);
    }

    // ----------------- source files -----------------------------------------

    /**
     * Replaces the sources with the result of the specified function applied to the current sources.
     */
    public JkJavaCompileSpec setSources(Function<JkPathTreeSet, JkPathTreeSet> modifier) {
        return setSources(modifier.apply(this.sources));
    }

    /**
     * Sets the sources to compile. Trees having the same root are merged.
     */
    public JkJavaCompileSpec setSources(JkPathTreeSet sources) {
        this.sources = sources.mergeDuplicateRoots();
        return this;
    }

    /**
     * Returns the sources to compile.
     */
    public JkPathTreeSet getSources() {
        return sources;
    }

    /**
     * Returns the root dirs of the sources, relative to the working dir when possible.
     */
    public List<Path> getSourceDirs() {
        return sources.toList().stream()
                .map(JkAbstractPathTree::getRoot)
                .map(PathUtils::relativizeFromWorkingDir)
                .collect(Collectors.toList());
    }

    // ------------------ classpath --------------------------------

    /**
     * Sets the compilation classpath. Does nothing if the specified list is empty.
     */
    public JkJavaCompileSpec setClasspath(Iterable<Path> files) {

        // Otherwise it fails when cp is empty
        if (!files.iterator().hasNext()) {
            return this;
        }
        final String classpath = JkPathSequence.of(files).toPath();
        return this.setOption(CLASSPATH_OPTS, classpath);
    }

    /**
     * Returns the compilation classpath, or an empty sequence if not set.
     */
    public JkPathSequence getClasspath() {
        return getPathOption(CLASSPATH_OPTS);
    }

    /**
     * Sets the module path, where javac looks for the modules required by a <code>module-info.java</code>.
     * Does nothing if the specified list is empty.
     */
    public JkJavaCompileSpec setModulePath(Iterable<Path> files) {
        if (!files.iterator().hasNext()) {
            return this;
        }
        return this.setOption(MODULE_PATH_OPTS, JkPathSequence.of(files).toPath());
    }

    /**
     * Returns the module path, or an empty sequence if not set.
     */
    public JkPathSequence getModulePath() {
        return getPathOption(MODULE_PATH_OPTS);
    }

    private JkPathSequence getPathOption(String optionName) {
        Iterator<String> it = options.iterator();
        String value = null;
        while (it.hasNext() && value == null) {
            String option = it.next();
            if (option.equals(optionName) && it.hasNext()) {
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

    // ------------------ processorPath ----------------------------

    /**
     * Sets the path where annotation processors are looked up. Does nothing if the specified list is empty.
     */
    public JkJavaCompileSpec setProcessorPath(Iterable<Path> files) {

        // Otherwise it fails when cp is empty
        if (!files.iterator().hasNext()) {
            return this;
        }
        final String processorpath = JkPathSequence.of(files).toPath();
        return this.setOption(PROCESSORPATH_OPTS, processorpath);
    }

    /**
     * Returns the annotation processor path, or an empty sequence if not set.
     */
    public JkPathSequence getProcessorPath() {
        Iterator<String> it = options.iterator();
        String value = null;
        while (it.hasNext() && value == null) {
            String option = it.next();
            if (option.equals(PROCESSORPATH_OPTS) && it.hasNext()) {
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
     * <code>javac</code> command line. Options taking a value are passed as two items: for example,
     * the equivalent of <code>javac -deprecation -cp path1</code> is "-deprecation", "-cp", "path1".
     */
    public JkJavaCompileSpec addOptions(String... options) {
        return this.addOptions(Arrays.asList(options));
    }

    /**
     * See {@link #addOptions(String...)}
     */
    public JkJavaCompileSpec addOptions(Iterable<String> options) {
        options.forEach(option -> this.options.add(option));
        return this;
    }

    /**
     * Inserts the specified options at the beginning of the option list, keeping their order.
     */
    public JkJavaCompileSpec prependOptions(String... options) {
        for (int i = options.length-1; i >= 0; i--) {
            this.options.add(0, options[i]);
        }
        return this;
    }

    /**
     * Sets an option made of a name and a value (version, classpath, ...), replacing the value
     * already set for this option name, if any.
     */
    public JkJavaCompileSpec setOption(String optionName, String optionValue) {
        addOrReplace(optionName, optionValue);
        return this;
    }

    // --------------------------- Annotation processing -----------------------------------

    /**
     * Sets the annotation processors to run, instead of the ones discovered by the default service loader mechanism.
     */
    public JkJavaCompileSpec setAnnotationProcessors(String... annotationProcessorClassNames) {
        return setOption(PROCESSOR_OPTS, String.join(",", annotationProcessorClassNames));
    }

    // ----- options as key/values

    /**
     * Returns the value following the specified option name, or <code>null</code> if the option is not present.
     */
    public String getNextValue(String optionName) {
        return findValueAfter(optionName);
    }

    /**
     * Adds options exporting the internal packages of the <code>jdk.compiler</code> module to unnamed modules,
     * as JVM options of the compiler (<code>-J--add-exports=...</code>).
     * This is needed by some compiler plugins, such as <i>ErrorProne</i>.
     */
    public JkJavaCompileSpec addCompilerModuleExportOptions() {
        return this.addOptions("-J--add-exports=jdk.compiler/com.sun.tools.javac.api=ALL-UNNAMED")
                .addOptions("-J--add-exports=jdk.compiler/com.sun.tools.javac.file=ALL-UNNAMED")
                .addOptions("-J--add-exports=jdk.compiler/com.sun.tools.javac.main=ALL-UNNAMED")
                .addOptions("-J--add-exports=jdk.compiler/com.sun.tools.javac.model=ALL-UNNAMED")
                .addOptions("-J--add-exports=jdk.compiler/com.sun.tools.javac.parser=ALL-UNNAMED")
                .addOptions("-J--add-exports=jdk.compiler/com.sun.tools.javac.processing=ALL-UNNAMED")
                .addOptions("-J--add-exports=jdk.compiler/com.sun.tools.javac.tree=ALL-UNNAMED")
                .addOptions("-J--add-exports=jdk.compiler/com.sun.tools.javac.comp=ALL-UNNAMED")
                .addOptions("-J--add-exports=jdk.compiler/com.sun.tools.javac.code=ALL-UNNAMED")
                .addOptions("-J--add-exports=jdk.compiler/com.sun.tools.javac.util=ALL-UNNAMED");
    }

    private String findValueAfter(String optionName) {
        final Iterator<String> it = options.iterator();
        while (it.hasNext()) {
            final String optionItem = it.next();
            if (optionItem.equals(optionName) && it.hasNext()) {
                return it.next().trim();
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


}
