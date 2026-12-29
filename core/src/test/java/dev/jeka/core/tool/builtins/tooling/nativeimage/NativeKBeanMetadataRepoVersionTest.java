package dev.jeka.core.tool.builtins.tooling.nativeimage;

import dev.jeka.core.api.tooling.nativeimage.JkNativeCompilation;
import dev.jeka.core.tool.KBeanTestLoader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class NativeKBeanMetadataRepoVersionTest {

    @Test
    void effectiveVersion_explicitThenProvidedThenDefault(@TempDir Path tempDir) throws Exception {
        NativeKBean nativeKBean = KBeanTestLoader.load(tempDir.toRealPath(), NativeKBean.class);
        assertNull(nativeKBean.metadataRepo.version);
        assertEquals(JkNativeCompilation.DEFAULT_REPO_VERSION, nativeKBean.getEffectiveMetadataRepoVersion());

        nativeKBean.setDefaultMetadataRepoVersion(() -> null);
        assertEquals(JkNativeCompilation.DEFAULT_REPO_VERSION, nativeKBean.getEffectiveMetadataRepoVersion());

        nativeKBean.setDefaultMetadataRepoVersion(() -> "1.1.18");
        assertEquals("1.1.18", nativeKBean.getEffectiveMetadataRepoVersion());

        nativeKBean.metadataRepo.version = " 1.1.17 ";
        assertEquals("1.1.17", nativeKBean.getEffectiveMetadataRepoVersion());
    }

    @Test
    void metadataRepoVersion_fromProperties_wins(@TempDir Path tempDir) throws Exception {
        Path baseDir = tempDir.toRealPath();
        Files.writeString(baseDir.resolve("jeka.properties"), "@native.metadataRepo.version=1.1.16\n");
        NativeKBean nativeKBean = KBeanTestLoader.load(baseDir, NativeKBean.class);
        nativeKBean.setDefaultMetadataRepoVersion(() -> "1.1.18");

        assertEquals("1.1.16", nativeKBean.getEffectiveMetadataRepoVersion());
    }

    // The repository comes from a local file repo, and the base has no dependency: no metadata folder applies
    @Test
    void info_andNativeCompilation_useTheEffectiveRepository(@TempDir Path tempDir) throws Exception {
        Path baseDir = tempDir.resolve("base");
        Files.createDirectories(baseDir);
        baseDir = baseDir.toRealPath();
        Path repoDir = tempDir.resolve("repo");
        writeMetadataRepoZip(repoDir, "9.9.19");
        Files.writeString(baseDir.resolve("jeka.properties"), String.join("\n",
                "@native.metadataRepo.version=9.9.19",
                "@native.metadataRepo.moduleVersions=org.example:lib:1.0",
                ""));
        NativeKBean nativeKBean = KBeanTestLoader.load(baseDir, NativeKBean.class);
        nativeKBean.getRunbase().getBuildable().getDependencyResolver()
                .setRepos(dev.jeka.core.api.depmanagement.JkRepo.of(repoDir).toSet());

        assertDoesNotThrow(nativeKBean::info);

        JkNativeCompilation nativeCompilation =
                nativeKBean.createNativeCompilation(nativeKBean.getRunbase().getBuildable());
        assertEquals("9.9.19", nativeCompilation.reachabilityMetadata.getRepoVersion());
        assertEquals("1.0", nativeCompilation.reachabilityMetadata.getModuleMetadataVersions().values()
                .iterator().next());

        assertTrue(nativeCompilation.getAotMetadataRepoPaths().isEmpty());

        nativeKBean.metadataRepo.enable = false;
        assertDoesNotThrow(nativeKBean::info);
        assertTrue(nativeKBean.createNativeCompilation(nativeKBean.getRunbase().getBuildable())
                .getAotMetadataRepoPaths().isEmpty());
    }

    // Writes an empty metadata repository zip as org.graalvm.buildtools:graalvm-reachability-metadata:repository:zip
    static void writeMetadataRepoZip(Path repoDir, String version) throws IOException {
        Path dir = repoDir.resolve("org/graalvm/buildtools/graalvm-reachability-metadata/" + version);
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("graalvm-reachability-metadata-" + version + ".pom"),
                "<project><modelVersion>4.0.0</modelVersion><groupId>org.graalvm.buildtools</groupId>" +
                "<artifactId>graalvm-reachability-metadata</artifactId><version>" + version + "</version></project>");
        Path zip = dir.resolve("graalvm-reachability-metadata-" + version + "-repository.zip");
        try (ZipOutputStream zipOut = new ZipOutputStream(Files.newOutputStream(zip))) {
            zipOut.putNextEntry(new ZipEntry("README.md"));
            zipOut.write("empty".getBytes(StandardCharsets.UTF_8));
            zipOut.closeEntry();
        }
    }

}
