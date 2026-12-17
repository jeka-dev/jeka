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

package dev.jeka.core.api.system;

import dev.jeka.core.api.utils.JkUtilsSystem;

/**
 * Tells which operating system JeKa runs on, e.g. to pick a command or a file name per platform.
 */
public final class JkOs {

    private JkOs() {
        // Not meant to be instantiated
    }

    /**
     * Returns <code>true</code> if the current operating system is Windows.
     */
    public static boolean isWindows() {
        return JkUtilsSystem.IS_WINDOWS;
    }

    /**
     * Returns <code>true</code> if the current operating system is macOS.
     */
    public static boolean isMacOs() {
        return JkUtilsSystem.IS_MACOS;
    }

    /**
     * Returns <code>true</code> if the current operating system is Linux.
     */
    public static boolean isLinux() {
        return JkUtilsSystem.IS_LINUX;
    }

}
