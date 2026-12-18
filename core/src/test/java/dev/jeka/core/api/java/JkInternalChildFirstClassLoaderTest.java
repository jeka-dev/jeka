package dev.jeka.core.api.java;

import dev.jeka.core.internal.java.ChildFirstClassLoader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class JkInternalChildFirstClassLoaderTest {

    @Test
    void getResources_includesParentResources_withoutDuplicates(@TempDir Path dir) throws Exception {
        Path parentDir = Files.createDirectories(dir.resolve("parent"));
        Files.writeString(parentDir.resolve("my-resource.txt"), "parent");
        Path childDir = Files.createDirectories(dir.resolve("child"));
        Files.writeString(childDir.resolve("my-resource.txt"), "child");
        try (URLClassLoader parent = new URLClassLoader(new URL[] {parentDir.toUri().toURL()}, null);
             ChildFirstClassLoader child = ChildFirstClassLoader.of(
                     new URL[] {childDir.toUri().toURL()}, parent)) {

            List<URL> resources = Collections.list(child.getResources("my-resource.txt"));

            assertEquals(2, resources.size(), resources.toString());
            assertTrue(resources.get(0).toString().contains("/child/"), resources.toString());
            assertTrue(resources.get(1).toString().contains("/parent/"), resources.toString());
        }
    }
}
