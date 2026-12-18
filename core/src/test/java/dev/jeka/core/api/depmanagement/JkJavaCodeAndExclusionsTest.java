package dev.jeka.core.api.depmanagement;

import dev.jeka.core.internal.depmanagement.DependencyTexts;
import org.junit.jupiter.api.Test;

import java.nio.file.Paths;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JkJavaCodeAndExclusionsTest {

    @Test
    void versionProviderToJavaCode_indentsEachLineByTheMargin() {
        JkVersionProvider provider = JkVersionProvider.of("org.example:lib", "1.0");

        assertEquals("JkVersionProvider.of()\n    .and(\"org.example:lib\", \"1.0\")", provider.toJavaCode(4));
    }

    @Test
    void dependencySetToJavaCode_indentsAddAndRemoveLines() {
        List<JkDependency> dependencies = List.of(
                JkCoordinateDependency.of("org.example:lib:1.0"),
                JkFileSystemDependency.of(List.of(Paths.get("libs/foo.jar"))));

        String add = DependencyTexts.toJavaCode(2, dependencies, true);
        String remove = DependencyTexts.toJavaCode(2, dependencies, false);

        assertEquals(1, add.lines().count(), add);
        assertEquals("  ", add.substring(0, 2));
        assertEquals("  .remove(\"org.example:lib\")\n", remove);
    }

    @Test
    void coordinateDependencyAndExclusions_iterable_appendsAfterExistingOnes() {
        JkCoordinateDependency dependency = JkCoordinateDependency.of("org.example:lib:1.0")
                .andExclusions("org.example:a");

        JkCoordinateDependency result = dependency.andExclusions(
                List.of(JkDependencyExclusion.of("org.example:b"), JkDependencyExclusion.of("org.example:c")));

        assertEquals(List.of("org.example:a", "org.example:b", "org.example:c"), result.getExclusions().stream()
                .map(exclusion -> exclusion.getModuleId().toColonNotation()).toList());
        assertEquals(1, dependency.getExclusions().size(), "the original dependency is unchanged");
    }

}
