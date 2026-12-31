package dev.jeka.core.api.project;

import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.java.JkManifest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.jar.JarFile;

import static org.junit.jupiter.api.Assertions.*;

class JkProjectPackagingTest {

    @TempDir
    Path baseDir;

    @Test
    void run_unchangedInputs_skipsJarCreation() throws Exception {
        writeSources();
        project().pack.run();
        FileTime jarTime = Files.getLastModifiedTime(jar());

        project().pack.run();
        assertEquals(jarTime, Files.getLastModifiedTime(jar()));
    }

    @Test
    void run_resourceChanged_recreatesJar() throws Exception {
        writeSources();
        project().pack.run();
        FileTime jarTime = Files.getLastModifiedTime(jar());

        write("src/main/resources/res.txt", "hello world");
        project().pack.run();
        assertNotEquals(jarTime, Files.getLastModifiedTime(jar()));
    }

    @Test
    void run_manifestChanged_recreatesJar() throws Exception {
        writeSources();
        project().pack.run();
        FileTime jarTime = Files.getLastModifiedTime(jar());

        JkProject project = project();
        project.pack.setMainClass("A");
        project.pack.run();
        assertNotEquals(jarTime, Files.getLastModifiedTime(jar()));
    }

    @Test
    void run_jarDeleted_recreatesJar() throws Exception {
        writeSources();
        project().pack.run();
        Files.delete(jar());

        project().pack.run();
        assertTrue(Files.exists(jar()));
    }

    @Test
    void run_jarTypeChanged_recreatesJar() throws Exception {
        writeSources();
        project().pack.run();
        FileTime jarTime = Files.getLastModifiedTime(jar());

        JkProject project = project();
        project.pack.setJarType(JkProjectPackaging.JarType.FAT);
        project.pack.run();
        assertNotEquals(jarTime, Files.getLastModifiedTime(jar()));
    }

    @Test
    void run_skipJarIfUpToDateFalse_recreatesJar() throws Exception {
        writeSources();
        project().pack.run();
        FileTime jarTime = Files.getLastModifiedTime(jar());

        JkProject project = project();
        project.pack.setSkipJarIfUpToDate(false);
        project.pack.run();
        assertNotEquals(jarTime, Files.getLastModifiedTime(jar()));
    }

    @Test
    void run_customJarMaker_isAlwaysCalled() throws Exception {
        writeSources();
        AtomicInteger calls = new AtomicInteger();
        for (int i = 0; i < 2; i++) {
            JkProject project = project();
            project.pack.setJarMaker(path -> {
                calls.incrementAndGet();
                project.pack.createBinJar(path);
            });
            project.pack.run();
        }
        assertEquals(2, calls.get());
        assertNull(project().pack.setJarMaker(path -> {}).getJarType());
    }

    @Test
    void run_classDirManifestChanged_skipsJarCreation() throws Exception {
        writeSources();
        project().pack.run();
        FileTime jarTime = Files.getLastModifiedTime(jar());

        // Not packed: the jar gets its manifest from getManifest()
        Path classDirManifest = project().compilation.layout.resolveClassDir().resolve(JkManifest.STANDARD_LOCATION);
        Files.createDirectories(classDirManifest.getParent());
        Files.writeString(classDirManifest, "Manifest-Version: 1.0\nFoo: bar\n");
        project().pack.run();
        assertEquals(jarTime, Files.getLastModifiedTime(jar()));
    }

    @Test
    void run_jarPostProcessor_processesOnlyWhenJarOrFingerprintChanges() throws Exception {
        writeSources();
        AtomicInteger calls = new AtomicInteger();
        packWithPostProcessor("v1", calls);
        assertEquals(1, calls.get());
        FileTime jarTime = Files.getLastModifiedTime(jar());

        // The processed jar is up to date: neither recreated nor processed again
        packWithPostProcessor("v1", calls);
        assertEquals(1, calls.get());
        assertEquals(jarTime, Files.getLastModifiedTime(jar()));

        packWithPostProcessor("v2", calls);
        assertEquals(2, calls.get());

        write("src/main/resources/res.txt", "hello world");
        packWithPostProcessor("v2", calls);
        assertEquals(3, calls.get());
    }

