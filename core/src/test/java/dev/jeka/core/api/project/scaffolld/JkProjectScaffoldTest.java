package dev.jeka.core.api.project.scaffolld;

import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.api.file.JkPathFile;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.project.JkCompileLayout;
import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.api.project.scaffold.JkProjectScaffold;
import dev.jeka.core.internal.utils.PathUtils;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JkProjectScaffoldTest {

    // A scaffold is created for every command that loads the project: it must not read the repositories then,
    // nor from the global properties only (an alias defined in jeka.local.properties would be 'not defined')
    @Test
    void of_repositoriesNotReadAtCreation() {
        Path baseDir = PathUtils.createTempDirectory("jk-test-");
        JkProject project = JkProject.of().setBaseDir(baseDir);
        String key = "jeka.repos.download";
        String previous = System.getProperty(key);
        try {
            System.setProperty(key, "jkAliasDefinedNowhere");
            assertDoesNotThrow(() -> JkProjectScaffold.of(project));
        } finally {
            if (previous == null) {
                System.clearProperty(key);
            } else {
                System.setProperty(key, previous);
            }
        }
    }


    @Test
    void scaffold_libsFolders_runtimeDirIsTheOneRead() throws Exception {
        Path baseDir = PathUtils.createTempDirectory("jk-test-");
        JkProject project = JkProject.of().setBaseDir(baseDir);
        JkProjectScaffold.of(project).setGenerateLibsFolders(true).run();

        Path runtimeDir = baseDir.resolve("libs/runtime");
        assertTrue(Files.isDirectory(runtimeDir));
        assertFalse(Files.exists(baseDir.resolve("libs/runtime-only")));
        // The jars of libs/runtime are added to the runtime dependencies
        Files.write(runtimeDir.resolve("foo.jar"), new byte[] {0});
        JkProject reloaded = JkProject.of().setBaseDir(baseDir);
        assertTrue(reloaded.pack.runtimeDependencies.get().getEntries().toString().contains("foo.jar"),
                reloaded.pack.runtimeDependencies.get().getEntries().toString());

    }

    @Test
    void scaffold_regular_ok()  {
        Path baseDir = PathUtils.createTempDirectory("jk-test-");
        JkProject project = JkProject.of().setBaseDir(baseDir);
        JkProjectScaffold projectScaffold = JkProjectScaffold.of(project);
        projectScaffold.compileDeps.add("toto:titi:0.0.1");
        projectScaffold.runtimeDeps.add("foo:bar");
        projectScaffold
                .setKind(JkProjectScaffold.Kind.REGULAR)
                .run();

        // check .gitignore
        String gitIgnoreContent = JkPathFile.of(baseDir.resolve(".gitignore")).readAsString();
        assertTrue(gitIgnoreContent.contains("/.jeka-work"));
        assertTrue(gitIgnoreContent.contains("/jeka-output"));
        assertTrue(gitIgnoreContent.contains("*.local.properties"));

        // check README title
        String readmeTitle = JkPathFile.of(baseDir.resolve("README.md")).readAsLines().get(0);
        assertEquals("# " + baseDir.getFileName(), readmeTitle);
        assertTrue(JkPathFile.of(baseDir.resolve("README.md")).readAsString().contains("[AGENTS.md](AGENTS.md)"));
        assertTrue(JkPathFile.of(baseDir.resolve("AGENTS.md")).readAsString().contains(" pack"));

        // Check Build class is present
        assertTrue(Files.exists(baseDir.resolve(JkLocator.JEKA_SRC_DIR).resolve("Custom.java")));

        // Check sample classes and application settings, in a new project
        assertTrue(Files.exists(baseDir.resolve("src/main/java/app/Main.java")));
        assertTrue(Files.exists(baseDir.resolve("src/test/java/app/MainTest.java")));
        assertTrue(JkPathFile.of(baseDir.resolve(JkLocator.PROPERTIES_FILE)).readAsString().contains("jarType=FAT"));

        // Check project layout
        assertTrue(Files.isDirectory(baseDir.resolve("src/main/java")));
        assertTrue(Files.isDirectory(baseDir.resolve("src/main/resources")));
        assertTrue(Files.isDirectory(baseDir.resolve("src/test/java")));
        assertTrue(Files.isDirectory(baseDir.resolve("src/test/resources")));

        // cleanup
        JkPathTree.of(baseDir).deleteRoot();
    }

    // In an existing Maven project, no sample class, no application setting and no false statement in AGENTS.md
    @Test
    void scaffold_regularInMavenProject_noMisleadingContent() throws Exception {
        Path baseDir = PathUtils.createTempDirectory("jk-test-");
        Files.writeString(baseDir.resolve("pom.xml"), "<project/>");
        Path existingClass = baseDir.resolve("src/main/java/org/foo/Lib.java");
        Files.createDirectories(existingClass.getParent());
        Files.writeString(existingClass, "package org.foo; public class Lib {}");
        JkProject project = JkProject.of().setBaseDir(baseDir);
        JkProjectScaffold.of(project).setKind(JkProjectScaffold.Kind.REGULAR).run();

        assertFalse(Files.exists(baseDir.resolve("src/main/java/app/Main.java")));
        assertFalse(Files.exists(baseDir.resolve("src/test/java/app/MainTest.java")));
        String jekaContent = JkPathFile.of(baseDir.resolve(JkLocator.PROPERTIES_FILE)).readAsString();
        assertFalse(jekaContent.contains("jarType=FAT"), jekaContent);
        assertFalse(jekaContent.contains("detectMainClass"), jekaContent);
        String agents = JkPathFile.of(baseDir.resolve("AGENTS.md")).readAsString();
        assertFalse(agents.contains("there is no `pom.xml`"), agents);
        assertTrue(agents.contains("(`pom.xml`) are kept"), agents);

        JkPathTree.of(baseDir).deleteRoot();
    }

    // Existing sources, without Maven or Gradle files, are not mixed with sample classes either
    @Test
    void scaffold_regularWithExistingSources_noSampleClass() throws Exception {
        Path baseDir = PathUtils.createTempDirectory("jk-test-");
        Path existingClass = baseDir.resolve("src/main/java/org/foo/Lib.java");
        Files.createDirectories(existingClass.getParent());
        Files.writeString(existingClass, "package org.foo; public class Lib {}");
        JkProject project = JkProject.of().setBaseDir(baseDir);
        JkProjectScaffold.of(project).setKind(JkProjectScaffold.Kind.REGULAR).run();

        assertFalse(Files.exists(baseDir.resolve("src/main/java/app/Main.java")));
        assertFalse(Files.exists(baseDir.resolve("src/test/java/app/MainTest.java")));
        String agents = JkPathFile.of(baseDir.resolve("AGENTS.md")).readAsString();
        assertTrue(agents.contains("there is no `pom.xml`"), agents);

        JkPathTree.of(baseDir).deleteRoot();
    }

    @Test
    void scaffold_regular_javadocGenerated() {
        Path baseDir = PathUtils.createTempDirectory("jk-test-");
        JkProject project = JkProject.of().setBaseDir(baseDir);
        JkProjectScaffold.of(project).setKind(JkProjectScaffold.Kind.REGULAR).run();

        // Javadoc fails when no class is public, as publishing creates a javadoc jar
        JkProject scaffoldedProject = JkProject.of().setBaseDir(baseDir);
        scaffoldedProject.pack.createJavadocJar();
        assertTrue(Files.exists(scaffoldedProject.pack.getJavadocDir().resolve("index.html")));

        JkPathTree.of(baseDir).deleteRoot();
    }

    @Test
    void scaffold_empty_noCustomKBeanActivated() {
        Path baseDir = PathUtils.createTempDirectory("jk-test-");
        JkProject project = JkProject.of().setBaseDir(baseDir);
        JkProjectScaffold.of(project).setKind(JkProjectScaffold.Kind.EMPTY).run();

        String jekaContent = JkPathFile.of(baseDir.resolve(JkLocator.PROPERTIES_FILE)).readAsString();
        assertFalse(Files.exists(baseDir.resolve(JkLocator.JEKA_SRC_DIR).resolve("Custom.java")));
        assertFalse(jekaContent.contains("@custom=on"), jekaContent);

        JkPathTree.of(baseDir).deleteRoot();
    }

    @Test
    void scaffold_javaVersionAndModuleId_writtenOnce() {
        Path baseDir = PathUtils.createTempDirectory("jk-test-");
        for (String moduleId : List.of("org.acme:shop", "org.acme:other")) {  // the second run keeps the existing values
            JkProjectScaffold scaffold = JkProjectScaffold.of(JkProject.of().setBaseDir(baseDir))
                    .setKind(JkProjectScaffold.Kind.EMPTY).setModuleId(moduleId);
            scaffold.setJavaVersion("21").setJekaVersion(JkProjectScaffold.UNSPECIFIED_JEKA_VERSION);
            scaffold.run();
            List<String> lines = JkPathFile.of(baseDir.resolve(JkLocator.PROPERTIES_FILE)).readAsLines();
            assertEquals(List.of("jeka.java.version=21"),
                    lines.stream().filter(line -> line.startsWith("jeka.java.version")).toList());
            assertEquals(List.of("@project.moduleId=org.acme:shop"),
                    lines.stream().filter(line -> line.startsWith("@project.moduleId")).toList());
        }
        JkPathTree.of(baseDir).deleteRoot();
    }

    @Test
    void scaffold_withSimpleLayout_ok() throws Exception {
        Path baseDir = PathUtils.createTempDirectory("jk-test-");
        JkProject project = JkProject.of().setBaseDir(baseDir);
        project.flatFacade.setLayoutStyle(JkCompileLayout.Style.SIMPLE);

        JkProjectScaffold.of(project).setUseSimpleStyle(true).run();

        // Check project layout
        assertFalse(Files.isDirectory(baseDir.resolve("src/main/java")));
        assertTrue(Files.isDirectory(baseDir.resolve("src")));
        assertTrue(Files.isDirectory(baseDir.resolve("test")));
        assertTrue(Files.isDirectory(baseDir.resolve("res")));

        // Check property is here
        String jekaContent = JkPathFile.of(baseDir.resolve(JkLocator.PROPERTIES_FILE)).readAsString();
        assertTrue(jekaContent.contains("@project.layout.style=SIMPLE"));

        // cleanup
        JkPathTree.of(baseDir).deleteRoot();
    }

}
