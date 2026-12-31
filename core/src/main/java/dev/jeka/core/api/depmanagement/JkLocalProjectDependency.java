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

package dev.jeka.core.api.depmanagement;

import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedList;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;
import java.util.stream.Collectors;


/**
 * A dependency on a jar produced locally by another project, along with the dependencies it exports to its
 * consumers. The jar is built on demand by a runnable.
 */
public class JkLocalProjectDependency extends JkComputedDependency
        implements JkTransitivityDependency {

    // exported dependencies
    private final JkDependencySet exportedDependencies;

    private final JkTransitivity transitivity;

    // coordinate under which the artifact is published, to be referenced by published dependers
    private final Supplier<JkCoordinate> coordinateSupplier;

    private final Runnable updater;

    /**
     * Constructs a {@link JkLocalProjectDependency} from an artifact producer and the artifact file id
     * one is interested on.
     */
    private JkLocalProjectDependency(Runnable producer, Path file, Path ideProjectDir,
                                     JkDependencySet exportedDependencies,
                                     JkTransitivity transitivity,
                                     Supplier<JkCoordinate> coordinateSupplier,
                                     Runnable updater) {
        super(producer, ideProjectDir, Collections.singleton(file));
        List<JkDependency> relocatedDependencies = exportedDependencies.getEntries().stream()
                //.map(dep -> dep.withIdeProjectDir(ideProjectDir))
                .collect(Collectors.toList());
        this.exportedDependencies = JkDependencySet.of(relocatedDependencies)
                .withGlobalExclusions(new LinkedList<>(exportedDependencies.getGlobalExclusions()))
                .withVersionProvider(exportedDependencies.getVersionProvider());
        this.transitivity = transitivity;
        this.coordinateSupplier = coordinateSupplier;
        this.updater = updater;
    }

    /**
     * Creates a {@link JkLocalProjectDependency} from the runnable producing the jar and the jar file.
     * @param producer The runnable producing the jar file.
     * @param file The jar file.
     * @param basedir The base directory of the project producing the jar file. Optional (IDE support).
     * @param dependencies The dependencies consumed by the depender. These are not
     *                     the dependencies needed to compile the jar, but the ones that would be
     *                     published.
     */
    public static JkLocalProjectDependency of(Runnable producer, Path file, Path basedir,
                                              JkDependencySet dependencies) {
        return new JkLocalProjectDependency(producer, file, basedir, dependencies, null, null, null);
    }

    /**
     * Returns the dependencies consumed by the depender. These are not
     * the dependencies needed to compile the jar, but the ones that would be published.
     * They are filtered according to the transitivity of this dependency: all with <code>null</code> or
     * RUNTIME, only those declared with COMPILE transitivity with COMPILE, none with NONE.
     */
    public JkDependencySet getExportedDependencies() {
        if (this.transitivity == null || this.transitivity == JkTransitivity.RUNTIME) {
            return exportedDependencies;
        }
        if (transitivity == JkTransitivity.COMPILE) {
            List<JkDependency> filteredDependencies = exportedDependencies.getEntries().stream()
                    .filter(JkTransitivityDependency.class::isInstance)
                    .map(JkTransitivityDependency.class::cast)
                    .filter(dep -> JkTransitivity.COMPILE.equals(dep.getTransitivity()))
                    .collect(Collectors.toList());
            return JkDependencySet.of(filteredDependencies)
                    .withVersionProvider(exportedDependencies.getVersionProvider())
                    .withGlobalExclusions(new LinkedList<>(exportedDependencies.getGlobalExclusions()));
        }
        return JkDependencySet.of();
    }

    /**
     * Returns the transitivity of this dependency, or <code>null</code> if not specified.
     */
    public JkTransitivity getTransitivity() {
        return transitivity;
    }

    @Override
    public JkLocalProjectDependency withIdeProjectDir(Path path) {
        return new JkLocalProjectDependency(runnable, files.iterator().next(), path, exportedDependencies,
                transitivity, coordinateSupplier, updater);
    }

    /**
     * Returns a copy of this dependency with the specified transitivity.
     */
    public JkLocalProjectDependency withTransitivity(JkTransitivity transitivity) {
        return new JkLocalProjectDependency(runnable, files.iterator().next(), getIdeProjectDir(),
                exportedDependencies, transitivity, coordinateSupplier, updater);
    }

    /**
     * Returns a copy of this dependency without exported dependencies.
     */
    public JkLocalProjectDependency withoutExportedDependencies() {
        return new JkLocalProjectDependency(runnable, files.iterator().next(), getIdeProjectDir(),
                JkDependencySet.of(), transitivity, coordinateSupplier, updater);
    }

    /**
     * Returns a copy of this dependency, referenced by the specified coordinate in the published
     * dependencies (as POM) of the projects depending on it.
     * @param coordinateSupplier Supplies the published coordinate of the artifact, or <code>null</code>
     *                           if it is not published. Evaluated at publication time.
     */
    public JkLocalProjectDependency withCoordinate(Supplier<JkCoordinate> coordinateSupplier) {
        return new JkLocalProjectDependency(runnable, files.iterator().next(), getIdeProjectDir(),
                exportedDependencies, transitivity, coordinateSupplier, updater);
    }

    /**
     * Returns the coordinate under which the artifact of this dependency is published, or <code>null</code>
     * if unknown.
     */
    public JkCoordinate getCoordinate() {
        return coordinateSupplier == null ? null : coordinateSupplier.get();
    }

    /**
     * Returns a copy of this dependency, whose files are brought up to date by the specified runnable.
     * @see #update()
     */
    public JkLocalProjectDependency withUpdater(Runnable updater) {
        return new JkLocalProjectDependency(runnable, files.iterator().next(), getIdeProjectDir(),
                exportedDependencies, transitivity, coordinateSupplier, updater);
    }

    /**
     * Brings the files of this dependency up to date with the sources of the project producing them, as
     * {@link #getFiles()} produces them only when they are missing. To call before compiling or running with them. Does
     * nothing if this dependency has no updater.
     */
    public void update() {
        if (updater != null) {
            updater.run();
        }
    }

    @Override
    public String toString() {
        return "Project : " + this.getIdeProjectDir();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        if (!super.equals(o)) return false;

        JkLocalProjectDependency that = (JkLocalProjectDependency) o;

        if (!Objects.equals(this.getIdeProjectDir(), that.getIdeProjectDir())) return false;
        if (!exportedDependencies.equals(that.exportedDependencies)) return false;
        return Objects.equals(transitivity, that.transitivity);
    }

    @Override
    public int hashCode() {
        int result = super.hashCode();
        result = 31 * result + exportedDependencies.hashCode();
        result = 31 * result + (transitivity != null ? transitivity.hashCode() : 0);
        result = 31 * result + Objects.hashCode(getIdeProjectDir());
        return result;
    }
}
