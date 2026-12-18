/*
 * Copyright 2014-2026  the original author or authors.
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

package dev.jeka.core.internal.depmanagement.engine;

import dev.jeka.core.api.depmanagement.JkVersion;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * A version as declared on a dependency: a fixed version, a Maven range (<code>[1.0,2.0)</code>,
 * <code>[1.0,2.0),[3.0,)</code>, <code>[1.5]</code>), or a Jeka dynamic version (<code>+</code>,
 * <code>1.+</code>, <code>latest.release</code>, <code>latest.integration</code>).
 */
final class VersionConstraint {

    private static final Comparator<String> COMPARATOR = JkVersion.VERSION_COMPARATOR;

    private record Range(String lower, boolean lowerInclusive, String upper, boolean upperInclusive) {

        boolean contains(String version) {
            if (lower != null) {
                int comparison = COMPARATOR.compare(version, lower);
                if (comparison < 0 || (comparison == 0 && !lowerInclusive)) {
                    return false;
                }
            }
            if (upper != null) {
                int comparison = COMPARATOR.compare(version, upper);
                return comparison < 0 || (comparison == 0 && upperInclusive);
            }
            return true;
        }
    }

    private final String spec;

    private final List<Range> ranges;  // null if this is not a Maven range

    private final String prefix;  // for '1.+' notation, null otherwise

    private final boolean any;  // for '+', 'latest.release' or 'latest.integration'

    private final boolean acceptSnapshots;

    private VersionConstraint(String spec, List<Range> ranges, String prefix, boolean any, boolean acceptSnapshots) {
        this.spec = spec;
        this.ranges = ranges;
        this.prefix = prefix;
        this.any = any;
        this.acceptSnapshots = acceptSnapshots;
    }

    static VersionConstraint parse(String spec) {
        String trimmed = spec.trim();
        boolean snapshots = trimmed.contains("SNAPSHOT");
        if ("+".equals(trimmed) || "latest.release".equals(trimmed)) {
            return new VersionConstraint(spec, null, null, true, false);
        }
        if ("latest.integration".equals(trimmed)) {
            return new VersionConstraint(spec, null, null, true, true);
        }
        if (trimmed.endsWith(".+")) {
            return new VersionConstraint(spec, null, trimmed.substring(0, trimmed.length() - 1), false, false);
        }
        if (trimmed.startsWith("[") || trimmed.startsWith("(")) {
            return new VersionConstraint(spec, parseRanges(trimmed), null, false, snapshots);
        }
        return new VersionConstraint(spec, null, null, false, true);
    }

    /**
     * Returns <code>true</code> if the version must be selected among the available ones.
     */
    boolean isDynamic() {
        return ranges != null || prefix != null || any;
    }

    String getSpec() {
        return spec;
    }

    boolean matches(String version) {
        if (!acceptSnapshots && version.endsWith("-SNAPSHOT")) {
            return false;
        }
        if (any) {
            return true;
        }
        if (prefix != null) {
            return version.startsWith(prefix);
        }
        if (ranges != null) {
            return ranges.stream().anyMatch(range -> range.contains(version));
        }
        return spec.equals(version);
    }

    /**
     * Returns the highest available version matching this constraint.
     */
    Optional<String> select(Collection<String> availableVersions) {
        return availableVersions.stream().filter(this::matches).max(COMPARATOR);
    }

    private static List<Range> parseRanges(String spec) {
        List<Range> result = new ArrayList<>();
        String remaining = spec;
        while (!remaining.isEmpty()) {
            int end = indexOfRangeEnd(remaining);
            if (end < 0) {
                throw new IllegalArgumentException("Invalid version range " + spec);
            }
            result.add(parseRange(remaining.substring(0, end + 1), spec));
            remaining = remaining.substring(end + 1).trim();
            if (remaining.startsWith(",")) {
                remaining = remaining.substring(1).trim();
            }
        }
        return result;
    }

    private static int indexOfRangeEnd(String text) {
        int bracket = text.indexOf(']');
        int parenthesis = text.indexOf(')');
        if (bracket < 0) {
            return parenthesis;
        }
        if (parenthesis < 0) {
            return bracket;
        }
        return Math.min(bracket, parenthesis);
    }

    private static Range parseRange(String range, String spec) {
        boolean lowerInclusive = range.startsWith("[");
        boolean upperInclusive = range.endsWith("]");
        String content = range.substring(1, range.length() - 1).trim();
        int comma = content.indexOf(',');
        if (comma < 0) {
            if (!lowerInclusive || !upperInclusive || content.isEmpty()) {
                throw new IllegalArgumentException("Invalid version range " + spec);
            }
            return new Range(content, true, content, true);
        }
        String lower = content.substring(0, comma).trim();
        String upper = content.substring(comma + 1).trim();
        return new Range(lower.isEmpty() ? null : lower, lowerInclusive, upper.isEmpty() ? null : upper,
                upperInclusive);
    }

    @Override
    public String toString() {
        return spec;
    }

}
