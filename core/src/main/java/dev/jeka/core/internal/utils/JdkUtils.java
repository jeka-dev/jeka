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

package dev.jeka.core.internal.utils;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Locale;

/**
 * Utility methods to deal with the running JDK. Downloading JDKs is done by {@link dev.jeka.core.api.java.JkJdkCache}.
 */
public final class JdkUtils {

    private JdkUtils() {
        // Can not instantiate
    }

    /**
     * Returns the <code>lib/tools.jar</code> file of the running JDK. This file only exists on JDK 8 and older.
     */
    public static Path toolsJar() {
        final String jdkLocation = System.getProperty("java.home");
        final Path javaHome = Paths.get(jdkLocation);
        return javaHome.resolve("../lib/tools.jar").normalize().toAbsolutePath();
    }

    /**
     * Returns the home dir of the running Java, as given by the <code>java.home</code> system property.
     */
    public static Path javaHome() {
        final String jdkLocation = System.getProperty("java.home");
        return Paths.get(jdkLocation);
    }

    /**
     * Returns the major version of the running Java, e.g. 8 for "1.8.0_392" or 21 for "21.0.2".
     */
    public static int runningMajorVersion() {
        String version = System.getProperty("java.version");
        if(version.startsWith("1.")) {
            version = version.substring(2, 3);
        } else {
            int dot = version.indexOf(".");
            if(dot != -1) { version = version.substring(0, dot); }
        }
        return Integer.parseInt(version);
    }

    /**
     * Returns the architecture of the running system, named as in the foojay API (e.g. "x64", "aarch64"),
     * or "unknown".
     */
    public static String getArch() {
        String arch = System.getProperty("os.arch").toLowerCase(Locale.ENGLISH).replaceAll("[^a-z0-9]+", "");
        if (arch.matches("^(x8664|amd64|ia32e|em64t|x64)$")) {
            return "x64";
        } else if (arch.matches("^(x8632|x86|i[3-6]86|ia32|x32)$")) {
            return "x32";
        } else if (arch.matches("^(aarch64)$")) {
            return "aarch64";
        } else if (arch.matches("^(arm)$")) {
            return "arm";
        } else if (arch.matches("^(ppc64)$")) {
            return "ppc64";
        } else if (arch.matches("^(ppc64le)$")) {
            return "ppc64le";
        } else if (arch.matches("^(s390x)$")) {
            return "s390x";
        } else if (arch.matches("^(arm64)$")) {
            return "arm64";
        } else if (arch.matches("^(riscv64)$")) {
            return "riscv64";
        } else {
            return "unknown";
        }
    }

}
