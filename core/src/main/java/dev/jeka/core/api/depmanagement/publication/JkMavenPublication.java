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

import dev.jeka.core.internal.depmanagement.engine.ArtifactPublisher;
import dev.jeka.core.internal.depmanagement.engine.Publisher;
import dev.jeka.core.api.crypto.JkFileSigner;
import dev.jeka.core.api.depmanagement.*;
import dev.jeka.core.api.depmanagement.artifact.JkArtifactId;
import dev.jeka.core.api.depmanagement.artifact.JkArtifactLocator;
import dev.jeka.core.api.function.JkRunnables;
import dev.jeka.core.api.project.JkBuildable;
import dev.jeka.core.api.system.JkInfo;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.internal.tooling.maven.Mvn;
import dev.jeka.core.internal.utils.AssertUtils;
import dev.jeka.core.internal.utils.StringUtils;

import java.nio.file.Path;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * Publishes a module to Maven repositories. It holds: <ul>
 *   <li>the module id and version,</li>
 *   <li>the artifacts to publish (main artifact and artifacts with classifiers),</li>
 *   <li>the dependencies and managed dependencies written in the POM,</li>
 *   <li>the information describing the project, as some public repositories require,</li>
 *   <li>the target repositories.</li>
 * </ul>
 * <p>
 * Mutable: a build-structure object, configured in place with its <code>set…</code> and <code>add…</code> methods,
 * which return this object (see {@linkplain dev.jeka.core.api the rule of the API}).
 */
public final class JkMavenPublication {

    /**
     * The project information written in the published POM.
     */
    public final JkPomMetadata pomMetadata = JkPomMetadata.of();

    /**
     * Actions run before {@link #publish()}. They are not run by {@link #publishLocal()} and
     * {@link #publishLocalM2()}, as they are meant for remote repositories.
     */
    public final JkRunnables preActions = JkRunnables.of();

    /**
     * Actions run after {@link #publish()}. They are not run by {@link #publishLocal()} and
     * {@link #publishLocalM2()}, as they are meant for remote repositories: e.g. the Nexus plugin closes and
     * releases the staging repositories here.
     */
    public final JkRunnables postActions = JkRunnables.of();

    private Function<JkDependencySet, JkDependencySet> dependencies = UnaryOperator.identity();

    private Supplier<JkModuleId> moduleIdSupplier = () -> null;

    private Supplier<JkVersion> versionSupplier = () -> JkVersion.UNSPECIFIED;

    private ArtifactPublisher artifactPublisher;

    private JkRepoSet repos = JkRepoSet.ofLocal();

    private Supplier<JkRepoSet> bomResolverRepoSupplier = JkRepoSet::of;

    private final Map<JkModuleId, JkVersion> managedDependencies = new HashMap<>();

    private JkFileSigner defaultSigner;  // Can be null. Signer used if none is defined on repos

    private JkMavenPublication(JkArtifactLocator artifactLocator) {
        this.artifactPublisher = ArtifactPublisher.of(artifactLocator);
    }

    /**
     * Creates a {@link JkMavenPublication} with the specified artifact locator.
     * @param artifactLocator The artifact locator for locating the artifact files to publish.
     */
    public static JkMavenPublication of(JkArtifactLocator artifactLocator) {
        return new JkMavenPublication(artifactLocator);
    }

    /**
     * Creates a {@link JkMavenPublication} configured from the specified buildable: module id, version,
     * dependencies, BOM resolution repositories, and the main, sources and javadoc jars as artifacts.
     */
    public static JkMavenPublication of(JkBuildable buildable) {
        JkArtifactLocator artifactLocator = buildable.getArtifactLocator();
        return JkMavenPublication.of(artifactLocator)
                .setModuleIdSupplier(buildable::getModuleId)
                .setVersionSupplier(buildable::getVersion)
                .customizeDependencies(deps -> JkMavenPublication.computeMavenPublishDependencies(
                        buildable.getCompiledDependencies(),
                        buildable.getRuntimesDependencies(),
                        buildable.getDependencyConflictStrategy()))
                .setBomResolutionRepos(buildable.getDependencyResolver()::getRepos)
                .putArtifact(artifactLocator.getMainArtifactId())
                .putArtifact(JkArtifactId.SOURCES_ARTIFACT_ID, buildable::createSourceJar)
                .putArtifact(JkArtifactId.JAVADOC_ARTIFACT_ID, buildable::createJavadocJar);
    }

