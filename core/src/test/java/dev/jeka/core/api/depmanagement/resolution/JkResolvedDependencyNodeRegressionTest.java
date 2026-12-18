package dev.jeka.core.api.depmanagement.resolution;

import dev.jeka.core.api.depmanagement.JkFileSystemDependency;
import dev.jeka.core.api.depmanagement.JkModuleId;
import org.junit.jupiter.api.Test;

import java.nio.file.Paths;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class JkResolvedDependencyNodeRegressionTest {

    @Test
    void fileNode_toStringsAndChildLookups_doNotThrow() {
        JkResolvedDependencyNode fileNode = JkResolvedDependencyNode.ofFileDep(
                JkFileSystemDependency.of(Paths.get("libs/foo.jar")), Collections.emptySet());
        assertEquals(1, fileNode.toStrings().size());

        JkResolvedDependencyNode root = JkResolvedDependencyNode.ofRoot(List.of(fileNode));
        assertTrue(root.getChildren(JkModuleId.of("org.acme:a")).isEmpty());
        assertNull(root.findChild(JkModuleId.of("org.acme:a")).orElse(null));
    }
}
