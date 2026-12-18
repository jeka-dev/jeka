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

package dev.jeka.core.internal.system;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;

/**
 * Asks questions to the user on the console.
 */
public final class Prompt {

    // A reader buffers more than one line: it is kept as long as System.in is the same stream, so that
    // the next questions get the next lines when the answers are piped.
    private static InputStream readerSource;

    private static BufferedReader reader;

    private Prompt() {
    }

    /**
     * Prints the specified prompt on the standard output and returns the line typed by the user.
     *
     * @param prompt A format string, as for {@link String#format(String, Object...)}.
     * @param items The arguments of the format string.
     */
    public static String ask(String prompt, Object... items) {
        System.out.printf(prompt, items);
        System.out.flush();
        try {
            return reader().readLine();
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    private static synchronized BufferedReader reader() {
        if (reader == null || readerSource != System.in) {
            readerSource = System.in;
            reader = new BufferedReader(new InputStreamReader(System.in));
        }
        return reader;
    }

}
