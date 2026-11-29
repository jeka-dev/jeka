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

package dev.jeka.core.api.depmanagement.engine;

import dev.jeka.core.api.crypto.JkFileSigner;
import dev.jeka.core.api.depmanagement.*;
import dev.jeka.core.api.depmanagement.artifact.JkArtifactId;
import dev.jeka.core.api.depmanagement.artifact.JkArtifactLocator;
import dev.jeka.core.api.depmanagement.publication.*;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.utils.JkUtilsPath;
import dev.jeka.core.api.utils.JkUtilsString;
import dev.jeka.core.api.utils.JkUtilsTime;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

/**
 * Publishes to Maven repositories without Ivy, with the same files as the Ivy publisher, apart from the
 * <code>maven-metadata.xml</code> of the module, which is also updated for releases, as Maven does.
 * <p>
 * File-system repositories are published natively. Remote repositories are still handed to the Ivy publisher,
 * as is publication to Ivy repositories.
 */
final class NativeMavenPublisher implements JkInternalPublisher {

    private static final String METADATA_FILE = "maven-metadata.xml";

    private static final Map<String, String> CHECKSUM_ALGORITHMS = Map.of(
            "md5", "MD5", "sha1", "SHA-1", "sha256", "SHA-256", "sha512", "SHA-512");

    private final JkRepoSet publishRepos;

    private final Path descriptorOutputDir;

    NativeMavenPublisher(JkRepoSet publishRepos, Path descriptorOutputDir) {
        this.publishRepos = publishRepos;
        this.descriptorOutputDir = descriptorOutputDir;
    }

    @Override
    public void publishIvy(JkCoordinate coordinate, List<JkIvyPublication.JkIvyPublishedArtifact> publishedArtifacts,
                           JkQualifiedDependencySet dependencies) {
        JkInternalPublisher.ofIvy(publishRepos, descriptorOutputDir)
                .publishIvy(coordinate, publishedArtifacts, dependencies);
    }

    @Override
    public void publishMaven(JkCoordinate coordinate, JkArtifactPublisher artifactPublisher,
                             JkPomMetadata pomMetadata, JkDependencySet dependencies,
                             Map<JkModuleId, JkVersion> managedDependencies) {
        int count = 0;
        List<JkRepo> remoteRepos = new ArrayList<>();
        for (JkRepo repo : publishRepos.getRepos()) {
            if (repo.isIvyRepo() || !repo.publishConfig.getVersionFilter().test(coordinate.getVersion())) {
                continue;
            }
            if (!"file".equals(repo.getUrl().getProtocol())) {
                remoteRepos.add(repo);
                continue;
            }
            JkLog.startTask("publish-artifact-on-maven-repo");
            JkLog.info("Publish artifact %s to repo %s", coordinate, repo.getUrl());
            publish(repo, PublishTarget.ofFileRepo(repo), coordinate, artifactPublisher, pomMetadata,
                    dependencies, managedDependencies);
            JkLog.endTask();
            count++;
        }
        if (!remoteRepos.isEmpty()) {
            JkInternalPublisher.ofIvy(JkRepoSet.of(remoteRepos), descriptorOutputDir)
                    .publishMaven(coordinate, artifactPublisher, pomMetadata, dependencies, managedDependencies);
        } else if (count == 0) {
            JkLog.warn("No repository has been configured for Maven publication of %s. Nothing has been published",
                    coordinate);
        }
        if (count > 0) {
            JkLog.info("Module published in %s.", JkUtilsString.pluralize(count, "repository", "repositories"));
        }
    }

