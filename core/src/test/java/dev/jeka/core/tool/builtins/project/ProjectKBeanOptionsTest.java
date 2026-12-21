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
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;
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

    // The test launcher needs Java 21: for a lower target, the forked tests run on the running JDK, not the target one
    @Test
    void testFork_targetBelow21WithJdkDeclared_keepsRunningJdk(@TempDir Path tempDir) throws Exception {
        Path baseDir = tempDir.toRealPath();
        Path jdk17 = Files.createDirectories(baseDir.resolve("jdk-17"));
        Files.writeString(baseDir.resolve("jeka.properties"), String.join("\n",
                "@project.javaVersion=17",
                "jeka.jdk.17=" + jdk17.toString().replace('\\', '/')));
        JkProject project = KBeanTestLoader.load(baseDir, ProjectKBean.class).project;
        String javaCommand = project.test.processor.getForkingProcess().getParams().get(0);
        assertFalse(javaCommand.startsWith(jdk17.toString()), javaCommand);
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

    // With sbom.embed, the compilation writes a reproducible SBOM in the classes, so that the jars hold it
    @Test
    void sbomEmbed_compile_writesReproducibleSbomInClasses(@TempDir Path tempDir) throws Exception {
        Path baseDir = tempDir.toRealPath();
        Files.writeString(baseDir.resolve("jeka.properties"), String.join("\n",
                "@project.moduleId=com.acme:app",
                "@project.version=1.0.0",
                "@project.sbom.embed=true"));
        Path source = baseDir.resolve("src/main/java/demo/App.java");
        Files.createDirectories(source.getParent());
        Files.writeString(source, "package demo; public class App {}");
        JkProject project = KBeanTestLoader.load(baseDir, ProjectKBean.class).project;

        project.compilation.run();

        Path sbom = project.compilation.layout.resolveClassDir()
                .resolve(dev.jeka.core.api.depmanagement.sbom.JkCycloneDxSbom.EMBEDDED_PATH);
        assertTrue(Files.isRegularFile(sbom), "SBOM in the classes");
        String content = Files.readString(sbom);
        assertTrue(content.contains("pkg:maven/com.acme/app@1.0.0"), content);
        assertFalse(content.contains("timestamp"), "Reproducible: no timestamp");
    }

    @Test
    void sbomEmbed_default_noSbomAction(@TempDir Path tempDir) throws Exception {
        JkProject project = KBeanTestLoader.load(tempDir.toRealPath(), ProjectKBean.class).project;
        assertFalse(project.compilation.preCompileActions.getRunnableNames().contains(ProjectKBean.EMBED_SBOM_ACTION));
    }

    private static List<Path> roots(JkPathTreeSet trees) {
        return trees.toList().stream().map(tree -> tree.getRoot().toAbsolutePath().normalize()).toList();
    }

}
