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

import dev.jeka.core.api.system.JkLog;
import org.w3c.dom.Element;

import java.util.Locale;

/**
 * Evaluates the <code>activation</code> element of a POM profile, as Maven does for POMs read from repositories:
 * all declared conditions must hold. <code>activeByDefault</code> is handled by the caller. File conditions
 * never hold, as there is no project directory.
 */
final class ProfileActivation {

    private static final String WINDOWS = "windows";

    private ProfileActivation() {
    }

    static boolean isActive(Element activation) {
        if (activation == null) {
            return false;
        }
        boolean hasCondition = false;
        String jdk = Xml.text(activation, "jdk");
        if (jdk != null) {
            hasCondition = true;
            if (!jdkMatches(jdk)) {
                return false;
            }
        }
        Element property = Xml.child(activation, "property");
        if (property != null) {
            hasCondition = true;
            if (!propertyMatches(Xml.text(property, "name"), Xml.text(property, "value"))) {
                return false;
            }
        }
        Element os = Xml.child(activation, "os");
        if (os != null) {
            hasCondition = true;
            if (!osMatches(os)) {
                return false;
            }
        }
        if (Xml.child(activation, "file") != null) {
            return false;
        }
        return hasCondition;
    }

    private static boolean jdkMatches(String jdk) {
        String javaVersion = System.getProperty("java.version");
        if (jdk.startsWith("!")) {
            return !javaVersion.startsWith(jdk.substring(1));
        }
        if (jdk.startsWith("[") || jdk.startsWith("(")) {
            try {
                return VersionConstraint.parse(jdk).matches(javaVersion);
            } catch (IllegalArgumentException e) {
                // As Maven: a malformed range doesn't fail the resolution, the profile is just inactive
                JkLog.verbose("Ignore profile activation on JDK '%s': %s", jdk, e.getMessage());
                return false;
            }
        }
        return javaVersion.startsWith(jdk);
    }

    private static boolean propertyMatches(String name, String value) {
        if (name == null) {
            return false;
        }
        if (name.startsWith("!")) {
            return System.getProperty(name.substring(1)) == null;
        }
        String actual = System.getProperty(name);
        if (value == null) {
            return actual != null;
        }
        if (value.startsWith("!")) {
            return !value.substring(1).equals(actual);
        }
        return value.equals(actual);
    }

    private static boolean osMatches(Element os) {
        String osName = System.getProperty("os.name").toLowerCase(Locale.ROOT);
        String osArch = System.getProperty("os.arch").toLowerCase(Locale.ROOT);
        return matches(Xml.text(os, "family"), ProfileActivation::familyMatches)
                && matches(Xml.text(os, "name"), osName::equals)
                && matches(Xml.text(os, "arch"), osArch::equals);
    }

    private static boolean matches(String expected, java.util.function.Predicate<String> predicate) {
        if (expected == null) {
            return true;
        }
        String value = expected.toLowerCase(Locale.ROOT);
        if (value.startsWith("!")) {
            return !predicate.test(value.substring(1));
        }
        return predicate.test(value);
    }

    private static boolean familyMatches(String family) {
        String osName = System.getProperty("os.name").toLowerCase(Locale.ROOT);
        String pathSeparator = System.getProperty("path.separator");
        return switch (family) {
            case WINDOWS -> osName.contains(WINDOWS);
            case "mac" -> osName.contains("mac");
            case "unix" -> ":".equals(pathSeparator);
            case "dos" -> ";".equals(pathSeparator) && !osName.contains(WINDOWS);
            default -> osName.contains(family);
        };
    }

}
