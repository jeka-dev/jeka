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

/**
 * Utility class for dealing with assertions.
 */
public final class AssertUtils {

    private AssertUtils() {
        // Not meant to be instantiated
    }

    /**
     * Throws an {@link IllegalArgumentException} if the specified condition is <code>false</code>.
     *
     * @param message The exception message, as a {@link String#format} pattern.
     * @param args The arguments of the message pattern.
     */
    public static void argument(boolean condition, String message, Object... args) {
        if (!condition) {
            throw new IllegalArgumentException(String.format(message, args));  // NOSONAR: intended
        }
    }

    /**
     * Throws an {@link IllegalStateException} if the specified condition is <code>false</code>.
     *
     * @param message The exception message, as a {@link String#format} pattern.
     * @param args The arguments of the message pattern.
     */
    public static void state(boolean condition, String message, Object... args) {
        if (!condition) {
            throw new IllegalStateException(String.format(message, args));  // NOSONAR: intended
        }
    }

}
