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

package dev.jeka.core.api.depmanagement;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds the newer versions of modules in repositories, as the latest patch, minor and major versions, reading the
 * <i>maven-metadata.xml</i> of each module.
 * <p>
 * Unstable versions (alpha, beta, RC, milestone, snapshot...) are ignored unless {@link #setIncludeUnstable(boolean)}
 * is set. When the current version has a qualifier, as <code>33.0.0-jre</code>, only the versions having the same
 * qualifier are proposed.
 * <p>
 * Mutable: a build-structure object, whose <code>set…</code> methods return this instance
 * (see {@linkplain dev.jeka.core.api the rule of the API}).
 */
public final class JkVersionUpdateFinder {

    /**
     * Level of a version update, according to the first numeric part that changes: <code>major.minor.patch</code>.
     */
    public enum Level {

        /** Only the third (or a later) numeric part changes. */
        PATCH,

        /** The second numeric part changes. */
        MINOR,

        /** The first numeric part changes. */
        MAJOR
    }

    /**
     * The newer versions of a module.
     *
     * @param moduleId    The module.
     * @param current     The current version.
     * @param latestPatch The latest version of the same major and minor version, or <code>null</code>.
     * @param latestMinor The latest version of the same major version, with a higher minor, or <code>null</code>.
     * @param latestMajor The latest version with a higher major, or <code>null</code>.
     */
    public record Update(JkModuleId moduleId, JkVersion current, JkVersion latestPatch, JkVersion latestMinor,
                         JkVersion latestMajor) {

        /**
         * Returns <code>true</code> if no newer version exists.
         */
        public boolean isEmpty() {
            return latestPatch == null && latestMinor == null && latestMajor == null;
        }

        /**
         * Returns the latest version up to the specified level: e.g. with {@link Level#MINOR}, the latest minor
         * version, or the latest patch one if there is no newer minor version.
         */
        public Optional<JkVersion> latest(Level maxLevel) {
            if (maxLevel == Level.MAJOR && latestMajor != null) {
                return Optional.of(latestMajor);
            }
            if (maxLevel != Level.PATCH && latestMinor != null) {
                return Optional.of(latestMinor);
            }
            return Optional.ofNullable(latestPatch);
        }

        /**
         * Returns the highest level of the available updates, or empty if there is none.
         */
        public Optional<Level> highestLevel() {
            if (latestMajor != null) {
                return Optional.of(Level.MAJOR);
            }
            if (latestMinor != null) {
                return Optional.of(Level.MINOR);
            }
            return latestPatch != null ? Optional.of(Level.PATCH) : Optional.empty();
        }
    }

    // A qualifier marking a version as unstable, as '-alpha1', '.Beta2', '-RC1', '-M3', '-SNAPSHOT', '-ea+12'
    private static final Pattern UNSTABLE = Pattern.compile(
            "(?i)(^|[.\\-_+])(alpha|beta|rc|cr|m|milestone|preview|pre|snapshot|ea|dev|incubating|nightly)"
                    + "([.\\-_]?\\d+)*([.\\-_+].*)?$");

    // The leading numeric parts of a version, and the rest
    private static final Pattern NUMERIC_PREFIX = Pattern.compile("^(\\d+(?:\\.\\d+)*)(.*)$");

    private final JkRepoSet repos;

    private boolean includeUnstable;

    private final Map<JkModuleId, List<String>> versionCache = new HashMap<>();

    private JkVersionUpdateFinder(JkRepoSet repos) {
        this.repos = repos;
    }

    /**
     * Creates a finder reading the versions from the specified repositories. The versions of a module are read from
     * the first repository holding it.
     */
    public static JkVersionUpdateFinder of(JkRepoSet repos) {
        return new JkVersionUpdateFinder(repos);
    }

    /**
     * Sets whether unstable versions (alpha, beta, RC, milestone, snapshot...) are proposed. Default is
     * <code>false</code>.
     */
    public JkVersionUpdateFinder setIncludeUnstable(boolean includeUnstable) {
        this.includeUnstable = includeUnstable;
        return this;
    }

    public boolean isIncludeUnstable() {
        return includeUnstable;
    }

    /**
     * Returns the newer versions of the specified module, available in the repositories.
     */
    public Update find(JkModuleId moduleId, JkVersion current) {
        List<String> versions = versionCache.computeIfAbsent(moduleId,
                id -> repos.findVersionsOf(id.toString()));
        return find(moduleId, current, versions);
    }

    // Visible for testing: computes the update from the specified versions
    Update find(JkModuleId moduleId, JkVersion current, List<String> versions) {
        String currentQualifier = stableQualifier(current.getValue());
        JkVersion patch = null;
        JkVersion minor = null;
        JkVersion major = null;
        for (String candidateValue : versions) {
            if (!includeUnstable && isUnstable(candidateValue)) {
                continue;
            }
            if (!currentQualifier.equalsIgnoreCase(stableQualifier(candidateValue))) {
                continue;
            }
            JkVersion candidate = JkVersion.of(candidateValue);
            Optional<Level> level = levelOf(current, candidate);
            if (level.isEmpty()) {
                continue;
            }
            switch (level.get()) {
                case PATCH -> patch = max(patch, candidate);
                case MINOR -> minor = max(minor, candidate);
                case MAJOR -> major = max(major, candidate);
            }
        }
        return new Update(moduleId, current, patch, minor, major);
    }

    /**
     * Returns <code>true</code> if the specified version is unstable: alpha, beta, release candidate, milestone,
     * preview, snapshot, early access...
     */
    public static boolean isUnstable(String version) {
        return UNSTABLE.matcher(version).find();
    }

    /**
     * Returns the level of the update from a version to another, or empty if the other is not greater.
     */
    public static Optional<Level> levelOf(JkVersion from, JkVersion to) {
        if (!to.isGreaterThan(from)) {
            return Optional.empty();
        }
        int[] fromParts = numericParts(from.getValue());
        int[] toParts = numericParts(to.getValue());
        if (part(toParts, 0) != part(fromParts, 0)) {
            return Optional.of(Level.MAJOR);
        }
        if (part(toParts, 1) != part(fromParts, 1)) {
            return Optional.of(Level.MINOR);
        }
        return Optional.of(Level.PATCH);
    }

    private static int[] numericParts(String version) {
        Matcher matcher = NUMERIC_PREFIX.matcher(version);
        if (!matcher.matches()) {
            return new int[0];
        }
        String[] items = matcher.group(1).split("\\.");
        int[] result = new int[items.length];
        for (int i = 0; i < items.length; i++) {
            try {
                result[i] = Integer.parseInt(items[i]);
            } catch (NumberFormatException e) {  // too large for an int
                result[i] = Integer.MAX_VALUE;
            }
        }
        return result;
    }

    private static int part(int[] parts, int index) {
        return index < parts.length ? parts[index] : 0;
    }

    // The qualifier after the numeric parts, as 'jre' in '33.0.0-jre', unless it marks a release ('RELEASE',
    // 'Final', 'GA') or an unstable version, which don't make variants
    private static String stableQualifier(String version) {
        if (isUnstable(version)) {
            return "";
        }
        Matcher matcher = NUMERIC_PREFIX.matcher(version);
        if (!matcher.matches()) {
            return "";
        }
        String qualifier = matcher.group(2).replaceFirst("^[.\\-_]", "").toUpperCase(Locale.ROOT);
        return switch (qualifier) {
            case "RELEASE", "FINAL", "GA" -> "";
            default -> qualifier;
        };
    }

    private static JkVersion max(JkVersion current, JkVersion candidate) {
        return current == null || candidate.isGreaterThan(current) ? candidate : current;
    }

}
