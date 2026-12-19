/*
 * Copyright 2014-2024  the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *       https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 *  limitations under the License.
 */

package dev.jeka.core.tool;

import dev.jeka.core.api.depmanagement.JkVersion;
import dev.jeka.core.api.java.JkManifest;
import dev.jeka.core.api.system.JkInfo;
import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.internal.utils.IOUtils;
import dev.jeka.core.internal.utils.PathUtils;
import dev.jeka.core.internal.utils.StringUtils;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URL;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Checks whether the plugins on the JeKa classpath are compatible with the running JeKa version, from the
 * compatibility information that plugins declare in their manifest.
 *
 * @author Jerome Angibaud
 */
public final class JkJekaVersionRanges {

    /**
     * Manifest entry giving the URL of a file that lists breaking changes. When publishing a plugin, authors can't
     * guess which future JeKa version will break compatibility, so they can maintain such a file at this URL.
     * <p>
     * The file is a flat text file.
     * Each line is structured as <code>pluginVersion : jekaVersion</code>.
     * <p>
     * When a KBean of the plugin is instantiated, JeKa reads this file, caches the answer for one day in
     * <code>[JeKa cache]/plugins-compatibility</code>, and logs a warning if the running JeKa version breaks the
     * plugin version. Lines starting with <code>#</code> are comments. Nothing is checked when the plugin or the
     * running JeKa is a SNAPSHOT, nor when the file can't be read (timeout of 3 seconds): it is tried again once the
     * cache expires.
     * <p>
     * The example below means that:<ul>
     *     <li>Every plugin version lower than or equal to 1.2.1.RELEASE is incompatible with any JeKa version
     *     greater than or equal to 0.9.1.RELEASE.</li>
     *     <li>Every plugin version lower than or equal to 1.3.0.RELEASE is incompatible with any JeKa version
     *     greater than or equal to 0.9.5.M1.</li>
     * </ul>
     *
     * <pre><code>
     *     1.2.1.RELEASE : 0.9.1.RELEASE
     *     1.3.0.RELEASE : 0.9.5.M1
     * </code></pre>
     */
    public static final String MANIFEST_BREAKING_CHANGE_URL_ENTRY = "Jeka-Breaking-Change-Url";
    /**
     * Manifest entry giving the lowest JeKa version compatible with a plugin. If it is set and the running JeKa
     * version is lower, a warning is logged when a KBean of the plugin is instantiated.
     */
    public static final String MANIFEST_LOWEST_JEKA_COMPATIBLE_VERSION_ENTRY = "Jeka-Lowest-Compatible-Version";

    private JkJekaVersionRanges() {}

    private static final Set<String> CHECKED_CLASSES = ConcurrentHashMap.newKeySet();

    private static final int URL_TIMEOUT_MILLIS = 3000;

    // Cache content when the breaking change file could not be read
    private static final String UNKNOWN = "?";

    // The breaking change file of a plugin may get new lines: the answer is read again after this delay
    private static final Duration CACHE_DURATION = Duration.ofDays(1);

    /*
     * Warns if the plugin holding this KBean class declares, in its manifest, a range of JeKa versions that excludes the
     * running one. Checked once per class. Never fails: a compatibility check must not break a build.
     */
    // For tests: true once the compatibility of the class has been checked.
    static boolean isChecked(Class<?> kbeanClass) {
        return CHECKED_CLASSES.contains(kbeanClass.getName());
    }

    static void checkCompatibility(Class<?> kbeanClass) {
        if (!CHECKED_CLASSES.add(kbeanClass.getName())) {
            return;
        }
        try {
            JkManifest manifest = jarManifest(kbeanClass);
            if (manifest == null) {
                return;
            }
            compatibilityWarnings(kbeanClass.getName(), manifest, JkVersion.of(JkInfo.getJekaVersion()),
                    JkLocator.getCacheDir().resolve("plugins-compatibility"), JkJekaVersionRanges::openUrl)
                    .forEach(JkLog::warn);
        } catch (RuntimeException e) {
            JkLog.verbose("Compatibility of %s with the running JeKa not checked: %s", kbeanClass.getName(), e);
        }
    }

    /*
     * Returns the manifest of the jar holding the class, or null if the class doesn't come from a jar
     * (e.g. jeka-src classes): another jar's manifest must not be taken for it.
     */
    static JkManifest jarManifest(Class<?> clazz) {
        URL classUrl = clazz.getResource(clazz.getSimpleName() + ".class");
        if (classUrl == null || !"jar".equals(classUrl.getProtocol())) {
            return null;
        }
        String classPath = classUrl.toString();
        String manifestUrl = classPath.substring(0, classPath.lastIndexOf('!') + 1) + "/" + JkManifest.STANDARD_LOCATION;
        try (InputStream inputStream = new URL(manifestUrl).openStream()) {
            return JkManifest.ofInputStream(inputStream);
        } catch (IOException e) {
            return null;  // jar without manifest
        }
    }

