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

package dev.jeka.core.api.depmanagement.resolution;

import dev.jeka.core.api.utils.JkUtilsAssert;

import java.util.Collections;
import java.util.LinkedList;
import java.util.List;
import java.util.function.UnaryOperator;

/**
 * Parameters controlling dependency resolution: how version conflicts are resolved, whether dynamic versions are
 * refreshed, whether resolution errors make the resolution fail, and how resolution results are customized.
 * Instances are mutable: use {@link #copy()} to get an independent copy.
 */
public final class JkResolutionParameters  {

    /**
     * Strategy for resolving version conflicts.
     */
    public enum JkConflictResolver {

        /**
         * Default conflict resolver: it takes the greatest version, unless
         * a version is explicitly declared in a direct dependency.
         */
        DEFAULT,

        /**
         * Fails the resolution if there is a version conflict in the resolved tree. The user has to
         * exclude unwanted versions explicitly.
         */
        STRICT,

        /**
         * Selects the latest version compatible with version constraints. It acts as 'strict' if
         * no version is expressed using constraints.
         */
        LATEST_COMPATIBLE;
    }

    private boolean refreshed = true;

    private JkConflictResolver conflictResolver = JkConflictResolver.DEFAULT;

    private boolean failOnDependencyResolutionError = true;

    private final List<UnaryOperator<JkResolveResult>> resolveResultCustomizers = new LinkedList<>();

    private boolean customizedFilesCacheable;

    private List<String> kotlinPlatforms = List.of(KOTLIN_PLATFORM_JVM);

    private List<String> preferredPackagings = List.of();

    /**
     * Kotlin platform of the JVM artifacts.
     */
    public static final String KOTLIN_PLATFORM_JVM = "jvm";

    /**
     * Kotlin platform of the Android artifacts.
     */
    public static final String KOTLIN_PLATFORM_ANDROID = "androidJvm";

    private JkResolutionParameters() {

    }

    /**
     * Creates parameters with default values: default conflict resolver, refreshed dynamic versions, and failure on
     * resolution errors.
     */
    public static JkResolutionParameters of() {
        return new JkResolutionParameters();
    }

    /**
     * Returns the conflict resolver to use.
     */
    public JkConflictResolver getConflictResolver() {
        return conflictResolver;
    }

    /**
     * Sets the {@link JkConflictResolver} to use.
     */
    public JkResolutionParameters  setConflictResolver(JkConflictResolver conflictResolver) {
        JkUtilsAssert.argument(conflictResolver != null, "conflictResolver can not be null.");
        this.conflictResolver = conflictResolver;
        return this;
    }

    /**
     * Returns the Kotlin platforms whose artifacts are resolved for a Kotlin Multiplatform module, in order of
     * preference. <code>[jvm]</code> by default.
     *
     * @see #setKotlinPlatforms(String...)
     */
    public List<String> getKotlinPlatforms() {
        return kotlinPlatforms;
    }

    /**
     * Sets the Kotlin platforms whose artifacts are resolved for a Kotlin Multiplatform module, in order of
     * preference, as {@link #KOTLIN_PLATFORM_ANDROID} then {@link #KOTLIN_PLATFORM_JVM} for an Android project.
     * <p>
     * The root module of a Kotlin Multiplatform library may hold no code, and point to the module of each
     * platform only in its Gradle module metadata, as <code>androidx.annotation:annotation</code> points to
     * <code>annotation-jvm</code>: the module of the first available platform then replaces the root one, as in
     * Gradle. Neither the artifact of the root module nor the dependencies of its POM, listed for the other
     * platforms, are resolved.
     */
    public JkResolutionParameters setKotlinPlatforms(String... platforms) {
        JkUtilsAssert.argument(platforms.length > 0, "At least one Kotlin platform must be given.");
        this.kotlinPlatforms = List.of(platforms);
        return this;
    }

    /**
     * Returns the packagings whose artifact is resolved in place of the jar, for a module declared without type.
     * Empty by default.
     *
     * @see #setPreferredPackagings(String...)
     */
    public List<String> getPreferredPackagings() {
        return preferredPackagings;
    }

