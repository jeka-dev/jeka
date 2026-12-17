package dev.jeka.core.api.tooling.eclipse;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JkEclipseProjectGeneratorNatureTest {

    @Test
    void ofJavaNature_hasJavaNature() {
        assertTrue(JkEclipseProjectGenerator.ofJavaNature("my-project").hasJavaNature());
    }

    @Test
    void ofSimpleNature_hasNoJavaNature() {
        assertFalse(JkEclipseProjectGenerator.ofSimpleNature("my-project").hasJavaNature());
    }

}