    @Test
    void setMainArtifactExt_changesTheMainArtifactFile() {
        JkProject project = project();
        assertEquals("jar", project.artifactLocator.getMainArtifactExt());

        project.pack.setMainArtifactExt(" aar ");
        assertEquals("aar", project.artifactLocator.getMainArtifactExt());
        assertTrue(project.artifactLocator.getMainArtifactPath().toString().endsWith(".aar"));
        assertThrows(IllegalArgumentException.class, () -> project.pack.setMainArtifactExt(" "));
    }

    @Test
    void toDependency_mainArtifactOtherThanJar_isMadeByTheJarMaker() throws Exception {
        writeSources();
        JkProject project = project();
        project.pack.setMainArtifactExt("aar");
        AtomicInteger calls = new AtomicInteger();
        project.pack.setJarMaker(path -> {
            calls.incrementAndGet();
            project.pack.createBinJar(path);
        });

        // As an Android library: the consumer gets the aar made by the jar maker
        java.util.List<Path> files = project.toDependency().getFiles();
        assertEquals(1, files.size());
        assertTrue(files.get(0).toString().endsWith(".aar"), files.toString());
        assertTrue(Files.isRegularFile(files.get(0)));
        assertEquals(1, calls.get());
    }

    private void packWithPostProcessor(String fingerprint, AtomicInteger calls) {
        JkProject project = project();
        project.pack.addJarPostProcessor(new JkProjectPackaging.JarPostProcessor() {

            @Override
            public void process(Path jar) {
                calls.incrementAndGet();
                try {
                    // Modifies the jar, as a real post-processor does
                    Files.write(jar, new byte[] {0}, java.nio.file.StandardOpenOption.APPEND);
                } catch (IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
            }

            @Override
            public String fingerprint() {
                return fingerprint;
            }
        });
        project.pack.run();
    }

    private JkProject project() {
        return JkProject.of().setBaseDir(baseDir);
    }

    private Path jar() {
        return project().artifactLocator.getMainArtifactPath();
    }

    private void writeSources() throws IOException {
        write("src/main/java/A.java", "public class A { public static void main(String[] args) { } }");
        write("src/main/resources/res.txt", "hello");
    }

    private void write(String relPath, String content) throws IOException {
        Path file = baseDir.resolve(relPath);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }

    // The extra files prevail over those of the dependencies, and don't replace the manifest
    @Test
    void customizeFatJarContent_filesInFatJar(@TempDir Path dir) throws Exception {
        Path libraryDir = Files.createDirectories(dir.resolve("library"));
        Files.writeString(libraryDir.resolve("shared.txt"), "library");
        Files.writeString(libraryDir.resolve("library.txt"), "library");
        Path library = dir.resolve("library.jar");
        JkPathTree.of(libraryDir).zipTo(library);
        Path extra = Files.createDirectories(dir.resolve("extra"));
        Files.createDirectories(extra.resolve("META-INF"));
        Files.writeString(extra.resolve("META-INF/MANIFEST.MF"), "Manifest-Version: 1.0\nFrom-Extra: true\n");
        Files.createDirectories(extra.resolve("sub"));
        Files.writeString(extra.resolve("sub/extra.txt"), "extra");
        Files.writeString(extra.resolve("shared.txt"), "extra");
        Path source = dir.resolve("project/src/main/java/A.java");
        Files.createDirectories(source.getParent());
        Files.writeString(source, "public class A { }");
        JkProject project = JkProject.of().setBaseDir(dir.resolve("project"));
        project.compilation.dependencies.add(library);
        project.pack.setJarType(JkProjectPackaging.JarType.FAT)
                .customizeFatJarContent(content -> content.and(JkPathTree.of(extra)));

        project.pack.run();

        try (JarFile jar = new JarFile(project.artifactLocator.getMainArtifactPath().toFile())) {
            assertNotNull(jar.getEntry("A.class"));
            assertEquals("extra", text(jar, "sub/extra.txt"));
            assertEquals("extra", text(jar, "shared.txt"));
            assertEquals("library", text(jar, "library.txt"));
            assertNull(jar.getManifest().getMainAttributes().getValue("From-Extra"));
        }
    }

    private static String text(JarFile jar, String entry) throws IOException {
        assertNotNull(jar.getEntry(entry), entry);
        return new String(jar.getInputStream(jar.getEntry(entry)).readAllBytes(), StandardCharsets.UTF_8);
    }

}