    private void publish(JkRepo repo, PublishTarget target, JkCoordinate coordinate,
                         JkArtifactPublisher artifactPublisher, JkPomMetadata pomMetadata,
                         JkDependencySet dependencies, Map<JkModuleId, JkVersion> managedDependencies) {
        JkRepo.JkPublishConfig publishConfig = repo.publishConfig;
        JkFileSigner signer = publishConfig.getSigner();
        if (publishConfig.isSignatureRequired() && signer == null) {
            throw new IllegalStateException("Repo " + repo + " requires file signature but " +
                    "no signer has been defined on.");
        }
        Uploader uploader = new Uploader(target, signer, publishConfig.getChecksumAlgos());
        JkVersion version = coordinate.getVersion();
        String versionDir = moduleDir(coordinate.getModuleId()) + "/" + version.getValue();
        JkArtifactLocator locator = artifactPublisher.artifactLocator;
        if (!version.isSnapshot()) {
            checkNotPublished(target, coordinate, artifactPublisher);
        }

        // A unique snapshot names its files with a timestamp and a build number
        String fileVersion = version.getValue();
        JkMavenMetadata snapshotMetadata = null;
        if (version.isSnapshot() && publishConfig.isUniqueSnapshot()) {
            String timestamp = JkUtilsTime.nowUtc("yyyyMMdd.HHmmss");
            snapshotMetadata = loadMetadata(target, versionDir + "/" + METADATA_FILE);
            if (snapshotMetadata == null) {
                snapshotMetadata = JkMavenMetadata.of(coordinate, timestamp);
            }
            snapshotMetadata.updateSnapshot(timestamp);
            fileVersion = version.getValue().replace("-SNAPSHOT", "") + "-" + timestamp + "-"
                    + snapshotMetadata.currentBuildNumber();
        }

        for (JkArtifactId artifactId : artifactPublisher.getArtifactIds()) {
            Path file = locator.getArtifactPath(artifactId);
            String extension = extension(file);
            uploader.upload(file, versionDir + "/" + fileName(coordinate, fileVersion, artifactId.getClassifier(),
                    extension), version.isSnapshot());
            if (snapshotMetadata != null) {
                snapshotMetadata.addSnapshotVersion(extension, artifactId.getClassifier());
            }
        }

        // POM
        String packaging = locator == JkArtifactLocator.VOID ? "pom" : extension(locator.getMainArtifactPath());
        Path pomFile = writePom(coordinate, packaging, pomMetadata, dependencies, managedDependencies);
        uploader.upload(pomFile, versionDir + "/" + fileName(coordinate, fileVersion,
                JkArtifactId.MAIN_ARTIFACT_CLASSIFIER, "pom"), true);
        if (descriptorOutputDir == null) {
            JkUtilsPath.deleteFile(pomFile);
        }

        // Metadata of the version (unique snapshots only), then of the module
        String lastUpdate;
        if (snapshotMetadata != null) {
            snapshotMetadata.addSnapshotVersion("pom", JkArtifactId.MAIN_ARTIFACT_CLASSIFIER);
            uploader.upload(snapshotMetadata, versionDir + "/" + METADATA_FILE);
            lastUpdate = snapshotMetadata.lastUpdateTimestamp();
        } else {
            lastUpdate = JkUtilsTime.nowUtc("yyyyMMddHHmmss");
        }
        String moduleMetadataPath = moduleDir(coordinate.getModuleId()) + "/" + METADATA_FILE;
        JkMavenMetadata moduleMetadata = loadMetadata(target, moduleMetadataPath);
        if (moduleMetadata == null) {
            moduleMetadata = JkMavenMetadata.of(coordinate.getModuleId());
        }
        moduleMetadata.addVersion(version.getValue(), lastUpdate);
        uploader.upload(moduleMetadata, moduleMetadataPath);
    }

    private static void checkNotPublished(PublishTarget target, JkCoordinate coordinate,
                                          JkArtifactPublisher artifactPublisher) {
        String versionDir = moduleDir(coordinate.getModuleId()) + "/" + coordinate.getVersion().getValue();
        String version = coordinate.getVersion().getValue();
        if (target.exists(versionDir + "/" + fileName(coordinate, version, JkArtifactId.MAIN_ARTIFACT_CLASSIFIER,
                "pom"))) {
            throw new IllegalArgumentException("The main artifact already exist for " + coordinate);
        }
        for (JkArtifactId artifactId : artifactPublisher.getArtifactIds()) {
            String extension = extension(artifactPublisher.artifactLocator.getArtifactPath(artifactId));
            String path = versionDir + "/" + fileName(coordinate, version, artifactId.getClassifier(), extension);
            if (target.exists(path)) {
                throw new IllegalArgumentException("Artifact " + target.location(path)
                        + " already exists on repo.");
            }
        }
    }

