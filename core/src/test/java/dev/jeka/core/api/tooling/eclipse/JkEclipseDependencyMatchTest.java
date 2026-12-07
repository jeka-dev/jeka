package dev.jeka.core.api.tooling.eclipse;

import dev.jeka.core.api.depmanagement.JkCoordinateDependency;
import dev.jeka.core.api.depmanagement.JkFileSystemDependency;
import org.junit.jupiter.api.Test;

import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JkEclipseDependencyMatchTest {

    @Test
    void depsMatchForExtraAttributes() {
        JkCoordinateDependency lib10 = JkCoordinateDependency.of("org.example:lib:1.0");
        JkCoordinateDependency lib20 = JkCoordinateDependency.of("org.example:lib:2.0");
        JkCoordinateDependency other = JkCoordinateDependency.of("org.example:other:1.0");
        JkFileSystemDependency file = JkFileSystemDependency.of(Paths.get("a.jar"));
        JkFileSystemDependency sameFile = JkFileSystemDependency.of(Paths.get("a.jar"));
        JkFileSystemDependency otherFile = JkFileSystemDependency.of(Paths.get("b.jar"));

        assertTrue(JkEclipseClasspathGenerator.depsMatchForExtraAttributes(lib10, lib20));   // same module
        assertFalse(JkEclipseClasspathGenerator.depsMatchForExtraAttributes(lib10, other));
        assertFalse(JkEclipseClasspathGenerator.depsMatchForExtraAttributes(lib10, file));
        assertTrue(JkEclipseClasspathGenerator.depsMatchForExtraAttributes(file, sameFile));
        assertFalse(JkEclipseClasspathGenerator.depsMatchForExtraAttributes(file, otherFile));
        assertFalse(JkEclipseClasspathGenerator.depsMatchForExtraAttributes(file, lib10));
    }

}
