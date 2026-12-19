package dev.jeka.core.tool;

import dev.jeka.core.api.depmanagement.JkDependency;
import dev.jeka.core.api.depmanagement.JkFileSystemDependency;
import dev.jeka.core.tool.builtins.jekasrc.JekasrcKBean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.assertTrue;

class EngineSubBaseDependenciesTest {

    // With @JkDep("../common"), the dependencies of 'common' are part of the full dependencies of the base
    @Test
    void fullDependencies_includeThoseOfDependedBase(@TempDir Path tempDir) throws Exception {
        Path root = tempDir.toRealPath();
        Path common = Files.createDirectories(root.resolve("common/jeka-src"));
        Path lib = Files.createDirectories(root.resolve("common/libs")).resolve("common-lib.jar");
        try (OutputStream out = Files.newOutputStream(lib); JarOutputStream jar = new JarOutputStream(out)) {
            // empty, valid jar
        }
        Files.writeString(common.resolve("Common.java"), """
                import dev.jeka.core.tool.JkDep;

                @JkDep("libs/common-lib.jar")
                class Common {
                }
                """);
        Path parent = Files.createDirectories(root.resolve("parent/jeka-src"));
        Files.writeString(parent.resolve("Parent.java"), """
                import dev.jeka.core.tool.JkDep;

                @JkDep("../common")
                class Parent {
                }
                """);

        JkRunbase runbase = KBeanTestLoader.load(root.resolve("parent"), JekasrcKBean.class).getRunbase();

        boolean found = runbase.getFullDependencies().getEntries().stream()
                .filter(JkFileSystemDependency.class::isInstance)
                .map(JkFileSystemDependency.class::cast)
                .flatMap(dependency -> dependency.getFiles().stream())
                .anyMatch(file -> file.toAbsolutePath().normalize().equals(lib.normalize()));
        assertTrue(found, runbase.getFullDependencies().getEntries().stream().map(JkDependency::toString).toList()
                .toString());
    }

}
