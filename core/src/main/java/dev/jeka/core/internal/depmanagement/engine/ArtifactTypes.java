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

import java.util.Map;

/**
 * Maps dependency types to file extensions and default classifiers, as the standard Maven artifact handlers do.
 */
final class ArtifactTypes {

    // type -> {extension, default classifier}
    private static final Map<String, String[]> HANDLERS = Map.ofEntries(
            Map.entry("jar", new String[] {"jar", null}),
            Map.entry("test-jar", new String[] {"jar", "tests"}),
            Map.entry("ejb", new String[] {"jar", null}),
            Map.entry("ejb-client", new String[] {"jar", "client"}),
            Map.entry("bundle", new String[] {"jar", null}),
            Map.entry("maven-plugin", new String[] {"jar", null}),
            Map.entry("java-source", new String[] {"jar", "sources"}),
            Map.entry("javadoc", new String[] {"jar", "javadoc"}),
            Map.entry("pom", new String[] {"pom", null})
    );

    private ArtifactTypes() {
    }

    /**
     * Returns {extension, classifier}. The classifier is <code>null</code> for the main artifact.
     */
    static String[] extensionAndClassifier(String type, String classifier) {
        String effectiveType = type == null || type.isBlank() ? "jar" : type;
        String[] handler = HANDLERS.get(effectiveType);
        String effectiveClassifier = classifier == null || classifier.isBlank() ? null : classifier;
        if (handler == null) {
            return new String[] {effectiveType, effectiveClassifier};
        }
        return new String[] {handler[0], effectiveClassifier != null ? effectiveClassifier : handler[1]};
    }

}
