package dev.jeka.plugins.kotlin;

import dev.jeka.core.api.project.JkProject;
import org.junit.jupiter.api.Test;

import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JkKotlinJvmTest {

    @Test
    void configureProject_withoutCompiler_failsClearly() {
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> JkKotlinJvm.of().configureProject(JkProject.of(), Paths.get("src"), Paths.get("test")));
        assertTrue(e.getMessage().contains("of(JkKotlinCompiler)"), e.getMessage());
    }
}