    /**
     * Creates a {@link JkMavenPublication} that contains only a POM, and no artifacts.
     * The typical usage is to publish BOMs.
     */
    public static JkMavenPublication ofPomOnly() {
        return of(JkArtifactLocator.VOID);
    }

    /**
     * Returns a copy of this publication. The artifact publisher is shared with this one.
     */
    public JkMavenPublication copy() {
        JkMavenPublication copy = new JkMavenPublication(this.artifactPublisher.artifactLocator);
        copy.artifactPublisher = this.artifactPublisher;
        copy.versionSupplier = this.versionSupplier;
        copy.defaultSigner = this.defaultSigner;
        copy.repos = this.repos;
        copy.bomResolverRepoSupplier = this.bomResolverRepoSupplier;
        copy.dependencies = this.dependencies;
        copy.moduleIdSupplier = this.moduleIdSupplier;
        copy.managedDependencies.putAll(this.managedDependencies);
        copy.pomMetadata.fillWith(this.pomMetadata);
        copy.preActions.fillWith(this.preActions);
        copy.postActions.fillWith(this.postActions);
        return copy;
    }

    /**
     * Configures the publication to include only the POM file, without any additional artifacts.
     * This is typically used for scenarios such as creating and publishing Bill of Materials (BOM) files.
     */
    public JkMavenPublication setPomPublicationOnly() {
        this.artifactPublisher = ArtifactPublisher.of(JkArtifactLocator.VOID);
        this.removeAllArtifacts();
        return this;
    }

    /**
     * Configures the dependencies exported with the published module.<br/>
     * By default, JeKa computes them from the compile and runtime dependencies.
     * This method lets you customize them by adding or removing dependencies, or changing their transitivity.
     * Modifiers are applied in the order they are registered.
     */
    public JkMavenPublication customizeDependencies(Function<JkDependencySet, JkDependencySet> modifier) {
        this.dependencies = dependencies.andThen(modifier);
        return this;
    }

    /**
     * Adds the specified moduleId and version in the <i>dependencyManagement</i> of the POM file to be published.
     * This is the way to create a BOM.
     */
    public JkMavenPublication addManagedDependenciesInPom(String moduleId, String version) {
        this.managedDependencies.put(JkModuleId.of(moduleId), JkVersion.of(version));
        return this;
    }

    /**
     * Returns the module IDs and versions to put in the <i>dependencyManagement</i> of the POM file to be published.
     */
    public Map<JkModuleId, JkVersion> getManagedDependencies() {
        return Collections.unmodifiableMap(managedDependencies);
    }

    /**
     * Returns the dependencies written in the published POM.
     */
    public JkDependencySet getDependencies() {
        return dependencies.apply(JkDependencySet.of());
    }

    /**
     * Sets the supplier providing the moduleId (group + artifactName) for this publication.
     */
    public JkMavenPublication setModuleIdSupplier(Supplier<JkModuleId> moduleIdSupplier) {
        AssertUtils.argument(moduleIdSupplier != null, " moduleId supplier can't be null.");
        this.moduleIdSupplier = moduleIdSupplier;
        return this;
    }

    /**
     * Sets the moduleId (group + artifactName) for this publication.
     * @see #setModuleIdSupplier(Supplier)
     */
    public JkMavenPublication setModuleId(String moduleId) {
        this.moduleIdSupplier = () -> JkModuleId.of(moduleId);
        return this;
    }

    /**
     * Sets the supplier providing the version of the artifacts to publish.
     */
    public JkMavenPublication setVersionSupplier(Supplier<JkVersion> versionSupplier) {
        AssertUtils.argument(versionSupplier != null, " version supplier can't be null.");
        this.versionSupplier = versionSupplier;
        return this;
    }

    /**
     * Sets the version of the artifacts to publish.
     * @see #setVersionSupplier(Supplier)
     */
    public JkMavenPublication setVersion(String version) {
        AssertUtils.argument(!StringUtils.isBlank(version), "Version can't be blank. Was '%s'.", version);
        this.versionSupplier = () -> JkVersion.of(version);
        return this;
    }

    /**
     * Sets the supplier providing the download repositories used to resolve BOMs.
     */
    public JkMavenPublication setBomResolutionRepos(Supplier<JkRepoSet> repoSupplier) {
        this.bomResolverRepoSupplier = repoSupplier;
        return this;
    }

