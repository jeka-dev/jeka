/*
 * Copyright 2014-2025  the original author or authors.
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

package dev.jeka.core.internal.system;

import dev.jeka.core.api.system.JkAnsi;
import dev.jeka.core.api.system.JkProperties;
import dev.jeka.core.api.depmanagement.JkCoordinateFileProxy;
import dev.jeka.core.api.java.JkClassLoader;
import dev.jeka.core.api.java.JkInternalChildFirstClassLoader;
import dev.jeka.core.internal.utils.ReflectUtils;
import dev.jeka.core.internal.utils.SystemUtils;

/**
 * Sets up the system console so that it interprets the ANSI escape sequences written by {@link JkAnsi}.<p>
 * This is needed on Windows only, where it relies on Jansi (<code>org.jline:jansi</code>), resolved and loaded
 * at the first call of {@link #of()}. Elsewhere, terminals interpret ANSI natively: nothing is resolved
 * nor loaded, and the methods do nothing.
 */
public interface AnsiConsoleSupport {

    /**
     * Returns the console setup for the current platform: a Jansi-based one on Windows, a no-op one elsewhere.
     */
    static AnsiConsoleSupport of() {
        if (!SystemUtils.IS_WINDOWS) {
            return Cache.NO_OP;
        }
        return Cache.get(JkProperties.ofStandardProperties());
    }

    /**
     * Installs the ANSI support on the system output streams.
     */
    void systemInstall();

    /**
     * Restores the system output streams as they were before {@link #systemInstall()}.
     */
    void systemUninstall();

    /**
     * Holds the single instance of {@link AnsiConsoleSupport}. Not part of the public API.
     */
    class Cache {

        private Cache() {
            // Not meant to be instantiated
        }

        private static final AnsiConsoleSupport NO_OP = new AnsiConsoleSupport() {

            @Override
            public void systemInstall() {
                // No ANSI console to install
            }

            @Override
            public void systemUninstall() {
                // No ANSI console to uninstall
            }
        };

        private static AnsiConsoleSupport CACHED_INSTANCE;

        private static synchronized AnsiConsoleSupport get(JkProperties properties) {
            if (CACHED_INSTANCE != null) {
                return CACHED_INSTANCE;
            }
            String implClass = "dev.jeka.core.api.system.embedded.jansi.JkAnsiConsoleImpl";

            JkCoordinateFileProxy jansiJar = JkCoordinateFileProxy.ofStandardRepos(properties,
                    "org.jline:jansi:3.30.4");
            ClassLoader parentClassloader = AnsiConsoleSupport.class.getClassLoader();
            JkInternalChildFirstClassLoader childFirstClassLoader = JkInternalChildFirstClassLoader.of(jansiJar.get(),
                    parentClassloader);
            Class<?> clazz = JkClassLoader.of(childFirstClassLoader).load(implClass);
            CACHED_INSTANCE = ReflectUtils.invokeStaticMethod(clazz, "of");

            return CACHED_INSTANCE;
        }

    }

}
