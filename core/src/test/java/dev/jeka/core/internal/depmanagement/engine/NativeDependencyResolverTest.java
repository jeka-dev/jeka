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
import dev.jeka.core.api.depmanagement.resolution.JkResolutionParameters;
import dev.jeka.core.api.depmanagement.resolution.JkResolutionParameters.JkConflictResolver;
import dev.jeka.core.api.depmanagement.resolution.JkResolveResult;
import dev.jeka.core.api.depmanagement.resolution.JkResolvedDependencyNode;
import dev.jeka.core.api.file.JkPathTree;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class NativeDependencyResolverTest {

    private Path repoDir;

    private Path cacheDir;

    // Effective POMs are cached for the whole JVM: each test uses its own group
    private String g;

    @BeforeEach
    void setUp() throws IOException {
        repoDir = Files.createTempDirectory("jk-native-repo");
        cacheDir = Files.createTempDirectory("jk-native-cache");
        g = "org.example.n" + System.nanoTime();
    }

    @AfterEach
    void tearDown() {
        JkPathTree.of(repoDir).deleteRoot();
        RepoClient.closeCacheLock(cacheDir);
        JkPathTree.of(cacheDir).deleteRoot();
    }

    // ------------------------------- Conflict strategies -------------------------------------------

    // x:2.0 is deeper than x:1.0
    private void writeDeepGreaterConflict() throws IOException {
        module("x", "1.0");
        module("x", "2.0");
        module("b", "1.0", dep("x", "2.0"));
        module("a", "1.0", dep("b", "1.0"));
        module("c", "1.0", dep("x", "1.0"));
    }

    @Test
    void resolve_default_greatestVersionWins() throws IOException {
        writeDeepGreaterConflict();
        JkResolveResult result = resolve(deps("a:1.0", "c:1.0"));
        assertFalse(result.getErrorReport().hasErrors());
        assertEquals("2.0", versionOf(result, "x"));
        assertEquals(List.of("a-1.0.jar", "b-1.0.jar", "c-1.0.jar", "x-2.0.jar"), fileNames(result));
    }

    @Test
    void resolve_default_directVersionWinsOverGreaterTransitive() throws IOException {
        module("x", "1.0");
        module("x", "2.0");
        module("a", "1.0", dep("x", "2.0"));
        assertEquals("1.0", versionOf(resolve(deps("a:1.0", "x:1.0")), "x"));
    }

    @Test
    void resolve_default_dependenciesOfALocalProject_areTransitive() throws IOException {
        // As a module of a multi-module build declaring x:1.0, used next to a library requiring x:2.0
        module("x", "1.0");
        module("x", "2.0");
        module("a", "1.0", dep("x", "2.0"));
        Runnable producer = () -> fail("The local project must not be built");
        JkLocalProjectDependency localProject = JkLocalProjectDependency.of(producer, Paths.get("sub/sub.jar"),
                Paths.get("sub"), deps("x:1.0"));

        // The greatest version wins, as for any transitive dependency
        assertEquals("2.0", versionOf(resolve(withoutLocalProjects(
                deps("a:1.0").and(localProject).mergeLocalProjectExportedDependencies())), "x"));

        // Unless the version is declared directly
        assertEquals("1.0", versionOf(resolve(withoutLocalProjects(
                deps("a:1.0", "x:1.0").and(localProject).mergeLocalProjectExportedDependencies())), "x"));
    }

    // The local project dependencies hold no module: the resolution would build them for their file
    private static JkDependencySet withoutLocalProjects(JkDependencySet deps) {
        return JkDependencySet.of(deps.getEntries().stream()
                .filter(dependency -> !(dependency instanceof JkLocalProjectDependency))
                .collect(Collectors.toList()))
                .withVersionProvider(deps.getVersionProvider());
    }

    @Test
    void resolve_default_dependenciesOfEvictedVersionsAreDropped() throws IOException {
        module("y", "1.0");
        module("x", "1.0", dep("y", "1.0"));
        module("x", "2.0");
        module("b", "1.0", dep("x", "2.0"));
        module("a", "1.0", dep("b", "1.0"));
        module("c", "1.0", dep("x", "1.0"));
        JkResolveResult result = resolve(deps("c:1.0", "a:1.0"));
        assertEquals(List.of("a-1.0.jar", "b-1.0.jar", "c-1.0.jar", "x-2.0.jar"), fileNames(result));
    }

    @Test
    void resolve_strict_failsOnConflict() throws IOException {
        writeDeepGreaterConflict();
        JkResolveResult result = resolve(deps("a:1.0", "c:1.0"), JkConflictResolver.STRICT);
        assertTrue(result.getErrorReport().hasErrors());
        String report = result.getErrorReport().toString();
        assertTrue(report.contains("STRICT"), report);
        assertTrue(report.contains(g + ":x is required with"), report);
    }

    @Test
    void resolve_strict_acceptsSameVersions() throws IOException {
        module("x", "1.0");
        module("a", "1.0", dep("x", "1.0"));
        module("c", "1.0", dep("x", "1.0"));
        JkResolveResult result = resolve(deps("a:1.0", "c:1.0"), JkConflictResolver.STRICT);
        assertFalse(result.getErrorReport().hasErrors(), result.getErrorReport().toString());
    }

    @Test
    void resolve_latestCompatible_selectsGreatestSatisfyingAllConstraints() throws IOException {
        module("x", "1.0");
        module("x", "1.2");
        module("x", "1.4");
        module("x", "2.0");
        metadata("x", "1.0", "1.2", "1.4", "2.0");
        module("a", "1.0", dep("x", "[1.0,2.0)"));
        module("c", "1.0", dep("x", "[1.2,)"));
        JkResolveResult result = resolve(deps("a:1.0", "c:1.0"), JkConflictResolver.LATEST_COMPATIBLE);
        assertFalse(result.getErrorReport().hasErrors(), result.getErrorReport().toString());
        assertEquals("1.4", versionOf(result, "x"));
    }

    @Test
    void resolve_latestCompatible_failsWhenNoVersionSatisfiesAllConstraints() throws IOException {
        module("x", "1.0");
        module("x", "2.0");
        metadata("x", "1.0", "2.0");
        module("a", "1.0", dep("x", "[1.0,1.5)"));
        module("c", "1.0", dep("x", "2.0"));
        JkResolveResult result = resolve(deps("a:1.0", "c:1.0"), JkConflictResolver.LATEST_COMPATIBLE);
        assertTrue(result.getErrorReport().hasErrors());
        assertTrue(result.getErrorReport().toString().contains("LATEST_COMPATIBLE"));
    }

    // The examples of the "Version Conflicts" section of docs/concepts/dependency-resolution.md
    private void writeVersionConflictExamples() throws IOException {
        for (String version : List.of("31.0", "32.0", "33.0", "33.5", "34.0")) {
            module("x", version);
        }
        metadata("x", "31.0", "32.0", "33.0", "33.5", "34.0");
        module("a", "1.0", dep("x", "33.0"));
        module("b", "1.0", dep("x", "32.0"));
        module("r1", "1.0", dep("x", "[32,34)"));
        module("r2", "1.0", dep("x", "[33,)"));
        module("p", "1.0", dep("x", "33.+"));
    }

    @Test
    void resolve_versionConflictExamplesOfTheDocs() throws IOException {
        writeVersionConflictExamples();
        JkConflictResolver latestCompatible = JkConflictResolver.LATEST_COMPATIBLE;

        // 31.0 direct, 33.0 transitive
        assertEquals("31.0", versionOf(resolve(deps("x:31.0", "a:1.0")), "x"));
        assertTrue(resolve(deps("x:31.0", "a:1.0"), latestCompatible).getErrorReport().hasErrors());

        // 32.0 and 33.0, both transitive: plain versions match only themselves, even if the minor version differs
        assertEquals("33.0", versionOf(resolve(deps("b:1.0", "a:1.0")), "x"));
        assertTrue(resolve(deps("b:1.0", "a:1.0"), latestCompatible).getErrorReport().hasErrors());

        // [32,34) and [33,): each range takes its greatest available version, then DEFAULT takes the greatest one
        assertEquals("34.0", versionOf(resolve(deps("r1:1.0", "r2:1.0")), "x"));
        assertEquals("33.5", versionOf(resolve(deps("r1:1.0", "r2:1.0"), latestCompatible), "x"));

        // 33.+ and 33.0
        assertEquals("33.5", versionOf(resolve(deps("p:1.0", "a:1.0")), "x"));
        assertEquals("33.0", versionOf(resolve(deps("p:1.0", "a:1.0"), latestCompatible), "x"));
    }

    // Maven behavior, used to compare with 'mvn dependency:tree'
    @Test
    void resolve_nearest_nearestWins_andFirstDeclarationAtSameDepth() throws IOException {
        writeDeepGreaterConflict();
        assertEquals("1.0", versionOf(resolveNearest(deps("a:1.0", "c:1.0")), "x"));
        module("d", "1.0", dep("x", "2.0"));
        assertEquals("1.0", versionOf(resolveNearest(deps("c:1.0", "d:1.0")), "x"));
        assertEquals("2.0", versionOf(resolveNearest(deps("d:1.0", "c:1.0")), "x"));
    }

    // ------------------------------- POM handling and scopes ----------------------------------------

    @Test
    void resolve_parent_inheritsPropertiesManagementAndDependencies() throws IOException {
        module("lib", "3.0");
        module("common", "1.0");
        pom("parent", "5", "<packaging>pom</packaging>"
                + "<properties><lib.version>3.0</lib.version></properties>"
                + "<dependencyManagement><dependencies>" + dep("lib", "${lib.version}")
                + "</dependencies></dependencyManagement>"
                + "<dependencies>" + dep("common", "1.0") + "</dependencies>");
        pom("a", null, parent("parent", "5") + "<dependencies>" + dep("lib", null) + "</dependencies>");
        jar("a", "5");
        JkResolveResult result = resolve(deps("a:5"));
        assertEquals("3.0", versionOf(result, "lib"));
        assertEquals("1.0", versionOf(result, "common"));
    }

    @Test
    void resolve_projectVersionExpression_isInterpolatedWithChildVersion() throws IOException {
        module("sibling", "7.1");
        pom("parent", "1", "<packaging>pom</packaging><dependencyManagement><dependencies>"
                + dep("sibling", "${project.version}") + "</dependencies></dependencyManagement>");
        pom("a", "7.1", parent("parent", "1") + "<dependencies>" + dep("sibling", null) + "</dependencies>");
        jar("a", "7.1");
        assertEquals("7.1", versionOf(resolve(deps("a:7.1")), "sibling"));
    }

    @Test
    void resolve_aarDependencyWithoutVersion_takesTheVersionManagedForTheJar() throws IOException {
        // As androidx.media3:media3-cast: an aar dependency without version, managed without type by the Compose BOM
        pom("android-lib", "1.0", "<packaging>aar</packaging>");
        Files.writeString(versionDir("android-lib", "1.0").resolve("android-lib-1.0.aar"), "fake");
        pom("bom", "1", "<packaging>pom</packaging><dependencyManagement><dependencies>"
                + dep("android-lib", "1.0") + "</dependencies></dependencyManagement>");
        module("a", "1.0", "<dependencyManagement><dependencies>"
                        + "<dependency><groupId>" + g + "</groupId><artifactId>bom</artifactId><version>1</version>"
                        + "<type>pom</type><scope>import</scope></dependency></dependencies></dependencyManagement>",
                "<dependency><groupId>" + g + "</groupId><artifactId>android-lib</artifactId>"
                        + "<type>aar</type><scope>runtime</scope></dependency>");
        JkResolveResult result = resolve(deps("a:1.0"));
        assertFalse(result.getErrorReport().hasErrors(), result.getErrorReport().toString());
        assertTrue(fileNames(result).contains("android-lib-1.0.aar"), fileNames(result).toString());
    }

    @Test
    void resolve_importedBom_providesVersions_butOwnManagementWins() throws IOException {
        module("x", "1.0");
        module("y", "1.0");
        module("y", "2.0");
        pom("bom", "1", "<packaging>pom</packaging><dependencyManagement><dependencies>"
                + dep("x", "1.0") + dep("y", "1.0") + "</dependencies></dependencyManagement>");
        module("a", "1.0", "<dependencyManagement><dependencies>"
                + "<dependency><groupId>" + g + "</groupId><artifactId>bom</artifactId><version>1</version>"
                + "<type>pom</type><scope>import</scope></dependency>"
                + dep("y", "2.0") + "</dependencies></dependencyManagement>",
                dep("x", null), dep("y", null));
        JkResolveResult result = resolve(deps("a:1.0"));
        assertEquals("1.0", versionOf(result, "x"));
        assertEquals("2.0", versionOf(result, "y"));
    }

    @Test
    void resolve_testProvidedOptionalDependencies_areNotTransitive() throws IOException {
        module("t", "1.0");
        module("p", "1.0");
        module("o", "1.0");
        module("r", "1.0");
        module("a", "1.0", scoped("t", "1.0", "test"), scoped("p", "1.0", "provided"),
                "<dependency><groupId>" + g + "</groupId><artifactId>o</artifactId><version>1.0</version>"
                        + "<optional>true</optional></dependency>",
                scoped("r", "1.0", "runtime"));
        JkResolveResult result = resolve(JkQualifiedDependencySet.of().and("compile", g + ":a:1.0"));
        assertEquals(List.of("a-1.0.jar", "r-1.0.jar"), fileNames(result));
        assertEquals("runtime", confOf(result, "r"));
    }

    @Test
    void resolve_scope_isWidestOfAllOccurrences() throws IOException {
        module("x", "1.0");
        module("b", "1.0", dep("x", "1.0"));
        module("a", "1.0", scoped("x", "1.0", "runtime"), dep("b", "1.0"));
        JkResolveResult result = resolve(JkQualifiedDependencySet.of().and("compile", g + ":a:1.0"));
        assertEquals("compile", confOf(result, "x"));
    }

    @Test
    void resolve_exclusions_applyToDescendantsOnly() throws IOException {
        module("x", "1.0");
        module("y", "1.0");
        module("z", "1.0");
        module("b", "1.0", dep("x", "1.0"), dep("y", "1.0"));
        module("a", "1.0", "<dependency><groupId>" + g + "</groupId><artifactId>b</artifactId>"
                + "<version>1.0</version><exclusions><exclusion><groupId>" + g + "</groupId>"
                + "<artifactId>y</artifactId></exclusion></exclusions></dependency>", dep("z", "1.0"));
        JkDependencySet deps = JkDependencySet.of()
                .and(JkCoordinateDependency.of(g + ":a:1.0").andExclusion(g + ":x"))
                .and(g + ":z:1.0");
        JkResolveResult result = resolve(deps);
        assertEquals(List.of("a-1.0.jar", "b-1.0.jar", "z-1.0.jar"), fileNames(result));
    }

    @Test
    void resolve_wildcardExclusion() throws IOException {
        module("x", "1.0");
        module("b", "1.0", dep("x", "1.0"));
        module("a", "1.0", "<dependency><groupId>" + g + "</groupId><artifactId>b</artifactId>"
                + "<version>1.0</version><exclusions><exclusion><groupId>*</groupId>"
                + "<artifactId>*</artifactId></exclusion></exclusions></dependency>");
        assertEquals(List.of("a-1.0.jar", "b-1.0.jar"), fileNames(resolve(deps("a:1.0"))));
    }

    // As hadoop-client 3.4.1 for hadoop-common
    @Test
    void resolve_managedExclusions_ignoredWhenDependencyDeclaresExclusions() throws IOException {
        module("x", "1.0");
        module("y", "1.0");
        module("b", "1.0", dep("x", "1.0"), dep("y", "1.0"));
        String managedB = "<dependencyManagement><dependencies><dependency><groupId>" + g + "</groupId>"
                + "<artifactId>b</artifactId><version>1.0</version><exclusions><exclusion><groupId>" + g
                + "</groupId><artifactId>x</artifactId></exclusion></exclusions></dependency>"
                + "</dependencies></dependencyManagement>";
        module("a", "1.0", managedB, "<dependency><groupId>" + g + "</groupId><artifactId>b</artifactId>"
                + "<exclusions><exclusion><groupId>" + g + "</groupId><artifactId>y</artifactId></exclusion>"
                + "</exclusions></dependency>");
        module("c", "1.0", managedB, dep("b", null));
        assertEquals(List.of("a-1.0.jar", "b-1.0.jar", "x-1.0.jar"), fileNames(resolve(deps("a:1.0"))));
        assertEquals(List.of("b-1.0.jar", "c-1.0.jar", "y-1.0.jar"), fileNames(resolve(deps("c:1.0"))));
    }

    @Test
    void resolve_versionProvider_overridesTransitiveVersions() throws IOException {
        module("x", "1.0");
        module("x", "3.0");
        module("a", "1.0", dep("x", "1.0"));
        JkDependencySet deps = deps("a:1.0").withVersionProvider(JkVersionProvider.of(g + ":x", "3.0"));
        assertEquals("3.0", versionOf(resolve(deps), "x"));
    }

    @Test
    void resolve_versionRange_selectsHighestMatching() throws IOException {
        module("x", "1.0");
        module("x", "1.5");
        module("x", "2.0");
        metadata("x", "1.0", "1.5", "2.0");
        module("a", "1.0", dep("x", "[1.0,2.0)"));
        assertEquals("1.5", versionOf(resolve(deps("a:1.0")), "x"));
        assertEquals("1.5", versionOf(resolve(deps("x:1.+")), "x"));
        assertEquals("2.0", versionOf(resolve(deps("x:+")), "x"));
    }

    @Test
    void resolve_relocation_isFollowed() throws IOException {
        module("new-name", "2.0");
        pom("old-name", "2.0", "<distributionManagement><relocation><artifactId>new-name</artifactId>"
                + "</relocation></distributionManagement>");
        module("a", "1.0", dep("old-name", "2.0"));
        assertEquals(List.of("a-1.0.jar", "new-name-2.0.jar"), fileNames(resolve(deps("a:1.0"))));
    }

    @Test
    void resolve_pomPackaging_withoutJar_isFine() throws IOException {
        module("x", "1.0");
        pom("aggregate", "1.0", "<packaging>pom</packaging><dependencies>" + dep("x", "1.0") + "</dependencies>");
        JkResolveResult result = resolve(deps("aggregate:1.0"));
        assertFalse(result.getErrorReport().hasErrors(), result.getErrorReport().toString());
        assertEquals(List.of("x-1.0.jar"), fileNames(result));
    }

    @Test
    void resolve_aarPackaging_withoutDeclaredType_fetchesTheAar() throws IOException {
        module("x", "1.0");
        pom("android-lib", "1.0", "<packaging>aar</packaging><dependencies>" + dep("x", "1.0")
                + "</dependencies>");
        Files.writeString(versionDir("android-lib", "1.0").resolve("android-lib-1.0.aar"), "fake");
        module("a", "1.0", dep("android-lib", "1.0"));

        // Required by a POM without <type>, and declared directly without type
        for (String declared : List.of("a:1.0", "android-lib:1.0")) {
            JkResolveResult result = resolve(deps(declared));
            assertFalse(result.getErrorReport().hasErrors(), result.getErrorReport().toString());
            assertTrue(fileNames(result).contains("android-lib-1.0.aar"), fileNames(result).toString());
            assertTrue(fileNames(result).contains("x-1.0.jar"), fileNames(result).toString());
        }
    }

    @Test
    void resolve_aarPackaging_withJarAndAar_fetchesTheJar_unlessAarIsPreferred() throws IOException {
        // As com.github.bumptech.glide:glide, publishing a jar of its classes and the aar
        pom("android-lib", "1.0", "<packaging>aar</packaging>");
        jar("android-lib", "1.0");
        Files.writeString(versionDir("android-lib", "1.0").resolve("android-lib-1.0.aar"), "fake");
        JkQualifiedDependencySet deps = JkQualifiedDependencySet.of(deps("android-lib:1.0"));

        assertEquals(List.of("android-lib-1.0.jar"), fileNames(resolve(deps)));
        JkResolutionParameters parameters = JkResolutionParameters.of().setPreferredPackagings("aar");
        assertEquals(List.of("android-lib-1.0.aar"), fileNames(resolver().resolve(null, deps, parameters)));
        // Kept by a copy
        assertEquals(List.of("android-lib-1.0.aar"), fileNames(resolver().resolve(null, deps, parameters.copy())));
    }

    @Test
    void resolve_aarPackaging_withAndWithoutDeclaredType_selectsOneVersion() throws IOException {
        for (String version : List.of("1.0", "2.0")) {
            pom("android-lib", version, "<packaging>aar</packaging>");
            Files.writeString(versionDir("android-lib", version).resolve("android-lib-" + version + ".aar"), "fake");
        }
        String typed = "<dependency><groupId>" + g + "</groupId><artifactId>android-lib</artifactId>"
                + "<version>1.0</version><type>aar</type></dependency>";
        module("a", "1.0", typed);
        module("b", "1.0", dep("android-lib", "2.0"));

        // The untyped dependency resolves to the aar: both are the same artifact, in one version only
        List<String> files = fileNames(resolve(deps("a:1.0", "b:1.0")));
        assertEquals(1, files.stream().filter(name -> name.startsWith("android-lib-")).count(), files.toString());
    }

    @Test
    void resolve_kotlinMultiplatformRoot_addsTheModuleOfThePlatform() throws IOException {
        // As androidx.annotation:annotation: an empty jar, the platform modules only in the Gradle module metadata
        pom("kmp-lib", "1.0", "<!-- " + PomLoader.GRADLE_METADATA_MARKER + " -->");
        jar("kmp-lib", "1.0");
        Files.writeString(versionDir("kmp-lib", "1.0").resolve("kmp-lib-1.0.module"), """
                {"formatVersion": "1.1", "variants": [
                  {"name": "metadataApiElements", "attributes": {"org.jetbrains.kotlin.platform.type": "common"},
                   "files": [{"name": "kmp-lib-metadata-1.0.jar"}]},
                  {"name": "jvmRuntimeElements-published", "attributes": {"org.gradle.usage": "java-runtime",
                   "org.jetbrains.kotlin.platform.type": "jvm"},
                   "available-at": {"url": "../../kmp-lib-jvm/1.0/kmp-lib-jvm-1.0.module",
                                    "group": "%s", "module": "kmp-lib-jvm", "version": "1.0"}},
                  {"name": "androidDebugRuntimeElements-published", "attributes": {"org.gradle.usage": "java-runtime",
                   "org.jetbrains.kotlin.platform.type": "androidJvm"},
                   "available-at": {"group": "%s", "module": "kmp-lib-android-debug", "version": "1.0"}},
                  {"name": "androidReleaseRuntimeElements-published", "attributes": {"org.gradle.usage":
                   "java-runtime", "org.jetbrains.kotlin.platform.type": "androidJvm"},
                   "available-at": {"group": "%s", "module": "kmp-lib-android", "version": "1.0"}}
                ]}
                """.formatted(g, g, g));
        module("kmp-lib-jvm", "1.0");
        pom("kmp-lib-android", "1.0", "<packaging>aar</packaging>");
        Files.writeString(versionDir("kmp-lib-android", "1.0").resolve("kmp-lib-android-1.0.aar"), "fake");
        module("a", "1.0", dep("kmp-lib", "1.0"));

        // As Gradle: the module of the platform replaces the root module, whose artifact holds the metadata only
        assertEquals(List.of("a-1.0.jar", "kmp-lib-jvm-1.0.jar"), fileNames(resolve(deps("a:1.0"))));

        JkResolveResult android = resolver().resolve(null, JkQualifiedDependencySet.of(deps("a:1.0")),
                JkResolutionParameters.of().setKotlinPlatforms(JkResolutionParameters.KOTLIN_PLATFORM_ANDROID,
                        JkResolutionParameters.KOTLIN_PLATFORM_JVM));
        assertFalse(android.getErrorReport().hasErrors(), android.getErrorReport().toString());
        assertEquals(List.of("a-1.0.jar", "kmp-lib-android-1.0.aar"), fileNames(android));

        // The tree tells the module used
        assertTrue(resolve(deps("a:1.0")).getDependencyTree().toStringTree()
                .contains(":kmp-lib:1.0 [JVM variant: kmp-lib-jvm]"));
        assertTrue(android.getDependencyTree().toStringTree().contains(":kmp-lib:1.0 [Android variant: kmp-lib-android]"));
    }

    @Test
    void resolve_kotlinMultiplatformRootWithoutArtifact_isNotAnError() throws IOException {
        // As androidx.compose.runtime:runtime:1.5.4: no artifact, a POM depending on the Android module, required
        // with <type>aar</type>
        module("lib-android", "1.0");
        pom("kmp-root", "1.0", "<!-- " + PomLoader.GRADLE_METADATA_MARKER + " --><dependencies>"
                + dep("lib-android", "1.0") + "</dependencies>");
        String typed = "<dependency><groupId>" + g + "</groupId><artifactId>kmp-root</artifactId>"
                + "<version>1.0</version><type>aar</type></dependency>";
        module("a", "1.0", typed);

        JkResolveResult result = resolve(deps("a:1.0", "kmp-root:1.0"));
        assertFalse(result.getErrorReport().hasErrors(), result.getErrorReport().toString());
        assertEquals(List.of("a-1.0.jar", "lib-android-1.0.jar"), fileNames(result));

        // Without the Gradle metadata marker, a missing artifact is still an error
        pom("plain", "1.0", "");
        assertTrue(resolve(deps("plain:1.0")).getErrorReport().hasErrors());
    }

    @Test
    void resolve_kotlinMultiplatformRootDependingOnJvmModule_usesThePreferredPlatformOnly() throws IOException {
        // As androidx.compose.runtime:runtime-annotation: the POM depends on the JVM module, for Maven users. As
        // androidx.room:room-runtime, it also depends on modules that only other platforms need (x): left out, as
        // in Gradle
        pom("ann", "1.0", "<!-- " + PomLoader.GRADLE_METADATA_MARKER + " --><dependencies>"
                + dep("ann-jvm", "1.0") + dep("x", "1.0") + "</dependencies>");
        jar("ann", "1.0");
        Files.writeString(versionDir("ann", "1.0").resolve("ann-1.0.module"), """
                {"variants": [
                  {"name": "jvmRuntimeElements-published", "attributes": {"org.gradle.usage": "java-runtime",
                   "org.jetbrains.kotlin.platform.type": "jvm"},
                   "available-at": {"group": "%s", "module": "ann-jvm", "version": "1.0"}},
                  {"name": "androidRuntimeElements-published", "attributes": {"org.gradle.usage": "java-runtime",
                   "org.jetbrains.kotlin.platform.type": "androidJvm"},
                   "available-at": {"group": "%s", "module": "ann-android", "version": "1.0"}}
                ]}
                """.formatted(g, g));
        module("ann-jvm", "1.0");
        module("ann-android", "1.0", dep("y", "1.0"));
        module("x", "1.0");
        module("y", "1.0");

        assertEquals(List.of("ann-jvm-1.0.jar"), fileNames(resolve(deps("ann:1.0"))));
        JkResolveResult android = resolver().resolve(null, JkQualifiedDependencySet.of(deps("ann:1.0")),
                JkResolutionParameters.of().setKotlinPlatforms(JkResolutionParameters.KOTLIN_PLATFORM_ANDROID));
        assertEquals(List.of("ann-android-1.0.jar", "y-1.0.jar"), fileNames(android));
    }

    @Test
    void resolve_moduleOfAnotherPlatform_isReplacedByTheOneOfThePreferredPlatform() throws IOException {
        checkModuleOfAnotherPlatform("\"org.jetbrains.kotlin.platform.type\": \"androidJvm\"");
    }

    @Test
    void resolve_androidVariantWithJvmPlatform_isToldApartByItsEnvironment() throws IOException {
        checkModuleOfAnotherPlatform(
                "\"org.jetbrains.kotlin.platform.type\": \"jvm\", \"org.gradle.jvm.environment\": \"android\"");
    }

    private void checkModuleOfAnotherPlatform(String androidAttributes) throws IOException {
        // As androidx.datastore:datastore-preferences:1.1.7: 'prefs' leads to the Android module of 'core', and to
        // its JVM one through the POM of a library without Android module. They hold the same classes.
        String marker = "<!-- " + PomLoader.GRADLE_METADATA_MARKER + " -->";
        pom("core", "1.0", marker);
        Files.writeString(versionDir("core", "1.0").resolve("core-1.0.module"), """
                {"component": {"group": "%s", "module": "core", "version": "1.0"}, "variants": [
                  {"name": "jvmRuntimeElements-published", "attributes": {"org.gradle.usage": "java-runtime",
                   "org.jetbrains.kotlin.platform.type": "jvm"},
                   "available-at": {"group": "%s", "module": "core-jvm", "version": "1.0"}},
                  {"name": "androidRuntimeElements-published", "attributes": {"org.gradle.usage": "java-runtime",
                   %s},
                   "available-at": {"group": "%s", "module": "core-android", "version": "1.0"}}
                ]}
                """.formatted(g, g, androidAttributes, g));
        for (String platform : List.of("jvm", "android")) {
            String name = "core-" + platform;
            pom(name, "1.0", marker + "<dependencies>" + dep("only-" + platform, "1.0") + "</dependencies>");
            jar(name, "1.0");
            Files.writeString(versionDir(name, "1.0").resolve(name + "-1.0.module"), """
                    {"component": {"url": "../../core/1.0/core-1.0.module", "group": "%s", "module": "core",
                     "version": "1.0"}, "variants": [{"name": "runtimeElements",
                     "attributes": {"org.gradle.usage": "java-runtime"}, "files": []}]}
                    """.formatted(g));
            module("only-" + platform, "1.0");
        }
        module("jvm-lib", "1.0", dep("core-jvm", "1.0"));
        module("prefs", "1.0", dep("core-android", "1.0"), dep("jvm-lib", "1.0"));
        JkResolutionParameters android = JkResolutionParameters.of().setKotlinPlatforms(
                JkResolutionParameters.KOTLIN_PLATFORM_ANDROID, JkResolutionParameters.KOTLIN_PLATFORM_JVM);

        List<String> expected = List.of("core-android-1.0.jar", "jvm-lib-1.0.jar", "only-android-1.0.jar");
        assertEquals(expected, fileNames(resolver().resolve(null,
                JkQualifiedDependencySet.of(deps("jvm-lib:1.0")), android)));
        assertEquals(List.of("core-android-1.0.jar", "jvm-lib-1.0.jar", "only-android-1.0.jar", "prefs-1.0.jar"),
                fileNames(resolver().resolve(null, JkQualifiedDependencySet.of(deps("prefs:1.0")), android)));

        // Else the tree would let think that the JVM module is used, next to the Android one
        String tree = resolver().resolve(null, JkQualifiedDependencySet.of(deps("prefs:1.0")), android)
                .getDependencyTree().toStringTree();
        assertTrue(tree.contains(":core-jvm:1.0 [Android variant: core-android]"), tree);
        assertFalse(tree.contains(":core-android:1.0 ["), tree);

        // On the JVM, nothing changes, and a module declared directly is kept
        assertEquals(List.of("core-jvm-1.0.jar", "jvm-lib-1.0.jar", "only-jvm-1.0.jar"),
                fileNames(resolve(deps("jvm-lib:1.0"))));
        assertEquals(List.of("core-jvm-1.0.jar", "only-jvm-1.0.jar"), fileNames(resolver().resolve(null,
                JkQualifiedDependencySet.of(deps("core-jvm:1.0")), android)));
    }

    @Test
    void resolve_platformModule_raisesAnOlderOccurrenceOfItsRootModule() throws IOException {
        // As androidx.room:room-runtime-android, depending on annotation-jvm:1.9.1, and core-runtime on
        // annotation:1.1.0, published before annotation was a Kotlin Multiplatform library
        String marker = "<!-- " + PomLoader.GRADLE_METADATA_MARKER + " -->";
        module("ann", "1.0");
        pom("ann", "2.0", marker);
        Files.writeString(versionDir("ann", "2.0").resolve("ann-2.0.module"), """
                {"component": {"group": "%s", "module": "ann", "version": "2.0"}, "variants": [
                  {"name": "jvmRuntimeElements-published", "attributes": {"org.gradle.usage": "java-runtime",
                   "org.jetbrains.kotlin.platform.type": "jvm"},
                   "available-at": {"group": "%s", "module": "ann-jvm", "version": "2.0"}}
                ]}
                """.formatted(g, g));
        pom("ann-jvm", "2.0", marker);
        jar("ann-jvm", "2.0");
        Files.writeString(versionDir("ann-jvm", "2.0").resolve("ann-jvm-2.0.module"), """
                {"component": {"url": "../../ann/2.0/ann-2.0.module", "group": "%s", "module": "ann",
                 "version": "2.0"}, "variants": [{"name": "jvmRuntimeElements-published",
                 "attributes": {"org.gradle.usage": "java-runtime"}, "files": []}]}
                """.formatted(g));
        module("runtime", "1.0", dep("ann-jvm", "2.0"));
        module("core", "1.0", dep("ann", "1.0"));

        assertEquals(List.of("ann-jvm-2.0.jar", "core-1.0.jar", "runtime-1.0.jar"),
                fileNames(resolve(deps("runtime:1.0", "core:1.0"))));
    }

    @Test
    void resolve_platformModule_raisesItsRootModuleInAnyOrder_butADirectVersionWins() throws IOException {
        // As the previous test, with the platform module and the older root module met in both orders, and the
        // root module declared directly
        String marker = "<!-- " + PomLoader.GRADLE_METADATA_MARKER + " -->";
        module("ann", "1.0");
        pom("ann", "2.0", marker);
        jar("ann", "2.0");
        Files.writeString(versionDir("ann", "2.0").resolve("ann-2.0.module"), """
                {"variants": [
                  {"name": "jvmRuntimeElements-published", "attributes": {"org.gradle.usage": "java-runtime",
                   "org.jetbrains.kotlin.platform.type": "jvm"},
                   "available-at": {"group": "%s", "module": "ann-jvm", "version": "2.0"}}
                ]}
                """.formatted(g));
        pom("ann-jvm", "2.0", marker);
        jar("ann-jvm", "2.0");
        Files.writeString(versionDir("ann-jvm", "2.0").resolve("ann-jvm-2.0.module"), """
                {"formatVersion": "1.1",
                 "component": {"url": "../../ann/2.0/ann-2.0.module", "group": "%s", "module": "ann",
                               "version": "2.0"},
                 "variants": [{"name": "jvmRuntimeElements-published", "attributes": {"org.gradle.usage":
                               "java-runtime", "org.jetbrains.kotlin.platform.type": "jvm"}}]}
                """.formatted(g));
        module("room", "1.0", dep("ann-jvm", "2.0"), dep("core", "1.0"));
        module("core", "1.0", dep("ann", "1.0"));

        List<String> expected = List.of("ann-jvm-2.0.jar", "core-1.0.jar", "room-1.0.jar");
        assertEquals(expected, fileNames(resolve(deps("room:1.0"))));
        assertEquals(expected, fileNames(resolve(deps("core:1.0", "room:1.0"))));

        // A direct version still wins
        assertEquals(List.of("ann-1.0.jar", "ann-jvm-2.0.jar", "core-1.0.jar", "room-1.0.jar"),
                fileNames(resolve(deps("room:1.0", "ann:1.0"))));
    }

    @Test
    void resolve_gradleConstraints_alignTheVersionsOfModulesInTheGraph() throws IOException {
        // As androidx.activity:activity:1.11.0, whose Gradle module metadata requires activity-ktx 1.11.0
        String marker = "<!-- " + PomLoader.GRADLE_METADATA_MARKER + " -->";
        pom("lib", "2.0", marker);
        jar("lib", "2.0");
        Files.writeString(versionDir("lib", "2.0").resolve("lib-2.0.module"), """
                {"formatVersion": "1.1", "variants": [
                  {"name": "sourcesElements", "attributes": {"org.gradle.category": "documentation",
                   "org.gradle.usage": "java-runtime"},
                   "dependencyConstraints": [{"group": "%s", "module": "lib-ktx", "version": {"requires": "3.0"}}]},
                  {"name": "runtimeElements", "attributes": {"org.gradle.category": "library",
                   "org.gradle.usage": "java-runtime"},
                   "dependencyConstraints": [
                     {"group": "%s", "module": "lib-ktx", "version": {"requires": "2.0"}},
                     {"group": "%s", "module": "absent", "version": {"requires": "1.0"}},
                     {"group": "%s", "module": "other", "version": {"requires": "[1.0, 3["}}]}
                ]}
                """.formatted(g, g, g, g));
        module("lib-ktx", "1.0");
        module("lib-ktx", "2.0");
        module("lib-ktx", "3.0");
        module("other", "1.0", dep("lib-ktx", "1.0"));

        List<String> files = fileNames(resolve(deps("lib:2.0", "other:1.0")));
        assertEquals(List.of("lib-2.0.jar", "lib-ktx-2.0.jar", "other-1.0.jar"), files.stream().sorted().toList());

        // A direct version still wins
        files = fileNames(resolve(deps("lib:2.0", "lib-ktx:1.0")));
        assertEquals(List.of("lib-2.0.jar", "lib-ktx-1.0.jar"), files.stream().sorted().toList());
    }

    @Test
    void resolve_dependencyManagementOfPomWithGradleMetadata_hasNoEffectOutsideItsSubtree() throws IOException {
        // As jackson-databind, built with Maven, whose parent imports junit-bom for its own tests: Gradle reads the
        // constraints of the .module only
        String marker = "<!-- " + PomLoader.GRADLE_METADATA_MARKER + " -->";
        pom("maven-lib", "2.0", marker + "<dependencyManagement><dependencies>" + dep("lib-ktx", "2.0")
                + "</dependencies></dependencyManagement>");
        jar("maven-lib", "2.0");
        Files.writeString(versionDir("maven-lib", "2.0").resolve("maven-lib-2.0.module"),
                "{\"variants\": [{\"name\": \"runtimeElements\", \"attributes\": "
                        + "{\"org.gradle.usage\": \"java-runtime\"}, \"files\": []}]}");
        module("lib-ktx", "1.0");
        module("lib-ktx", "2.0");
        module("other", "1.0", dep("lib-ktx", "1.0"));

        List<String> files = fileNames(resolve(deps("maven-lib:2.0", "other:1.0")));
        assertEquals(List.of("lib-ktx-1.0.jar", "maven-lib-2.0.jar", "other-1.0.jar"), files.stream().sorted().toList());
    }

    @Test
    void resolve_gradleMetadataWithoutPlatformModule_keepsThePomDependencies() throws IOException {
        pom("gradle-lib", "1.0", "<!-- " + PomLoader.GRADLE_METADATA_MARKER + " -->");
        jar("gradle-lib", "1.0");
        Files.writeString(versionDir("gradle-lib", "1.0").resolve("gradle-lib-1.0.module"),
                "{\"variants\": [{\"name\": \"runtimeElements\", \"attributes\": {}, \"files\": []}]}");
        pom("other-lib", "1.0", "<!-- " + PomLoader.GRADLE_METADATA_MARKER + " -->");
        jar("other-lib", "1.0");  // no .module file
        assertEquals(List.of("gradle-lib-1.0.jar", "other-lib-1.0.jar"),
                fileNames(resolve(deps("gradle-lib:1.0", "other-lib:1.0"))));
    }

    @Test
    void resolve_aarPackaging_prefersAnExistingJar() throws IOException {
        pom("android-lib", "1.0", "<packaging>aar</packaging>");
        jar("android-lib", "1.0");
        Files.writeString(versionDir("android-lib", "1.0").resolve("android-lib-1.0.aar"), "fake");
        assertEquals(List.of("android-lib-1.0.jar"), fileNames(resolve(deps("android-lib:1.0"))));
    }

    @Test
    void resolve_missingArtifact_reportsTriedRepositories() throws IOException {
        pom("a", "1.0", "");
        JkResolveResult result = resolve(deps("a:1.0"));
        assertTrue(result.getErrorReport().hasErrors());
        String report = result.getErrorReport().toString();
        assertTrue(report.contains("a-1.0.jar"), report);
        assertTrue(report.contains("not found"), report);
    }

    @Test
    void resolve_classifierAndNonTransitiveDependency() throws IOException {
        module("x", "1.0");
        module("a", "1.0", dep("x", "1.0"));
        Files.writeString(versionDir("a", "1.0").resolve("a-1.0-linux.jar"), "fake");
        JkResolveResult result = resolve(deps("a:linux:1.0"));
        assertEquals(List.of("a-1.0-linux.jar"), fileNames(result));
        JkDependencySet transitive = JkDependencySet.of()
                .and(JkCoordinateDependency.of(g + ":a:linux:1.0").withTransitivity(JkTransitivity.RUNTIME));
        assertEquals(List.of("a-1.0-linux.jar", "x-1.0.jar"), fileNames(resolve(transitive)));
    }

    @Test
    void resolve_compileTransitivity_skipsRuntimeDependencies() throws IOException {
        module("c", "1.0");
        module("r", "1.0");
        module("a", "1.0", dep("c", "1.0"), scoped("r", "1.0", "runtime"));
        JkDependencySet deps = JkDependencySet.of()
                .and(JkCoordinateDependency.of(g + ":a:1.0").withTransitivity(JkTransitivity.COMPILE));
        assertEquals(List.of("a-1.0.jar", "c-1.0.jar"), fileNames(resolve(deps)));
    }

    @Test
    void of_ivyEngineProperty_ignored_returnsNativeResolver() {
        String previous = System.getProperty(DependencyResolver.ENGINE_PROPERTY);
        try {
            System.setProperty(DependencyResolver.ENGINE_PROPERTY, "ivy");
            assertInstanceOf(NativeDependencyResolver.class, DependencyResolver.of(JkRepoSet.of()));
        } finally {
            if (previous == null) {
                System.clearProperty(DependencyResolver.ENGINE_PROPERTY);
            } else {
                System.setProperty(DependencyResolver.ENGINE_PROPERTY, previous);
            }
        }
    }

    // ---------------------------------------- helpers ---------------------------------------------

    private JkResolveResult resolve(JkDependencySet deps) {
        return resolve(JkQualifiedDependencySet.of(deps));
    }

    private JkResolveResult resolve(JkQualifiedDependencySet deps) {
        return resolver().resolve(null, deps, JkResolutionParameters.of());
    }

    private JkResolveResult resolve(JkDependencySet deps, JkConflictResolver conflictResolver) {
        return resolver().resolve(null, JkQualifiedDependencySet.of(deps),
                JkResolutionParameters.of().setConflictResolver(conflictResolver));
    }

    private JkResolveResult resolveNearest(JkDependencySet deps) {
        return resolver().resolveAsMaven(null, JkQualifiedDependencySet.of(deps));
    }

    private NativeDependencyResolver resolver() {
        return NativeDependencyResolver.of(JkRepo.of(repoDir).toSet(), cacheDir);
    }

    private JkDependencySet deps(String... artifactAndVersions) {
        JkDependencySet result = JkDependencySet.of();
        for (String item : artifactAndVersions) {
            result = result.and(g + ":" + item);
        }
        return result;
    }

    private static List<String> fileNames(JkResolveResult result) {
        return result.getFiles().toList().stream()
                .map(path -> path.getFileName().toString())
                .sorted()
                .collect(Collectors.toList());
    }

    private String versionOf(JkResolveResult result, String artifactId) {
        JkResolvedDependencyNode node = result.getDependencyTree().findFirst(JkModuleId.of(g, artifactId)).orElse(null);
        assertNotNull(node, artifactId + " not found in " + result.getDependencyTree().toStringTree());
        return node.getModuleInfo().getResolvedVersion().getValue();
    }

    private String confOf(JkResolveResult result, String artifactId) {
        JkResolvedDependencyNode node = result.getDependencyTree().findFirst(JkModuleId.of(g, artifactId)).orElse(null);
        return node.getModuleInfo().getRootConfigurations().iterator().next();
    }

    private String dep(String artifactId, String version) {
        String versionEl = version == null ? "" : "<version>" + version + "</version>";
        return "<dependency><groupId>" + g + "</groupId><artifactId>" + artifactId + "</artifactId>"
                + versionEl + "</dependency>";
    }

    private String scoped(String artifactId, String version, String scope) {
        return "<dependency><groupId>" + g + "</groupId><artifactId>" + artifactId + "</artifactId>"
                + "<version>" + version + "</version><scope>" + scope + "</scope></dependency>";
    }

    private String parent(String artifactId, String version) {
        return "<parent><groupId>" + g + "</groupId><artifactId>" + artifactId + "</artifactId><version>"
                + version + "</version></parent>";
    }

    // Writes a POM and a jar. Items starting with '<dependencyManagement>' go outside <dependencies>.
    private void module(String artifactId, String version, String... items) throws IOException {
        StringBuilder outside = new StringBuilder();
        StringBuilder deps = new StringBuilder();
        for (String item : items) {
            if (item.startsWith("<dependencyManagement>")) {
                outside.append(item);
            } else {
                deps.append(item);
            }
        }
        pom(artifactId, version, outside + "<dependencies>" + deps + "</dependencies>");
        jar(artifactId, version);
    }

    private void pom(String artifactId, String version, String content) throws IOException {
        String effectiveVersion = version == null ? "5" : version;
        String versionEl = version == null ? "" : "<version>" + version + "</version>";
        String groupEl = content.contains("<parent>") ? "" : "<groupId>" + g + "</groupId>";
        String pom = "<project><modelVersion>4.0.0</modelVersion>" + groupEl + "<artifactId>" + artifactId
                + "</artifactId>" + versionEl + content + "</project>";
        Files.writeString(versionDir(artifactId, effectiveVersion).resolve(artifactId + "-" + effectiveVersion
                + ".pom"), pom);
    }

    private void jar(String artifactId, String version) throws IOException {
        Files.writeString(versionDir(artifactId, version).resolve(artifactId + "-" + version + ".jar"), "fake");
    }

    private void metadata(String artifactId, String... versions) throws IOException {
        StringBuilder sb = new StringBuilder("<metadata><versioning><versions>");
        for (String version : versions) {
            sb.append("<version>").append(version).append("</version>");
        }
        sb.append("</versions></versioning></metadata>");
        Files.writeString(versionDir(artifactId, versions[0]).getParent().resolve("maven-metadata.xml"),
                sb.toString());
    }

    private Path versionDir(String artifactId, String version) throws IOException {
        Path dir = repoDir.resolve(g.replace('.', '/')).resolve(artifactId).resolve(version);
        Files.createDirectories(dir);
        return dir;
    }

}
