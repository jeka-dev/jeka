package dev.jeka.core.internal.tooling.eclipse;

import dev.jeka.core.api.depmanagement.JkCoordinateDependency;
import dev.jeka.core.api.depmanagement.JkFileSystemDependency;
import org.junit.jupiter.api.Test;

import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EclipseDependencyMatchTest {

    @Test
    void depsMatchForExtraAttributes() {
        JkCoordinateDependency lib10 = JkCoordinateDependency.of("org.example:lib:1.0");
        JkCoordinateDependency lib20 = JkCoordinateDependency.of("org.example:lib:2.0");
        JkCoordinateDependency other = JkCoordinateDependency.of("org.example:other:1.0");
        JkFileSystemDependency file = JkFileSystemDependency.of(Paths.get("a.jar"));
        JkFileSystemDependency sameFile = JkFileSystemDependency.of(Paths.get("a.jar"));
        JkFileSystemDependency otherFile = JkFileSystemDependency.of(Paths.get("b.jar"));

        assertTrue(EclipseClasspathGenerator.depsMatchForExtraAttributes(lib10, lib20));   // same module
        assertFalse(EclipseClasspathGenerator.depsMatchForExtraAttributes(lib10, other));
        assertFalse(EclipseClasspathGenerator.depsMatchForExtraAttributes(lib10, file));
        assertTrue(EclipseClasspathGenerator.depsMatchForExtraAttributes(file, sameFile));
        assertFalse(EclipseClasspathGenerator.depsMatchForExtraAttributes(file, otherFile));
        assertFalse(EclipseClasspathGenerator.depsMatchForExtraAttributes(file, lib10));
    }

}
