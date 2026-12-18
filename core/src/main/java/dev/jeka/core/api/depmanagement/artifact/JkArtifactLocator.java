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

package dev.jeka.core.api.depmanagement.artifact;

import dev.jeka.core.internal.utils.AssertUtils;

import java.nio.file.Path;
import java.util.function.Supplier;

/**
 * Locates the artifact files produced by a project, from an output directory and a base file name.
 */
public class JkArtifactLocator {

    /**
     * Null-object instance, locating no artifact.
     */
    public static final JkArtifactLocator VOID = JkArtifactLocator.of((Supplier<Path>) null, null);

    private final Supplier<Path> outputDirSupplier;

    private final Supplier<String> baseNameSupplier;

    private final Supplier<String> mainArtifactExtSupplier;

    private JkArtifactLocator(Supplier<Path> outputDirSupplier, Supplier<String> baseNameSupplier,
                              Supplier<String> mainArtifactExtSupplier) {
        this.outputDirSupplier = outputDirSupplier;
        this.baseNameSupplier = baseNameSupplier;
        this.mainArtifactExtSupplier = mainArtifactExtSupplier;
    }

    /**
     * Creates a {@link JkArtifactLocator} from the specified output directory and base name suppliers.
     *
     * @param outputDirSupplier A supplier that provides the output directory path.
     * @param baseNameSupplier  A supplier that provides the base name.
     */
    public static JkArtifactLocator of(Supplier<Path> outputDirSupplier,
                                        Supplier<String> baseNameSupplier) {
        return new JkArtifactLocator(outputDirSupplier, baseNameSupplier, () -> "jar");
    }

    /**
     * Same as {@link #of(Supplier, Supplier)}, with the extension of the main artifact, as <i>aar</i> for an
     * Android library. The default is <i>jar</i>.
     *
     * @param mainArtifactExtSupplier A supplier that provides the extension of the main artifact.
     */
    public static JkArtifactLocator of(Supplier<Path> outputDirSupplier,
                                       Supplier<String> baseNameSupplier,
                                       Supplier<String> mainArtifactExtSupplier) {
        return new JkArtifactLocator(outputDirSupplier, baseNameSupplier, mainArtifactExtSupplier);
    }

    /**
     * Creates a {@link JkArtifactLocator} with the specified output directory and artifact base name.
     *
     * @param outputDir The output directory path.
     * @param artifactBaseName The base name of the artifact.
     */
    public static JkArtifactLocator of(Path outputDir, String artifactBaseName) {
        return of(() -> outputDir, () -> artifactBaseName);
    }

    /**
     * Returns the path where the specified artifact is supposed to be produced. This method only returns the path:
     * it does not generate the file.
     *
     * @throws IllegalStateException if this locator is {@link #VOID}.
     */
    public Path getArtifactPath(JkArtifactId artifactId) {
        AssertUtils.state(outputDirSupplier != null,
                "Cannot find artifact %s cause the artifact locator has not been configured to locate extra artifacts.",
                artifactId);
        return outputDirSupplier.get().resolve(artifactId.toFileName(baseNameSupplier.get()));
    }

    /**
     * Same as {@link #getArtifactPath(JkArtifactId)} but taking the classifier and extension of the artifact.
     */
    public Path getArtifactPath(String qualifier, String extension) {
        return getArtifactPath(JkArtifactId.of(qualifier, extension));
    }

    /**
     * Returns the id of the main artifact: no classifier and the extension given by {@link #getMainArtifactExt()}.
     */
    public JkArtifactId getMainArtifactId() {
        return JkArtifactId.of(JkArtifactId.MAIN_ARTIFACT_CLASSIFIER, getMainArtifactExt());
    }

    /**
     * Returns the extension of the main artifact: <i>jar</i>, unless specified otherwise at creation.
     */
    public String getMainArtifactExt() {
        return mainArtifactExtSupplier.get();
    }

    /**
     * Returns the main artifact path.
     */
    public Path getMainArtifactPath() {
        return getArtifactPath(getMainArtifactId());
    }

    @Override
    public String toString() {
        if (outputDirSupplier == null) {
            return "Void artifact locator";
        }
        return "mainArtifactPath=" + getMainArtifactPath();
    }
}
