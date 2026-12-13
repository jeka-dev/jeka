package dev.jeka.core.api.project;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JkProjectTestingTest {

    @TempDir
    Path tempDir;

    @Test
    void forkedTests_runInTheBaseDirOfTheProject() {
        // As a module of a multi-module build, run from the root of the build
        Path moduleDir = tempDir.resolve("net/download/service");
        JkProject project = JkProject.of().setBaseDir(moduleDir);
        project.test.processor.setForkingProcess(true);
        project.test.setDefaultWorkingDir();
        assertEquals(moduleDir.toAbsolutePath().normalize(),
                project.test.processor.getForkingProcess().getWorkingDir());
    }

    @Test
    void forkedTests_keepAWorkingDirSetExplicitly() {
        JkProject project = JkProject.of().setBaseDir(tempDir.resolve("module"));
        project.test.processor.setForkingProcess(true);
        project.test.processor.getForkingProcess().setWorkingDir(tempDir);
        project.test.setDefaultWorkingDir();
        assertEquals(tempDir, project.test.processor.getForkingProcess().getWorkingDir());
    }

}
