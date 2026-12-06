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

import dev.jeka.core.api.file.JkPathSequence;
import dev.jeka.core.api.file.JkPathTreeSet;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.system.JkProcResult;
import dev.jeka.core.api.system.JkProcess;
import dev.jeka.core.api.utils.JkUtilsIterable;
import dev.jeka.core.api.utils.JkUtilsJdk;
import dev.jeka.core.api.utils.JkUtilsSystem;

import javax.tools.DocumentationTool;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Generates Javadoc, running the <code>javadoc</code> tool of the running JDK. Provides a fluent interface.
 *
 * @author Jerome Angibaud
 */
public final class JkJavadocProcessor {

    private final List<String> options = new LinkedList<>();

    private boolean failOnError;


    /**
     * Creates a {@link JkJavadocProcessor} with no extra option.
     */
    public static JkJavadocProcessor of() {
        return new JkJavadocProcessor();
    }

    /**
     * Returns the extra options passed to the Javadoc tool.
     */
    public List<String> getOptions() {
        return Collections.unmodifiableList(options);
    }

    /**
     * Adds the specified options to pass to the Javadoc tool. Options already present are not added twice.
     */
    public JkJavadocProcessor addOptions(String ... options) {
        return addOptions(Arrays.asList(options));
    }

    /**
     * @see #addOptions(String...)
     */
    public JkJavadocProcessor addOptions(Iterable<String> options) {
        options.forEach(this.options::add);  // duplicates are kept: options like -tag can be repeated

        return this;
    }
    /**
     * Sets whether an error of the javadoc tool fails {@link #make(Iterable, JkPathTreeSet, Path)}, instead of
     * logging a warning. A module without public or protected class only warns either way.
     * Initial value is <code>false</code>.
     */
    public JkJavadocProcessor setFailOnError(boolean failOnError) {
        this.failOnError = failOnError;
        return this;
    }

    /**
     * Generates the Javadoc of the specified sources into the output dir. Does nothing if there is no source.
     *
     * @param classpath The classpath needed to resolve the types referenced by the sources.
     * @throws IllegalStateException if the javadoc tool reports errors and fail-on-error is set
     */
    public void make(Iterable<Path> classpath, JkPathTreeSet srcDirs, Path outputDir) {
        JkLog.startTask("generate-javadoc");
        if (srcDirs.hasNoExistingRoot() || !srcDirs.containFiles()) {
            JkLog.warn("No source file detected. Skip Javadoc.");
            JkLog.endTask();
            return;
        }
        String failure = executeCommandLine(classpath, srcDirs, outputDir);
        JkLog.endTask("Javadoc generated in %d mills.");
        if (failure != null) {
            throw new IllegalStateException(failure);
        }
    }