    private Path writePom(JkCoordinate coordinate, String packaging, JkPomMetadata pomMetadata,
                          JkDependencySet dependencies, Map<JkModuleId, JkVersion> managedDependencies) {
        String pom = PomWriter.write(coordinate, packaging, pomMetadata, dependencies, managedDependencies);
        Path pomFile;
        if (descriptorOutputDir != null) {
            JkModuleId moduleId = coordinate.getModuleId();
            pomFile = descriptorOutputDir.toAbsolutePath().resolve("published-pom-" + moduleId.getGroup() + "-"
                    + moduleId.getName() + "-" + coordinate.getVersion().getValue() + ".xml");
            JkUtilsPath.createDirectories(pomFile.getParent());
        } else {
            pomFile = JkUtilsPath.createTempFile("published-pom-", ".xml");
        }
        JkUtilsPath.write(pomFile, pom.getBytes(StandardCharsets.UTF_8));
        return pomFile;
    }

    private static JkMavenMetadata loadMetadata(PublishTarget target, String path) {
        try (InputStream in = target.openIfExists(path)) {
            return in == null ? null : JkMavenMetadata.of(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String moduleDir(JkModuleId moduleId) {
        return moduleId.getGroup().replace('.', '/') + "/" + moduleId.getName();
    }

    private static String fileName(JkCoordinate coordinate, String fileVersion, String classifier,
                                   String extension) {
        String classifierPart = JkArtifactId.MAIN_ARTIFACT_CLASSIFIER.equals(classifier) ? "" : "-" + classifier;
        return coordinate.getModuleId().getName() + "-" + fileVersion + classifierPart + "." + extension;
    }

    private static String extension(Path file) {
        return JkUtilsString.substringAfterLast(file.getFileName().toString(), ".");
    }

    /**
     * Puts files in the repository along with their checksums and signature, as the Ivy publisher does.
     */
    private static final class Uploader {

        private final PublishTarget target;

        private final JkFileSigner signer;

        private final Set<String> checksumAlgos;

        Uploader(PublishTarget target, JkFileSigner signer, Set<String> checksumAlgos) {
            this.target = target;
            this.signer = signer;
            this.checksumAlgos = checksumAlgos;
        }

        void upload(JkMavenMetadata metadata, String path) {
            Path file = JkUtilsPath.createTempFile("metadata-", ".xml");
            try {
                try (OutputStream out = Files.newOutputStream(file)) {
                    metadata.output(out);
                }
                upload(file, path, true);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            } finally {
                JkUtilsPath.deleteIfExistsSafely(file);
            }
        }

        void upload(Path file, String path, boolean overwrite) {
            JkLog.info("- " + target.location(path));
            target.put(file, path, overwrite);
            for (String algo : checksumAlgos) {
                Path checksumFile = JkUtilsPath.createTempFile("jk-checksum-", algo);
                try {
                    JkUtilsPath.write(checksumFile, checksum(file, algo).getBytes(StandardCharsets.US_ASCII));
                    JkLog.info("- " + target.location(path + "." + algo));
                    target.put(checksumFile, path + "." + algo, overwrite);
                } finally {
                    JkUtilsPath.deleteIfExistsSafely(checksumFile);
                }
            }
            if (signer != null) {
                Path signature = signer.sign(file);
                JkLog.info("- " + target.location(path + ".asc"));
                target.put(signature, path + ".asc", overwrite);
            }
        }
    }

    /*
     * Maven repositories publish MD5 and SHA-1 checksums: they detect corrupted downloads, which is not a security
     * use.
     */
    @SuppressWarnings("java:S4790")
    static String checksum(Path file, String algo) {
        String algorithm = CHECKSUM_ALGORITHMS.get(algo.toLowerCase(Locale.ROOT));
        if (algorithm == null) {
            throw new IllegalArgumentException("Unsupported checksum algorithm '" + algo + "'. Expected one of "
                    + new TreeSet<>(CHECKSUM_ALGORITHMS.keySet()) + ".");
        }
        try (InputStream in = Files.newInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance(algorithm);
            byte[] buffer = new byte[8192];
            for (int read = in.read(buffer); read != -1; read = in.read(buffer)) {
                digest.update(buffer, 0, read);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

}
