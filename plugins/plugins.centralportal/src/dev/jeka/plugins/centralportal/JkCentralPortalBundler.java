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
import dev.jeka.core.api.utils.JkUtilsPath;

import java.nio.file.Path;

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
        return new JkCentralPortalBundler(JkUtilsPath.createTempDirectory("jeka-central-portal"), signer, true);
    }

    /**
     * Bundles the specified Maven publication: publishes a copy of it, signed and with SHA-1 and MD5 checksums, to
     * the local repository, then zips the published files into the specified path.
     *
     * @param mavenPublication the Maven publication to bundle. It is not modified.
     * @param bundlePath the path of the zip file to create
     */
    public void bundle(JkMavenPublication mavenPublication, Path bundlePath) {
        JkMavenPublication publication = mavenPublication.copy();
        publication.setRepos(centralPortalLocalRepo().toSet());
        publication.setDefaultSigner(signer);
        publication.publish();
        JkModuleId moduleId = mavenPublication.getModuleId();
        String group = moduleId.getGroup();
        String name = moduleId.getName();
        String pathString = group.replace('.', '/') + "/" + name + "/" + publication.getVersion();
        JkPathTree.of(localTempRepo).andMatching(pathString + "/*").zipTo(bundlePath);
        if (tempDir) {
            JkUtilsPath.deleteQuietly(localTempRepo, true);
        }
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
