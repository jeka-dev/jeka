package dev.jeka.core.api.depmanagement;

import dev.jeka.core.api.depmanagement.JkVersionUpdateFinder.Level;
import dev.jeka.core.api.depmanagement.JkVersionUpdateFinder.Update;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JkVersionUpdateFinderTest {

    private static final JkModuleId MODULE = JkModuleId.of("com.acme:lib");

    @Test
    void find_latestPatchMinorAndMajor() {
        Update update = finder().find(MODULE, JkVersion.of("1.9.0"),
                List.of("1.8.0", "1.9.0", "1.9.1", "1.9.3", "1.10.0", "1.12.2", "2.0.0", "3.1.0", "3.0.0"));
        assertEquals("1.9.3", update.latestPatch().getValue());
        assertEquals("1.12.2", update.latestMinor().getValue());
        assertEquals("3.1.0", update.latestMajor().getValue());
        assertEquals(Level.MAJOR, update.highestLevel().orElseThrow());
        assertEquals("1.12.2", update.latest(Level.MINOR).orElseThrow().getValue());
        assertEquals("1.9.3", update.latest(Level.PATCH).orElseThrow().getValue());
    }

    @Test
    void find_unstableVersions_ignoredByDefault() {
        List<String> versions = List.of("1.0.0", "1.1.0-RC1", "2.0.0-M1", "2.0.0.Beta2", "1.0.1-SNAPSHOT");
        Update update = finder().find(MODULE, JkVersion.of("1.0.0"), versions);
        assertTrue(update.isEmpty(), update.toString());

        Update withUnstable = finder().setIncludeUnstable(true).find(MODULE, JkVersion.of("1.0.0"), versions);
        assertEquals("1.1.0-RC1", withUnstable.latestMinor().getValue());
        assertEquals("2.0.0.Beta2", withUnstable.latestMajor().getValue());
    }

    @Test
    void find_qualifiedVersion_keepsQualifier() {
        Update update = finder().find(MODULE, JkVersion.of("32.1.3-jre"),
                List.of("32.1.3-android", "33.0.0-android", "33.4.8-jre", "33.5.0-jre"));
        assertNull(update.latestPatch());
        assertNull(update.latestMinor());
        assertEquals("33.5.0-jre", update.latestMajor().getValue());
    }

    @Test
    void find_releaseSuffix_isNotAVariant() {
        Update update = finder().find(MODULE, JkVersion.of("5.3.0.RELEASE"), List.of("5.3.39", "6.2.0"));
        assertEquals("5.3.39", update.latestPatch().getValue());
        assertEquals("6.2.0", update.latestMajor().getValue());
    }

    @Test
    void find_rules_maxLevelAndExcludedVersions() {
        JkVersionUpdateFinder finder = finder().setMaxLevel("com.acme:*", Level.PATCH)
                .setExcludedVersions(".*\\.99");
        Update update = finder.find(MODULE, JkVersion.of("1.0.0"), List.of("1.0.1", "1.0.99", "1.2.0", "2.0.0"));
        assertEquals("1.0.1", update.latestPatch().getValue());
        assertNull(update.latestMinor());
        assertNull(update.latestMajor());
    }

    @Test
    void isUnstable() {
        for (String version : List.of("1.0-alpha", "1.0.0-alpha.1", "2.0.0-M3", "5.0.0.Beta1", "1.0-rc2", "1.0-RC",
                "1.0-SNAPSHOT", "21-ea+12", "1.0.0-preview", "1.0-CR1", "1.0.0-dev20250101")) {
            assertTrue(JkVersionUpdateFinder.isUnstable(version), version);
        }
        for (String version : List.of("1.0", "33.0.0-jre", "2.0.0.Final", "5.3.0.RELEASE", "1.0.0-betamax",
                "4.0.1-GA")) {
            assertFalse(JkVersionUpdateFinder.isUnstable(version), version);
        }
    }

    @Test
    void veryLongVersion_doesNotOverflowTheStack() {
        String version = "1" + ".1".repeat(100_000);
        assertTrue(JkVersionUpdateFinder.isUnstable("1.0-rc" + version));
        assertEquals(Level.MAJOR, JkVersionUpdateFinder.levelOf(v(version), v("2")).orElseThrow());
    }

    @Test
    void levelOf() {
        assertEquals(Level.PATCH, JkVersionUpdateFinder.levelOf(v("1.2.3"), v("1.2.4")).orElseThrow());
        assertEquals(Level.PATCH, JkVersionUpdateFinder.levelOf(v("1.2"), v("1.2.1")).orElseThrow());
        assertEquals(Level.MINOR, JkVersionUpdateFinder.levelOf(v("1.2.3"), v("1.10.0")).orElseThrow());
        assertEquals(Level.MAJOR, JkVersionUpdateFinder.levelOf(v("1.9"), v("2.0")).orElseThrow());
        assertTrue(JkVersionUpdateFinder.levelOf(v("2.0"), v("1.9")).isEmpty());
        assertTrue(JkVersionUpdateFinder.levelOf(v("2.0"), v("2.0")).isEmpty());
    }

    private static JkVersion v(String value) {
        return JkVersion.of(value);
    }

    private static JkVersionUpdateFinder finder() {
        return JkVersionUpdateFinder.of(JkRepoSet.of());
    }

}
