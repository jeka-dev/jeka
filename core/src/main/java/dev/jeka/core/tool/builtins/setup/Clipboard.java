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

package dev.jeka.core.tool.builtins.setup;

import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.internal.utils.SystemUtils;

import java.awt.GraphicsEnvironment;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Copies a text to the system clipboard: with the AWT clipboard, or, in headless mode, with the command of the
 * platform (<code>pbcopy</code>, <code>wl-copy</code>, <code>xclip</code>, <code>xsel</code>, <code>clip</code>).
 * The text is passed through the standard input of the command, never as an argument.
 */
final class Clipboard {

    private Clipboard() {
    }

    /**
     * Returns <code>false</code> when no clipboard is available.
     */
    static boolean copy(String text) {
        if (!GraphicsEnvironment.isHeadless() && !SystemUtils.IS_MACOS) {
            try {
                Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
                return true;
            } catch (RuntimeException | LinkageError | java.awt.AWTError e) {  // no display or no native AWT
                JkLog.verbose("AWT clipboard not available: %s", e.getMessage());
            }
        }
        for (List<String> command : commands()) {
            if (pipe(command, text)) {
                return true;
            }
        }
        return false;
    }

    // On macOS, pbcopy is used even with a display, so that JeKa doesn't show an icon in the dock
    private static List<List<String>> commands() {
        List<List<String>> result = new ArrayList<>();
        if (SystemUtils.IS_WINDOWS) {
            result.add(List.of("clip"));
        } else if (SystemUtils.IS_MACOS) {
            result.add(List.of("pbcopy"));
        } else {
            result.add(List.of("wl-copy"));
            result.add(List.of("xclip", "-selection", "clipboard"));
            result.add(List.of("xsel", "--clipboard", "--input"));
        }
        return result;
    }

    private static boolean pipe(List<String> command, String text) {
        try {
            Process process = new ProcessBuilder(command)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start();
            try (OutputStream os = process.getOutputStream()) {
                // clip.exe reads UTF-16 when the text starts with a byte order mark
                os.write(SystemUtils.IS_WINDOWS ? ("\uFEFF" + text).getBytes(StandardCharsets.UTF_16LE)
                        : text.getBytes(StandardCharsets.UTF_8));
            }
            if (!process.waitFor(10, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return false;
            }
            return process.exitValue() == 0;
        } catch (IOException e) {
            return false;  // command not installed
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

}
