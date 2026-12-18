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

package dev.jeka.core.internal.depmanagement.engine;

import dev.jeka.core.api.depmanagement.publication.JkPomMetadata;
import dev.jeka.core.api.depmanagement.*;
import dev.jeka.core.api.java.JkClassLoader;
import dev.jeka.core.internal.utils.ReflectUtils;

import java.nio.file.Path;
import java.util.Map;

/**
 * Publishes modules to Maven repositories. Not part of the public API.
 */
public interface Publisher {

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
                      ArtifactPublisher artifactPublisher,
                      JkPomMetadata pomMetadata,
                      JkDependencySet dependencySet,
                      Map<JkModuleId, JkVersion> managedDependencies);

    /** Name of the factory class of the native publisher. */
    String NATIVE_FACTORY_CLASS_NAME = "dev.jeka.core.internal.depmanagement.engine.NativeInternalPublisherFactory";

    /**
     * Returns the publisher.
     */
    static Publisher of(JkRepoSet publishRepos, Path artifactDir) {

        // The factory is in jeka-core: the context class loader may not see it when jeka-core is embedded
        Class<?> nativeFactoryClass = JkClassLoader.ofLoaderOf(Publisher.class)
                .load(NATIVE_FACTORY_CLASS_NAME);
        return ReflectUtils.invokeStaticMethod(nativeFactoryClass, "of", publishRepos, artifactDir);
    }

}