    // https://www.programcreek.com/java-api-examples/index.php?api=javax.tools.DocumentationTool
    private void executeTool(Iterable<Path> classpath, JkPathTreeSet srcDirs, Path outputDir) {
        DocumentationTool tool = ToolProvider.getSystemDocumentationTool();
        try (StandardJavaFileManager fm = tool.getStandardFileManager(null, null, null)) {
            Files.createDirectories(outputDir);
            fm.setLocation(DocumentationTool.Location.DOCUMENTATION_OUTPUT, List.of(outputDir.toFile()));
            Writer writer = new PrintWriter(new OutputStreamWriter(JkLog.getOutPrintStream(), StandardCharsets.UTF_8));
            List<String> options = computeOptions(classpath, srcDirs, outputDir);
            DocumentationTool.DocumentationTask task = tool.getTask(writer, fm, null, null,
                    options, null);
            task.call();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // Returns the failure message when the javadoc tool fails and that must fail the build, null otherwise
    private String executeCommandLine(Iterable<Path> classpath, JkPathTreeSet srcDirs, Path outputDir) {
        String exeName = JkUtilsSystem.IS_WINDOWS ? "javadoc.exe" : "javadoc";
        Path javadocExe = JkUtilsJdk.javaHome().resolve("bin/" + exeName);
        if (!Files.exists(javadocExe)) {
            javadocExe = JkUtilsJdk.javaHome().resolve("../bin/" + exeName).normalize();
        }
        boolean verbose = JkLog.isVerbose();
        List<String> packages = computePackages(srcDirs);
        if (packages.isEmpty()) {
            JkLog.warn("No package detected. Skip Javadoc.");
            return null;
        }
        JkProcess process = JkProcess.of(javadocExe.toString())
                .addParams(computeOptions(classpath, srcDirs, outputDir))
                .addParams(computePackages(srcDirs))
                .setLogWithJekaDecorator(JkLog.isDebug())
                .setCollectStderr(true)  // To report the errors, even when the output is not logged
                .setLogCommand(verbose)
                .setFailOnError(false);
        JkProcResult result = process.exec();
        if (result.hasSucceed()) {
            return null;
        }
        String errors = errorSummary(result.getStderrAsString());
        String message = "Javadoc generation failed (exit code " + result.getExitCode() + ")" + (errors.isEmpty()
                ? ". Relaunch with --debug to see the javadoc output."
                : ":\n" + errors);
        if (failOnError && !isOnlyNoPublicClass(errors)) {
            return message;
        }
        JkLog.warn(message);
        return null;
    }

    // A module without public or protected class has nothing to document: not an error in its sources
    private static boolean isOnlyNoPublicClass(String errors) {
        return errors.lines()
                .filter(line -> line.toLowerCase(Locale.ROOT).contains("error:"))
                .allMatch(line -> line.contains("No public or protected classes found to document"));
    }

    private static final int MAX_SUMMARY_LINES = 20;

    /**
     * Returns the error lines of the javadoc tool output, with the line telling the error count, or the last
     * lines of the output if none is recognized. Returns an empty string for an empty output.
     */
    static String errorSummary(String output) {
        if (output == null || output.isBlank()) {
            return "";
        }
        List<String> lines = output.lines().filter(line -> !line.isBlank()).collect(Collectors.toList());
        List<String> errorLines = lines.stream()
                .filter(line -> line.toLowerCase(Locale.ROOT).contains("error:")
                        || line.matches("\\s*\\d+ errors?\\s*"))
                .collect(Collectors.toList());
        List<String> selected = errorLines.isEmpty() ? lines : errorLines;
        if (selected.size() > MAX_SUMMARY_LINES) {
            selected = selected.subList(selected.size() - MAX_SUMMARY_LINES, selected.size());
        }
        return String.join("\n", selected);
    }

    private List<String> computePackages(JkPathTreeSet srcDirs) {
        // andMatcher: keeps the exclusions of the source trees, as the private packages of base: jeka-src
        srcDirs = srcDirs.andMatcher(JkJavaCompilerToolChain.JAVA_SOURCE_MATCHER);
        List<String> result = new LinkedList<>();
        for (Path relFile: srcDirs.getRelativeFiles()) {
            Path packageDir = relFile.getParent();
            if (packageDir != null) {
                String packageName = packageDir.toString().replace(File.separator, ".");
                result.add(packageName);
            }
        }
        return result.stream().distinct().collect(Collectors.toList());
    }

    private List<String> computeOptions(Iterable<Path> classpath, JkPathTreeSet srcDirs, Path outputDir) {
        List<String> options = new LinkedList<>();
        if (!containsLike("-Xdoclint")) {
            options.add("-Xdoclint:none");
        }
        if (!contains("-sourcepath")) {
            options.add("-sourcepath");
            options.add(JkPathSequence.of(srcDirs.getRootDirsOrZipFiles()).toPath());
        }
        if (!contains("-d")) {
            options.add("-d");
            options.add(outputDir.toString());
        }
        if (!contains("-classpath") && classpath != null && classpath.iterator().hasNext()) {
            options.add("-classpath");
            options.add(JkPathSequence.of(classpath).toPath());
        }
        if (JkLog.isVerbose()) {
            options.add("-verbose");
        } else {
            options.add("-quiet");
        }
        options.addAll(this.options);
        return options;
    }

    private boolean containsLike(String hint) {
        for (String option : options) {
            if (option.contains(hint)) {
                return true;
            }
        }
        return false;
    }

    private boolean contains(String hint) {
        for (String option : options) {
            if (option.equals(hint)) {
                return true;
            }
        }
        return false;
    }

}
