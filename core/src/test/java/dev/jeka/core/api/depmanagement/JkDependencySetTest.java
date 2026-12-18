package dev.jeka.core.api.depmanagement;


import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class JkDependencySetTest {

    @Test
    void normalized_takeHighest_ok() {
        JkDependencySet dependencySet = JkDependencySet.of()
                .and("my.group:module:2.0")
                    .withLocalExclusions("a_transitive:dependency")
                .and("my.group:module:2.8")
                .andFiles("./foo.jar")
                .and("my.group:module")
                .and("other:other")
                .normalized(JkCoordinate.ConflictStrategy.TAKE_HIGHEST);
        Assertions.assertEquals("2.8", dependencySet.findByModuleId("my.group:module").orElse(null).getCoordinate().getVersion().toString());
    }

    @Test
    void and_modules_ok() {
        final JkDependencySet deps = JkDependencySet.of()
                .and("hibernate:hjmlm:1212.0")
                .and("spring:spring:6.3")
                .and(secondaryDeps())
                .and("klklkl:lklk:mlml")
                .and("hhhhh:ll:ppp");
        Assertions.assertEquals(secondaryDeps().getEntries().size() + 4, deps.getEntries().size());
    }

    private static JkDependencySet secondaryDeps() {
        return JkDependencySet.of().and("454545:5445:54545").and("lkll:llljk:poo");
    }

    @Test
    void mergeLocalProjectExportedDependencies_flagsThem_withTheGreatestVersion_andTheProvidedOne() {
        Runnable producer = () -> Assertions.fail("The local project must not be built");
        JkLocalProjectDependency lib1 = JkLocalProjectDependency.of(producer, java.nio.file.Paths.get("lib1/lib1.jar"),
                java.nio.file.Paths.get("lib1"), JkDependencySet.of()
                        .and("com.example:x:1.0").and("com.example:y:1.0").and("com.example:z:1.0"));
        JkLocalProjectDependency lib2 = JkLocalProjectDependency.of(producer, java.nio.file.Paths.get("lib2/lib2.jar"),
                java.nio.file.Paths.get("lib2"), JkDependencySet.of().and("com.example:x:2.0"));
        JkDependencySet merged = JkDependencySet.of()
                .and("com.example:z:0.9")
                .and(lib1).and(lib2)
                .withVersionProvider(JkVersionProvider.of("com.example:y", "3.0"))
                .mergeLocalProjectExportedDependencies();

        JkCoordinateDependency x = (JkCoordinateDependency) merged.findByModuleId("com.example:x").orElse(null);
        Assertions.assertTrue(x.isExported());
        Assertions.assertEquals("2.0", x.getCoordinate().getVersion().getValue());  // greatest of lib1 and lib2
        JkCoordinateDependency y = (JkCoordinateDependency) merged.findByModuleId("com.example:y").orElse(null);
        Assertions.assertEquals("3.0", y.getCoordinate().getVersion().getValue());  // version provider of the consumer
        JkCoordinateDependency z = (JkCoordinateDependency) merged.findByModuleId("com.example:z").orElse(null);
        Assertions.assertFalse(z.isExported());  // declared by the consumer
        Assertions.assertEquals("0.9", z.getCoordinate().getVersion().getValue());
        Assertions.assertEquals(1, merged.getEntries().stream()
                .filter(dependency -> dependency instanceof JkCoordinateDependency coordinate
                        && coordinate.getCoordinate().getModuleId().toString().equals("com.example:x"))
                .count());
    }

}
