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

import dev.jeka.core.api.depmanagement.*;
import dev.jeka.core.api.depmanagement.artifact.JkArtifactId;
import dev.jeka.core.api.java.JkJavaVersion;
import dev.jeka.core.api.testing.JkTestProcessor;
import dev.jeka.core.api.testing.JkTestSelection;
import dev.jeka.core.api.tooling.git.JkGit;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;

import static dev.jeka.core.api.project.JkCompileLayout.Concern.PROD;
import static dev.jeka.core.api.project.JkCompileLayout.Concern.TEST;

/**
 * A simplified facade over {@link JkProject}, to access its most common settings from a single entry point.
 * <p>
 * Its methods follow a naming convention, for easier exploration:
 *
 * <ul>
 *   <li><b>Configuration Methods:</b> setXXX(), addXXX(), removeXXX()
 *       <br>These methods modify the underlying project configuration.</li>
 *   <li><b>Action Methods:</b> doXXX()
 *       <br>These methods trigger specific actions, such as building the project.</li>
 *   <li><b>Getter Methods:</b> getXXX()
 *       <br>These methods retrieve information from the project.</li>
 * </ul>
 * The facade takes simple types (<code>String</code>, primitives, enums): the typed model, with paths, versions and
 * coordinates, stays in {@link JkProject} and its parts. For example, the facade takes a version supplier of
 * <code>String</code> where {@link JkProject#setVersionSupplier(Supplier)} takes one of {@link dev.jeka.core.api.depmanagement.JkVersion}.
 */
public class JkProjectFlatFacade {

    private final JkProject project;

    /**
     * The compile, runtime and test dependencies of the project.
     */
    public final JkDependencyFacade dependencies;

    JkProjectFlatFacade(JkProject project) {
        this.project = project;
        this.dependencies = new JkDependencyFacade();
    }

    /**
     * Sets the JVM version targeted by the compiled bytecode.
     */
    public JkProjectFlatFacade setJvmTargetVersion(JkJavaVersion version) {
        project.setJvmTargetVersion(version);
        return this;
    }

    /**
     * Sets the JVM version targeted by the compiled bytecode, as its feature number, e.g. <code>21</code>.
     */
    public JkProjectFlatFacade setJvmTargetVersion(int version) {
        return setJvmTargetVersion(JkJavaVersion.of(Integer.toString(version)));
    }

    /**
     * Sets the kind of jar produced as the main artifact: regular, fat or shaded.
     */
    public JkProjectFlatFacade setMainArtifactJarType(JkProjectPackaging.JarType jarType) {
        project.pack.setJarType(jarType);
        return this;
    }

    /**
     * Adds the creation of a shaded jar, with the specified classifier, to the pack actions.
     */
    public JkProjectFlatFacade addShadeJarArtifact(String classifier) {
        JkArtifactId artifactId = JkArtifactId.of(classifier, "jar");
        Path path = project.artifactLocator.getArtifactPath(artifactId);
        project.pack.actions.append("create-shade-jar",
                () -> project.pack.createShadeJar(path));
        return this;
    }

    /**
     * Sets the source encoding for the project.
     */
    public JkProjectFlatFacade setSourceEncoding(String encoding) {
        project.setSourceEncoding(encoding);
        return this;
    }

    /**
     * Sets the base folder of the project.
     */
    public JkProjectFlatFacade setBaseDir(String baseDir) {
        project.setBaseDir(Paths.get(baseDir));
        return this;
    }

    /**
     * Sets the source layout style of both production and test code.
     */
    public JkProjectFlatFacade setLayoutStyle(JkCompileLayout.Style style) {
        if (style == JkCompileLayout.Style.SIMPLE) {
            project.compilation.layout.setSourceSimpleStyle(PROD);
            project.test.compilation.layout.setSourceSimpleStyle(TEST);
        } else if (style == JkCompileLayout.Style.MAVEN) {
            project.compilation.layout.setSourceMavenStyle(PROD);
            project.test.compilation.layout.setSourceMavenStyle(TEST);
        } else {
            throw new IllegalStateException("Style " + style + " not handled.");
        }
        return this;
    }

    /**
     * Makes the resources the non-Java files of the source folders, for both production and test code.
     */
    public JkProjectFlatFacade setMixResourcesAndSources() {
        project.compilation.layout.setMixResourcesAndSources();
        project.test.compilation.layout.setMixResourcesAndSources();
        return this;
    }

    /**
     * Sets the name of the main class, used to run the application and to build Docker images.
     * To discover it automatically, use {@link JkProjectPackaging#setDetectMainClass(boolean)} instead.
     *
     * @see JkProjectPackaging#setMainClass(String)
     */
    public JkProjectFlatFacade setMainClass(String mainClass) {
        project.pack.setMainClass(mainClass);
        return this;
    }


    /**
     * Adds a compile-only dependency: it is added to the compile dependencies and removed from the runtime ones.
     *
     * @param coordinate the dependency to add, formatted as group:artifactId:version
     */
    public JkProjectFlatFacade addCompileOnlyDeps(@JkDepSuggest String coordinate) {
        dependencies.compile.add(coordinate);
        String moduleId = JkCoordinate.of(coordinate).getModuleId().toColonNotation();
        dependencies.runtime.remove(moduleId);
        return this;
    }


    /**
     * Sets whether tests are skipped.
     */
    public JkProjectFlatFacade setTestsSkipped(boolean skipped) {
        project.test.setSkipped(skipped);
        return this;
    }


