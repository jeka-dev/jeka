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

package dev.jeka.core.api.system.embedded.jansi;

import dev.jeka.core.internal.system.AnsiConsoleSupport;
import org.jline.jansi.AnsiConsole;
import org.jline.terminal.Terminal;
import org.jline.terminal.TerminalBuilder;

import java.io.IOException;
import java.io.UncheckedIOException;

/**
 * Jansi-based implementation of {@link AnsiConsoleSupport}.
 */
class JkAnsiConsoleImpl implements AnsiConsoleSupport {

    static JkAnsiConsoleImpl of() {
        return new JkAnsiConsoleImpl();
    }

    @Override
    public void systemInstall() {
        Terminal terminal;
        try {
            terminal = TerminalBuilder.builder()
                    .system(true)
                    .dumb(true)
                    .jansi(true)
                    .type("xterm-256color")
                    .build();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        AnsiConsole.setTerminal(terminal);
        AnsiConsole.systemInstall();
    }

    @Override
    public void systemUninstall() {
        AnsiConsole.systemUninstall();
    }

}
