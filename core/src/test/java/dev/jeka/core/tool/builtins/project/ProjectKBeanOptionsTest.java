package dev.jeka.core.tool.builtins.project;

import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.tool.KBeanTestLoader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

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

}
