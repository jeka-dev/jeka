package dev.jeka.core.api.project;

import dev.jeka.core.api.utils.JkUtilsIO;
import org.junit.jupiter.api.Test;

import java.net.URL;
import java.util.HashMap;

import static org.junit.jupiter.api.Assertions.*;

class LocalAndTxtDependenciesTest {

    @Test
    void legacyFormat_doubleAt_isGlobalExclusion(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir)
            throws Exception {
        java.nio.file.Path file = dir.resolve("deps.txt");
        String nl = System.lineSeparator();
        java.nio.file.Files.write(file, ("== COMPILE ==" + nl + "org.acme:a:1.0" + nl + "@@ org.acme:excluded" + nl)
                .getBytes());
        LocalAndTxtDependencies deps = LocalAndTxtDependencies.ofTextDescription(file.toUri().toURL(), null, null,
                new HashMap<>());
        assertEquals(1, deps.getCompile().getGlobalExclusions().size());
        assertEquals(1, deps.getCompile().getEntries().size());
    }

    @Test
    void testFromDescription()  {
        URL url = LocalAndTxtDependenciesTest.class.getResource(JkDependenciesTxt.PROJECT_DEPENDENCIES_FILE);
        LocalAndTxtDependencies commonDeps = LocalAndTxtDependencies.ofTextDescription(url, null, null, new HashMap<>());
        assertEquals(4, commonDeps.getCompile().getEntries().size());
        assertEquals(6, commonDeps.getRuntime().getEntries().size());
        assertEquals(11, commonDeps.getTest().getEntries().size());

        assertEquals(0, commonDeps.getCompile().getVersionProvider().getBoms().size());
    }

    @Test
    void legacyFormat_isDetected() {
        URL url = LocalAndTxtDependenciesTest.class.getResource(JkDependenciesTxt.PROJECT_DEPENDENCIES_FILE);
        String content = JkUtilsIO.read(url);
        assertTrue(LocalAndTxtDependencies.isLegacyFormat(content));
    }

    @Test
    void newFormat_isDetected() {
        URL url = LocalAndTxtDependenciesTest.class.getResource("jeka.project.deps-ini");
        String content = JkUtilsIO.read(url);
        assertFalse(LocalAndTxtDependencies.isLegacyFormat(content));
    }

    @Test
    void newFormat_withOtherSectionsOrEmpty_isDetected() {
        assertFalse(LocalAndTxtDependencies.isLegacyFormat("[processor]\norg.projectlombok:lombok:1.18.38\n"));
        assertFalse(LocalAndTxtDependencies.isLegacyFormat("# comment\n[compile-only]\norg.projectlombok:lombok\n"));
        assertFalse(LocalAndTxtDependencies.isLegacyFormat(""));
        assertFalse(LocalAndTxtDependencies.isLegacyFormat("# nothing yet\n\n"));
        assertTrue(LocalAndTxtDependencies.isLegacyFormat("com.google.guava:guava:33.4.8-jre\n"));
    }

}