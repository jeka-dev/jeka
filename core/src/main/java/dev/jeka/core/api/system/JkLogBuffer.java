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

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Buffers the logs of a thread, so that work running in parallel threads displays its logs as a block, instead of
 * interleaving them with the logs of the other threads.<p>
 *
 * The logs are decorated as usual: the buffer uses a new decorator of the same style as the current one, starting at
 * the current task nesting level. Once {@link #activate()} is invoked on a thread, the logs of this thread, and of
 * the threads it creates from then on (as those reading the output of a process), go to the buffer. The other threads
 * keep logging to the console. {@link #flush()} writes the buffered logs to the console in one go: two buffers never
 * write at the same time.<p>
 *
 * The standard and error outputs are kept apart: each part of the buffer is written to the stream it was intended
 * for, in the order it was logged.<p>
 *
 * Code writing to {@link System#out} or {@link System#err} directly, as tests do, bypasses the logs: use
 * {@link #routeSystemStreams()} so that these writes go to the buffer of the writing thread too.
 */
public final class JkLogBuffer {

    // Only one buffer writes to the console at a time
    private static final Object CONSOLE_LOCK = new Object();

    private final JkLog.JkLogDecorator decorator;

    private final int nestedTaskLevel;

    private final PrintStream targetOut;

    private final PrintStream targetErr;

    private final List<Segment> segments = new ArrayList<>();

    private final PrintStream bufferOut = new PrintStream(new SegmentStream(false), true);

    private final PrintStream bufferErr = new PrintStream(new SegmentStream(true), true);

    private JkLogBuffer(JkLog.JkLogDecorator decorator, int nestedTaskLevel, PrintStream targetOut,
                        PrintStream targetErr) {
        this.decorator = decorator;
        this.nestedTaskLevel = nestedTaskLevel;
        this.targetOut = targetOut;
        this.targetErr = targetErr;
        decorator.doInit(bufferOut, bufferErr);
        decorator.notifyLineStart();
    }

    /**
     * Creates a buffer decorating the logs as the decorator of the current thread does, starting at the current task
     * nesting level. The buffered logs are written to the streams this decorator writes to.
     */
    public static JkLogBuffer of() {
        JkLog.JkLogDecorator current = JkLog.getDecorator();
        PrintStream out = current.getTargetOut() != null ? current.getTargetOut() : JkLog.INITIAL_OUT;
        PrintStream err = current.getTargetErr() != null ? current.getTargetErr() : JkLog.INITIAL_ERR;
        return new JkLogBuffer(current.copy(), JkLog.getCurrentNestedLevel(), out, err);
    }

    /**
     * Makes the logs of the current thread, and of the threads it creates from now on, go to this buffer.
     */
    public void activate() {
        JkLog.setThreadContext(decorator, nestedTaskLevel);
    }

    /**
     * Makes the logs of the current thread go to the global decorator again. The threads created while this buffer
     * was active keep logging to it.
     */
    public void deactivate() {
        JkLog.clearThreadContext();
    }

    /**
     * Returns <code>true</code> if the logs of the current thread go to a buffer, as when child bases run in
     * parallel.
     */
    public static boolean isActiveOnCurrentThread() {
        return JkLog.getThreadDecorator() != null;
    }

    /**
     * Returns <code>true</code> if nothing has been logged to this buffer since its creation or its last flush.
     */
    public boolean isEmpty() {
        synchronized (segments) {
            return segments.isEmpty();
        }
    }

    /**
     * Writes the buffered logs to the console streams, then empties the buffer. Only one buffer writes at a time.
     */
    public void flush() {
        List<Segment> toWrite;
        synchronized (segments) {
            toWrite = new ArrayList<>(segments);
            segments.clear();
        }
        if (toWrite.isEmpty()) {
            return;
        }
        synchronized (CONSOLE_LOCK) {
            JkProgressLine.eraseCurrent();
            for (Segment segment : toWrite) {
                PrintStream target = segment.err ? targetErr : targetOut;
                if (segment.err) {
                    targetOut.flush();
                } else {
                    targetErr.flush();
                }
                target.write(segment.bytes.toByteArray(), 0, segment.bytes.size());
            }
            targetOut.flush();
            targetErr.flush();
        }
    }

    /**
     * Replaces {@link System#out} and {@link System#err} with streams writing to the buffer of the current thread,
     * if a buffer is active on it, and to the replaced streams otherwise.
     *
     * @return An {@link AutoCloseable} restoring the replaced streams.
     */
    public static SystemStreamsRoute routeSystemStreams() {
        SystemStreamsRoute route = new SystemStreamsRoute(System.out, System.err);  // NOSONAR: routes the console streams
        System.setOut(route.routingOut);
        System.setErr(route.routingErr);
        return route;
    }

    // Runs the specified runnable while no buffer writes to the console
    static void runOnConsole(Runnable runnable) {
        synchronized (CONSOLE_LOCK) {
            runnable.run();
        }
    }

    /**
     * Replacement of {@link System#out} and {@link System#err} made by {@link #routeSystemStreams()}.
     */
    public static final class SystemStreamsRoute implements AutoCloseable {

        private final PrintStream previousOut;

        private final PrintStream previousErr;

        private final PrintStream routingOut;

        private final PrintStream routingErr;

        private SystemStreamsRoute(PrintStream previousOut, PrintStream previousErr) {
            this.previousOut = previousOut;
            this.previousErr = previousErr;
            this.routingOut = new PrintStream(new ThreadRoutingStream(previousOut, false), true);
            this.routingErr = new PrintStream(new ThreadRoutingStream(previousErr, true), true);
        }

        /**
         * Restores the replaced streams. The routing streams are not closed: they don't own the streams they
         * write to.
         */
        @Override
        public void close() {
            routingOut.flush();
            routingErr.flush();
            System.setOut(previousOut);
            System.setErr(previousErr);
        }
    }

    // Writes to the stream of the decorator of the current thread, if any, to the default one otherwise
    private static final class ThreadRoutingStream extends OutputStream {

        private final PrintStream defaultStream;

        private final boolean err;

        private ThreadRoutingStream(PrintStream defaultStream, boolean err) {
            this.defaultStream = defaultStream;
            this.err = err;
        }

        private PrintStream target() {
            JkLog.JkLogDecorator threadDecorator = JkLog.getThreadDecorator();
            if (threadDecorator == null) {
                return defaultStream;
            }
            return err ? threadDecorator.getErr() : threadDecorator.getOut();
        }

        @Override
        public void write(int b) {
            target().write(b);
        }

        @Override
        public void write(byte[] bytes, int off, int len) {
            target().write(bytes, off, len);
        }

        @Override
        public void flush() {
            target().flush();
        }
    }

    private static final class Segment {

        private final boolean err;

        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        private Segment(boolean err) {
            this.err = err;
        }
    }

    private final class SegmentStream extends OutputStream {

        private final boolean err;

        private SegmentStream(boolean err) {
            this.err = err;
        }

        @Override
        public void write(int b) {
            synchronized (segments) {
                current().bytes.write(b);
            }
        }

        @Override
        public void write(byte[] bytes, int off, int len) {
            synchronized (segments) {
                current().bytes.write(bytes, off, len);
            }
        }

        // The last segment if it goes to the same stream, a new one otherwise
        private Segment current() {
            if (!segments.isEmpty()) {
                Segment last = segments.get(segments.size() - 1);
                if (last.err == err) {
                    return last;
                }
            }
            Segment segment = new Segment(err);
            segments.add(segment);
            return segment;
        }
    }

}
