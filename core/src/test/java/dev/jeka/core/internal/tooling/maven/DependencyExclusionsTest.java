package dev.jeka.core.internal.tooling.maven;

import dev.jeka.core.api.depmanagement.JkDependencyExclusion;
import dev.jeka.core.api.depmanagement.JkModuleId;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DependencyExclusionsTest {

    @Test
    void and_iterable_appendsExclusionsOfTheSameModule() {
        JkModuleId lib = JkModuleId.of("org.example:lib");
        JkDependencyExclusion a = JkDependencyExclusion.of("org.example:a");
        JkDependencyExclusion b = JkDependencyExclusion.of("org.example:b");

        DependencyExclusions exclusions = DependencyExclusions.of()
                .and(lib, List.of(a))
                .and(lib, List.of(b));

        assertEquals(List.of(a, b), exclusions.get(lib));
    }

    @Test
    void and_iterable_leavesTheOriginalUnchanged() {
        JkModuleId lib = JkModuleId.of("org.example:lib");
        DependencyExclusions empty = DependencyExclusions.of();

        empty.and(lib, List.of(JkDependencyExclusion.of("org.example:a")));

        assertTrue(empty.getModuleIds().isEmpty());
    }

}
