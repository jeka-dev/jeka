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

import dev.jeka.core.internal.system.BusyIndicator;
import dev.jeka.core.internal.utils.SystemUtils;

import java.io.PrintStream;
import java.util.function.Supplier;

/**
 * Displays a status line, refreshed in a background thread, at the bottom of the console, below the blocks written
 * by {@link JkLogBuffer#flush()}: the line is erased before a block is written, and displayed again after.
 * As {@link BusyIndicator}, it shows a spinning character, and displays nothing when there is no console or
 * animations are disabled. Only one line can run at a time.
 */
public final class JkProgressLine {

    private static final long WAIT_TIME = 100L;

    private static final int MAX_LENGTH = 100;

    private static final char[] TICS = {'/', '-', '\\', '|'};

    private static JkProgressLine instance;

    private final PrintStream printStream;

    private final Supplier<String> text;

    private volatile boolean stopped;

    private Thread thread;

    // Length of the line currently displayed, 0 if none
    private int displayedLength;

    private JkProgressLine(PrintStream printStream, Supplier<String> text) {
        this.printStream = printStream;
        this.text = text;
    }

    /**
     * Same as {@link #start(PrintStream, Supplier)}, on the stream the logs are written to.
     */
    public static void start(Supplier<String> text) {
        PrintStream target = JkLog.getDecorator().getTargetOut();
        start(target != null ? target : JkLog.INITIAL_OUT, text);
    }

    /**
     * Starts displaying the text given by the specified supplier on the specified stream, refreshed every 100 ms.
     * Does nothing if there is no console, or animations are disabled, or a line is already running.
     */
    public static synchronized void start(PrintStream printStream, Supplier<String> text) {
        if (!JkLog.isAcceptAnimation() || SystemUtils.CONSOLE == null
                || JkLog.getVerbosity() == JkLog.Verbosity.MUTE) {
            return;
        }
        startWithoutConsoleCheck(printStream, text);
    }

    // Starts even without console: for tests
    static synchronized void startWithoutConsoleCheck(PrintStream printStream, Supplier<String> text) {
        if (instance != null) {
            return;
        }
        instance = new JkProgressLine(printStream, text);
        instance.thread = new Thread(instance::loop, "Jeka-progressLine");
        instance.thread.setDaemon(true);
        instance.thread.setPriority(Thread.MIN_PRIORITY);
        instance.thread.start();
    }

    /**
     * Stops and erases the running line. Does nothing if no line runs.
     */
    public static void stop() {
        JkProgressLine current;
        synchronized (JkProgressLine.class) {
            current = instance;
            instance = null;
        }
        if (current == null) {
            return;
        }
        current.stopped = true;
        SystemUtils.join(current.thread);
        JkLogBuffer.runOnConsole(current::erase);
    }

    // Invoked while holding the console lock, before writing a block
    static void eraseCurrent() {
        JkProgressLine current = instance;
        if (current != null) {
            current.erase();
        }
    }

    private void loop() {
        int tic = 0;
        while (!stopped) {
            char ticChar = TICS[tic++ % TICS.length];
            JkLogBuffer.runOnConsole(() -> {
                if (!stopped) {
                    display(ticChar + " " + text.get());
                }
            });
            SystemUtils.sleep(WAIT_TIME);
        }
    }

    private void display(String line) {
        if (line.length() > MAX_LENGTH) {
            line = line.substring(0, MAX_LENGTH - 3) + "...";
        }
        StringBuilder sb = new StringBuilder("\r").append(line);
        for (int i = line.length(); i < displayedLength; i++) {
            sb.append(' ');
        }
        printStream.print(sb);
        printStream.flush();
        displayedLength = line.length();
    }

    private void erase() {
        if (displayedLength == 0) {
            return;
        }
        printStream.print("\r" + " ".repeat(displayedLength) + "\r");
        printStream.flush();
        displayedLength = 0;
    }

}