    /**
     * Sets the packagings whose artifact is resolved in place of the jar, for a module declared without type, as
     * <code>aar</code> for an Android project, as Gradle does.
     * <p>
     * By default, as Maven does, a module declared without type resolves to its jar, and to the artifact of its
     * packaging only when it has no jar. Some Android libraries, as <code>com.github.bumptech.glide:glide</code>,
     * publish both: a jar of their classes, and the aar holding their resources too.
     */
    public JkResolutionParameters setPreferredPackagings(String... packagings) {
        this.preferredPackagings = List.of(packagings);
        return this;
    }

    /**
     * Returns <code>true</code> if dynamic versions must be resolved again during the resolution, rather than
     * reused from the cache. <code>true</code> by default.
     */
    public boolean isRefreshed() {
        return refreshed;
    }


    /**
     * Returns the customizers applied, in order, to resolution results.
     */
    public List<UnaryOperator<JkResolveResult>> getResolveResultCustomizers() {
        return Collections.unmodifiableList(resolveResultCustomizers);
    }

    /**
     * Sets whether dynamic versions must be resolved again rather than reused from the cache.
     *
     * @see JkResolutionParameters#isRefreshed()
     */
    public JkResolutionParameters  setRefreshed(boolean refreshed) {
        this.refreshed = refreshed;
        return this;
    }


    /**
     * Returns <code>true</code> if a resolution error makes the resolution fail.
     *
     * @see #setFailOnDependencyResolutionError(boolean)
     */
    public boolean isFailOnDependencyResolutionError() {
        return failOnDependencyResolutionError;
    }

    /**
     * If <code>true</code>, the resolution throws an exception whenever a dependency resolution error occurs.
     * Otherwise, it just logs a warning message. <code>true</code> by default.
     */
    public JkResolutionParameters  setFailOnDependencyResolutionError(boolean failOnDependencyResolutionError) {
        this.failOnDependencyResolutionError = failOnDependencyResolutionError;
        return this;
    }

    /**
     * Adds a customizer for resolving results. The provided customizer allows
     * for altering or transforming the resolution results generated by this
     * dependency resolver. Customizers are applied in the order they are added.
     *
     * @param resolveResultCustomizer a unary operator that takes a {@link JkResolveResult},
     *                                performs a customization, and returns the modified result
     */
    public void addResolveResultCustomizer(UnaryOperator<JkResolveResult> resolveResultCustomizer) {
        this.resolveResultCustomizers.add(resolveResultCustomizer);
    }

    /**
     * Returns <code>true</code> if the files of a result changed by the customizers can be cached on the file
     * system.
     *
     * @see #setCustomizedFilesCacheable(boolean)
     */
    public boolean isCustomizedFilesCacheable() {
        return customizedFilesCacheable;
    }

    /**
     * Declares that the customizers give the same files for the same resolved dependencies, and that a file they
     * return is removed when it becomes outdated. Then {@link JkDependencyResolver#resolveFiles} can cache the files
     * customized on the file system (see {@link JkDependencyResolver#setUseFileSystemCache(boolean)}): it reads
     * them from the cache when all of them exist, without resolving nor customizing again. Otherwise, files are
     * not cached when there is a customizer. <code>false</code> by default.
     */
    public JkResolutionParameters setCustomizedFilesCacheable(boolean customizedFilesCacheable) {
        this.customizedFilesCacheable = customizedFilesCacheable;
        return this;
    }

    /**
     * Returns an independent copy of these parameters.
     */
    public JkResolutionParameters copy() {
        JkResolutionParameters parameters = JkResolutionParameters.of()
                .setFailOnDependencyResolutionError(this.failOnDependencyResolutionError)
                .setConflictResolver(this.conflictResolver)
                .setRefreshed(refreshed);
        parameters.kotlinPlatforms = this.kotlinPlatforms;
        parameters.preferredPackagings = this.preferredPackagings;
        parameters.resolveResultCustomizers.addAll(this.resolveResultCustomizers);
        parameters.customizedFilesCacheable = this.customizedFilesCacheable;
        return parameters;

    }
}
