package dev.jeka.core.internal.tooling.eclipse;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EclipseProjectGeneratorNatureTest {

    @Test
    void ofJavaNature_hasJavaNature() {
        assertTrue(EclipseProjectGenerator.ofJavaNature("my-project").hasJavaNature());
    }

    @Test
    void ofSimpleNature_hasNoJavaNature() {
        assertFalse(EclipseProjectGenerator.ofSimpleNature("my-project").hasJavaNature());
    }

}
