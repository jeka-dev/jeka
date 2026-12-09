package dev.jeka.core.tool.builtins.tooling.nativ;

import dev.jeka.core.api.tooling.nativ.JkNativeCompilation;
import dev.jeka.core.tool.KBeanTestLoader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class NativeKBeanMetadataRepoVersionTest {

    @Test
    void effectiveVersion_explicitThenProvidedThenDefault(@TempDir Path tempDir) throws Exception {
        NativeKBean nativeKBean = KBeanTestLoader.load(tempDir.toRealPath(), NativeKBean.class);
        assertNull(nativeKBean.metadataRepoVersion);
        assertEquals(JkNativeCompilation.DEFAULT_REPO_VERSION, nativeKBean.getEffectiveMetadataRepoVersion());

        nativeKBean.setDefaultMetadataRepoVersion(() -> null);
        assertEquals(JkNativeCompilation.DEFAULT_REPO_VERSION, nativeKBean.getEffectiveMetadataRepoVersion());

        nativeKBean.setDefaultMetadataRepoVersion(() -> "1.1.18");
        assertEquals("1.1.18", nativeKBean.getEffectiveMetadataRepoVersion());

        nativeKBean.metadataRepoVersion = " 1.1.17 ";
        assertEquals("1.1.17", nativeKBean.getEffectiveMetadataRepoVersion());
    }

    @Test
    void metadataRepoVersion_fromProperties_wins(@TempDir Path tempDir) throws Exception {
        Path baseDir = tempDir.toRealPath();
        Files.writeString(baseDir.resolve("jeka.properties"), "@native.metadataRepoVersion=1.1.16\n");
        NativeKBean nativeKBean = KBeanTestLoader.load(baseDir, NativeKBean.class);
        nativeKBean.setDefaultMetadataRepoVersion(() -> "1.1.18");

        assertEquals("1.1.16", nativeKBean.getEffectiveMetadataRepoVersion());
    }

}