    /**
     * Returns the moduleId (group + artifact name) for this publication.
     */
    public JkModuleId getModuleId() {
        return moduleIdSupplier.get();
    }

    /**
     * Returns the version of the artifacts for this publication.
     */
    public JkVersion getVersion() {
        return versionSupplier.get();
    }

    /**
     * Returns the default file signer of this publication.<p>
     * Each publish repository can define its own signer. The default signer is used for the repositories
     * requiring a signature but defining no signer.
     */
    public JkFileSigner getDefaultSigner() {
        return defaultSigner;
    }

    /**
     * Sets the default file signer to use for this publication.
     * @see #getDefaultSigner()
     */
    public JkMavenPublication setDefaultSigner(JkFileSigner defaultSigner) {
        this.defaultSigner = defaultSigner;
        return this;
    }

    /**
     * Returns the repositories where this publication will be published.
     */
    public JkRepoSet getRepos() {
        return repos;
    }

    /**
     * Sets the repositories where this publication will be published.
     */
    public JkMavenPublication setRepos(JkRepoSet repoSet) {
        this.repos = repoSet;
        return this;
    }

    /**
     * Adds the specified repositories to the publication repositories.
     * @see #setRepos(JkRepoSet)
     */
    public JkMavenPublication addRepos(JkRepo ...repoArgs) {
        Arrays.stream(repoArgs).forEach(repo -> repos = repos.and(repo));
        return this;
    }

    /**
     * Adds the specified artifact to the publication. If the artifact file is missing at publication time,
     * it is created using the specified artifact file maker.
     * @param artifactId The artifactId to add to publication.
     * @param artifactFileMaker  A {@link Consumer} creating the artifact file at the provided location.
     */
    public JkMavenPublication putArtifact(JkArtifactId artifactId, Consumer<Path> artifactFileMaker) {
        this.artifactPublisher.putArtifact(artifactId, artifactFileMaker);
        return this;
    }

    /**
     * Adds the specified artifact to the publication, assuming the artifact file exists when {@link #publish()}
     * is invoked. Otherwise, publishing fails.
     */
    public JkMavenPublication putArtifact(JkArtifactId artifactId) {
        return this.putArtifact(artifactId, null);
    }

    /**
     * Same as {@link #putArtifact(JkArtifactId)}, but only if the specified condition is <code>true</code>.
     */
    public JkMavenPublication putArtifactIf(boolean condition, JkArtifactId artifactId) {
        if (condition) {
            return putArtifact(artifactId);
        }
        return this;
    }

    /**
     * Removes the specified artifact from this publication.
     */
    public JkMavenPublication removeArtifact(JkArtifactId artifactId) {
        this.artifactPublisher.removeArtifact(artifactId);
        return this;
    }

    /**
     * Removes all published artifacts. Suitable for publishing POM only.
     */
    public JkMavenPublication removeAllArtifacts() {
        List<JkArtifactId> artifactIds = this.artifactPublisher.getArtifactIds();
        artifactIds.forEach(this::removeArtifact);
        return this;
    }

    /**
     * Publishes this publication to its repositories, running the pre and post actions. Missing artifacts are
     * created first, when possible.
     */
    public JkMavenPublication publish() {
        preActions.run();
        publish(this.repos.withDefaultSigner(defaultSigner));
        postActions.run();
        return this;
    }

    /**
     * Publishes this publication to the JeKa local repository (see {@link JkRepo#ofLocal()}). The pre and post
     * actions are not run: they are meant for remote repositories (e.g. releasing Nexus staging repositories).

     */
    public JkMavenPublication publishLocal() {
        publish(JkRepoSet.ofLocal());
        return this;
    }

    /**
     * Publishes this publication to the Maven local repository (<i>~/.m2/repository</i> by default). The pre and
     * post actions are not run.
     */
    public JkMavenPublication publishLocalM2() {
        publish(JkRepo.of(Mvn.getM2LocalRepo()).toSet());
        return this;
    }

