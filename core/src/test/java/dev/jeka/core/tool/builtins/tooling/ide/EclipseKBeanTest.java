package dev.jeka.core.tool.builtins.tooling.ide;

import dev.jeka.core.tool.KBeanTestLoader;
import dev.jeka.core.tool.builtins.project.ProjectKBean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EclipseKBeanTest {

    @Test
    void all_dirsWithoutJekaSrc_areIgnored(@TempDir Path tempDir) throws Exception {
        Path baseDir = tempDir.toRealPath();
        Path module = Files.createDirectories(baseDir.resolve("module/src")).getParent();
        KBeanTestLoader.load(baseDir, EclipseKBean.class).syncAll();
        assertFalse(Files.exists(module.resolve(".classpath")));
        assertFalse(Files.exists(module.resolve(".project")));
    }

    @Test
    void sync_withoutProject_writesDotProject(@TempDir Path tempDir) throws Exception {
        Path baseDir = tempDir.toRealPath();
        KBeanTestLoader.load(baseDir, EclipseKBean.class).sync();
        assertTrue(Files.exists(baseDir.resolve(".project")));
        assertFalse(Files.exists(baseDir.resolve(".classpath")));
    }

    @Test
    void sync_withProject_writesDotClasspathAndDotProject(@TempDir Path tempDir) throws Exception {
        Path baseDir = tempDir.toRealPath();
        Files.createDirectories(baseDir.resolve("src/main/java"));
        Path lib = Files.createDirectories(baseDir.resolve("libs/compile")).resolve("my-lib.jar");
        Files.write(lib, new byte[0]);
        ProjectKBean projectKBean = KBeanTestLoader.load(baseDir, ProjectKBean.class);
        projectKBean.getRunbase().load(EclipseKBean.class).sync();
        assertTrue(Files.readString(baseDir.resolve(".classpath")).contains("libs/compile/my-lib.jar"));
        assertTrue(Files.readString(baseDir.resolve(".project")).contains("org.eclipse.jdt.core.javanature"));
    }
}
