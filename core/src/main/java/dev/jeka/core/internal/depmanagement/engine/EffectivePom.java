/*
 * Copyright 2014-2026  the original author or authors.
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

import java.util.List;

/**
 * The part of an effective POM (parents merged, profiles activated, properties interpolated, BOMs imported and
 * dependency management applied) that matters for dependency resolution.
 *
 * @param relocation <code>null</code> if the POM declares no relocation.
 * @param gradleMetadata <code>true</code> if the module is also published with a Gradle module metadata file.
 */
record EffectivePom(String groupId, String artifactId, String version, String packaging,
                    List<PomDependency> dependencies, List<PomDependency> managedDependencies,
                    ArtifactRef relocation, boolean gradleMetadata) {

}
