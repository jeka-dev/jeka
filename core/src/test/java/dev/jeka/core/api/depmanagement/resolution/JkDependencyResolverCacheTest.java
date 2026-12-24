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

package dev.jeka.core.api.depmanagement.resolution;

import dev.jeka.core.internal.depmanagement.engine.DependencyResolver;
import dev.jeka.core.api.depmanagement.JkCoordinate;
import dev.jeka.core.api.depmanagement.JkDependencySet;
import dev.jeka.core.api.depmanagement.JkFileSystemDependency;
import dev.jeka.core.api.depmanagement.JkRepo;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.system.JkInfo;
import dev.jeka.core.api.system.JkInfoTestAccess;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.UnaryOperator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JkDependencyResolverCacheTest {

    private Path repoDir;

    private String group;

    @BeforeEach
    void setUp() throws IOException {
        repoDir = Files.createTempDirectory("jk-cache-repo");
        group = "org.example.cache" + System.nanoTime();  // avoid cached modules of previous runs
        writeModule("lib", "1.0", "jar", "");
        writeModule("bom", "1.0", "pom", String.format("<dependencyManagement><dependencies><dependency>"
                + "<groupId>%s</groupId><artifactId>lib</artifactId><version>1.0</version>"
                + "</dependency></dependencies></dependencyManagement>", group));
    }

    @AfterEach
    void tearDown() {
        JkPathTree.of(repoDir).deleteRoot();
    }

    // The cache was read with the requested dependencies but written with the ones whose BOM dependency was turned
    // into a version provider, so it never hit for a dependency set containing a BOM.
    @Test
    void resolve_inMemoryCacheWithBomDependency_secondCallHitsCache() {
        JkDependencyResolver resolver = resolver().setUseInMemoryCache(true);
        JkDependencySet deps = JkDependencySet.of().and(group + ":bom:1.0@pom").and(group + ":lib");

        JkResolveResult first = resolver.resolve(deps);
        JkResolveResult second = resolver.resolve(deps);

        assertEquals("lib-1.0.jar", first.getFiles().toList().getFirst().getFileName().toString());
        assertSame(first, second);
    }

    @Test
    void resolve_inMemoryCacheWithoutBom_secondCallHitsCache() {
        JkDependencyResolver resolver = resolver().setUseInMemoryCache(true);
        JkDependencySet deps = JkDependencySet.of().and(group + ":lib:1.0");

        assertSame(resolver.resolve(deps), resolver.resolve(deps));
    }

    // The cache was keyed on the dependencies only: the result of the first parameters was returned for the others
    @Test
    void resolve_inMemoryCacheOtherParams_resolvesAgain() {
        JkDependencyResolver resolver = resolver().setUseInMemoryCache(true);
        JkDependencySet deps = JkDependencySet.of().and(group + ":lib:1.0");
        JkResolveResult first = resolver.resolve(deps, JkResolutionParameters.of());

        for (UnaryOperator<JkResolutionParameters> change : paramChanges()) {
            JkResolveResult changed = resolver.resolve(deps, change.apply(JkResolutionParameters.of()));
            assertNotSame(first, changed);
            assertSame(changed, resolver.resolve(deps, change.apply(JkResolutionParameters.of())));
        }

        // Equal parameters hit the cache, whatever the instance
        assertSame(first, resolver.resolve(deps, JkResolutionParameters.of()));
    }

    // The default parameters are mutable: they may change between two resolutions
    @Test
    void resolve_inMemoryCacheDefaultParamsModified_resolvesAgain() {
        JkDependencyResolver resolver = resolver().setUseInMemoryCache(true);
        JkDependencySet deps = JkDependencySet.of().and(group + ":lib:1.0");
        JkResolveResult first = resolver.resolve(deps);

        resolver.getDefaultParams().setConflictResolver(JkResolutionParameters.JkConflictResolver.STRICT);
        assertNotSame(first, resolver.resolve(deps));
    }

    // A conflict accepted by the first resolution was accepted by the strict one too
    @Test
    void resolve_inMemoryCacheThenStrict_failsOnConflict() throws IOException {
        writeModule("lib", "2.0", "jar", "");
        writeModule("user1", "1.0", "jar", dependencyOnLib("1.0"));
        writeModule("user2", "1.0", "jar", dependencyOnLib("2.0"));
        JkDependencyResolver resolver = resolver().setUseInMemoryCache(true);
        JkDependencySet deps = JkDependencySet.of().and(group + ":user1:1.0").and(group + ":user2:1.0");

        resolver.resolve(deps);

        JkResolutionParameters strict = JkResolutionParameters.of()
                .setConflictResolver(JkResolutionParameters.JkConflictResolver.STRICT);
        assertThrows(IllegalStateException.class, () -> resolver.resolve(deps, strict));
    }

    // A resolution tolerating errors, as the one of the IDE support, hid the missing dependency from the next ones
    @Test
    void resolve_inMemoryCacheOfTolerantResolution_nextOneFailsOnMissingDependency() {
        JkDependencyResolver resolver = resolver().setUseInMemoryCache(true);
        JkDependencySet deps = JkDependencySet.of().and(group + ":missing:1.0");

        JkResolveResult tolerant = resolver.resolve(deps,
                JkResolutionParameters.of().setFailOnDependencyResolutionError(false));

        assertTrue(tolerant.getErrorReport().hasErrors());
        assertThrows(IllegalStateException.class, () -> resolver.resolve(deps));
    }

    @Test
    void setModuleHolder_inMemoryCache_nextTreeHasTheNewRoot() {
        JkDependencyResolver resolver = resolver().setUseInMemoryCache(true);
        JkDependencySet deps = JkDependencySet.of().and(group + ":lib:1.0");
        resolver.resolve(deps);

        JkCoordinate holder = JkCoordinate.of(group + ":holder:1.0");
        resolver.setModuleHolder(holder);
        assertEquals(holder.getModuleId(),
                resolver.resolve(deps).getDependencyTree().getModuleInfo().getModuleId());
    }

    @Test
    void resolve_noInMemoryCache_resolvesAgain() {
        JkDependencyResolver resolver = resolver();
        JkDependencySet deps = JkDependencySet.of().and(group + ":lib:1.0");

        assertNotSame(resolver.resolve(deps), resolver.resolve(deps));
    }

    // A cache hit used to skip the customizers.
    @Test
    void resolve_inMemoryCacheHit_customizersStillApplied() {
        JkDependencyResolver resolver = resolver().setUseInMemoryCache(true);
        JkDependencySet deps = JkDependencySet.of().and(group + ":lib:1.0");
        AtomicInteger calls = new AtomicInteger();
        JkResolutionParameters params = JkResolutionParameters.of();
        params.addResolveResultCustomizer(result -> {
            calls.incrementAndGet();
            return result;
        });

        resolver.resolve(deps, params);
        resolver.resolve(deps, params);

        assertEquals(2, calls.get());
    }

    @Test
    void resolveFiles_fileSystemCacheWithCustomizer_resolvesAgain() throws IOException {
        JkDependencyResolver resolver = resolver().setUseFileSystemCache(true)
                .setFileSystemCacheDir(Files.createTempDirectory("jk-fs-cache"));
        AtomicInteger calls = new AtomicInteger();
        JkResolutionParameters params = JkResolutionParameters.of();
        params.addResolveResultCustomizer(result -> {
            calls.incrementAndGet();
            return result;
        });
        JkDependencySet deps = JkDependencySet.of().and(group + ":lib:1.0");

        resolver.resolveFiles(null, deps, params);
        resolver.resolveFiles(null, deps, params);

        assertEquals(2, calls.get());
    }

    @Test
    void resolveFiles_fileSystemCacheWithCacheableCustomizer_readsCustomizedFilesFromCache() throws IOException {
        JkDependencyResolver resolver = resolver().setUseFileSystemCache(true)
                .setFileSystemCacheDir(Files.createTempDirectory("jk-fs-cache"));
        Path customized = Files.writeString(repoDir.resolve("customized.jar"), "customized");
        AtomicInteger calls = new AtomicInteger();
        JkResolutionParameters params = JkResolutionParameters.of().setCustomizedFilesCacheable(true);
        params.addResolveResultCustomizer(result -> {
            calls.incrementAndGet();
            return JkResolveResult.of(JkResolvedDependencyNode.ofRoot(List.of(JkResolvedDependencyNode.ofFileDep(
                    JkFileSystemDependency.of(List.of(customized)), Set.of()))), result.getErrorReport());
        });
        JkDependencySet deps = JkDependencySet.of().and(group + ":lib:1.0");

        List<Path> first = resolver.resolveFiles(null, deps, params);
        List<Path> second = resolver.resolveFiles(null, deps, params);

        assertEquals(List.of(customized), first);
        assertEquals(first, second);
        assertEquals(1, calls.get());

        // A customized file removed, as outdated: resolved and customized again
        Files.delete(customized);
        resolver.resolveFiles(null, deps, params);
        assertEquals(2, calls.get());
    }

    // The cached classpath was keyed on the dependencies only: after a change of repositories, it was still used
    @Test
    void resolveFiles_fileSystemCacheOtherRepos_resolvesAgain() throws IOException {
        Path cacheDir = Files.createTempDirectory("jk-fs-cache");
        Path otherRepo = Files.createTempDirectory("jk-cache-other-repo");
        JkDependencySet deps = JkDependencySet.of().and(group + ":lib:1.0");
        try {
            resolver().setUseFileSystemCache(true).setFileSystemCacheDir(cacheDir)
                    .resolveFiles(null, deps, JkResolutionParameters.of());
            JkDependencyResolver.of(JkRepo.of(otherRepo).toSet().and(JkRepo.of(repoDir)))
                    .setUseFileSystemCache(true).setFileSystemCacheDir(cacheDir)
                    .resolveFiles(null, deps, JkResolutionParameters.of());

            try (var files = Files.list(cacheDir)) {
                assertEquals(2, files.count());
            }
        } finally {
            JkPathTree.of(cacheDir).deleteRoot();
            JkPathTree.of(otherRepo).deleteRoot();
        }
    }

    // 'jeka.dep.updatePolicy=always' resolves again instead of reusing the cached classpath, as 'mvn -U'
    @Test
    void resolveFiles_fileSystemCacheWithUpdatePolicyAlways_resolvesAgain() throws IOException {
        JkDependencyResolver resolver = resolver().setUseFileSystemCache(true)
                .setFileSystemCacheDir(Files.createTempDirectory("jk-fs-cache"));
        AtomicInteger calls = new AtomicInteger();
        JkResolutionParameters params = JkResolutionParameters.of().setCustomizedFilesCacheable(true);
        params.addResolveResultCustomizer(result -> {
            calls.incrementAndGet();
            return result;
        });
        JkDependencySet deps = JkDependencySet.of().and(group + ":lib:1.0");

        resolver.resolveFiles(null, deps, params);
        resolver.resolveFiles(null, deps, params);
        assertEquals(1, calls.get());

        System.setProperty(DependencyResolver.UPDATE_POLICY_PROPERTY, "always");
        try {
            resolver.resolveFiles(null, deps, params);
        } finally {
            System.clearProperty(DependencyResolver.UPDATE_POLICY_PROPERTY);
        }
        assertEquals(2, calls.get());
    }

    // The cached classpath was keyed on the dependencies, repositories and download cache only: a change of the
    // parameters, or of JeKa, reused the classpath resolved before, so a fix of the resolution didn't reach a project
    @Test
    void resolveFiles_fileSystemCacheOtherParams_resolvesAgain() throws IOException {
        for (UnaryOperator<JkResolutionParameters> change : paramChanges()) {
            assertEquals(2, cacheFileCount(JkResolutionParameters.of(), change.apply(JkResolutionParameters.of()),
                    () -> {}));
        }
        // The same parameters hit the cache
        assertEquals(1, cacheFileCount(JkResolutionParameters.of(), JkResolutionParameters.of(), () -> {}));
    }

    @Test
    void resolveFiles_fileSystemCacheOtherJekaVersion_resolvesAgain() throws IOException {
        String initialVersion = JkInfo.getJekaVersion();
        try {
            JkInfoTestAccess.setVersion("0.11.82");
            assertEquals(2, cacheFileCount(JkResolutionParameters.of(), JkResolutionParameters.of(),
                    () -> JkInfoTestAccess.setVersion("0.11.83")));
        } finally {
            JkInfoTestAccess.setVersion(initialVersion);
        }
    }

    // Resolves the same dependencies twice in the same cache directory, and returns the count of cache files
    private long cacheFileCount(JkResolutionParameters firstParams, JkResolutionParameters secondParams,
                                Runnable between) throws IOException {
        Path cacheDir = Files.createTempDirectory("jk-fs-cache");
        JkDependencySet deps = JkDependencySet.of().and(group + ":lib:1.0");
        try {
            resolver().setUseFileSystemCache(true).setFileSystemCacheDir(cacheDir)
                    .resolveFiles(null, deps, firstParams);
            between.run();
            resolver().setUseFileSystemCache(true).setFileSystemCacheDir(cacheDir)
                    .resolveFiles(null, deps, secondParams);
            try (var files = Files.list(cacheDir)) {
                return files.count();
            }
        } finally {
            JkPathTree.of(cacheDir).deleteRoot();
        }
    }

    // One change for each parameter having an effect on the resolution
    private static List<UnaryOperator<JkResolutionParameters>> paramChanges() {
        return List.of(
                params -> params.setConflictResolver(JkResolutionParameters.JkConflictResolver.STRICT),
                params -> params.setKotlinPlatforms(JkResolutionParameters.KOTLIN_PLATFORM_ANDROID,
                        JkResolutionParameters.KOTLIN_PLATFORM_JVM),
                params -> params.setPreferredPackagings("aar"),
                params -> params.setFailOnDependencyResolutionError(false));
    }

    private String dependencyOnLib(String version) {
        return String.format("<dependencies><dependency><groupId>%s</groupId><artifactId>lib</artifactId>"
                + "<version>%s</version></dependency></dependencies>", group, version);
    }

    private JkDependencyResolver resolver() {
        return JkDependencyResolver.of(JkRepo.of(repoDir).toSet());
    }

    private void writeModule(String artifactId, String version, String packaging, String body) throws IOException {
        String pom = String.format("<project><modelVersion>4.0.0</modelVersion><groupId>%s</groupId>"
                + "<artifactId>%s</artifactId><version>%s</version><packaging>%s</packaging>%s</project>",
                group, artifactId, version, packaging, body);
        Path dir = repoDir.resolve(group.replace('.', '/')).resolve(artifactId).resolve(version);
        Files.createDirectories(dir);
        Files.writeString(dir.resolve(artifactId + "-" + version + ".pom"), pom);
        if ("jar".equals(packaging)) {
            Files.writeString(dir.resolve(artifactId + "-" + version + ".jar"), "fake jar");
        }
    }

}
