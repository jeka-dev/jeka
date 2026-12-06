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

package dev.jeka.core.api.depmanagement;

import java.nio.file.Path;
import java.util.function.Function;


/**
 * Records a series of modifications to apply to a {@link JkDependencySet}. Each method registers an operation, and
 * {@link #get()} applies them all, in order, to an empty set.
 */
public class JkDependencySetModifier {

    private  Function<JkDependencySet, JkDependencySet> modifier = deps -> deps;

    private JkDependencySetModifier() {
    }

    /**
     * Creates a {@link JkDependencySetModifier} with no modification.
     */
    public static JkDependencySetModifier of() {
        return new JkDependencySetModifier();
    }

    /**
     * Adds a dependency on the specified coordinate.
     *
     * @param coordinate the dependency coordinate, as group:name:version
     * @param tokens     the values replacing the <code>%s</code> placeholders of the coordinate (for a variable
     *                   version, for instance)
     */
    public JkDependencySetModifier add(@JkDepSuggest String coordinate, Object... tokens) {
        modifier = modifier.andThen(deps -> deps.and(coordinate, tokens));
        return this;
    }

    /**
     * Adds a dependency on the specified coordinate, excluding the specified transitive modules.
     *
     * @param coordinate  the dependency coordinate, as group:name:version
     * @param exclusions  the moduleIds to exclude (e.g. "a.group:a.name", "another.group:another.name", ...)
     */
    public JkDependencySetModifier addWithExclusions(@JkDepSuggest String coordinate, @JkDepSuggest String... exclusions) {
        modifier = modifier.andThen(deps -> deps.and(coordinate).withLocalExclusions(exclusions));
        return this;
    }

    /**
     * Moves the dependency on the specified module to the place given by the hint. This is used to change
     * the order of the dependencies.
     */
    public JkDependencySetModifier move(@JkDepSuggest String moduleId, JkDependencySet.Hint hint) {
        modifier = modifier.andThen(deps -> deps.withMoving(moduleId, hint));
        return this;
    }

    /**
     * Adds a dependency on the specified coordinate.
     */
    public JkDependencySetModifier add(JkCoordinate coordinates) {
        modifier = modifier.andThen(deps -> deps.and(coordinates));
        return this;
    }

    /**
     * Adds a dependency on the specified file.
     */
    public JkDependencySetModifier add(Path file) {
        modifier = modifier.andThen(deps -> deps.andFiles(file));
        return this;
    }

    /**
     * Adds the specified dependency.
     */
    public JkDependencySetModifier add(JkDependency dependency) {
        modifier = modifier.andThen(deps -> deps.and(dependency));
        return this;
    }

    /**
     * Adds a dependency on the specified coordinate, with the specified transitivity.
     *
     * @param coordinate the dependency coordinate, as group:name:version
     * @param transitivity the transitivity of the dependency
     * @param tokens the values replacing the <code>%s</code> placeholders of the coordinate. Currently ignored.
     */
    public JkDependencySetModifier add(@JkDepSuggest String coordinate, JkTransitivity transitivity, Object ...tokens) {
        modifier = modifier.andThen(deps -> deps.and(coordinate, transitivity, tokens));
        return this;
    }

    /**
     * Adds a dependency on the specified coordinate, at the place given by the hint.
     *
     * @param hint       where, and whether, to insert the dependency
     * @param coordinate the dependency coordinate, as group:name:version
     */
    public JkDependencySetModifier add(JkDependencySet.Hint hint, String coordinate) {
        modifier = modifier.andThen(deps -> deps.and(hint, coordinate));
        return this;
    }

    /**
     * Merges the specified version provider into the one of the dependency set.
     */
    public JkDependencySetModifier addVersionProvider(JkVersionProvider versionProvider) {
        modifier = modifier.andThen(deps -> deps.andVersionProvider(versionProvider));
        return this;
    }

    /**
     * Removes the dependency on the specified module.
     *
     * @param moduleId the module id of the dependency to remove (e.g. a.group:a-module)
     */
    public JkDependencySetModifier remove(@JkDepSuggest String moduleId) {
        modifier = modifier.andThen(deps -> deps.minus(moduleId));
        return this;
    }

    /**
     * Replaces the dependency set with an empty one, removing all dependencies registered so far, as well as the
     * version provider and global exclusions.
     */
    public JkDependencySetModifier removeAll() {
        modifier = modifier.andThen(deps -> JkDependencySet.of());
        return this;
    }

    /**
     * Removes the dependency on the specified file.
     *
     * @param file the file of the dependency to remove
     */
    public JkDependencySetModifier remove(Path file) {
        modifier = modifier.andThen(deps -> deps.minus(file));
        return this;
    }

    /**
     * Registers a function modifying the {@link JkDependencySet}: it takes the dependency set as input and returns
     * the modified one.
     *
     * @param modifier the function used to modify the {@link JkDependencySet}
     */
    public JkDependencySetModifier modify(Function<JkDependencySet, JkDependencySet> modifier) {
        this.modifier = this.modifier.andThen(modifier);
        return this;
    }

    /**
     * Computes a {@link JkDependencySet} by applying the registered modifications, in order, to an empty set.
     */
    public JkDependencySet get() {
        return modifier.apply(JkDependencySet.of());
    }

}
