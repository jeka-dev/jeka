package dev.jeka.core.tool.builtins.tooling.nativeimage;

import dev.jeka.core.api.depmanagement.JkRepo;
import dev.jeka.core.api.system.JkException;
import dev.jeka.core.api.tooling.nativeimage.JkNativeCompilation;
import dev.jeka.core.internal.tooling.RunnableJar;
import dev.jeka.core.internal.utils.SystemUtils;
import dev.jeka.core.tool.KBeanTestLoader;
import dev.jeka.core.tool.builtins.tooling.maven.MavenKBean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/**
 * Native compilation of the jar produced by a wrapped Maven or Gradle build.
 */
class NativeKBeanWrappedJarTest {

    private static final String MANIFEST = "META-INF/MANIFEST.MF";

    private static final String RUNNABLE = "Manifest-Version: 1.0\nMain-Class: app.Main\n";

    @TempDir
    Path tempDir;

    private Path baseDir;

    @BeforeEach
    void setUp() throws IOException {
        baseDir = tempDir.toRealPath();
    }

    @Test
    void runnableJar_compiledWithItsMainClass() throws IOException {
        Path jar = writeJar("app.jar", Map.of(MANIFEST, RUNNABLE));

        JkNativeCompilation compilation = nativeKBean().createNativeCompilationOfJar(jar);

        assertEquals(List.of(jar), compilation.getClasspath());
        assertTrue(compilation.getNativeImageParams("app", jar.toString()).contains("-H:Class=app.Main"));
    }

    @Test
    void jarWithoutMainClass_fails() throws IOException {
        Path jar = writeJar("app.jar", Map.of(MANIFEST, "Manifest-Version: 1.0\n"));
        NativeKBean nativeKBean = nativeKBean();

        JkException e = assertThrows(JkException.class, () -> nativeKBean.createNativeCompilationOfJar(jar));
        assertTrue(e.getMessage().contains("no Main-Class"), e.getMessage());
    }

    @Test
    void jarWithNestedJars_fails() throws IOException {
        Path jar = writeJar("app.jar", Map.of(MANIFEST, RUNNABLE, "BOOT-INF/lib/lib.jar", ""));
        NativeKBean nativeKBean = nativeKBean();

        JkException e = assertThrows(JkException.class, () -> nativeKBean.createNativeCompilationOfJar(jar));
        assertTrue(e.getMessage().contains("jeka.program.build.native"), e.getMessage());
    }

    @Test
    void mergedLibraries_readFromPomProperties() throws IOException {
        Path jar = writeJar("app.jar", Map.of(MANIFEST, RUNNABLE,
                "META-INF/maven/org.example/lib/pom.properties", "groupId=org.example\nartifactId=lib\nversion=1.2\n",
                "META-INF/maven/org.example/broken/pom.properties", "groupId=org.example\n",
                "META-INF/maven/org.example/lib/pom.xml", "<project/>"));

        assertEquals(List.of("org.example:lib:1.2"),
                RunnableJar.mergedLibrariesOf(jar).stream().map(Object::toString).toList());
    }

    // The jar has no main class: the error tells which jar 'compile' takes, without running native-image
    @Test
    void compile_afterMavenWrapPackage_takesTheJarOfMaven() throws IOException {
        assumeFalse(SystemUtils.IS_WINDOWS, "The fake mvnw is a shell script");
        Path built = writeJar("built.jar", Map.of(MANIFEST, "Manifest-Version: 1.0\n"));
        Files.writeString(baseDir.resolve("pom.xml"), "<project/>");
        Path mvnw = baseDir.resolve("mvnw");
        Files.writeString(mvnw, "#!/bin/sh\nmkdir -p target && cp " + built.getFileName() + " target/app-1.0.jar\n");
        assertTrue(mvnw.toFile().setExecutable(true));
        NativeKBean nativeKBean = nativeKBean();

        nativeKBean.getRunbase().load(MavenKBean.class).wrapPackage();

        JkException e = assertThrows(JkException.class, nativeKBean::compile);
        assertTrue(e.getMessage().contains("app-1.0.jar has no Main-Class"), e.getMessage());
    }

    @Test
    void compile_noJarProduced_fails() {
        NativeKBean nativeKBean = nativeKBean().setWrappedOutputDir(baseDir);

        JkException e = assertThrows(JkException.class, nativeKBean::compile);
        assertTrue(e.getMessage().contains("No jar to compile"), e.getMessage());
    }

    // The repository comes from a local file repo, and provides nothing for the merged library
    @Test
    void info_wrappedJar_usesItsMergedLibraries() throws IOException {
        Path outputDir = Files.createDirectories(baseDir.resolve("out"));
        Files.move(writeJar("app.jar", Map.of(MANIFEST, RUNNABLE,
                "META-INF/maven/org.example/lib/pom.properties", "groupId=org.example\nartifactId=lib\nversion=1.2\n")),
                outputDir.resolve("app.jar"));
        Path repoDir = baseDir.resolve("repo");
        NativeKBeanMetadataRepoVersionTest.writeMetadataRepoZip(repoDir, "9.9.19");
        NativeKBean nativeKBean = nativeKBean().setWrappedOutputDir(outputDir);
        nativeKBean.metadataRepo.enable = true;
        nativeKBean.metadataRepo.version = "9.9.19";
        nativeKBean.getRunbase().getBuildable().getDependencyResolver().setRepos(JkRepo.of(repoDir).toSet());

        assertDoesNotThrow(nativeKBean::info);
    }

    private NativeKBean nativeKBean() {
        NativeKBean nativeKBean = KBeanTestLoader.load(baseDir, NativeKBean.class);
        nativeKBean.metadataRepo.enable = false;
        return nativeKBean;
    }

    private Path writeJar(String name, Map<String, String> entries) throws IOException {
        Path jar = baseDir.resolve(name);
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
            for (Map.Entry<String, String> entry : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return jar;
    }

}
