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

/**
 * A file stored in a Maven repository, identified as in the Maven repository layout.
 *
 * @param classifier <code>null</code> or empty for the main artifact.
 */
record ArtifactRef(String groupId, String artifactId, String version, String classifier, String extension) {

    static ArtifactRef pom(String groupId, String artifactId, String version) {
        return new ArtifactRef(groupId, artifactId, version, null, "pom");
    }

    boolean isSnapshot() {
        return version.endsWith("-SNAPSHOT");
    }

    String fileName(String fileVersion) {
        String classifierPart = classifier == null || classifier.isEmpty() ? "" : "-" + classifier;
        return artifactId + "-" + fileVersion + classifierPart + "." + extension;
    }

    String fileName() {
        return fileName(version);
    }

    String versionDirPath() {
        return moduleDirPath() + "/" + version;
    }

    String moduleDirPath() {
        return groupId.replace('.', '/') + "/" + artifactId;
    }

    /**
     * Path relative to the repository root, using the Maven repository layout.
     */
    String path() {
        return versionDirPath() + "/" + fileName();
    }

    @Override
    public String toString() {
        String classifierPart = classifier == null || classifier.isEmpty() ? "" : ":" + classifier;
        return groupId + ":" + artifactId + ":" + version + classifierPart + "@" + extension;
    }

}
