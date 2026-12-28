package dev.jeka.plugins.nodejs;

import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.project.JkProject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JkNodeJsProjectTest {

    private Path baseDir;

    @BeforeEach
    void setUp() throws IOException {
        baseDir = Files.createTempDirectory("jk-nodejs-project");
        Path sourceDir = Files.createDirectories(baseDir.resolve("src/main/java/app"));
        Files.writeString(sourceDir.resolve("Main.java"), "package app; public class Main {}");
    }

    @AfterEach
    void tearDown() {
        JkPathTree.of(baseDir).deleteRoot();
    }

    // A compilation not followed by 'pack', as run by 'native: compile' or 'docker: buildNative', empties the class
    // dir: the JS build output must be copied again, otherwise the native executable misses the front-end.
    @Test
    void compile_jsAlreadyBuilt_jsCopiedToClassDir() throws IOException {
        Path jsDir = baseDir.resolve("front");
        Files.createDirectories(jsDir.resolve("dist"));
        Files.writeString(jsDir.resolve("dist/index.html"), "hello");
        JkProject project = JkProject.of().setBaseDir(baseDir);
        JkNodeJsProject.of(JkNodeJs.ofVersion("22.12.0"), jsDir, "dist")
                .setCopyToResourcesPackAction(project, "static")
                .registerIn(project);

        project.compilation.run();

        Path copied = project.compilation.layout.resolveClassDir().resolve("static/index.html");
        assertTrue(Files.exists(copied), "The JS build output should be in the class dir after compilation");
        assertTrue(Files.exists(project.compilation.layout.resolveClassDir().resolve("app/Main.class")));
    }

    // 'pack' compiles first, copying the previous JS build, then builds the JS again: the files of the previous
    // build only must not end up in the jar
    @Test
    void pack_afterCompileCopy_previousJsFilesRemoved() throws IOException {
        Path jsDir = baseDir.resolve("front");
        Path buildDir = Files.createDirectories(jsDir.resolve("dist"));
        Files.writeString(buildDir.resolve("main-old.js"), "old");
        JkProject project = JkProject.of().setBaseDir(baseDir);
        JkNodeJsProject nodeJsProject = JkNodeJsProject.of(JkNodeJs.ofVersion("22.12.0"), jsDir, "dist")
                .setCopyToResourcesPackAction(project, "static")
                .registerIn(project);
        project.compilation.run();
        Files.delete(buildDir.resolve("main-old.js"));
        Files.writeString(buildDir.resolve("main-new.js"), "new");

        nodeJsProject.pack();

        Path staticDir = project.compilation.layout.resolveClassDir().resolve("static");
        assertTrue(Files.exists(staticDir.resolve("main-new.js")));
        assertFalse(Files.exists(staticDir.resolve("main-old.js")), "A file of the previous JS build is left");
        assertTrue(Files.exists(project.compilation.layout.resolveClassDir().resolve("app/Main.class")));
    }

    // With test commands only, 'pack' has nothing to build
    @Test
    void projectPack_noBuildCommand_jarCreated() {
        JkProject project = JkProject.of().setBaseDir(baseDir);
        JkNodeJsProject.of(JkNodeJs.ofVersion("22.12.0"), baseDir.resolve("front"), "dist").registerIn(project);

        project.pack.run();

        assertTrue(Files.exists(project.artifactLocator.getMainArtifactPath()));
    }

    @Test
    void compile_jsNotBuilt_compilationSucceeds() {
        Path jsDir = baseDir.resolve("front");
        JkProject project = JkProject.of().setBaseDir(baseDir);
        JkNodeJsProject.of(JkNodeJs.ofVersion("22.12.0"), jsDir, "dist")
                .setCopyToResourcesPackAction(project, "static")
                .registerIn(project);

        project.compilation.run();

        assertTrue(Files.exists(project.compilation.layout.resolveClassDir().resolve("app/Main.class")));
        assertFalse(Files.exists(project.compilation.layout.resolveClassDir().resolve("static")));
    }

}
