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

package dev.jeka.core.api.tooling.nativ;

import dev.jeka.core.api.depmanagement.JkCoordinate;
import dev.jeka.core.api.depmanagement.JkModuleId;
import dev.jeka.core.api.depmanagement.JkRepo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class JkNativeCompilationReachabilityMetadataTest {

    private static final String HIBERNATE_DIR = "org.hibernate.orm/hibernate-core/";

    // Versions not used by the real repository, and distinct per test: downloaded files are cached by coordinate
    @TempDir
    Path tempDir;

    @Test
    void getAotMetadataRepoPaths_usesIndexDefaultForInsteadOfLatestPreRelease() throws IOException {
        Path repoDir = tempDir.resolve("repo");
        writeMetadataRepoZip(repoDir, "9.9.1",
                HIBERNATE_DIR + "index.json",
                "[{\"latest\": true, \"metadata-version\": \"8.0.0.Beta1\"}," +
                        "{\"default-for\": \"7\\\\.[34]\\\\..*\", \"metadata-version\": \"7.3.0.Final\"}]",
                HIBERNATE_DIR + "7.3.0.Final/reflect-config.json", "[]",
                HIBERNATE_DIR + "8.0.0.Beta1/reflect-config.json", "[]");
        Path extractDir = tempDir.resolve("extract");

        JkNativeCompilation nativeCompilation = JkNativeCompilation.ofClasspath(Collections.emptyList());
        nativeCompilation.reachabilityMetadata
                .setDownloadRepos(JkRepo.of(repoDir).toSet())
                .setRepoVersion("9.9.1")
                .setExtractDir(extractDir)
                .setDependencies(Collections.singletonList(
                        JkCoordinate.of("org.hibernate.orm:hibernate-core:7.4.15.Final")));

        List<Path> paths = nativeCompilation.getAotMetadataRepoPaths();

        assertEquals(Collections.singletonList(extractDir.resolve(HIBERNATE_DIR + "7.3.0.Final")), paths);
    }

    @Test
    void getAotMetadataRepoPaths_ignoresFoldersOfAPreviouslyExtractedVersion() throws IOException {
        Path repoDir = tempDir.resolve("repo");
        writeMetadataRepoZip(repoDir, "9.9.2",
                HIBERNATE_DIR + "7.3.0.Final/reflect-config.json", "[]",
                HIBERNATE_DIR + "9.0.0.Final/reflect-config.json", "[]");
        writeMetadataRepoZip(repoDir, "9.9.3",
                HIBERNATE_DIR + "7.3.0.Final/reflect-config.json", "[]");
        Path extractDir = tempDir.resolve("extract");
        JkCoordinate hibernate = JkCoordinate.of("org.hibernate.orm:hibernate-core:7.4.15.Final");

        JkNativeCompilation nativeCompilation = JkNativeCompilation.ofClasspath(Collections.emptyList());
        nativeCompilation.reachabilityMetadata
                .setDownloadRepos(JkRepo.of(repoDir).toSet())
                .setRepoVersion("9.9.2")
                .setExtractDir(extractDir)
                .setDependencies(Collections.singletonList(hibernate));
        assertEquals(Collections.singletonList(extractDir.resolve(HIBERNATE_DIR + "9.0.0.Final")),
                nativeCompilation.getAotMetadataRepoPaths());

        nativeCompilation.reachabilityMetadata.setRepoVersion("9.9.3");

        assertEquals(Collections.singletonList(extractDir.resolve(HIBERNATE_DIR + "7.3.0.Final")),
                nativeCompilation.getAotMetadataRepoPaths());
        assertFalse(Files.exists(extractDir.resolve(HIBERNATE_DIR + "9.0.0.Final")));
    }

    // The springdoc 3.0.3 metadata of repo 1.1.20 makes Spring Boot executables fail at startup on macOS
    @Test
    void getAotMetadataRepoPaths_skipsFaultyMetadata() throws IOException {
        String springdocDir = "org.springdoc/springdoc-openapi-starter-webmvc-ui/";
        Path repoDir = tempDir.resolve("repo");
        writeMetadataRepoZip(repoDir, "9.9.4",
                springdocDir + "index.json",
                "[{\"latest\": true, \"metadata-version\": \"3.0.3\", \"tested-versions\": [\"3.0.3\"]}]",
                springdocDir + "3.0.3/reachability-metadata.json", "{}",
                HIBERNATE_DIR + "7.3.0.Final/reflect-config.json", "[]");
        Path extractDir = tempDir.resolve("extract");

        JkNativeCompilation nativeCompilation = JkNativeCompilation.ofClasspath(Collections.emptyList());
        nativeCompilation.reachabilityMetadata
                .setDownloadRepos(JkRepo.of(repoDir).toSet())
                .setRepoVersion("9.9.4")
                .setExtractDir(extractDir)
                .setDependencies(List.of(
                        JkCoordinate.of("org.springdoc:springdoc-openapi-starter-webmvc-ui:3.2.1"),
                        JkCoordinate.of("org.springdoc:springdoc-openapi-starter-webmvc-ui:3.0.3"),
                        JkCoordinate.of("org.hibernate.orm:hibernate-core:7.3.0.Final")));

        List<Path> paths = nativeCompilation.getAotMetadataRepoPaths();

        assertEquals(Collections.singletonList(extractDir.resolve(HIBERNATE_DIR + "7.3.0.Final")), paths);
    }

    @Test
    void getAotMetadataRepoPaths_skipsExcludedModules() throws IOException {
        Path repoDir = tempDir.resolve("repo");
        writeMetadataRepoZip(repoDir, "9.9.5",
                HIBERNATE_DIR + "7.3.0.Final/reflect-config.json", "[]",
                "com.h2database/h2/2.2.224/reflect-config.json", "[]");
        Path extractDir = tempDir.resolve("extract");

        JkNativeCompilation nativeCompilation = JkNativeCompilation.ofClasspath(Collections.emptyList());
        nativeCompilation.reachabilityMetadata
                .setDownloadRepos(JkRepo.of(repoDir).toSet())
                .setRepoVersion("9.9.5")
                .setExtractDir(extractDir)
                .addExcludedModules(" org.hibernate.orm:hibernate-core ", "")
                .setDependencies(List.of(
                        JkCoordinate.of("org.hibernate.orm:hibernate-core:7.3.0.Final"),
                        JkCoordinate.of("com.h2database:h2:2.2.224")));

        List<Path> paths = nativeCompilation.getAotMetadataRepoPaths();

        assertEquals(Collections.singletonList(extractDir.resolve("com.h2database/h2/2.2.224")), paths);
    }

    @Test
    void addExcludedModules_parsesCommaSeparatedValuesAndIgnoresNullOrBlank() {
        JkNativeCompilation nativeCompilation = JkNativeCompilation.ofClasspath(Collections.emptyList());

        nativeCompilation.reachabilityMetadata
                .addExcludedModules("org.example:a, org.example:b ,", null, " ", "org.example:c")
                .addExcludedModules((String) null);

        assertEquals(List.of(JkModuleId.of("org.example:a"), JkModuleId.of("org.example:b"),
                        JkModuleId.of("org.example:c")),
                List.copyOf(nativeCompilation.reachabilityMetadata.getExcludedModules()));
    }

    // Writes the zip as a Maven artifact org.graalvm.buildtools:graalvm-reachability-metadata:repository:zip
    static void writeMetadataRepoZip(Path repoDir, String version, String... namesAndContents) throws IOException {
        Path dir = repoDir.resolve("org/graalvm/buildtools/graalvm-reachability-metadata/" + version);
        Files.createDirectories(dir);
        String pom = "<project><modelVersion>4.0.0</modelVersion><groupId>org.graalvm.buildtools</groupId>" +
                "<artifactId>graalvm-reachability-metadata</artifactId><version>" + version + "</version></project>";
        Files.write(dir.resolve("graalvm-reachability-metadata-" + version + ".pom"),
                pom.getBytes(StandardCharsets.UTF_8));
        Path zip = dir.resolve("graalvm-reachability-metadata-" + version + "-repository.zip");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip))) {
            for (int i = 0; i < namesAndContents.length; i += 2) {
                out.putNextEntry(new ZipEntry(namesAndContents[i]));
                out.write(namesAndContents[i + 1].getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
            }
        }
    }

}
