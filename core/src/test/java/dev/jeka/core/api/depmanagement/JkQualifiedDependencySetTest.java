package dev.jeka.core.api.depmanagement;

import dev.jeka.core.internal.depmanagement.IdeDependencies;
import org.junit.jupiter.api.Test;

import java.nio.file.Paths;
import java.util.Collections;

import static dev.jeka.core.api.depmanagement.JkPopularLibs.GUAVA;
import static dev.jeka.core.api.depmanagement.JkPopularLibs.JAVAX_SERVLET_API;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.fail;

class JkQualifiedDependencySetTest {

    @Test
    void computeIdeDependencies_1compileAnd1provided_ok() {
        JkDependencySet compile = JkDependencySet.of()
                .and(GUAVA.toCoordinate("19.0").toString())
                .and (JAVAX_SERVLET_API.toCoordinate("4.0.1").toString());
        JkDependencySet runtime = compile.minus(JAVAX_SERVLET_API);
        JkQualifiedDependencySet qdeps = IdeDependencies.compute(compile, runtime, JkDependencySet.of());
        JkQualifiedDependency guava = qdeps.findByModuleId(GUAVA.toString()).get(0);
        JkQualifiedDependency servlet = qdeps.findByModuleId(JAVAX_SERVLET_API.toString()).get(0);
        assertEquals("compile", guava.getQualifier() );
        assertEquals("provided", servlet.getQualifier() );
    }

    // The md5 is the key of the dependency resolution cache: it must change when only a BOM changes
    @Test
    void md5_onlyBomChanges_differs() {
        JkDependencySet deps = JkDependencySet.of().and("com.fasterxml.jackson.core:jackson-databind");
        JkQualifiedDependencySet withBom1 = JkQualifiedDependencySet.of(deps
                .withVersionProvider(JkVersionProvider.of().andBom("com.fasterxml.jackson:jackson-bom:2.17.0")));
        JkQualifiedDependencySet withBom2 = JkQualifiedDependencySet.of(deps
                .withVersionProvider(JkVersionProvider.of().andBom("com.fasterxml.jackson:jackson-bom:2.18.0")));
        assertNotEquals(withBom1.md5(), withBom2.md5());
    }

    // "Aa" and "BB" have the same String.hashCode(): the key must not rely on hash codes
    @Test
    void md5_coordinatesWithSameHashCode_differs() {
        JkQualifiedDependencySet aa = JkQualifiedDependencySet.of(JkDependencySet.of().and("com.example:Aa:1.0"));
        JkQualifiedDependencySet bb = JkQualifiedDependencySet.of(JkDependencySet.of().and("com.example:BB:1.0"));
        assertNotEquals(aa.md5(), bb.md5());
    }

    @Test
    void md5_onlyDependencyExclusionChanges_differs() {
        JkCoordinateDependency dep = JkCoordinateDependency.of("com.example:lib:1.0");
        JkQualifiedDependencySet excludeAa = JkQualifiedDependencySet.of(
                JkDependencySet.of().and(dep.andExclusion("com.example:Aa")));
        JkQualifiedDependencySet excludeBb = JkQualifiedDependencySet.of(
                JkDependencySet.of().and(dep.andExclusion("com.example:BB")));
        JkQualifiedDependencySet noExclusion = JkQualifiedDependencySet.of(JkDependencySet.of().and(dep));
        assertNotEquals(excludeAa.md5(), excludeBb.md5());
        assertNotEquals(noExclusion.md5(), excludeAa.md5());
    }

    @Test
    void md5_equalSets_same() {
        JkDependencySet deps = JkDependencySet.of().and("com.example:lib:1.0")
                .and(JkComputedDependency.of(() -> fail("Computing the key must not build the dependency"),
                        Paths.get("build/lib.jar")))
                .withGlobalExclusions("com.example:other");
        assertEquals(JkQualifiedDependencySet.of(deps).md5(), JkQualifiedDependencySet.of(deps).md5());
    }

    @Test
    void md5_fileDependenciesDiffer_differs() {
        JkQualifiedDependencySet fileA = JkQualifiedDependencySet.of(JkDependencySet.of()
                .and(JkFileSystemDependency.of(Collections.singletonList(Paths.get("libs/a.jar")))));
        JkQualifiedDependencySet fileB = JkQualifiedDependencySet.of(JkDependencySet.of()
                .and(JkFileSystemDependency.of(Collections.singletonList(Paths.get("libs/b.jar")))));
        assertNotEquals(fileA.md5(), fileB.md5());
    }

    @Test
    void md5_onlyExportedDependencyOfLocalProjectChanges_differs() {
        Runnable producer = () -> fail("Computing the key must not build the dependency");
        JkLocalProjectDependency exportsAa = JkLocalProjectDependency.of(producer, Paths.get("sub/lib.jar"),
                Paths.get("sub"), JkDependencySet.of().and("com.example:Aa:1.0"));
        JkLocalProjectDependency exportsBb = JkLocalProjectDependency.of(producer, Paths.get("sub/lib.jar"),
                Paths.get("sub"), JkDependencySet.of().and("com.example:BB:1.0"));
        assertNotEquals(JkQualifiedDependencySet.of(JkDependencySet.of().and(exportsAa)).md5(),
                JkQualifiedDependencySet.of(JkDependencySet.of().and(exportsBb)).md5());
    }

}