    /**
     * Returns a human-readable description of this publication: module, version, repositories, artifacts and
     * dependencies.
     */
    public String info() {
        StringBuilder sb = new StringBuilder();
        sb.append("Published ModuleId    : " + this.moduleIdSupplier.get() + "\n");
        sb.append("Published Version     : " + this.versionSupplier.get() + "\n");
        sb.append("Published Repos       : " + "\n");
        this.repos.getRepos().forEach(repo -> sb.append("  " + repo + "\n"));
        sb.append("Published Artifacts   : " +  "\n");
        Arrays.stream(this.artifactPublisher.info().split("\n")).forEach(
                line -> sb.append("  " + line + "\n"));
        sb.append("Published Dependencies : " + "\n");
        getDependencies().withResolvedBoms(bomRepos(this.repos)).toResolvedModuleVersions().getEntries().forEach(
                dep -> sb.append("  " + dep + "\n"));
        return sb.toString();
    }

    @Override
    public String toString() {
        return "MavenPublication{" +
                "artifactPublisher:" + artifactPublisher +
                ", metadata:" + pomMetadata +
                '}';
    }

    /**
     * Returns the first publication repository that is not on the local file system, or an empty optional if none.
     */
    public Optional<JkRepo> findFirstNonLocalRepo() {
        return Optional.ofNullable(firstNonLocalRepoOrNull());
    }

    private JkRepo firstNonLocalRepoOrNull() {
        return this.getRepos().getRepos().stream()
                .filter(repo1 -> !repo1.isLocal())
                .findFirst()
                .orElse(null);
    }

    /**
     * Computes the published transitive dependencies from the specified <i>compile</i> and <i>runtime</i>
     * dependencies of the project that we are publishing artifacts for.<p>
     * Only the <i>runtime</i> dependencies are published : with the 'compile' scope if they are also part of
     * the <i>compile</i> dependencies, with the 'runtime' scope otherwise. Local project dependencies are
     * replaced with their coordinates.
     */
    public static JkDependencySet computeMavenPublishDependencies(JkDependencySet compileDeps,
                                                                  JkDependencySet runtimeDeps,
                                                                  JkCoordinate.ConflictStrategy strategy) {
        compileDeps = compileDeps.replaceLocalProjectDependenciesByCoordinates();
        runtimeDeps = runtimeDeps.replaceLocalProjectDependenciesByCoordinates();
        JkDependencySet mergeResult = runtimeDeps.merge(compileDeps).getResult().normalized(strategy);
        Map<JkCoordinate, JkDependency> result = new LinkedHashMap<>();
        for (JkCoordinateDependency coordinateDependency : mergeResult.getCoordinateDependencies()) {
            if (runtimeDeps.findMatching(coordinateDependency).isEmpty()) {
                continue;  // compile-only dependency
            }
            JkTransitivity transitivity = compileDeps.findMatching(coordinateDependency).isEmpty() ?
                    JkTransitivity.RUNTIME : JkTransitivity.COMPILE;

            // The same dependency may be declared both for compile and runtime
            result.putIfAbsent(coordinateDependency.getCoordinate(), coordinateDependency.withTransitivity(transitivity));
        }
        return JkDependencySet.of(new LinkedList<>(result.values())).withVersionProvider(mergeResult.getVersionProvider());
    }

    // BOMs are generally hosted on download repos
    private JkRepoSet bomRepos(JkRepoSet publishRepos) {
        return this.bomResolverRepoSupplier.get().and(publishRepos);
    }

    private JkMavenPublication publish(JkRepoSet repos) {

        AssertUtils.state(moduleIdSupplier.get() != null, "moduleId cannot be null.");
        AssertUtils.state(versionSupplier.get() != null, "version cannot be null.");

        JkLog.info("Publishing %s:%s to Maven repos ...", moduleIdSupplier.get(), versionSupplier.get());
        JkRepoSet bomRepos = bomRepos(repos);
        JkDependencySet dependencySet = this.getDependencies()
                .withResolvedBoms(bomRepos)

                // for dev.jeka group artifacts, we may omit the version. his will be replaced by
                // he curren Jeka one.
                .andVersionProvider(JkVersionProvider.of("dev.jeka:*", JkInfo.getJekaVersion()))
                .assertNoUnspecifiedVersion()
                .toResolvedModuleVersions();

        artifactPublisher.makeMissingArtifacts();

        JkLog.verbose("Published repos:");
        JkLog.verbose(repos.toStringMultiline("  "));
        Publisher internalPublisher = Publisher.of(repos, null);
        JkCoordinate coordinate = getModuleId().toCoordinate(versionSupplier.get());
        internalPublisher.publishMaven(
                coordinate,
                artifactPublisher,
                pomMetadata,
                dependencySet,
                this.managedDependencies);
        return this;
    }

}
