package dev.jeka.core.api.tooling.nativeimage;

import org.junit.jupiter.api.Test;

import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.*;

class JkNativeCompilationCoordinateTest {

    @Test
    void inferCoordinateFromPath_cacheJar_exactVersion() {
        assertEquals("org.acme:lib:1.2.3", JkNativeCompilation.inferCoordinateFromPath(
                Paths.get("cache/org.acme/lib/jars/lib-1.2.3.jar")).toString());
        assertEquals("org.acme:lib:2.0-M1", JkNativeCompilation.inferCoordinateFromPath(
                Paths.get("cache/org.acme/lib/jars/lib-2.0-M1.jar")).toString());
    }

    @Test
    void inferCoordinateFromPath_otherLayout_null() {
        assertNull(JkNativeCompilation.inferCoordinateFromPath(Paths.get("libs/lib-1.2.3.jar")));
        assertNull(JkNativeCompilation.inferCoordinateFromPath(Paths.get("org.acme/lib/jars/other-1.0.jar")));
        assertNull(JkNativeCompilation.inferCoordinateFromPath(Paths.get("org.acme/lib/jars/lib-.jar")));
    }
}
