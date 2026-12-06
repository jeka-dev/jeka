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

import java.io.Serializable;
import dev.jeka.core.api.utils.JkUtilsAssert;
import dev.jeka.core.api.utils.JkUtilsString;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * A module version, as "1.0.2", "2.0-SNAPSHOT" or a dynamic version as "1.4.+". Versions are comparable.
 *
 * @author Jerome Angibaud
 */
public final class JkVersion implements Comparable<JkVersion>, Serializable {

    private static final long serialVersionUID = 1L;


    /** Stands for an unspecified version. */
    public static final JkVersion UNSPECIFIED = new JkVersion("UNSPECIFIED-SNAPSHOT");

    /** The suffix of snapshot versions. */
    public static final String SNAPSHOT_SUFIX = "-SNAPSHOT";

    /** Compares version strings according to the Maven version ordering. */
    public static final Comparator<String> VERSION_COMPARATOR = ComparableVersion.versionComparator();

    /**
     * Creates a {@link JkVersion} with the specified value. Returns {@link #UNSPECIFIED} if the value is
     * <code>null</code> or blank.
     */
    public static JkVersion of(String name) {
        if (JkUtilsString.isBlank(name)) {
            return UNSPECIFIED;
        }
        return new JkVersion(name);
    }

    private final String value;

    private JkVersion(String value) {
        super();
        JkUtilsAssert.argument(value != null, "value can't be null");
        JkUtilsAssert.argument(!JkUtilsString.isBlank(value), "value can't ne blank");
        this.value = value;
    }

    /**
     * Returns the value of the version.
     */
    public String getValue() {
        return value;
    }

    /**
     * Returns <code>true</code> if this version stands for a snapshot one.
     */
    public boolean isSnapshot() {
        return this.value.toLowerCase().endsWith("-snapshot");
    }

    /**
     * Returns the snapshot version of this version, adding the <i>-SNAPSHOT</i> suffix if absent.
     */
    public JkVersion toSnapshot() {
        if (this.isSnapshot()) {
            return this;
        }
        return JkVersion.of(this.value + SNAPSHOT_SUFIX);
    }

    @Override
    public int compareTo(JkVersion other) {
        if (this.isUnspecified()) {
            if (other.isUnspecified()) {
                return 0;
            }
            return -1;
        } else if (other.isUnspecified()) {
            return 1;
        }
        return VERSION_COMPARATOR.compare(value, other.value);
    }

    /**
     * Returns <code>true</code> if this version is greater than the specified one. An unspecified version is
     * lower than any other.
     */
    public boolean isGreaterThan(JkVersion other) {
        return this.compareTo(other) > 0;
    }

    /**
     * Returns the parts of this version separated by '.'.
     */
    public List<String> toItems() {
        return Arrays.asList(this.value.split("\\."));
    }

    /**
     * Returns <code>true</code> if every '.'-separated part of this version is made of digits only.
     */
    public boolean isDigitsOnly() {
        return !toItems().stream().anyMatch(item -> !JkUtilsString.isDigits(item));
    }

    /**
     * Returns <code>true</code> if the definition stands for a dynamic version
     * (as "1.4.+", "[1.0,2.0[", "3.0-SNAPSHOT", ...) or <code>false</code> if
     * it stands for a fixed one (as "1.4.0", "2.0.3-23654114", ...).
     */
    public boolean isDynamic() {
        if (value.endsWith(SNAPSHOT_SUFIX)) {
            return true;
        }
        return this.isDynamicAndResolvable();
    }

    /**
     * Returns <code>true</code> if this version is unspecified.
     */
    public boolean isUnspecified() {
        return this.equals(UNSPECIFIED);
    }

    /**
     * Returns <code>true</code> if the definition stands for a resolvable dynamic
     * version (as "+", "1.4.+", "[1.0, 2.0[", "latest.release", ...).<br/>
     * Returns <code>false</code> if the version is static or snapshot (as
     * 1.4.0, 3.1-SNAPSHOT): a snapshot is not considered as 'resolvable'.
     */
    public boolean isDynamicAndResolvable() {
        if ("+".equals(value)) {
            return true;
        }
        if (JkUtilsString.endsWithAny(value, ".+", ")", "]", "[")) {
            return true;
        }
        if (value.startsWith("latest.")) {
            return true;
        }
        return JkUtilsString.startsWithAny(value, "[", "]", "(")
                && JkUtilsString.endsWithAny(value, ")", "]", "[");
    }

    /**
     * Returns the block at the specified index, blocks being the parts of the version separated with '.'.
     *
     * @throws IllegalArgumentException if the version has no block at the specified index.
     */
    public String getBlock(int index) {
        String[] items = this.value.split("\\.");
        if (index >= items.length) {
            throw new IllegalArgumentException("Version " + this.value + " does not contains " + (index+1) + " blocks separated with '.'.");
        }
        return items[index];
    }

    /**
     * Returns <code>true</code> if the version has a block at the specified index, i.e. if {@link #getBlock(int)}
     * won't throw an {@link IllegalArgumentException}.
     */
    public boolean hasBlockAt(int index) {
        String[] items = this.value.split("\\.");
        return index < items.length;
    }

    @Override
    public int hashCode() {
        final int prime = 31;
        int result = 1;
        result = prime * result + ((value == null) ? 0 : value.hashCode());
        return result;
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (obj == null) {
            return false;
        }
        if (getClass() != obj.getClass()) {
            return false;
        }
        final JkVersion other = (JkVersion) obj;
        if (value == null) {
            return other.value == null;
        } else return value.equals(other.value);
    }

    @Override
    public String toString() {
        return value;
    }

}
