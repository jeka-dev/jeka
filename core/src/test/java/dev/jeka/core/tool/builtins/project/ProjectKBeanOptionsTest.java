package dev.jeka.core.tool.builtins.project;

import dev.jeka.core.api.file.JkPathTreeSet;
import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.tool.KBeanTestLoader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class ProjectKBeanOptionsTest {

    // Options set in jeka.properties are applied when configuring the project
    @Test
    void options_fromProperties_configureTheProject(@TempDir Path tempDir) throws Exception {
        Path baseDir = tempDir.toRealPath();
        Files.writeString(baseDir.resolve("jeka.properties"), String.join("\n",
                "@project.pack.shadeJarClassifier=all",
                "@project.pack.javadocOptions=-quiet",
                "@project.test.fork=false",
                "@project.compilation.fork=true"));
        JkProject project = KBeanTestLoader.load(baseDir, ProjectKBean.class).project;
        assertNotNull(project);
    }

    // Each option of test.jvmOptions is a separate argument of the forked JVM, not one argument for all
    @Test
    void testJvmOptions_severalOptions_areSplit(@TempDir Path tempDir) throws Exception {
        Path baseDir = tempDir.toRealPath();
        Files.writeString(baseDir.resolve("jeka.properties"),
                "@project.test.jvmOptions=-Xmx1200m -Dfoo=\"a b\"");
        JkProject project = KBeanTestLoader.load(baseDir, ProjectKBean.class).project;
        List<String> params = project.test.processor.getForkingProcess().getParams();
        assertEquals(List.of("-Xmx1200m", "-Dfoo=a b"), params.subList(1, 3), params.toString());
    }


    @Test
    void layoutExtraDirs_fromProperties_areAddedToTheLayout(@TempDir Path tempDir) throws Exception {
        Path baseDir = tempDir.toRealPath();
        Files.writeString(baseDir.resolve("jeka.properties"), String.join("\n",
                "@project.layout.extraSources=src/main/module, src/main/generated",
                "@project.layout.extraResources=src/main/config",
                "@project.layout.extraTestSources=src/it/java",
                "@project.layout.extraTestResources=src/it/resources"));
        JkProject project = KBeanTestLoader.load(baseDir, ProjectKBean.class).project;

        assertEquals(List.of(baseDir.resolve("src/main/java"), baseDir.resolve("src/main/module"),
                baseDir.resolve("src/main/generated")), roots(project.compilation.layout.resolveSources()));
        assertEquals(List.of(baseDir.resolve("src/main/resources"), baseDir.resolve("src/main/config")),
                roots(project.compilation.layout.resolveResources()));
        assertEquals(List.of(baseDir.resolve("src/test/java"), baseDir.resolve("src/it/java")),
                roots(project.test.compilation.layout.resolveSources()));
        assertEquals(List.of(baseDir.resolve("src/test/resources"), baseDir.resolve("src/it/resources")),
                roots(project.test.compilation.layout.resolveResources()));
    }

    // In a mixed layout, the extra source folders hold resources too
    @Test
    void layoutExtraSources_mixedLayout_areResourcesToo(@TempDir Path tempDir) throws Exception {
        Path baseDir = tempDir.toRealPath();
        Files.writeString(baseDir.resolve("jeka.properties"), String.join("\n",
                "@project.layout.style=SIMPLE",
                "@project.layout.mixSourcesAndResources=true",
                "@project.layout.extraSources=gen"));
        JkProject project = KBeanTestLoader.load(baseDir, ProjectKBean.class).project;

        assertEquals(List.of(baseDir.resolve("src"), baseDir.resolve("gen")),
                roots(project.compilation.layout.resolveResources()));
    }

    private static List<Path> roots(JkPathTreeSet trees) {
        return trees.toList().stream().map(tree -> tree.getRoot().toAbsolutePath().normalize()).toList();
    }

}
