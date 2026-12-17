package dev.jeka.core.api.depmanagement;

import dev.jeka.core.api.depmanagement.artifact.JkArtifactId;
import dev.jeka.core.api.marshalling.xml.JkDomDocument;
import dev.jeka.core.internal.utils.IOUtils;
import dev.jeka.core.internal.utils.IterableUtils;
import org.junit.jupiter.api.Test;

import java.io.Closeable;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class JkCoordinateCachePathTest {

    @Test
    void cachePath_mainArtifact_isAJar() {
        JkCoordinate coordinate = JkCoordinate.of("org.example:lib:1.0");
        Path path = coordinate.cachePath();
        assertTrue(path.endsWith(Path.of("org", "example", "lib", "1.0", "lib-1.0.jar")), path.toString());
        assertEquals("lib-1.0.jar", coordinate.cacheFileName());
    }

    @Test
    void cachePath_classifiedArtifact() {
        JkCoordinate coordinate = JkCoordinate.of("org.example:lib:sources:jar:1.0");
        assertTrue(coordinate.cacheFileName().contains("sources"), coordinate.cacheFileName());
        assertTrue(coordinate.cachePath().toString().contains("sources"), coordinate.cachePath().toString());
    }

    @Test
    void artifactId_extensionIsNormalized() {
        assertNull(JkArtifactId.of("x", " ").getExtension());
        assertEquals("jar", JkArtifactId.of("x", " JAR ").getExtension());
    }

    @Test
    void utils_toUriAndCloseAndToStrings() {
        assertEquals("https", IOUtils.toUri("https://example.invalid/a").getScheme());
        assertThrows(IllegalArgumentException.class, () -> IOUtils.toUri("not a url"));

        AtomicBoolean closed = new AtomicBoolean();
        IOUtils.closeIfClosable((Closeable) () -> closed.set(true));
        IOUtils.closeIfClosable("not closeable");
        assertTrue(closed.get());

        assertEquals(List.of("a=1", "b=2"), IterableUtils.toStrings(new TreeMap<>(Map.of("a", "1", "b", "2"))));
    }

    @Test
    void domElement_toString_showsThePath() {
        JkDomDocument doc = JkDomDocument.parse("<root><child/></root>");
        assertEquals("root", doc.root().toString());
        assertEquals("root/child", doc.root().get("child").toString());
    }

}
