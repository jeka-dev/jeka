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

package dev.jeka.core.api.system;

import java.util.UnknownFormatConversionException;

/**
 * Exception signaling a misconfiguration from the user or an infrastructure problem.
 * When such an exception is raised, JeKa displays its message without the stack trace.
 *
 * @author Jerome Angibaud
 */
public final class JkException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates a {@link JkException} with the specified message. The message is formatted with the specified
     * arguments, as with {@link String#format(String, Object...)}; if the format is invalid, it is kept as is.
     */
    public JkException(String message, Object ... args) {
        super(message(message, args));
    }

    private static String message(String message, Object ... args) {
        try {
            return String.format(message, args);
        } catch (UnknownFormatConversionException e) {
            return message;
        }
    }

}
