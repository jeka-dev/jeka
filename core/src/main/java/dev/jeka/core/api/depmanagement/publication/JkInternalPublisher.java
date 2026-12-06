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

package dev.jeka.core.api.depmanagement.publication;

import dev.jeka.core.api.depmanagement.*;
import dev.jeka.core.api.depmanagement.resolution.JkInternalDependencyResolver;
import dev.jeka.core.api.java.JkClassLoader;
import dev.jeka.core.api.utils.JkUtilsReflect;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Publishes modules to repositories, using the dependency engine selected by the property
 * {@value JkInternalDependencyResolver#ENGINE_PROPERTY}. Not part of the public API.
 */
public interface JkInternalPublisher {

    /** Name of the factory class of the Ivy publisher. */
    String FACTORY_CLASS_NAME = "dev.jeka.core.api.depmanagement.embedded.ivy.IvyInternalPublisherFactory";

    /**
     * Publishes the specified module, with an Ivy file, to the publish repositories.
     *
     * @param coordinate
     *            The module/version to publish.
     * @param publishedArtifacts
     *            The artifacts to publish.
     * @param dependencies
     *            The dependencies of the published module.
     */
    void publishIvy(JkCoordinate coordinate, List<JkIvyPublication.JkIvyPublishedArtifact> publishedArtifacts,
                    JkQualifiedDependencySet dependencies);

    /**
     * Publishes the specified module, with a POM, to the publish repositories.
     *
     * @param coordinate The module and version to publish.
     * @param artifactPublisher The artifacts to publish.
     * @param pomMetadata The project information written in the POM.
     * @param dependencySet The dependencies written in the POM.
     * @param managedDependencies The versions written in the <i>dependencyManagement</i> section of the POM.
     */
    void publishMaven(JkCoordinate coordinate,
                      JkArtifactPublisher artifactPublisher,
                      JkPomMetadata pomMetadata,
                      JkDependencySet dependencySet,
                      Map<JkModuleId, JkVersion> managedDependencies);

    /** Name of the factory class of the native publisher. */
    String NATIVE_FACTORY_CLASS_NAME = "dev.jeka.core.api.depmanagement.engine.NativeInternalPublisherFactory";

    /**
     * Returns the publisher of the dependency engine selected by the property
     * {@value JkInternalDependencyResolver#ENGINE_PROPERTY}: the native one by default, or Ivy.
     */
    static JkInternalPublisher of(JkRepoSet publishRepos, Path artifactDir) {
        if (JkInternalDependencyResolver.isNativeEngine()) {
            // The factory is in jeka-core: the context class loader may not see it when jeka-core is embedded
            Class<?> nativeFactoryClass = JkClassLoader.ofLoaderOf(JkInternalPublisher.class)
                    .load(NATIVE_FACTORY_CLASS_NAME);
            return JkUtilsReflect.invokeStaticMethod(nativeFactoryClass, "of", publishRepos, artifactDir);
        }
        return ofIvy(publishRepos, artifactDir);
    }

    /**
     * Returns the Ivy publisher, whatever the selected engine.
     */
    static JkInternalPublisher ofIvy(JkRepoSet publishRepos, Path artifactDir) {
        Class<?> factoryClass = JkClassLoader.ofCurrent().loadIfExist(FACTORY_CLASS_NAME);
        if (factoryClass != null) {
            return JkUtilsReflect.invokeStaticMethod(factoryClass, "of", publishRepos, artifactDir);
        }
        factoryClass = JkClassLoader.of(JkInternalDependencyResolver.InternalIvyClassloader.get())
                .load(FACTORY_CLASS_NAME);
        return JkUtilsReflect.invokeStaticMethod(factoryClass, "of", publishRepos, artifactDir);
    }

}
