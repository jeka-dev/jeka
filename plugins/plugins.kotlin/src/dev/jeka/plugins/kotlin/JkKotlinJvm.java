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

package dev.jeka.plugins.kotlin;

import dev.jeka.core.api.depmanagement.JkDependencySet;
import dev.jeka.core.api.depmanagement.JkVersionProvider;
import dev.jeka.core.api.file.JkPathMatcher;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.file.JkPathTreeSet;
import dev.jeka.core.api.function.JkRunnables;
import dev.jeka.core.api.java.JkJavaVersion;
import dev.jeka.core.api.kotlin.JkKotlinCompiler;
import dev.jeka.core.api.kotlin.JkKotlinJvmCompileSpec;
import dev.jeka.core.api.kotlin.JkKotlinModules;
import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.api.project.JkProjectCompilation;
import dev.jeka.core.internal.system.ConsoleSpinner;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.internal.utils.AssertUtils;


import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static dev.jeka.core.api.project.JkProjectCompilation.JAVA_SOURCES_COMPILE_ACTION;

/**
 * Configures a {@link JkProject} to compile Kotlin sources for the JVM, along with its Java sources.
 */
public class JkKotlinJvm {

    /** Name of the pre-compile action that compiles the Kotlin sources. */
    public static final String KOTLIN_JVM_SOURCES_COMPILE_ACTION = "compile-kotlin-jvm-sources";

    private final JkKotlinCompiler kotlinCompiler;

    private boolean addStdlib = true;

    private String jvmVersion = JkJavaVersion.ofCurrent().toString();

    private Path kotlinSourceDir;

    private Path kotlinTestSourceDir;

    private JkKotlinJvm(JkKotlinCompiler kotlinCompiler) {
        this.kotlinCompiler = kotlinCompiler;
    }

    /**
     * Creates a {@link JkKotlinJvm} compiling with the specified Kotlin compiler.
     */
    public static JkKotlinJvm of(JkKotlinCompiler kotlinCompiler) {
        return new JkKotlinJvm(kotlinCompiler);
    }

    /**
     * Creates a {@link JkKotlinJvm} without Kotlin compiler. Such an instance can't configure a project.
     */
    public static JkKotlinJvm of() {
        return new JkKotlinJvm(null);
    }

    /**
     * Sets whether {@link #configureProject} adds the Kotlin standard library to the project dependencies.
     * Default is <code>true</code>.
     */
    public JkKotlinJvm setAddStdlib(boolean addStdlib) {
        this.addStdlib = addStdlib;
        return this;
    }

    /**
     * Sets the JVM target version of the compiled Kotlin code, used when the project does not specify one.
     * Defaults to the version of the running JVM.
     */
    public JkKotlinJvm setJvmVersion(String jvmVersion) {
        this.jvmVersion = jvmVersion;
        return this;
    }

    /**
     * Returns the Kotlin compiler used to compile the Kotlin sources.
     */
    public JkKotlinCompiler getKotlinCompiler() {
        return kotlinCompiler;
    }

    /**
     * Returns the Kotlin source directory, or <code>null</code> if {@link #configureProject} has not been called.
     */
    public Path kotlinSourceDir() {
        return kotlinSourceDir;
    }

    /**
     * Returns the Kotlin test source directory, or <code>null</code> if {@link #configureProject} has not been
     * called.
     */
    public Path getKotlinTestSourceDir() {
        return kotlinTestSourceDir;
    }

    /**
     * Configures the specified project to compile and test Kotlin sources: adds actions compiling the Kotlin sources
     * before the Java ones, adds the Java files of the Kotlin directories to the Java sources, adds the Kotlin
     * standard library to the dependencies (if enabled), and removes the Java compile actions when there is no
     * Java source.
     *
     * @param kotlinSourceDir the directory of the Kotlin sources
     * @param kotlinTestSourceDir the directory of the Kotlin test sources
     */
    public void configureProject(JkProject project, Path kotlinSourceDir, Path kotlinTestSourceDir) {
        AssertUtils.state(kotlinCompiler != null, "%s", "This JkKotlinJvm has no Kotlin compiler (created with of()): "
                + "create it with of(JkKotlinCompiler) to configure a project.");

        JkPathTreeSet javaSourceTree = project.compilation.layout.getSources();
        JkPathTreeSet javaSourceTestTree = project.test.compilation.layout.getSources();

        if (!javaSourceTree.containFiles()) {
            compileJavaOnlyIfAny(project.compilation);
        }
        if (!javaSourceTestTree.containFiles()) {
            compileJavaOnlyIfAny(project.test.compilation);
        }

        JkProjectCompilation prodCompile = project.compilation;
        JkProjectCompilation testCompile = project.test.compilation;
        this.kotlinSourceDir = kotlinSourceDir;
        this.kotlinTestSourceDir = kotlinTestSourceDir;

        prodCompile.dependencies.addVersionProvider(kotlinVersionProvider());
        JkJavaVersion targetVersion = project.getJvmTargetVersion();

        Path classDir = prodCompile.layout.resolveClassDir();
        prodCompile.preCompileActions.replaceOrAppend(
                    KOTLIN_JVM_SOURCES_COMPILE_ACTION,
                    () -> compileKotlinInSpinner(targetVersion, project.compilation, kotlinSourceDir, classDir));


        Path testClassDir = testCompile.layout.resolveClassDir();
        testCompile.preCompileActions.replaceOrAppend(
                KOTLIN_JVM_SOURCES_COMPILE_ACTION,
                () -> {
                    project.test.compilation.dependencies.add(project.compilation.layout.resolveClassDir());
                    compileKotlinInSpinner(targetVersion, project.test.compilation, kotlinTestSourceDir, testClassDir);
                });

        JkPathTree javaInKotlinDir = JkPathTree.of(project.getBaseDir().resolve(kotlinSourceDir));
        JkPathTree javaInKotlinTestDir = JkPathTree.of(project.getBaseDir().resolve(kotlinTestSourceDir));

        if (javaInKotlinDir.andMatching("**/*.java").containFiles()) {
            prodCompile.layout.addSources(javaInKotlinDir);
        }
        if (javaInKotlinTestDir.andMatching("**/*.java").containFiles()) {
            testCompile.layout.addSources(javaInKotlinTestDir);
        }


        if (addStdlib) {
            prodCompile.dependencies.modify(this::addStdLibsToProdDeps);
            testCompile.dependencies.modify(this::addStdLibsToTestDeps);
        }

        project.compilation.layout.addSources(kotlinSourceDir);
        if (Files.exists(kotlinTestSourceDir)) {
            project.test.compilation.layout.addSources(kotlinTestSourceDir);
        }
    }