    /**
     * Sets the supplier for computing the project version.
     *
     * @param versionSupplier the supplier for computing the project version.
     */
    public JkProjectFlatFacade setVersionSupplier(Supplier<String> versionSupplier) {
        project.setVersionSupplier(() -> JkVersion.of(versionSupplier.get()));
        return this;
    }

    /**
     * Sets the version of the project.
     *
     * @param version the version to set for the project.
     */
    public JkProjectFlatFacade setVersion(String version) {
        return setVersionSupplier(() -> version);
    }

    /**
     * Makes the project version computed from the current Git tag.
     *
     * @see JkGit#getVersionFromTag()
     */
    public JkProjectFlatFacade setVersionFromGitTag() {
        return setVersionSupplier(() -> JkGit.of(getProject().getBaseDir()).getVersionFromTag().getValue());
    }

    /**
     * Makes the project version computed from the last Git commit message.
     *
     * @see JkGit#getVersionFromCommitMessage(String)
     */
    public JkProjectFlatFacade setVersionFromGitTagCommitMessage(String suffixKeyword) {
        return setVersionSupplier(() -> JkGit.of(getProject().getBaseDir())
                .getVersionFromCommitMessage(suffixKeyword).getValue());
    }

    /**
     * Sets the module id, used when publishing to a binary repository.
     *
     * @param moduleId formatted as 'group:artifactId'
     */
    public JkProjectFlatFacade setModuleId(String moduleId) {
        project.setModuleId(JkModuleId.of(moduleId));
        return this;
    }

    /**
     * Excludes the test classes whose name ends with the specified suffix. By default, all the classes of the
     * test folders are run.
     *
     * @param condition the filter is added only if this parameter is <code>true</code>.
     */
    public JkProjectFlatFacade addTestExcludeSuffixIf(boolean condition, String suffix) {
        if (condition) {
            project.test.selection.addExcludePatterns(".*" + suffix);
        }
        return this;
    }

    /**
     * Includes the test classes whose name ends with the specified suffix. By default, all the classes of the
     * test folders are run; once an include filter is added, only the classes matching one of them are run.
     *
     * @param condition the filter is added only if this parameter is <code>true</code>.
     */
    public JkProjectFlatFacade addTestIncludeSuffixIf(boolean condition, String suffix) {
        project.test.selection.addIncludePatternsIf(condition, ".*" + suffix);
        return this;
    }

    /**
     * Adds the Maven Surefire default include filter, {@link JkTestSelection#MAVEN_INCLUDE_PATTERN}, if the
     * condition is <code>true</code>.
     *
     * @see #addTestIncludeSuffixIf(boolean, String)
     */
    public JkProjectFlatFacade addTestMavenIncludePattern(boolean condition) {
        project.test.selection.addIncludePatternsIf(condition,
                JkTestSelection.MAVEN_INCLUDE_PATTERN);
        return this;
    }

    /**
     * Removes all test include patterns, so that all the test classes are included, except the excluded ones.
     */
    public JkProjectFlatFacade removeAllTestIncludePatterns() {
        project.test.selection.setIncludePatterns(Collections.emptySet());
        return this;
    }

    /**
     * Sets how the test progress is displayed.
     */
    public JkProjectFlatFacade setTestProgressStyle(JkTestProcessor.JkProgressStyle style) {
        project.test.processor.engineBehavior.setProgressDisplayer(style);
        return this;
    }

    /**
     * Adds a source generator to the project.
     */
    public JkProjectFlatFacade addSourceGenerator(JkProjectSourceGenerator sourceGenerator) {
        project.compilation.addSourceGenerator(sourceGenerator);
        return this;
    }

    // ------------------------------ action methods ---------------------------------

    /**
     * Compiles the project if needed and runs the pack actions, creating the jar files. Tests are not run.
     *
     * @see JkProjectPackaging#run()
     */
    public JkProjectFlatFacade doPack() {
        project.pack.run();
        return this;
    }

    /**
     * Same as {@link #doPack()}.
     */
    public JkProjectFlatFacade doFastPack() {
        project.compilation.runIfNeeded();  // Better to launch it first explicitly for log clarity
        project.pack.actions.run();
        return this;
    }

    // ----------------------------- get methods -----------------------------------

    /**
     * Returns the project associated with this facade.
     */
    public JkProject getProject() {
        return project;
    }

    /**
     * Returns the main JAR file produced by the build.
     */
    public Path getMainJar() {
        return project.artifactLocator.getMainArtifactPath();
    }

    /**
     * Returns the directory where compiled classes are stored.
     */
    public Path getClassDir() {
        return project.compilation.layout.resolveClassDir();
    }

    /**
     * Returns the classpath used for running the built jar.
     */
    public List<Path> getRuntimeClasspath() {
        return project.pack.resolveRuntimeDependenciesAsFiles();
    }

    // -------------------------------------------------------------------

    /**
     * Gives access to the dependencies of the project, by scope.
     */
    public class JkDependencyFacade {

        /**
         * The compile dependencies.
         */
        public final JkDependencySetModifier compile;

        /**
         * The runtime dependencies.
         */
        public final JkDependencySetModifier runtime;

        /**
         * The test dependencies.
         */
        public final JkDependencySetModifier test;

        private JkDependencyFacade() {
            this.compile = project.compilation.dependencies;
            this.runtime = project.pack.runtimeDependencies;
            this.test = project.test.compilation.dependencies;
        }

    }

}
