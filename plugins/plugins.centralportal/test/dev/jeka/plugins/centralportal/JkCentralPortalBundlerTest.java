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

package dev.jeka.plugins.centralportal;

import dev.jeka.core.api.crypto.gpg.JkGpgSigner;
import dev.jeka.core.api.depmanagement.artifact.JkArtifactId;
import dev.jeka.core.api.depmanagement.artifact.JkArtifactLocator;
import dev.jeka.core.api.depmanagement.publication.JkMavenPublication;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.*;

class JkCentralPortalBundlerTest {

    private static final List<String> SUFFIXES = List.of("", ".asc", ".md5", ".sha1");

    @TempDir
    Path dir;

    @Test
    void bundle_severalPublications_containsAllOfThem() throws Exception {
        Path zip = dir.resolve("bundle.zip");

        bundler().bundle(List.of(library("org.acme:core"), library("org.acme.plugins:core"),
                JkMavenPublication.ofPomOnly().setModuleId("org.acme:bom").setVersion("1.0")), zip);

        Set<String> expected = new TreeSet<>();
        for (String suffix : SUFFIXES) {
            expected.add("org/acme/core/1.0/core-1.0.jar" + suffix);
            expected.add("org/acme/core/1.0/core-1.0.pom" + suffix);
            expected.add("org/acme/plugins/core/1.0/core-1.0.jar" + suffix);
            expected.add("org/acme/plugins/core/1.0/core-1.0.pom" + suffix);
            expected.add("org/acme/bom/1.0/bom-1.0.pom" + suffix);
        }
        assertEquals(expected, filesOf(zip));
    }

    @Test
    void bundle_existingFile_isReplaced() throws Exception {
        Path zip = dir.resolve("bundle.zip");
        bundler().bundle(List.of(library("org.acme:core"), library("org.acme:removed")), zip);

        bundler("repo2").bundle(library("org.acme:core"), zip);

        assertTrue(filesOf(zip).stream().allMatch(name -> name.startsWith("org/acme/core/1.0/")), filesOf(zip).toString());
    }

    @Test
    void bundle_sameModuleTwice_fails() throws Exception {
        List<JkMavenPublication> publications = List.of(library("org.acme:core"), library("org.acme:core"));

        Exception e = assertThrows(IllegalArgumentException.class,
                () -> bundler().bundle(publications, dir.resolve("bundle.zip")));
        assertTrue(e.getMessage().contains("org.acme:core:1.0"), e.getMessage());
    }

    @Test
    void bundle_noPublication_fails() {
        assertThrows(IllegalArgumentException.class, () -> bundler().bundle(List.of(), dir.resolve("bundle.zip")));
    }

    private JkCentralPortalBundler bundler() throws IOException {
        return bundler("repo");
    }

    private JkCentralPortalBundler bundler(String repo) throws IOException {
        try (var key = getClass().getResourceAsStream("jeka-unit-test-key.asc")) {
            String asciiKey = new String(key.readAllBytes(), StandardCharsets.UTF_8);
            return JkCentralPortalBundler.of(dir.resolve(repo), JkGpgSigner.ofAsciiKey(asciiKey, "toto"));
        }
    }

    private JkMavenPublication library(String moduleId) {
        Path outputDir = dir.resolve("output-" + moduleId.replace(':', '-'));
        return JkMavenPublication.of(JkArtifactLocator.of(outputDir, "lib")).setModuleId(moduleId).setVersion("1.0")
                .putArtifact(JkArtifactId.ofMainArtifact("jar"), JkCentralPortalBundlerTest::write);
    }

    private static void write(Path file) {
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, "content");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Set<String> filesOf(Path zip) throws IOException {
        try (ZipFile zipFile = new ZipFile(zip.toFile())) {
            Set<String> result = new TreeSet<>();
            zipFile.stream().filter(entry -> !entry.isDirectory()).map(ZipEntry::getName).forEach(result::add);
            return result;
        }
    }

}
