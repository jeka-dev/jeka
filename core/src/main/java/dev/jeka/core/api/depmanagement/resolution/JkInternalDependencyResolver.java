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

import dev.jeka.core.api.depmanagement.*;
import dev.jeka.core.api.java.JkClassLoader;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.system.JkProperties;
import dev.jeka.core.api.utils.JkUtilsReflect;

import java.io.File;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Resolves dependencies and fetches artifacts, with the JeKa dependency engine. Not part of the public API.
 */
public interface JkInternalDependencyResolver {

    /**
     * Resolves the specified dependencies. Dependencies on a same module must declare the same version.
     *
     * @param coordinate The coordinate of the module whose dependencies are resolved. Only used for caching
     *                   purpose. Can be <code>null</code>.
     * @param parameters The resolution parameters. Can be <code>null</code>.
     */
    default JkResolveResult resolve(JkCoordinate coordinate,
                                    JkDependencySet deps,
                                    JkResolutionParameters parameters) {

        List<JkDependency> depList = deps.normalised(JkCoordinate.ConflictStrategy.FAIL)
                .getVersionedDependencies();
        return resolve(coordinate, JkQualifiedDependencySet.ofDependencies(depList)
                        .withGlobalExclusions(deps.getGlobalExclusions()), parameters);
    }

    /**
     * Resolves the specified qualified dependencies.
     *
     * @param coordinate The coordinate of the module whose dependencies are resolved. Only used for caching
     *                   purpose. Can be <code>null</code>.
     * @param parameters The resolution parameters. Can be <code>null</code>.
     */
    JkResolveResult resolve(JkCoordinate coordinate, JkQualifiedDependencySet deps, JkResolutionParameters parameters);

    /**
     * Returns the file of the artifact having the specified coordinate, downloading it if needed, or
     * <code>null</code> if it cannot be resolved.
     */
    File get(JkCoordinate coordinate);

    /**
     * Returns the groups available in the repositories.
     */
    List<String> searchGroups();

    /**
     * Returns the names of the modules of the specified group.
     */
    List<String> searchModules(String groupId);

    /**
     * Returns the versions of the specified module.
     */
    List<String> searchVersions(JkModuleId jkModuleId);

    /**
     * Returns the coordinates matching the specified criteria.
     */
    List<String> search(String groupCriteria, String moduleNameCriteria, String versionCriteria);

    /**
     * Name of the property that used to select the dependency engine. The Ivy engine is removed: a value other than
     * <code>native</code> only leads to a warning.
     */
    String ENGINE_PROPERTY = "jeka.dep.engine";

    /**
     * Name of the property enabling the offline mode.
     *
     * @see #isOffline()
     */
    String OFFLINE_PROPERTY = "jeka.dep.offline";

    /**
     * Returns <code>true</code> if the property {@value #OFFLINE_PROPERTY} is <code>true</code>: dependencies are
     * then resolved from the cache only, without contacting remote repositories.
     */
    static boolean isOffline() {
        String offline = JkProperties.ofStandardProperties().get(OFFLINE_PROPERTY);
        if (offline == null || offline.isBlank() || "false".equalsIgnoreCase(offline.trim())) {
            return false;
        }
        if ("true".equalsIgnoreCase(offline.trim())) {
            return true;
        }
        throw new IllegalArgumentException("Invalid value '" + offline + "' for property " + OFFLINE_PROPERTY
                + ". Expected 'true' or 'false'.");
    }

    /**
     * How often snapshots and the version lists of dynamic versions are checked against remote repositories:
     * <code>always</code>, <code>daily</code> (default), <code>never</code> or <code>interval:N</code> (minutes).
     *
     */
    String UPDATE_POLICY_PROPERTY = "jeka.dep.updatePolicy";

    /**
     * Returns a resolver on the specified repositories.
     */
    static JkInternalDependencyResolver of(JkRepoSet repos) {
        RemovedEngineWarning.warnIfIvySelected();

        // The factory is in jeka-core: the context class loader may not see it when jeka-core is embedded
        Class<?> nativeFactoryClass = JkClassLoader.ofLoaderOf(JkInternalDependencyResolver.class)
                .load("dev.jeka.core.api.depmanagement.engine.NativeInternalDepResolverFactory");
        return JkUtilsReflect.invokeStaticMethod(nativeFactoryClass, "of", repos);
    }

    // Warns once per JVM when the property selects another engine than the native one, now the only one
    final class RemovedEngineWarning {

        private static final AtomicBoolean WARNED = new AtomicBoolean();

        private RemovedEngineWarning() {
        }

        static void warnIfIvySelected() {
            String engine = JkProperties.ofStandardProperties().get(ENGINE_PROPERTY);
            if (engine != null && !engine.isBlank() && !"native".equalsIgnoreCase(engine.trim())
                    && WARNED.compareAndSet(false, true)) {
                JkLog.warn("The Ivy dependency engine has been removed: property %s=%s is ignored.",
                        ENGINE_PROPERTY, engine.trim());
            }
        }
    }

}