    static List<String> compatibilityWarnings(String pluginClassName, JkManifest manifest, JkVersion jekaVersion,
                                              Path cacheDir, Function<String, InputStream> urlOpener) {
        List<String> warnings = new ArrayList<>();
        if (jekaVersion.isUnspecified() || jekaVersion.isSnapshot()) {
            return warnings;  // a development build: its version tells nothing
        }
        String lowestVersion = manifest.getMainAttribute(MANIFEST_LOWEST_JEKA_COMPATIBLE_VERSION_ENTRY);
        if (!isBlankOrNull(lowestVersion) && jekaVersion.compareTo(JkVersion.of(lowestVersion.trim())) < 0) {
            warnings.add(String.format("Plugin %s needs JeKa %s or higher, but JeKa %s is running. " +
                    "It may not work properly: upgrade JeKa (jeka.version property).",
                    pluginClassName, lowestVersion.trim(), jekaVersion));
        }
        String breakingChangeUrl = manifest.getMainAttribute(MANIFEST_BREAKING_CHANGE_URL_ENTRY);
        JkVersion pluginVersion = JkVersion.of(manifest.getMainAttribute(JkManifest.IMPLEMENTATION_VERSION));
        if (isBlankOrNull(breakingChangeUrl) || pluginVersion.isUnspecified() || pluginVersion.isSnapshot()) {
            return warnings;
        }
        PluginAndJekaVersion effectiveVersions = new PluginAndJekaVersion(pluginVersion, jekaVersion);
        PluginAndJekaVersion breakingVersions = breakingVersions(pluginClassName, breakingChangeUrl.trim(),
                effectiveVersions, cacheDir, urlOpener);
        if (breakingVersions != null) {
            warnings.add(String.format("Plugin %s %s does not work with JeKa %s or higher, and JeKa %s is running. " +
                    "Use a plugin version higher than %s, or a JeKa version lower than %s.",
                    pluginClassName, pluginVersion, breakingVersions.jekaVersion, jekaVersion,
                    breakingVersions.pluginVersion, breakingVersions.jekaVersion));
        }
        return warnings;
    }

    // Returns null when these versions are compatible, or when it can't be known
    private static PluginAndJekaVersion breakingVersions(String pluginClassName, String breakingChangeUrl,
                                                         PluginAndJekaVersion effectiveVersions, Path cacheDir,
                                                         Function<String, InputStream> urlOpener) {
        String fileName = (pluginClassName + "-" + effectiveVersions.pluginVersion + "-" + effectiveVersions.jekaVersion)
                .replaceAll("[^A-Za-z0-9._-]", "_") + ".txt";
        Path cacheFile = cacheDir.resolve(fileName);
        if (isFresh(cacheFile)) {
            return readCache(cacheFile);
        }
        CompatibilityBreak compatibilityBreak;
        try (InputStream inputStream = urlOpener.apply(breakingChangeUrl)) {
            compatibilityBreak = CompatibilityBreak.of(inputStream);
        } catch (IOException | RuntimeException e) {
            JkLog.verbose("Can't read %s, so the compatibility of %s with the running JeKa is not checked: %s",
                    breakingChangeUrl, pluginClassName, e);
            if (isCached(cacheFile)) {
                return readCache(cacheFile);
            }
            // Not tried again before the cache expires: a placeholder or unreachable URL costs one attempt a day
            PathUtils.createDirectories(cacheDir);
            PathUtils.write(cacheFile, UNKNOWN.getBytes(StandardCharsets.UTF_8));
            return null;
        }
        PluginAndJekaVersion result = compatibilityBreak.getBreakingJekaVersion(effectiveVersions);
        String content = result == null ? "" : result.pluginVersion + " : " + result.jekaVersion;
        PathUtils.createDirectories(cacheDir);
        PathUtils.write(cacheFile, content.getBytes(StandardCharsets.UTF_8));
        return result;
    }

    // Plugins published with setCompatibilityRange(manifest, x, null) have the 'null' string as value
    private static boolean isBlankOrNull(String value) {
        return StringUtils.isBlank(value) || "null".equals(value.trim());
    }

    private static boolean isCached(Path cacheFile) {
        return Files.isRegularFile(cacheFile);
    }

    private static boolean isFresh(Path cacheFile) {
        if (!isCached(cacheFile)) {
            return false;
        }
        try {
            Instant modified = Files.getLastModifiedTime(cacheFile).toInstant();
            return modified.plus(CACHE_DURATION).isAfter(Instant.now());
        } catch (IOException e) {
            return false;
        }
    }

    private static PluginAndJekaVersion readCache(Path cacheFile) {
        String content = new String(PathUtils.readAllBytes(cacheFile), StandardCharsets.UTF_8).trim();
        if (content.isEmpty() || content.equals(UNKNOWN)) {
            return null;
        }
        String[] items = content.split(":");
        if (items.length != 2) {
            return null;  // corrupted: read as compatible
        }
        return new PluginAndJekaVersion(items[0].trim(), items[1].trim());
    }

