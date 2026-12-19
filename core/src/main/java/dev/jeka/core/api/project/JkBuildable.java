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

import dev.jeka.core.api.depmanagement.JkCoordinate;
import dev.jeka.core.api.depmanagement.JkDependencySet;
import dev.jeka.core.api.depmanagement.JkModuleId;
import dev.jeka.core.api.depmanagement.JkVersion;
import dev.jeka.core.api.depmanagement.artifact.JkArtifactLocator;
import dev.jeka.core.api.depmanagement.resolution.JkDependencyResolver;
import dev.jeka.core.api.depmanagement.resolution.JkResolveResult;
import dev.jeka.core.api.function.JkConsumers;
import dev.jeka.core.api.java.JkJavaCompileSpec;
import dev.jeka.core.api.java.JkJavaProcess;
import dev.jeka.core.api.java.JkManifest;

import java.nio.file.Path;
import java.util.List;

/**
 * Common view on a {@link JkProject} and a <code>JekasrcKBean</code>, so that tools (Docker, native, Maven
 * publication...) can work on both.
 */
public interface JkBuildable {

    /**
     * The kind of object adapted as a {@link JkBuildable}.
     */
    enum Adapted {
        PROJECT, BASE
    }

    /**
     * Returns the locator of the files of the artifacts to publish.
     */
    JkArtifactLocator getArtifactLocator();

    /**
     * Returns the folder holding the compiled classes and resources.
     */
    Path getClassDir();

    /**
     * Resolves the runtime dependencies.
     */
    JkResolveResult resolveRuntimeDependencies();

    /**
     * Returns the files of the resolved runtime dependencies.
     */
    List<Path> getRuntimeDependenciesAsFiles();

    /**
     * Returns the version of the built module.
     */
    JkVersion getVersion();

    /**
     * Returns the module id (group:name) of the built module.
     */
    JkModuleId getModuleId();

    /**
     * Returns the folder where build outputs are generated.
     */
    Path getOutputDir();

    /**
     * Returns the base folder of the build.
     */
    Path getBaseDir();

    /**
     * Returns the fully qualified name of the main class.
     */
    String getMainClass();

    /**
     * Compiles the sources, unless they are already compiled and up to date.
     */
    void compileIfNeeded();

    /**
     * Returns the resolver used to resolve dependencies.
     */
    JkDependencyResolver getDependencyResolver();

    /**
     * Returns the path of the main jar.
     */
    Path getMainJarPath();

    /**
     * Returns the kind of the adapted object.
     */
    Adapted getAdapted();

    /**
     * Compiles using the specified spec.
     *
     * @return <code>true</code> if the compilation succeeded.
     */
    boolean compile(JkJavaCompileSpec compileSpec);

    /**
     * Returns the dependencies required for compilation.
     */
    JkDependencySet getCompiledDependencies();

    /**
     * Returns the dependencies needed at runtime,
     * typically the compile-time dependencies plus those used only at runtime.
     */
    JkDependencySet getRuntimesDependencies();

    /**
     * Returns the strategy for resolving dependency conflicts.
     */
    JkCoordinate.ConflictStrategy getDependencyConflictStrategy();

    /**
     * Creates a jar of the sources at the specified path.
     */
    void createSourceJar(Path targetFile);

    /**
     * Generates the javadoc and creates a jar of it at the specified path.
     */
    void createJavadocJar(Path targetFile);

    /**
     * Sets the supplier of the version of the built module.
     */
    void setVersionSupplier(java.util.function.Supplier<JkVersion> versionSupplier);

    /**
     * Returns the customizers applied to the manifest of the main jar.
     */
    JkConsumers<JkManifest> getManifestCustomizers();

    /**
     * An object that can be seen as a {@link JkBuildable}.
     */
    interface Supplier {

        /**
         * Returns this object as a {@link JkBuildable}.
         */
        JkBuildable asBuildable();
    }

    /**
     * Returns a process ready to run the main jar.
     */
    JkJavaProcess prepareRunJar();

}
