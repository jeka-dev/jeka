package dev.jeka.core.api.kotlin;

import org.junit.jupiter.api.Test;

import java.nio.file.Paths;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JkKotlinJvmCompileSpecTest {

    @Test
    void getClasspath_readFromOptions() {
        JkKotlinJvmCompileSpec spec = JkKotlinJvmCompileSpec.of();
        assertTrue(spec.getClasspath().toList().isEmpty());
        spec.addOptions(List.of("-verbose", "-cp", "a.jar"));
        assertEquals(List.of(Paths.get("a.jar")), spec.getClasspath().toList());
    }

}
