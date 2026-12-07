package dev.jeka.core.api.depmanagement;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JkCoordinateInvalidTest {

    @Test
    void of_validFormats() {
        assertEquals("g:a", JkCoordinate.of("g:a").toString());
        assertEquals("pom", JkCoordinate.of("g:a:1.0@pom").getArtifactSpecification().getType());
        assertEquals("jar", JkCoordinate.of("g:a:cls:jar:1.0").getArtifactSpecification().getType());
    }

    @Test
    void of_invalidFormats_fail() {
        assertThrows(IllegalArgumentException.class, () -> JkCoordinate.of("g:a:::"));
        assertThrows(IllegalArgumentException.class, () -> JkCoordinate.of("g: :1.0"));
        assertThrows(IllegalArgumentException.class, () -> JkCoordinate.of("g:a:b:c:d:e:f"));
    }

}
