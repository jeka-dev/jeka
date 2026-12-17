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

package dev.jeka.plugins.gradle;

import dev.jeka.core.internal.utils.AssertUtils;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A Gradle project, with methods to run common Gradle tasks on it and to locate its outputs.
 */
public class JkGradleProject {

    /** The base directory of the project, holding the <code>build.gradle</code> or <code>build.gradle.kts</code> file. */
    public final Path baseDir;

    private JkGradleProject(Path baseDir) {
        AssertUtils.state(
                Files.exists(baseDir.resolve("build.gradle")) || Files.exists(baseDir.resolve("build.gradle.kts")),
                "No build.gradle or build.gradle.kts file found at %s. Can't process.", baseDir);
        this.baseDir = baseDir;
    }

    /**
     * Creates a {@link JkGradleProject} for the specified base directory.
     *
     * @throws IllegalStateException if the directory contains no <code>build.gradle</code> nor
     *                               <code>build.gradle.kts</code> file.
     */
    public static JkGradleProject of(Path baseDir) {
        return new JkGradleProject(baseDir);
    }

    /**
     * Returns a new JkGradle instance to perform a <i>build</i>.
     */
    public JkGradle build() {
        return gradle().addParams("build");
    }

    /**
     * Returns a new JkGradle instance to perform a <i>clean build</i>.
     */
    public JkGradle cleanBuild() {
        return gradle().addParams("clean", "build");
    }

    /**
     * Returns a new JkGradle instance to perform a <i>publishToMavenLocal</i>.
     * This is the Gradle equivalent of Maven's <i>install</i> goal.
     */
    public JkGradle publishToMavenLocal() {
        return gradle().addParams("publishToMavenLocal");
    }

    /**
     * Returns a new instance of {@link JkGradle} to perform Gradle commands on this project.
     */
    public JkGradle gradle() {
        return JkGradle.of(baseDir);
    }

    /**
     * Returns the directory where Gradle puts the produced artifacts (jars, wars, ...): <code>build/libs</code>.
     */
    public Path getBuildLibsDir() {
        return baseDir.resolve("build").resolve("libs");
    }

    /**
     * Returns the Gradle build output directory: <code>build</code>.
     */
    public Path getBuildDir() {
        return baseDir.resolve("build");
    }

    /**
     * Returns the directory where GraalVM Native Build Tools puts the native executable:
     * <code>build/native/nativeCompile</code>.
     */
    public Path getNativeCompileDir() {
        return baseDir.resolve("build").resolve("native").resolve("nativeCompile");
    }

}
