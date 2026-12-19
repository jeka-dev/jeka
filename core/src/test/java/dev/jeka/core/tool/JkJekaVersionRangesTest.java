package dev.jeka.core.tool;

import dev.jeka.core.api.depmanagement.JkVersion;
import dev.jeka.core.api.java.JkManifest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

class JkJekaVersionRangesTest {

    private static final String URL = "https://example.com/breaking_versions.txt";

    private static final String PLUGIN = "dev.example.FooKBean";

    // A plugin KBean built for another JeKa can fail while its members are read (a removed class in a signature):
    // the compatibility warning must come first.
    @Test
    void beanDescription_checksCompatibilityFirst() {
        JkBeanDescription.of(DescribedKBean.class, true);
        assertTrue(JkJekaVersionRanges.isChecked(DescribedKBean.class));
    }

    static class DescribedKBean extends KBean {
        public void run() {
        }
    }

    @Test
    void lowestVersion_higherThanRunningJeka_warns(@TempDir Path cache) {
        JkManifest manifest = manifest("0.11.59-0", "0.11.60", null);

        List<String> warnings = warnings(manifest, "0.11.59", cache, url -> fail("no URL to read"));

        assertEquals(1, warnings.size(), warnings.toString());
        assertTrue(warnings.get(0).contains("needs JeKa 0.11.60 or higher, but JeKa 0.11.59 is running"), warnings.get(0));
    }

    @Test
    void lowestVersion_equalOrLower_noWarning(@TempDir Path cache) {
        JkManifest manifest = manifest("0.11.59-0", "0.11.59", null);

        assertTrue(warnings(manifest, "0.11.59", cache, url -> fail("no URL")).isEmpty());
        assertTrue(warnings(manifest, "0.11.71", cache, url -> fail("no URL")).isEmpty());
    }

    @Test
    void runningJekaSnapshotOrUnknown_noCheck(@TempDir Path cache) {
        JkManifest manifest = manifest("0.11.59-0", "99.0", URL);
        Function<String, InputStream> opener = url -> fail("no URL to read");

        assertTrue(warnings(manifest, "master-SNAPSHOT", cache, opener).isEmpty());
        assertTrue(JkJekaVersionRanges.compatibilityWarnings(PLUGIN, manifest, JkVersion.UNSPECIFIED, cache, opener)
                .isEmpty());
    }

    @Test
    void breakingChange_matchingRunningJeka_warnsAndIsCached(@TempDir Path cache) {
        JkManifest manifest = manifest("0.11.59-0", "0.11.59", URL);
        AtomicInteger reads = new AtomicInteger();
        Function<String, InputStream> opener = url -> {
            reads.incrementAndGet();
            assertEquals(URL, url);
            return stream("## Next line means plugin 2.4.0.RC11 is not compatible with Jeka 0.9.0.RELEASE and above\n"
                    + "## 2.4.0.RC11 : 0.9.0.RELEASE   (remove this comment and leading '##' to be effective)\n"
                    + "0.11.59-0 : 0.11.72\n");
        };

        List<String> warnings = warnings(manifest, "0.11.72", cache, opener);

        assertEquals(1, warnings.size(), warnings.toString());
        assertTrue(warnings.get(0).contains("0.11.59-0 does not work with JeKa 0.11.72 or higher"), warnings.get(0));
        assertTrue(warnings.get(0).contains("plugin version higher than 0.11.59-0"), warnings.get(0));

        // Read from the cache the next time
        assertEquals(warnings, warnings(manifest, "0.11.72", cache, url -> fail("cache not used")));
        assertEquals(1, reads.get());
    }

    @Test
    void breakingChange_forOlderJekaOrPlugin_noWarning(@TempDir Path cache) {
        Function<String, InputStream> opener = url -> stream("0.11.59-0 : 0.11.72\n");

        assertTrue(warnings(manifest("0.11.59-0", null, URL), "0.11.71", cache, opener).isEmpty());
        assertTrue(warnings(manifest("0.11.59-1", null, URL), "0.11.72", cache, opener).isEmpty());
    }

    @Test
    void compatibleAnswer_isCachedToo(@TempDir Path cache) {
        JkManifest manifest = manifest("0.11.59-0", null, URL);
        AtomicInteger reads = new AtomicInteger();
        Function<String, InputStream> opener = url -> {
            reads.incrementAndGet();
            return stream("0.11.0-0 : 0.11.10\n");
        };

        assertTrue(warnings(manifest, "0.11.71", cache, opener).isEmpty());
        assertTrue(warnings(manifest, "0.11.71", cache, opener).isEmpty());

        assertEquals(1, reads.get());
    }

    @Test
    void staleCache_isReadAgain(@TempDir Path cache) throws Exception {
        JkManifest manifest = manifest("0.11.59-0", null, URL);
        assertTrue(warnings(manifest, "0.11.72", cache, url -> stream("")).isEmpty());
        try (var files = Files.list(cache)) {
            Path cacheFile = files.findFirst().orElseThrow();
            Files.setLastModifiedTime(cacheFile, FileTime.from(Instant.now().minus(Duration.ofDays(2))));
        }

        // A line added since then is taken
        List<String> warnings = warnings(manifest, "0.11.72", cache, url -> stream("0.11.59-0 : 0.11.72"));

        assertEquals(1, warnings.size(), warnings.toString());
    }