    JkJavaVersion getJvmVersion() {
        return JkJavaVersion.of(jvmVersion);
    }

    private JkVersionProvider kotlinVersionProvider() {
        return JkKotlinModules.versionProvider(kotlinCompiler.getVersion());
    }

    // Java sources may still be generated before compilation, as the R classes of Android: the Java compilation
    // is skipped only if there is no Java source when it runs.
    static void compileJavaOnlyIfAny(JkProjectCompilation compilation) {
        JkRunnables actions = compilation.compileActions;
        int index = actions.getRunnableNames().indexOf(JAVA_SOURCES_COMPILE_ACTION);
        if (index < 0) {
            return;
        }
        Runnable javaCompile = actions.getRunnable(index);
        actions.replaceOrAppend(JAVA_SOURCES_COMPILE_ACTION, () -> {
            JkPathTreeSet javaSources = compilation.layout.resolveSources()
                    .and(compilation.getGeneratedSourceDirs().toArray(new Path[0]))
                    .andMatcher(JkPathMatcher.of("**/*.java"));
            if (javaSources.containFiles()) {
                javaCompile.run();
            } else {
                JkLog.verbose("No Java source to compile.");
            }
        });
    }

    private void compileKotlinInSpinner(JkJavaVersion targetVersion,
                                        JkProjectCompilation compilation,
                                        Path kotlinSourceDir, Path targetClassDir) {

        // Generated sources, as the R classes of Android, are referenced from Kotlin sources
        JkPathTreeSet sources = compilation.layout.resolveSources()
                .and(kotlinSourceDir)
                .and(compilation.getGeneratedSourceDirs().toArray(new Path[0]));
        if (!sources.containFiles()) {
            JkLog.info("No source to compile in " + sources);
            return;
        }

        JkLog.verbose("Kotlin sources: %s", sources);
        AtomicBoolean success = new AtomicBoolean(false);
        ConsoleSpinner.of("Compiling Kotlin sources")
                .setAlternativeMassage("Compiling Kotlin sources. It may take a while...")
                .run(() -> success.set(this.compileKotlin(targetVersion, compilation, sources, targetClassDir)));
        if (success.get()) {
            JkLog.info("%s Kotlin source files compiled successfully.", countKotlinFiles(sources));
        } else {
            JkLog.error("Kotlin compilation failed.");
        }

    }

    // The same directory may be there twice, and the Java files are only read by the Kotlin compiler
    static int countKotlinFiles(JkPathTreeSet sources) {
        return sources.mergeDuplicateRoots()
                .andMatcher(JkKotlinCompiler.KOTLIN_SOURCE_MATCHER)
                .count(Integer.MAX_VALUE, false);
    }

    private boolean compileKotlin(JkJavaVersion targetVersion,
                                  JkProjectCompilation compilation,
                                  JkPathTreeSet sources,
                                  Path targetClassDir) {
        if (targetVersion == null) {
            targetVersion = JkJavaVersion.of(jvmVersion);
        }
        JkKotlinJvmCompileSpec compileSpec = JkKotlinJvmCompileSpec.of()
                .setClasspath(compilation.resolveDependenciesAsFiles())
                .setOutputDir(targetClassDir)
                .setTargetVersion(targetVersion)
                .setSources(sources)
                .setCacheDir(targetClassDir.resolveSibling(targetClassDir.getFileName() + "-kotlin"));
        return kotlinCompiler.compile(compileSpec);
    }

    private JkDependencySet addStdLibsToProdDeps(JkDependencySet deps) {
        return kotlinCompiler.isProvidedCompiler()
                ? deps.andFiles(kotlinCompiler.getStdLib())
                : deps.and(JkKotlinModules.STDLIB_JDK8).and(JkKotlinModules.REFLECT);
    }

    private JkDependencySet addStdLibsToTestDeps(JkDependencySet deps) {
        return kotlinCompiler.isProvidedCompiler() ? deps.and(JkKotlinModules.TEST) : deps;
    }

}
