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

package dev.jeka.core.api.java;

import dev.jeka.core.api.utils.JkUtilsString;

/**
 * A Java specification version, such as 8, 17 or 21.
 */
public final class JkJavaVersion implements Comparable<JkJavaVersion> {

    /**
     * Creates a Java specification version from the specified string. Accepts forms such as "21", "1.8",
     * "17.0.2" or "21-ea": only the major version is kept.
     *
     * @throws IllegalArgumentException if no major version can be parsed.
     */
    public static JkJavaVersion of(String stringValue) {
        if (stringValue.startsWith("1.8")) {
            return new JkJavaVersion(8);
        }
        if (stringValue.contains(".")) {
            stringValue = JkUtilsString.substringBeforeFirst(stringValue, ".");
        }
        if (stringValue.contains("-")) {
            stringValue = JkUtilsString.substringBeforeFirst(stringValue, "-");
        }
        try {
            int value = Integer.parseInt(stringValue);
            return new JkJavaVersion(value);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Java version should be an integer as 8, 11, 12,... was '"
                    + stringValue + "'");
        }
    }

    /**
     * Returns the version of the running JVM.
     */
    public static JkJavaVersion ofCurrent() {
        return JkJavaVersion.of(System.getProperty("java.version"));
    }

    /** Stands for Java version 8 */
    public static final JkJavaVersion V8 = JkJavaVersion.of("8");

    /** Stands for Java version 11 */
    public static final JkJavaVersion V11 = JkJavaVersion.of("11");

    /** Stands for Java version 17 */
    public static final JkJavaVersion V17 = JkJavaVersion.of("17");

    /** Stands for Java version 21 */
    public static final JkJavaVersion V21 = JkJavaVersion.of("21");

    /** Stands for Java version 25 */
    public static final JkJavaVersion V25 = JkJavaVersion.of("25");

    /**
     * Last LTS version at the time of releasing this JeKa version.
     */
    public static final JkJavaVersion LAST_LTS = V25;

    private final int value;

    private JkJavaVersion(int value) {
        this.value = value;
    }

    /**
     * Returns the major version number.
     */
    public int get() {
        return value;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }

        final JkJavaVersion that = (JkJavaVersion) o;

        return value == that.value;
    }

    @Override
    public int hashCode() {
        return value;
    }

    @Override
    public String toString() {
        return Integer.toString(value);
    }

    @Override
    public int compareTo(JkJavaVersion o) {
        return Integer.compare(this.value, o.value);
    }

    /**
     * Returns <code>true</code> if this version is equal to or greater than the specified one.
     */
    public boolean isEqualOrGreaterThan(JkJavaVersion other) {
        return this.compareTo(other) >= 0;
    }

    /**
     * Returns <code>true</code> if this version is equal to or greater than the specified major version.
     */
    public boolean isEqualOrGreaterThan(int other) {
        return isEqualOrGreaterThan(JkJavaVersion.of(Integer.toString(other)));
    }

}
