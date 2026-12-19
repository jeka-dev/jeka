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
import java.util.function.UnaryOperator;

/**
 * A dependency, as declared in a POM. Fields may be <code>null</code> when not declared.
 */
record PomDependency(String groupId, String artifactId, String version, String type, String classifier,
                     String scope, String optional, List<Exclusion> exclusions) {

    /**
     * An exclusion. Both fields accept the '*' wildcard.
     */
    record Exclusion(String groupId, String artifactId) {

        boolean matches(String candidateGroupId, String candidateArtifactId) {
            return ("*".equals(groupId) || groupId.equals(candidateGroupId))
                    && ("*".equals(artifactId) || artifactId.equals(candidateArtifactId));
        }
    }

    String effectiveType() {
        return type == null ? "jar" : type;
    }

    String effectiveScope() {
        return scope == null ? "compile" : scope;
    }

    boolean isOptional() {
        return "true".equals(optional);
    }

    /**
     * Key identifying a dependency in a POM, as Maven does: groupId, artifactId, type and classifier.
     */
    String managementKey() {
        return groupId + ":" + artifactId + ":" + effectiveType() + ":" + (classifier == null ? "" : classifier);
    }

    PomDependency interpolate(UnaryOperator<String> interpolator) {
        List<Exclusion> interpolatedExclusions = exclusions.stream()
                .map(exclusion -> new Exclusion(interpolator.apply(exclusion.groupId),
                        interpolator.apply(exclusion.artifactId)))
                .toList();
        return new PomDependency(interpolator.apply(groupId), interpolator.apply(artifactId),
                interpolator.apply(version), interpolator.apply(type), interpolator.apply(classifier),
                interpolator.apply(scope), interpolator.apply(optional), interpolatedExclusions);
    }

    /**
     * Fills the fields not declared in this dependency with the ones of the managed dependency, as Maven does.
     * As in Maven, managed exclusions apply only if the dependency declares no exclusion.
     */
    PomDependency withManagement(PomDependency managed) {
        return new PomDependency(groupId, artifactId,
                version != null ? version : managed.version,
                type, classifier,
                scope != null ? scope : managed.scope,
                optional != null ? optional : managed.optional,
                exclusions.isEmpty() ? managed.exclusions : exclusions);
    }

    PomDependency withVersion(String newVersion) {
        return new PomDependency(groupId, artifactId, newVersion, type, classifier, scope, optional, exclusions);
    }

    @Override
    public String toString() {
        return groupId + ":" + artifactId + ":" + version + (classifier == null ? "" : ":" + classifier)
                + (type == null ? "" : "@" + type) + (scope == null ? "" : " (" + scope + ")");
    }

}
