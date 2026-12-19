package dev.jeka.core.tool;

import dev.jeka.core.tool.builtins.jekasrc.JekasrcKBean;
import dev.jeka.core.tool.builtins.project.ProjectKBean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JkRunbaseBuildableTest {

    // A loaded JekasrcKBean is the buildable one, even if the base dir has a 'src' folder
    @Test
    void getBuildableKBeanClass_baseKBeanLoaded_isBaseKBean(@TempDir Path tempDir) throws Exception {
        Path baseDir = tempDir.toRealPath();
        Files.createDirectories(baseDir.resolve("src"));
        JkRunbase runbase = KBeanTestLoader.load(baseDir, JekasrcKBean.class).getRunbase();
        assertEquals(JekasrcKBean.class, runbase.getBuildableKBeanClass());
    }

    @Test
    void getBuildableKBeanClass_nothingLoaded_dependsOnSrcFolder(@TempDir Path tempDir) throws Exception {
        Path baseDir = tempDir.toRealPath();
        JkRunbase runbase = KBeanTestLoader.load(baseDir, NoBuildKBean.class).getRunbase();
        assertEquals(JekasrcKBean.class, runbase.getBuildableKBeanClass());
        Files.createDirectories(baseDir.resolve("src"));
        assertEquals(ProjectKBean.class, runbase.getBuildableKBeanClass());
    }

    public static class NoBuildKBean extends KBean {
    }

}
