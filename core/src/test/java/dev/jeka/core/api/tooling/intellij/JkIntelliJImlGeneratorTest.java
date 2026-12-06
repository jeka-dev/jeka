package dev.jeka.core.api.tooling.intellij;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class JkIntelliJImlGeneratorTest {

    @Test
    void computeIml_unconfigured_failsClearly() {
        IllegalStateException e = Assertions.assertThrows(IllegalStateException.class,
                () -> JkIntelliJImlGenerator.of().computeIml());
        Assertions.assertTrue(e.getMessage().contains("base dir"), e.getMessage());
    }
}