    @Test
    void unreachableUrl_noWarningNoFailure(@TempDir Path cache) {
        JkManifest manifest = manifest("0.11.59-0", null, URL);
        Function<String, InputStream> failing = url -> {
            throw new UncheckedIOException(new java.net.SocketTimeoutException("timed out"));
        };

        assertTrue(warnings(manifest, "0.11.72", cache, failing).isEmpty());
    }

    @Test
    void unreachableUrl_notTriedAgainBeforeExpiry(@TempDir Path cache) {
        JkManifest manifest = manifest("0.11.59-0", null, URL);
        AtomicInteger reads = new AtomicInteger();
        Function<String, InputStream> failing = url -> {
            reads.incrementAndGet();
            throw new UncheckedIOException(new java.io.FileNotFoundException(url));
        };

        assertTrue(warnings(manifest, "0.11.72", cache, failing).isEmpty());
        assertTrue(warnings(manifest, "0.11.72", cache, failing).isEmpty());

        assertEquals(1, reads.get());
    }

    @Test
    void nullValues_notWrittenAndNullStringIgnored(@TempDir Path cache) {
        JkManifest manifest = JkManifest.of();
        JkJekaVersionRanges.setCompatibilityRange(manifest, "0.11.59", null);
        assertNull(manifest.getMainAttribute(JkJekaVersionRanges.MANIFEST_BREAKING_CHANGE_URL_ENTRY));

        // As published by plugins built before this fix
        JkManifest published = manifest("0.11.59-0", "null", "null");
        assertTrue(warnings(published, "0.11.72", cache, url -> fail("no URL to read")).isEmpty());
    }

    @Test
    void unreachableUrl_staleCacheStillUsed(@TempDir Path cache) throws Exception {
        JkManifest manifest = manifest("0.11.59-0", null, URL);
        warnings(manifest, "0.11.72", cache, url -> stream("0.11.59-0 : 0.11.72"));
        try (var files = Files.list(cache)) {
            Path cacheFile = files.findFirst().orElseThrow();
            Files.setLastModifiedTime(cacheFile, FileTime.from(Instant.now().minus(Duration.ofDays(2))));
        }

        List<String> warnings = warnings(manifest, "0.11.72", cache, url -> {
            throw new UncheckedIOException(new java.io.IOException("offline"));
        });

        assertEquals(1, warnings.size(), warnings.toString());
    }

    @Test
    void corruptedCache_readAsCompatible(@TempDir Path cache) throws Exception {
        JkManifest manifest = manifest("0.11.59-0", null, URL);
        warnings(manifest, "0.11.72", cache, url -> stream("0.11.59-0 : 0.11.72"));
        try (var files = Files.list(cache)) {
            Files.writeString(files.findFirst().orElseThrow(), "garbage");
        }

        assertTrue(warnings(manifest, "0.11.72", cache, url -> fail("cache is fresh")).isEmpty());
    }

    @Test
    void pluginSnapshotOrWithoutVersion_noBreakingCheck(@TempDir Path cache) {
        Function<String, InputStream> opener = url -> fail("no URL to read");

        assertTrue(warnings(manifest("0.11.60-0-SNAPSHOT", null, URL), "0.11.72", cache, opener).isEmpty());
        assertTrue(warnings(manifest(null, null, URL), "0.11.72", cache, opener).isEmpty());
    }

    @Test
    void jarManifest_onlyForClassesOfAJar() {
        assertNull(JkJekaVersionRanges.jarManifest(JkJekaVersionRangesTest.class));  // test classes dir
        assertNotNull(JkJekaVersionRanges.jarManifest(Test.class));                  // junit jar
    }

    @Test
    void checkCompatibility_classNotFromJar_noFailure() {
        JkJekaVersionRanges.checkCompatibility(JkJekaVersionRangesTest.class);
        JkJekaVersionRanges.checkCompatibility(JkJekaVersionRangesTest.class);  // checked once, then skipped
        JkJekaVersionRanges.checkCompatibility(Test.class);
    }

    private static List<String> warnings(JkManifest manifest, String jekaVersion, Path cache,
                                         Function<String, InputStream> opener) {
        return JkJekaVersionRanges.compatibilityWarnings(PLUGIN, manifest, JkVersion.of(jekaVersion), cache, opener);
    }

    private static JkManifest manifest(String pluginVersion, String lowestJekaVersion, String breakingChangeUrl) {
        JkManifest manifest = JkManifest.of();
        if (pluginVersion != null) {
            manifest.addMainAttribute(JkManifest.IMPLEMENTATION_VERSION, pluginVersion);
        }
        JkJekaVersionRanges.setCompatibilityRange(manifest, lowestJekaVersion, breakingChangeUrl);
        return manifest;
    }

    private static InputStream stream(String content) {
        return new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8));
    }

}
