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

package dev.jeka.core.internal.depmanagement.engine;

import dev.jeka.core.api.depmanagement.*;
import dev.jeka.core.api.depmanagement.publication.JkMavenPublication;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks the POMs written by {@link PomWriter}. Each case publishes a POM to a temporary file repository, then
 * compares it, element by element, comments and whitespace aside, with the expected one stored in the
 * <code>poms</code> folder next to this class. The expected POMs are those that the former Ivy publisher wrote.
 */
class PomWriterTest {

    private static final String MODULE = "org.example:lib";

    private static final String VERSION = "1.0";

    @TempDir
    Path tempDir;

    @Test
    void pom_compileAndRuntimeScopes() throws Exception {
        assertPom("compile-and-runtime-scopes", JkDependencySet.of()
                .and("com.google.code.gson:gson:2.11.0", JkTransitivity.COMPILE)
                .and("org.postgresql:postgresql:42.7.4", JkTransitivity.RUNTIME), publication -> {});
    }

    @Test
    void pom_exclusions() throws Exception {
        assertPom("exclusions", JkDependencySet.of()
                .and(JkCoordinateDependency.of("com.google.guava:guava:33.3.1-jre")
                        .withTransitivity(JkTransitivity.COMPILE)
                        .andExclusions("com.google.code.findbugs:jsr305", "org.checkerframework:checker-qual")),
                publication -> {});
    }

    @Test
    void pom_nonTransitive() throws Exception {
        assertPom("non-transitive", JkDependencySet.of()
                .and("com.google.guava:guava:33.3.1-jre", JkTransitivity.NONE)
                .and("com.google.code.gson:gson:2.11.0", JkTransitivity.COMPILE), publication -> {});
    }

    @Test
    void pom_classifiersAndTypes() throws Exception {
        assertPom("classifiers-and-types", JkDependencySet.of()
                .and("org.lwjgl:lwjgl:3.3.6", JkTransitivity.COMPILE)
                .and("com.google.code.gson:gson:2.11.0", JkTransitivity.RUNTIME)
                .and("org.lwjgl:lwjgl:natives-linux:3.3.6", JkTransitivity.RUNTIME)
                .and("org.example:archive::zip:2.0", JkTransitivity.RUNTIME)
                .and("org.example:tests:tests:test-jar:1.0", JkTransitivity.COMPILE), publication -> {});
    }

    @Test
    void pom_globalExclusionsAreNotWritten() throws Exception {
        assertPom("global-exclusions-are-not-written", JkDependencySet.of()
                .and("com.google.code.gson:gson:2.11.0", JkTransitivity.COMPILE)
                .andGlobalExclusion("commons-logging:commons-logging"), publication -> {});
    }

    @Test
    void pom_managedDependenciesAndMetadata() throws Exception {
        assertPom("managed-dependencies-and-metadata", JkDependencySet.of()
                .and("com.google.code.gson:gson:2.11.0", JkTransitivity.COMPILE), publication -> {
            publication.addManagedDependenciesInPom("org.slf4j:slf4j-api", "2.0.16");
            publication.addManagedDependenciesInPom("com.fasterxml.jackson.core:jackson-core", "2.18.2");
            publication.pomMetadata
                    .setProjectName("My <lib> & co")
                    .setProjectDescription("A library")
                    .setProjectUrl("https://example.org/lib")
                    .addApache2License()
                    .addGithubDeveloper("someone", "someone@example.org")
                    .setScmUrl("https://github.com/example/lib")
                    .setScmConnection("scm:git:https://github.com/example/lib.git");
        });
    }

    @Test
    void pom_optional() throws Exception {
        assertPom("optional", JkDependencySet.of()
                .and(JkCoordinateDependency.of("io.micrometer:micrometer-core:1.12.0")
                        .withTransitivity(JkTransitivity.COMPILE).withOptional(true))
                .and("com.google.code.gson:gson:2.11.0", JkTransitivity.COMPILE)
                .and(JkCoordinateDependency.of("org.postgresql:postgresql:42.7.4")
                        .withTransitivity(JkTransitivity.RUNTIME).withOptional(true)), publication -> {});
    }

    @Test
    void pom_noDependency() throws Exception {
        assertPom("no-dependency", JkDependencySet.of(), publication -> {});
    }

    @Test
    void write_declaresXmlAndJeka() {
        String pom = PomWriter.write(JkCoordinate.of(MODULE + ":" + VERSION), "jar", null, JkDependencySet.of(),
                java.util.Map.of());

        assertTrue(pom.startsWith("<?xml version=\"1.0\" encoding=\"UTF-8\"?>"), pom);
        assertTrue(pom.contains("generated by JeKa"), pom);
        assertTrue(pom.contains("<packaging>jar</packaging>"), pom);
    }

    private void assertPom(String name, JkDependencySet dependencies, Consumer<JkMavenPublication> customizer)
            throws Exception {
        Path repo = tempDir.resolve("repo");
        JkMavenPublication publication = JkMavenPublication.ofPomOnly()
                .setModuleId(MODULE)
                .setVersion(VERSION)
                .customizeDependencies(deps -> dependencies)
                .setRepos(JkRepo.of(repo).toSet());
        customizer.accept(publication);
        publication.publish();
        String pom = Files.readString(repo.resolve("org/example/lib/1.0/lib-1.0.pom"));

        String actual = XmlElements.of(pom);
        String expected = new String(PomWriterTest.class.getResourceAsStream("poms/" + name + ".txt").readAllBytes(),
                java.nio.charset.StandardCharsets.UTF_8).replace("\r\n", "\n");  // CRLF on Windows checkouts
        assertEquals(expected, actual, "Unexpected POM:\n" + pom);
    }

}
