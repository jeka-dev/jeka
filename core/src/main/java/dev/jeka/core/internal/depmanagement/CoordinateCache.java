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
import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.internal.utils.StringUtils;

import java.nio.file.Path;

/**
 * Locates the artifacts of coordinates in the cache of the dependency engine.
 */
public final class CoordinateCache {

    private CoordinateCache() {
        // Not meant to be instantiated
    }

    /**
     * Returns the location of the artifact of the specified coordinate in the cache of the dependency engine, which follows the Maven
     * repository layout: <i>[repository cache]/group/as/path/name/version/name-version[-classifier].type</i>
     * (see {@link JkLocator#getJekaRepositoryCacheDir()}).
     */
    public static Path path(JkCoordinate coordinate) {
        return JkLocator.getJekaRepositoryCacheDir()
                .resolve(coordinate.getModuleId().getGroup().replace('.', '/'))
                .resolve(coordinate.getModuleId().getName())
                .resolve(coordinate.getVersion().getValue())
                .resolve(fileName(coordinate));
    }

    /**
     * Returns the file name of the artifact of the specified coordinate in the cache of the dependency engine, as
     * <i>name-version[-classifier].type</i>.
     */
    public static String fileName(JkCoordinate coordinate) {
        String moduleName = coordinate.getModuleId().getName();
        JkCoordinate.JkArtifactSpecification spec = coordinate.getArtifactSpecification();
        JkCoordinate.JkArtifactSpecification artSpec = spec.equals(JkCoordinate.JkArtifactSpecification.MAIN)
                ? JkCoordinate.JkArtifactSpecification.of("", "jar")
                : spec;
        String type = StringUtils.isBlank(artSpec.getType()) ? "jar" : artSpec.getType();
        String classifierElement = StringUtils.isBlank(artSpec.getClassifier()) ? "" : "-" + artSpec.getClassifier();
        return moduleName + "-" + coordinate.getVersion() + classifierElement + "." + type;
    }

}
