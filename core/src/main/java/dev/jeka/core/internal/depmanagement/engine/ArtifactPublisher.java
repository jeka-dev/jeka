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

import dev.jeka.core.api.depmanagement.artifact.JkArtifactId;
import dev.jeka.core.api.depmanagement.artifact.JkArtifactLocator;
import dev.jeka.core.api.system.JkLog;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * Holds the artifacts to publish, each optionally associated with a function creating its file when missing.
 */
public final class ArtifactPublisher {

    private final Map<JkArtifactId, Consumer<Path>> consumers = new LinkedHashMap<>();

    /**
     * Locates the artifact files.
     */
    public final JkArtifactLocator artifactLocator;

    private ArtifactPublisher(JkArtifactLocator artifactLocator) {
        this.artifactLocator = artifactLocator;
    }

    /**
     * Creates a {@link ArtifactPublisher} with no artifact, locating artifact files with the specified locator.
     */
    public static ArtifactPublisher of(JkArtifactLocator artifactLocator) {
        return new ArtifactPublisher(artifactLocator);
    }

    /**
     * Returns the ids of the artifacts to publish, in the order they were added.
     */
    public List<JkArtifactId> getArtifactIds() {
        return new LinkedList<>(consumers.keySet());
    }

    /**
     * Returns a description of the artifacts to publish: one path per line, mentioning whether JeKa can create
     * the file.
     */
    public String info() {
        StringBuilder sb = new StringBuilder();
        getArtifactIds().forEach(artifactId -> {
            boolean producerProvided = consumers.get(artifactId) != null;
            String producerHint = producerProvided ? " (Producer provided)" : "";
            sb.append(artifactLocator.getArtifactPath(artifactId) +  producerHint + "\n");
        });
        return sb.toString();
    }

    public ArtifactPublisher putArtifact(JkArtifactId artifactId, Consumer<Path> artifactFileMaker) {
        consumers.put(artifactId, artifactFileMaker);
        return this;
    }

    public ArtifactPublisher removeArtifact(JkArtifactId artifactId) {
        consumers.remove(artifactId);
        return this;
    }

    public void makeMissingArtifacts() {
        for (final JkArtifactId artifactId : getArtifactIds()) {
            Path path = artifactLocator.getArtifactPath(artifactId);
            if (Files.exists(path)) {
                continue;
            }
            Consumer<Path> consumer = consumers.get(artifactId);
            if (consumer == null) {
                throw new IllegalArgumentException(String.format("Artifact %s not found at %s. Create it before "
                        + "publishing, as with 'jeka project: pack maven: publish'. JeKa can only create %s.",
                        artifactId, path, consumers.entrySet().stream()
                                .filter(entry -> entry.getValue() != null)
                                .map(entry -> entry.getKey().toString())
                                .collect(Collectors.joining(", "))));
            }
            JkLog.startTask("generate-artifact (missing %s)", path.getFileName());
            consumer.accept(path);
            JkLog.endTask();
        }
    }

    @Override
    public String toString() {
        return "ArtifactPublisher{" +
                "artifactLocator:" + artifactLocator +
                '}';
    }
}
