/*
 * Copyright 2014-2025  the original author or authors.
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

package dev.jeka.plugins.centralportal;

import dev.jeka.core.api.crypto.JkFileSigner;
import dev.jeka.core.api.depmanagement.JkModuleId;
import dev.jeka.core.api.depmanagement.JkRepo;
import dev.jeka.core.api.depmanagement.publication.JkMavenPublication;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.internal.utils.PathUtils;

import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Creates the bundle to upload to Maven Central through the Central Portal: a zip of the Maven publication
 * artifacts, with their signatures and checksums.
 * The artifacts are first published to a local repository, then zipped.
 */
public class JkCentralPortalBundler {

    private final Path localTempRepo;

    private final JkFileSigner signer;

    private final boolean tempDir;

    private JkCentralPortalBundler(Path localTempRepo, JkFileSigner signer, boolean tempDir) {
        this.localTempRepo = localTempRepo;
        this.signer = signer;
        this.tempDir = tempDir;
    }

    /**
     * Creates a {@code JkCentralPortalBundler} that publishes the artifacts to the specified local repository
     * before zipping them. This repository is kept after bundling.
     *
     * @param localTempRepo the local repository where the artifacts to bundle are published
     * @param signer the signer used to sign the artifacts
     */
    public static JkCentralPortalBundler of(Path localTempRepo, JkFileSigner signer) {
        return new JkCentralPortalBundler(localTempRepo, signer, false);
    }

    /**
     * Creates a {@code JkCentralPortalBundler} that publishes the artifacts to a new temporary directory before
     * zipping them. This directory is deleted after bundling.
     *
     * @param signer the signer used to sign the artifacts
     */
    public static JkCentralPortalBundler of(JkFileSigner signer) {
        return new JkCentralPortalBundler(PathUtils.createTempDirectory("jeka-central-portal"), signer, true);
    }

    /**
     * Bundles the specified Maven publication: publishes a copy of it, signed and with SHA-1 and MD5 checksums, to
     * the local repository, then zips the published files into the specified path.
     *
     * @param mavenPublication the Maven publication to bundle. It is not modified.
     * @param bundlePath the path of the zip file to create. An existing file is replaced.
     */
    public void bundle(JkMavenPublication mavenPublication, Path bundlePath) {
        bundle(List.of(mavenPublication), bundlePath);
    }

    /**
     * Bundles several Maven publications in a single zip, to publish them with a single deployment. Each one is
     * treated as {@link #bundle(JkMavenPublication, Path)} does.
     *
     * @param mavenPublications the Maven publications to bundle. They are not modified.
     * @param bundlePath the path of the zip file to create. An existing file is replaced.
     * @throws IllegalArgumentException if there is no publication, or if two of them have the same module and version
     */
    public void bundle(List<JkMavenPublication> mavenPublications, Path bundlePath) {
        Set<String> versionDirs = new LinkedHashSet<>();
        for (JkMavenPublication publication : mavenPublications) {
            JkModuleId moduleId = publication.getModuleId();
            if (!versionDirs.add(versionDir(publication))) {
                throw new IllegalArgumentException("Several publications have the same module ID and version: "
                        + moduleId + ":" + publication.getVersion());
            }
        }
        if (versionDirs.isEmpty()) {
            throw new IllegalArgumentException("No publication to bundle.");
        }
        for (JkMavenPublication mavenPublication : mavenPublications) {
            JkMavenPublication publication = mavenPublication.copy();
            publication.setRepos(centralPortalLocalRepo().toSet());
            publication.setDefaultSigner(signer);
            publication.publish();
        }

        // 'zipTo' would add the files to those of a former bundle
        PathUtils.deleteIfExists(bundlePath);
        JkPathTree.of(localTempRepo)
                .andMatching(true, versionDirs.stream().map(dir -> dir + "/*").toList())
                .zipTo(bundlePath);
        if (tempDir) {
            PathUtils.deleteQuietly(localTempRepo, true);
        }
    }

    // The path of the published files in a Maven repository, without the metadata, that Central Portal writes itself
    private static String versionDir(JkMavenPublication publication) {
        JkModuleId moduleId = publication.getModuleId();
        return moduleId.getGroup().replace('.', '/') + "/" + moduleId.getName() + "/" + publication.getVersion();
    }

    /**
     * Returns the local repository where the artifacts are published before being zipped.
     */
    public Path getTempRepoDir() {
        return localTempRepo;
    }

    private JkRepo centralPortalLocalRepo() {
        JkRepo repo =  JkRepo.of(this.localTempRepo);
        repo.publishConfig.setChecksumAlgos("sha1", "md5");
        repo.publishConfig.setSignatureRequired(true);
        repo.publishConfig.setSigner(signer);
        //repo.publishConfig.setVersionFilter(version -> !version.isSnapshot());
        return repo;
    }

}