    private static InputStream openUrl(String url) {
        try {
            URLConnection connection = new URL(url).openConnection();
            connection.setConnectTimeout(URL_TIMEOUT_MILLIS);
            connection.setReadTimeout(URL_TIMEOUT_MILLIS);
            return connection.getInputStream();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Adds the entries declaring the range of JeKa versions compatible with a plugin to the specified manifest.
     * @param lowestVersion The lowest compatible JeKa version. If <code>null</code> or blank, no entry is added.
     * @param breakingChangeUrl The URL of the breaking change file. If <code>null</code> or blank, no entry is added.
     * @see JkJekaVersionRanges#MANIFEST_LOWEST_JEKA_COMPATIBLE_VERSION_ENTRY
     * @see JkJekaVersionRanges#MANIFEST_BREAKING_CHANGE_URL_ENTRY
     */
    public static void setCompatibilityRange(JkManifest manifest, String lowestVersion, String breakingChangeUrl) {
        // A null value would be written as the 'null' string
        if (!StringUtils.isBlank(lowestVersion)) {
            manifest.addMainAttribute(MANIFEST_LOWEST_JEKA_COMPATIBLE_VERSION_ENTRY, lowestVersion);
        }
        if (!StringUtils.isBlank(breakingChangeUrl)) {
            manifest.addMainAttribute(MANIFEST_BREAKING_CHANGE_URL_ENTRY, breakingChangeUrl);
        }
    }

    /**
     * Returns a manifest customizer that adds the compatibility range entries, as
     * {@link #setCompatibilityRange(JkManifest, String, String)} does.
     */
    public static Consumer<JkManifest> manifestCustomizer(String lowestVersion, String breakingChangeUrl) {
        return manifest -> setCompatibilityRange(manifest, lowestVersion, breakingChangeUrl);
    }

    static class CompatibilityBreak {

        private final Map<JkVersion, JkVersion> versionMap;

        private CompatibilityBreak(Map<JkVersion, JkVersion> versionMap) {
            this.versionMap = versionMap;
        }

        static CompatibilityBreak of(String url) {
            try (InputStream is = IOUtils.inputStream(new URL(url))){
                return of(is);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        static CompatibilityBreak of(InputStream inputStream) {
            List<String> lines = IOUtils.readAsLines(inputStream);
            Map<JkVersion, JkVersion> versionMap = new LinkedHashMap<>();
            for (String line : lines) {
                if (line.trim().startsWith("#")) {  // as the commented example written by the plugin scaffold
                    continue;
                }
                String[] items = line.split(":");
                if (items.length != 2) {
                    continue;
                }
                JkVersion pluginVersion = JkVersion.of(items[0].trim());
                JkVersion jekaVersion = JkVersion.of(items[1].trim());
                versionMap.put(pluginVersion, jekaVersion);
            }
            return new CompatibilityBreak(versionMap);
        }

        PluginAndJekaVersion getBreakingJekaVersion(PluginAndJekaVersion effectiveVersions) {
            Map.Entry<JkVersion, JkVersion> result = null;
            for (Map.Entry<JkVersion, JkVersion> entry : this.versionMap.entrySet()) {
                if (effectiveVersions.pluginVersion.compareTo(entry.getKey()) > 0) {
                    continue;
                }
                if (effectiveVersions.jekaVersion.compareTo(entry.getValue()) < 0) {
                    continue;
                }
                if (result == null || entry.getValue().compareTo(result.getValue()) < 0) {
                    result = entry;
                }
            }
            return result == null ? null : new PluginAndJekaVersion(result.getKey(), result.getValue());
        }
    }

    static class PluginAndJekaVersion {

        static final PluginAndJekaVersion EMPTY = new PluginAndJekaVersion((JkVersion) null, null);

        final JkVersion pluginVersion;

        final JkVersion jekaVersion;

        PluginAndJekaVersion(JkVersion pluginVersion, JkVersion jekaVersion) {
            this.pluginVersion = pluginVersion;
            this.jekaVersion = jekaVersion;
        }

        PluginAndJekaVersion(String pluginVersion, String jekaVersion) {
            this(JkVersion.of(pluginVersion), JkVersion.of(jekaVersion));
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;
            PluginAndJekaVersion that = (PluginAndJekaVersion) o;
            if (!Objects.equals(pluginVersion, that.pluginVersion))
                return false;
            return Objects.equals(jekaVersion, that.jekaVersion);
        }

        @Override
        public int hashCode() {
            int result = pluginVersion != null ? pluginVersion.hashCode() : 0;
            result = 31 * result + (jekaVersion != null ? jekaVersion.hashCode() : 0);
            return result;
        }

        @Override
        public String toString() {
            return "PluginAndJekaVersion{" +
                    "pluginVersion=" + pluginVersion +
                    ", jekaVersion=" + jekaVersion +
                    '}';
        }
    }


}
