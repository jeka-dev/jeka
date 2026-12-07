package dev.jeka.plugins.jib;

import com.google.cloud.tools.jib.api.buildplan.Platform;
import com.google.cloud.tools.jib.api.buildplan.Port;
import dev.jeka.core.api.depmanagement.JkModuleId;
import dev.jeka.core.api.depmanagement.JkVersion;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.GZIPInputStream;

import static org.junit.jupiter.api.Assertions.*;

class JkJibTest {

    @TempDir
    Path tempDir;

    @Test
    void toPorts_validForms_parsed() {
        assertEquals(Set.of(Port.tcp(8080)), JkJib.toPorts("8080"));
        assertEquals(Set.of(Port.tcp(8443)), JkJib.toPorts("8443/tcp"));
        assertEquals(Set.of(Port.udp(53)), JkJib.toPorts("53/UDP"));
        assertEquals(Set.of(Port.tcp(9000), Port.tcp(9001), Port.tcp(9002)), JkJib.toPorts("9000-9002"));
    }

    @Test
    void toPorts_invalidForms_fail() {
        assertThrows(IllegalArgumentException.class, () -> JkJib.toPorts("http"));
        assertThrows(IllegalArgumentException.class, () -> JkJib.toPorts("80/sctp"));
        assertThrows(IllegalArgumentException.class, () -> JkJib.toPorts("0"));
        assertThrows(IllegalArgumentException.class, () -> JkJib.toPorts("9002-9000"));
        assertThrows(IllegalArgumentException.class, () -> JkJib.of().addPorts(List.of("80", "x")));
    }

    @Test
    void toPlatform_osSlashArchitecture_parsed() {
        Platform platform = JkJib.toPlatform("linux/arm64");
        assertEquals("linux", platform.getOs());
        assertEquals("arm64", platform.getArchitecture());
        assertThrows(IllegalArgumentException.class, () -> JkJib.toPlatform("arm64"));
        assertThrows(IllegalArgumentException.class, () -> JkJib.toPlatform("linux/arm64/v8"));
    }

    @Test
    void renderInfo_withCredentials_doesNotShowPassword() {
        String info = JkJib.of()
                .setRegistryCredentials("bob", "s3cr3t-token")
                .setMainClass("app.Main")
                .renderInfo();
        assertTrue(info.contains("bob"), info);
        assertFalse(info.contains("s3cr3t-token"), info);
    }

    @Test
    void resolvePlaceHolders_moduleAndVersion_replaced() {
        String name = JibKBean.resolvePlaceHolders("ghcr.io/$groupId/$artifactId:$version",
                JkModuleId.of("acme:my-app"), JkVersion.of("1.2"));
        assertEquals("ghcr.io/acme/my-app:1.2", name);
    }

    @Test
    void buildToTar_scratchBase_imageHasLayersAndConfig() throws IOException {
        Path classDir = tempDir.resolve("classes");
        Files.createDirectories(classDir.resolve("app"));
        Files.writeString(classDir.resolve("app/Main.class"), "fake class");
        Files.writeString(classDir.resolve("app.properties"), "foo=bar");
        Path lib = tempDir.resolve("libs/lib-1.0.jar");
        Files.createDirectories(lib.getParent());
        Files.writeString(lib, "fake jar");
        Path tar = tempDir.resolve("out/image.tar");

        String imageId = JkJib.of()
                .setBaseImage("scratch")
                .setBaseImageLayersCache(tempDir.resolve("cache"))
                .setClassDir(classDir)
                .setClasspath(List.of(lib))
                .setMainClass("app.Main")
                .addJvmOptions(List.of("-Xmx256m"))
                .addPorts(List.of("8080", "53/udp"))
                .putEnv("APP_MODE", "test")
                .putLabel("org.opencontainers.image.title", "my-app")
                .setUser("1000")
                .buildToTar(tar, "jk-agent-plugin-developer-jib-unit:1.0");

        assertTrue(imageId.startsWith("sha256:"), imageId);
        Map<String, byte[]> entries = tarEntries(Files.newInputStream(tar));
        String manifest = new String(entries.get("manifest.json"), StandardCharsets.UTF_8);
        assertTrue(manifest.contains("jk-agent-plugin-developer-jib-unit:1.0"), manifest);

        String config = new String(entries.get("config.json"), StandardCharsets.UTF_8);
        assertTrue(config.contains("\"-Xmx256m\""), config);
        // The project's resources and classes come before the dependencies, so they take precedence over them
        assertTrue(config.contains("\"/app/resources:/app/classes:/app/libs/*\""), config);
        assertTrue(config.contains("\"app.Main\""), config);
        assertTrue(config.contains("\"8080/tcp\""), config);
        assertTrue(config.contains("\"53/udp\""), config);
        assertTrue(config.contains("\"APP_MODE=test\""), config);
        assertTrue(config.contains("\"org.opencontainers.image.title\":\"my-app\""), config);
        assertTrue(config.contains("\"User\":\"1000\""), config);

        // Each layer is a gzipped tar: dependencies, resources and classes, in this order
        List<String> layerFiles = new ArrayList<>();
        for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
            if (entry.getKey().endsWith(".tar.gz")) {
                layerFiles.addAll(tarEntries(new GZIPInputStream(new ByteArrayInputStream(entry.getValue())))
                        .keySet());
            }
        }
        assertTrue(layerFiles.contains("app/libs/lib-1.0.jar"), layerFiles.toString());
        assertTrue(layerFiles.contains("app/resources/app.properties"), layerFiles.toString());
        assertTrue(layerFiles.contains("app/classes/app/Main.class"), layerFiles.toString());
        assertFalse(layerFiles.contains("app/resources/app/Main.class"), layerFiles.toString());
    }

    @Test
    void buildToRegistry_userWithoutPassword_fails() {
        JkJib jib = JkJib.of()
                .setBaseImage("scratch")
                .setClassDir(tempDir)
                .setMainClass("app.Main")
                .setRegistryCredentials("bob", null);
        assertThrows(IllegalStateException.class,
                () -> jib.buildToRegistry("localhost:5000/jk-agent-plugin-developer-jib-unit", List.of()));
    }

    // Names are given without the leading '/' and './'
    private static Map<String, byte[]> tarEntries(InputStream inputStream) throws IOException {
        Map<String, byte[]> result = new HashMap<>();
        try (TarArchiveInputStream tarInput = new TarArchiveInputStream(inputStream)) {
            TarArchiveEntry entry;
            while ((entry = tarInput.getNextEntry()) != null) {
                if (!entry.isDirectory()) {
                    String name = entry.getName().replaceFirst("^\\./", "").replaceFirst("^/", "");
                    result.put(name, tarInput.readAllBytes());
                }
            }
        }
        return result;
    }

}
