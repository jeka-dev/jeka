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

import dev.jeka.core.api.crypto.JkFileSigner;
import dev.jeka.core.api.depmanagement.resolution.JkInternalDependencyResolver;
import dev.jeka.core.api.utils.JkUtilsIterable;

import java.io.File;
import java.net.URL;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * An ordered set of {@link JkRepo}s, looked up in order to download dependencies, or used as targets to publish
 * artifacts.
 *
 * @author Jerome Angibaud
 */
public final class JkRepoSet {

    // Cached resolver
    private transient JkInternalDependencyResolver internalDependencyResolver;

    private final List<JkRepo> repos;

    private JkRepoSet(List<JkRepo> repos) {
        super();
        this.repos = Collections.unmodifiableList(repos);
    }

    /**
     * Creates a repository set from the specified repositories.
     */
    public static JkRepoSet of(Iterable<JkRepo> configs) {
        return new JkRepoSet(JkUtilsIterable.listOf(configs));
    }

    /**
     * Creates a repository set from the specified repositories.
     */
    public static JkRepoSet of(JkRepo repo, JkRepo... others) {
        return new JkRepoSet(JkUtilsIterable.listOf1orMore(repo, others));
    }

    /**
     * Creates a {@link JkRepoSet} from the specified repository URLs.
     *
     * @see JkRepo#of(String)
     */
    public static JkRepoSet of(String ... urls) {
        final List<JkRepo> list = new LinkedList<>();
        for (final String url : urls) {
            list.add(JkRepo.of(url));
        }
        return new JkRepoSet(list);
    }

    /**
     * Returns a copy of this set with the specified repository appended.
     */
    public JkRepoSet and(JkRepo other) {
        final List<JkRepo> list = new LinkedList<>(this.repos);
        list.add(other);
        return new JkRepoSet(list);
    }

    /**
     * Returns a set made of the repositories of this set followed by those of the specified one, without
     * duplicates.
     */
    public JkRepoSet and(JkRepoSet other) {
        final List<JkRepo> list = new LinkedList<>(this.repos);
        list.addAll(other.repos);
        List<JkRepo> distinctRepos = list.stream().distinct().collect(Collectors.toList());
        return new JkRepoSet(distinctRepos);
    }

    /**
     * Creates a set containing only the local Maven repository (see {@link JkRepo#ofLocal()}).
     */
    public static JkRepoSet ofLocal() {
        return of(JkRepo.ofLocal());
    }

    /**
     * Creates a {@link JkRepoSet} for publishing snapshots and releases on
     * <a href="http://central.sonatype.org/">OSSRH</a>.
     */
    public static JkRepoSet ofOssrhSnapshotAndRelease(String userName, String password, JkFileSigner signer) {
        return of(JkRepo.ofMavenOssrhDownloadAndDeploySnapshot(userName, password),
                JkRepo.ofMavenOssrhDeployRelease(userName, password, signer));
    }

    /**
     * Returns the repository of this set having the specified url.
     * Returns <code>null</code> if no such repository found.
     */
    public JkRepo getRepoConfigHavingUrl(String url) {
        for (final JkRepo config : this.repos) {
            if (url.equals(config.getUrl().toExternalForm())) {
                return config;
            }
        }
        return null;
    }

    /**
     * Returns the repositories of this set.
     */
    public List<JkRepo> getRepos() {
        return repos;
    }

    /**
     * Returns <code>true</code> if a repository of this set has the specified URL.
     */
    public boolean contains(URL url) {
        return this.repos.stream().anyMatch(repo -> url.toExternalForm().equals(repo.getUrl().toExternalForm()));
    }

    @Override
    public String toString() {
        return repos.toString();
    }

    /**
     * Returns a multi-line description of the repositories, with each line prefixed by the specified margin.
     */
    public String toStringMultiline(String margin) {
        StringBuilder sb = new StringBuilder();
        for (final JkRepo repo : this.repos) {
            sb.append(repo.toStringMultiline(margin)).append("\n");
        }
        return sb.toString();
    }

    /**
     * Returns a copy of this set where every repository is read-only.
     */
    public JkRepoSet toReadonly() {
        return new JkRepoSet(this.repos.stream().map(JkRepo::toReadonly).collect(Collectors.toList()));
    }

    /**
     * Returns the file of the artifact having the specified coordinate, downloading it if needed. Returns
     * <code>null</code> if it cannot be resolved. Transitive dependencies are not fetched.
     */
    public Path get(JkCoordinate coordinate) {
        final JkInternalDependencyResolver depResolver = getInternalDependencyResolver();
        final File file = depResolver.get(coordinate);
        if (file == null) {
            return null;
        }
        return file.toPath();
    }

    /**
     * Retrieves the file associated with the specified dependency coordinate.
     * Delegates to {@link #get(JkCoordinate)} by constructing a {@link JkCoordinate}
     * from the given string representation.
     *
     * @param coordinate the string representation of the dependency coordinate to resolve
     * @return the path to the resolved file, or {@code null} if the dependency cannot be resolved
     */
    public Path get(String coordinate) {
        return get(JkCoordinate.of(coordinate));
    }

    /**
     * Returns a copy of this set where the repositories requiring signature but having no signer get the
     * specified one.
     */
    public JkRepoSet withDefaultSigner(JkFileSigner signer) {
        List<JkRepo> reposCopy = repos.stream()
                .map(repo -> {
                    if (repo.publishConfig != null && repo.publishConfig.getSigner() == null

                            && repo.publishConfig.isSignatureRequired()) {
                        JkRepo repoCopy = repo.copy();
                        repoCopy.publishConfig.setSigner(signer);
                        return repoCopy;
                    }
                    return repo;
                }).collect(Collectors.toList());
        return new JkRepoSet(reposCopy);
    }

    /**
     * Finds the available versions of a given module identifier from the configured repositories.
     * Iterates through the repository set and returns the versions found in the first repository
     * that contains the module versions. If no versions are found in any repository, it returns an empty list.
     *
     * @param moduleId the identifier of the module whose versions are to be retrieved
     * @return a list of versions available for the specified module identifier, or an empty list if none are found
     */
    public List<String> findVersionsOf(String moduleId) {
        for(final JkRepo repo : this.repos) {
            List<String> versions = repo.findVersionsOf(moduleId);
            if (!versions.isEmpty()) {
                return versions;
            }
        }
        return Collections.emptyList();
    }

    private JkInternalDependencyResolver getInternalDependencyResolver() {
        if (internalDependencyResolver == null) {
            internalDependencyResolver = JkInternalDependencyResolver.of(this);
        }
        return internalDependencyResolver;
    }



}
