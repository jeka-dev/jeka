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

package dev.jeka.core.api.tooling.nativeimage;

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

    private static final String H2_DIR = "com.h2database/h2/";

    private static final String SPRINGDOC_DIR = "org.springdoc/springdoc-openapi-starter-webmvc-ui/";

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
        writeMetadataRepoZip(repoDir, "9.9.12",
                HIBERNATE_DIR + "index.json", "[{\"latest\": true, \"metadata-version\": \"9.0.0.Final\"}]",
                HIBERNATE_DIR + "7.3.0.Final/reflect-config.json", "[]",
                HIBERNATE_DIR + "9.0.0.Final/reflect-config.json", "[]");
        writeMetadataRepoZip(repoDir, "9.9.13",
                HIBERNATE_DIR + "index.json", "[{\"latest\": true, \"metadata-version\": \"7.3.0.Final\"}]",
                HIBERNATE_DIR + "7.3.0.Final/reflect-config.json", "[]");
        Path extractDir = tempDir.resolve("extract");
        JkCoordinate hibernate = JkCoordinate.of("org.hibernate.orm:hibernate-core:7.4.15.Final");

        JkNativeCompilation nativeCompilation = JkNativeCompilation.ofClasspath(Collections.emptyList());
        nativeCompilation.reachabilityMetadata
                .setDownloadRepos(JkRepo.of(repoDir).toSet())
                .setRepoVersion("9.9.12")
                .setExtractDir(extractDir)
                .setDependencies(Collections.singletonList(hibernate));
        assertEquals(Collections.singletonList(extractDir.resolve(HIBERNATE_DIR + "9.0.0.Final")),
                nativeCompilation.getAotMetadataRepoPaths());

        nativeCompilation.reachabilityMetadata.setRepoVersion("9.9.13");

        assertEquals(Collections.singletonList(extractDir.resolve(HIBERNATE_DIR + "7.3.0.Final")),
                nativeCompilation.getAotMetadataRepoPaths());
        assertFalse(Files.exists(extractDir.resolve(HIBERNATE_DIR + "9.0.0.Final")));
    }

    // As the GraalVM build tools: springdoc 3.2.1 is untested, so the 'latest' folder applies. This folder breaks
    // Spring Boot executables built on macOS: users exclude the module, as with the GraalVM plugins.
    @Test
    void getAotMetadataRepoPaths_untestedVersion_usesLatestFolder() throws IOException {
        Path repoDir = tempDir.resolve("repo");
        writeMetadataRepoZip(repoDir, "9.9.14",
                SPRINGDOC_DIR + "index.json",
                "[{\"latest\": true, \"metadata-version\": \"3.0.3\", \"tested-versions\": [\"3.0.3\"]}]",
                SPRINGDOC_DIR + "3.0.3/reachability-metadata.json", "{}");
        Path extractDir = tempDir.resolve("extract");
        JkNativeCompilation nativeCompilation = JkNativeCompilation.ofClasspath(Collections.emptyList());
        nativeCompilation.reachabilityMetadata
                .setDownloadRepos(JkRepo.of(repoDir).toSet())
                .setRepoVersion("9.9.14")
                .setExtractDir(extractDir)
                .setDependencies(List.of(JkCoordinate.of("org.springdoc:springdoc-openapi-starter-webmvc-ui:3.2.1")));

        assertEquals(List.of(extractDir.resolve(SPRINGDOC_DIR + "3.0.3")), nativeCompilation.getAotMetadataRepoPaths());

        nativeCompilation.reachabilityMetadata.addExcludedModules("org.springdoc:springdoc-openapi-starter-webmvc-ui");

        assertEquals(List.of(), nativeCompilation.getAotMetadataRepoPaths());
    }

    @Test
    void getAotMetadataRepoPaths_skipsExcludedModules() throws IOException {
        Path repoDir = tempDir.resolve("repo");
        writeMetadataRepoZip(repoDir, "9.9.15",
                HIBERNATE_DIR + "index.json", "[{\"latest\": true, \"metadata-version\": \"7.3.0.Final\"}]",
                HIBERNATE_DIR + "7.3.0.Final/reflect-config.json", "[]",
                H2_DIR + "index.json", "[{\"latest\": true, \"metadata-version\": \"2.2.224\"}]",
                H2_DIR + "2.2.224/reflect-config.json", "[]");
        Path extractDir = tempDir.resolve("extract");

        JkNativeCompilation nativeCompilation = JkNativeCompilation.ofClasspath(Collections.emptyList());
        nativeCompilation.reachabilityMetadata
                .setDownloadRepos(JkRepo.of(repoDir).toSet())
                .setRepoVersion("9.9.15")
                .setExtractDir(extractDir)
                .addExcludedModules(" org.hibernate.orm:hibernate-core ", "")
                .setDependencies(List.of(
                        JkCoordinate.of("org.hibernate.orm:hibernate-core:7.3.0.Final"),
                        JkCoordinate.of("com.h2database:h2:2.2.224")));

        List<Path> paths = nativeCompilation.getAotMetadataRepoPaths();

        assertEquals(Collections.singletonList(extractDir.resolve(H2_DIR + "2.2.224")), paths);
    }

    // As the GraalVM build tools: the modules required by the index of a dependency get their folder too, unless
    // they are dependencies themselves (then their own version selects the folder) or are excluded
    @Test
    void getAotMetadataRepoPaths_requiredModules() throws IOException {
        Path repoDir = tempDir.resolve("repo");
        writeMetadataRepoZip(repoDir, "9.9.16",
                HIBERNATE_DIR + "index.json",
                "[{\"latest\": true, \"metadata-version\": \"7.3.0.Final\", \"requires\": [\"com.h2database:h2\"]}]",
                HIBERNATE_DIR + "7.3.0.Final/reflect-config.json", "[]",
                H2_DIR + "index.json",
                "[{\"tested-versions\": [\"2.1.0\"], \"metadata-version\": \"2.1.0\"}," +
                        "{\"latest\": true, \"metadata-version\": \"2.2.224\"}]",
                H2_DIR + "2.1.0/reflect-config.json", "[]",
                H2_DIR + "2.2.224/reflect-config.json", "[]");
        Path extractDir = tempDir.resolve("extract");
        JkCoordinate hibernate = JkCoordinate.of("org.hibernate.orm:hibernate-core:7.3.0.Final");
        JkNativeCompilation nativeCompilation = JkNativeCompilation.ofClasspath(Collections.emptyList());
        nativeCompilation.reachabilityMetadata
                .setDownloadRepos(JkRepo.of(repoDir).toSet())
                .setRepoVersion("9.9.16")
                .setExtractDir(extractDir)
                .setDependencies(List.of(hibernate));

        // Required: selected with the version of the requiring library, untested, so the latest
        assertEquals(List.of(extractDir.resolve(HIBERNATE_DIR + "7.3.0.Final"), extractDir.resolve(H2_DIR + "2.2.224")),
                nativeCompilation.getAotMetadataRepoPaths());

        // Also a dependency: its own version selects the folder
        nativeCompilation.reachabilityMetadata.setDependencies(List.of(hibernate,
                JkCoordinate.of("com.h2database:h2:2.1.0")));
        assertEquals(List.of(extractDir.resolve(HIBERNATE_DIR + "7.3.0.Final"), extractDir.resolve(H2_DIR + "2.1.0")),
                nativeCompilation.getAotMetadataRepoPaths());

        // Excluded
        nativeCompilation.reachabilityMetadata.setDependencies(List.of(hibernate)).addExcludedModules("com.h2database:h2");
        assertEquals(List.of(extractDir.resolve(HIBERNATE_DIR + "7.3.0.Final")),
                nativeCompilation.getAotMetadataRepoPaths());
    }

    @Test
    void getAotMetadataRepoPaths_forcedModuleVersion() throws IOException {
        Path repoDir = tempDir.resolve("repo");
        writeMetadataRepoZip(repoDir, "9.9.17",
                H2_DIR + "index.json",
                "[{\"tested-versions\": [\"2.1.0\"], \"metadata-version\": \"2.1.0\"}," +
                        "{\"latest\": true, \"metadata-version\": \"2.2.224\", \"tested-versions\": [\"2.2.224\"]}]",
                H2_DIR + "2.1.0/reflect-config.json", "[]",
                H2_DIR + "2.2.224/reflect-config.json", "[]");
        Path extractDir = tempDir.resolve("extract");
        JkNativeCompilation nativeCompilation = JkNativeCompilation.ofClasspath(Collections.emptyList());
        nativeCompilation.reachabilityMetadata
                .setDownloadRepos(JkRepo.of(repoDir).toSet())
                .setRepoVersion("9.9.17")
                .setExtractDir(extractDir)
                .addModuleMetadataVersions("com.h2database:h2:2.1.0")
                .setDependencies(List.of(JkCoordinate.of("com.h2database:h2:2.2.224")));

        assertEquals(List.of(extractDir.resolve(H2_DIR + "2.1.0")), nativeCompilation.getAotMetadataRepoPaths());
    }

    // As the GraalVM build tools: a folder marked 'override' replaces the metadata embedded in the library jar
    @Test
    void getNativeImageParams_overrideFolder_excludesJarMetadata() throws IOException {
        Path repoDir = tempDir.resolve("repo");
        writeMetadataRepoZip(repoDir, "9.9.18",
                H2_DIR + "index.json",
                "[{\"latest\": true, \"metadata-version\": \"2.2.224\", \"override\": true}]",
                H2_DIR + "2.2.224/reflect-config.json", "[]");
        Path jar = tempDir.resolve("cache/com.h2database/h2/jars/h2-2.2.224.jar");
        Files.createDirectories(jar.getParent());
        Files.createFile(jar);
        JkNativeCompilation nativeCompilation = JkNativeCompilation.ofClasspath(List.of(jar));
        nativeCompilation.reachabilityMetadata
                .setDownloadRepos(JkRepo.of(repoDir).toSet())
                .setRepoVersion("9.9.18")
                .setExtractDir(tempDir.resolve("extract"));

        List<String> params = nativeCompilation.getNativeImageParams("out", "");

        int index = params.indexOf("--exclude-config");
        assertTrue(index >= 0, params.toString());
        java.util.regex.Pattern jarPattern = java.util.regex.Pattern.compile(params.get(index + 1));
        assertTrue(jarPattern.matcher(jar.toString()).matches(), params.get(index + 1));
        assertTrue(jarPattern.matcher("/root/cp/_h2-2.2.224.jar").matches());   // renamed in a Docker build
        assertFalse(jarPattern.matcher("/x/other-h2-2.2.224.jar").matches());
        assertEquals("^/META-INF/native-image/", params.get(index + 2));
    }

    @Test
    void addModuleMetadataVersions_parsesValues() {
        JkNativeCompilation nativeCompilation = JkNativeCompilation.ofClasspath(Collections.emptyList());

        nativeCompilation.reachabilityMetadata.addModuleMetadataVersions("org.example:a:1.0, org.example:b:2.0", null, " ");

        assertEquals(java.util.Map.of(JkModuleId.of("org.example:a"), "1.0", JkModuleId.of("org.example:b"), "2.0"),
                nativeCompilation.reachabilityMetadata.getModuleMetadataVersions());
        assertThrows(IllegalArgumentException.class,
                () -> nativeCompilation.reachabilityMetadata.addModuleMetadataVersions("org.example:a"));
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
