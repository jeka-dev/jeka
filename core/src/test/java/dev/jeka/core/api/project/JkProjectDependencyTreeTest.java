package dev.jeka.core.api.project;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JkProjectDependencyTreeTest {

    @Test
    void displayDependencyTree_eachScope(@TempDir Path tempDir) {
        JkProject project = JkProject.of().setBaseDir(tempDir);
        for (String scope : new String[] {"compile", "runtime", "test", "processor"}) {
            assertDoesNotThrow(() -> project.displayDependencyTree(scope), scope);
        }
        assertThrows(IllegalArgumentException.class, () -> project.displayDependencyTree("unknown"));
    }

}
