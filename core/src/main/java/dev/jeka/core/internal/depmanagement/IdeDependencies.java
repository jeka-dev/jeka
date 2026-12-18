/*
 * Copyright 2014-2024  the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package dev.jeka.core.internal.depmanagement;

import dev.jeka.core.api.depmanagement.JkCoordinate;
import dev.jeka.core.api.depmanagement.JkDependency;
import dev.jeka.core.api.depmanagement.JkDependencySet;
import dev.jeka.core.api.depmanagement.JkDependencySetMerge;
import dev.jeka.core.api.depmanagement.JkQualifiedDependency;
import dev.jeka.core.api.depmanagement.JkQualifiedDependencySet;

import java.util.LinkedList;
import java.util.List;

/**
 * Computes the dependencies of a project to declare in IDE files.
 */
public final class IdeDependencies {

    private IdeDependencies() {
        // Not meant to be instantiated
    }

    /**
     * Computes the dependencies to declare in an IDE from the compile, runtime and test dependencies of a project.
     * Each dependency is qualified with a Maven scope: <i>compile</i> if needed for both compiling and running,
     * <i>provided</i> if needed only for compiling, <i>runtime</i> if needed only for running, and <i>test</i>
     * otherwise.
     *
     * @param strategy How to select the version of a module declared with distinct versions.
     */
    public static JkQualifiedDependencySet compute(
            JkDependencySet allCompileDeps,
            JkDependencySet allRuntimeDeps,
            JkDependencySet allTestDeps,
            JkCoordinate.ConflictStrategy strategy) {
        JkDependencySetMerge prodMerge = allCompileDeps.merge(allRuntimeDeps);
        JkDependencySetMerge testMerge = prodMerge.getResult().merge(allTestDeps);
        List<JkQualifiedDependency> result = new LinkedList<>();
        List<JkDependency> dependencies = testMerge.getResult()
                .normalized(strategy)
                //.assertNoUnspecifiedVersion()
                .getEntries();
        for (JkDependency dependency : dependencies) {
            final String scope;
            if (prodMerge.getResult().getEntries().contains(dependency)) {
                if (prodMerge.getAbsentDependenciesFromRight().contains(dependency)) {
                    scope = JkQualifiedDependencySet.PROVIDED_SCOPE;
                } else if (prodMerge.getAbsentDependenciesFromLeft().contains(dependency)) {
                    scope = JkQualifiedDependencySet.RUNTIME_SCOPE;
                } else {
                    scope = JkQualifiedDependencySet.COMPILE_SCOPE;
                }
            } else {
                scope = JkQualifiedDependencySet.TEST_SCOPE;
            }
            JkDependency versionedDependency = testMerge.getResult().getVersionProvider().applyTo(dependency);
            result.add(JkQualifiedDependency.of(scope, versionedDependency));

        }
        return JkQualifiedDependencySet.of(result)
                .withGlobalExclusions(testMerge.getResult().getGlobalExclusions())
                .withVersionProvider(testMerge.getResult().getVersionProvider());
    }


    /**
     * Same as {@link #compute(JkDependencySet, JkDependencySet, JkDependencySet, JkCoordinate.ConflictStrategy)}
     * with the {@link JkCoordinate.ConflictStrategy#FAIL} strategy.
     */
    public static JkQualifiedDependencySet compute(
            JkDependencySet allCompileDeps,
            JkDependencySet allRuntimeDeps,
            JkDependencySet allTestDeps) {
        return compute(allCompileDeps, allRuntimeDeps, allTestDeps, JkCoordinate.ConflictStrategy.FAIL);
    }

}
