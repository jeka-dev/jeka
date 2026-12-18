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

import dev.jeka.core.internal.depmanagement.IdeDependencies;
import dev.jeka.core.api.depmanagement.JkDependencySet;
import dev.jeka.core.api.depmanagement.JkQualifiedDependencySet;
import dev.jeka.core.api.depmanagement.JkRepo;
import dev.jeka.core.api.depmanagement.resolution.JkDependencyResolver;
import dev.jeka.core.api.java.JkJavaVersion;

import java.nio.file.Path;
import java.util.LinkedList;
import java.util.List;

/**
 * Information needed to generate IDE project files (IntelliJ, Eclipse): source layouts, dependencies,
 * Java version and compiler settings.
 */
public class JkIdeSupport {

    private JkCompileLayout prodLayout;

    private JkCompileLayout testLayout;

    private JkQualifiedDependencySet dependencies;

    private JkJavaVersion sourceVersion;

    private JkDependencyResolver dependencyResolver;

    private List<Path> generatedSourceDirs = new LinkedList<>();

    private List<Path> processorPath = new LinkedList<>();

    private List<String> compilerOptions = new LinkedList<>();

    private JkIdeSupport(Path baseDir) {
        this.prodLayout = JkCompileLayout.of().setBaseDir(baseDir);
        this.testLayout = JkCompileLayout.of()
                .setSourceMavenStyle(JkCompileLayout.Concern.TEST)
                .setStandardOutputDirs(JkCompileLayout.Concern.TEST)
                .setBaseDir(baseDir);
        this.dependencies = JkQualifiedDependencySet.of();
        this.sourceVersion = JkJavaVersion.V8;
        this.dependencyResolver = JkDependencyResolver.of(JkRepo.ofMavenCentral());
    }

    /**
     * Creates an IDE support with a Maven-style layout rooted at the specified base directory, no dependency,
     * Java 8 as source version and Maven Central as repository.
     */
    public static JkIdeSupport of(Path baseDir) {
        return new JkIdeSupport(baseDir);
    }

    /**
     * Returns the layout of the production sources and resources.
     */
    public JkCompileLayout getProdLayout() {
        return prodLayout;
    }

    /**
     * Returns the layout of the test sources and resources.
     */
    public JkCompileLayout getTestLayout() {
        return testLayout;
    }

    /**
     * Returns the dependencies to declare in the IDE, qualified with their scope.
     */
    public JkQualifiedDependencySet getDependencies() {
        return dependencies;
    }

    /**
     * Returns the Java version of the sources.
     */
    public JkJavaVersion getSourceVersion() {
        return sourceVersion;
    }

    /**
     * Returns the resolver used to resolve the dependencies.
     */
    public JkDependencyResolver getDependencyResolver() {
        return dependencyResolver;
    }

    /**
     * Returns the folders holding generated sources.
     */
    public List<Path> getGeneratedSourceDirs() {
        return generatedSourceDirs;
    }

    /**
     * Returns the annotation processor path.
     */
    public List<Path> getProcessorPath() {
        return processorPath;
    }



    /**
     * Sets the layout of the production sources and resources.
     */
    public JkIdeSupport setProdLayout(JkCompileLayout prodLayout) {
        this.prodLayout = prodLayout;
        return this;
    }

    /**
     * Sets the layout of the test sources and resources.
     */
    public JkIdeSupport setTestLayout(JkCompileLayout testLayout) {
        this.testLayout = testLayout;
        return this;
    }

    /**
     * Sets the dependencies to declare in the IDE.
     */
    public JkIdeSupport setDependencies(JkQualifiedDependencySet dependencies) {
        this.dependencies = dependencies;
        return this;
    }

    /**
     * Sets the dependencies to declare in the IDE, computing their scope from the compile, runtime and test
     * dependency sets.
     */
    public JkIdeSupport setDependencies(
            JkDependencySet allCompileDeps,
            JkDependencySet allRuntimeDeps,
            JkDependencySet allTestDeps) {
        return setDependencies(IdeDependencies.compute(allCompileDeps, allRuntimeDeps, allTestDeps));
    }

    /**
     * Sets the Java version of the sources.
     */
    public JkIdeSupport setSourceVersion(JkJavaVersion sourceVersion) {
        this.sourceVersion = sourceVersion;
        return this;
    }

    /**
     * Sets the resolver used to resolve the dependencies.
     */
    public JkIdeSupport setDependencyResolver(JkDependencyResolver dependencyResolver) {
        this.dependencyResolver = dependencyResolver;
        return this;
    }

    /**
     * Sets the folders holding generated sources.
     */
    public JkIdeSupport setGeneratedSourceDirs(List<Path> generatedSourceDirs) {
        this.generatedSourceDirs = generatedSourceDirs;
        return this;
    }


    /**
     * Sets the annotation processor path.
     */
    public JkIdeSupport setProcessorPath(List<Path> processorPath) {
        this.processorPath = processorPath;
        return this;
    }

    /**
     * Returns the options passed to the Java compiler.
     */
    public List<String> getCompilerOptions() {
        return compilerOptions;
    }

    /**
     * Sets the options passed to the Java compiler.
     */
    public JkIdeSupport setCompilerOptions(List<String> compilerOptions) {
        this.compilerOptions = compilerOptions;
        return this;
    }
}
