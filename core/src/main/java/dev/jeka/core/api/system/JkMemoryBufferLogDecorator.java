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

import dev.jeka.core.internal.utils.AssertUtils;
import dev.jeka.core.internal.utils.IOUtils;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;

/**
 * Log decorator that buffers the log in memory instead of printing it. It wraps the decorator currently used by
 * {@link JkLog}, so the buffered log can be printed later with {@link #flush()}, for example when a task
 * running behind a spinner fails.
 */
public class JkMemoryBufferLogDecorator extends JkLog.JkLogDecorator {

    private static JkMemoryBufferLogDecorator instance;

    private final JkLog.JkLogDecorator delegate;

    private final transient ByteArrayOutputStream byteArrayBufferStream = byteArrayBufferStream();

    private final transient PrintStream bufferStream = new PrintStream(byteArrayBufferStream);

    private final transient PrintStream originalOut;

    private final transient PrintStream originalErr;

    private JkMemoryBufferLogDecorator(JkLog.JkLogDecorator delegate) {
        this.delegate = delegate;
        this.originalOut = delegate.getTargetOut();
        this.originalErr = delegate.getTargetErr();
    }

    @Override
    public void init(PrintStream out, PrintStream err) {
        delegate.init(bufferStream, bufferStream);
    }

    @Override
    public PrintStream getOut() {
        return delegate.getErr();
    }

    @Override
    public PrintStream getErr() {
        return delegate.getErr();
    }

    @Override
    public void handle(JkLog.JkLogEvent event) {
        delegate.handle(event);
    }

    @Override
    JkLog.JkLogDecorator copy() {
        return delegate.copy();
    }

    /**
     * Replaces the current {@link JkLog} decorator with a memory buffer wrapping it.
     *
     * @throws IllegalStateException if this decorator is already active.
     */
    public static void activateOnJkLog() {
        JkLog.JkLogDecorator delegate = JkLog.getDecorator();
        AssertUtils.state(delegate != instance, "%s", "This decorator is currently used by JkLog." +
                " Inactivate it prior rebind again." );
        instance = new JkMemoryBufferLogDecorator(delegate);
        JkLog.setDecorator(instance);
    }

    /**
     * Restores the {@link JkLog} decorator that was active before {@link #activateOnJkLog()}. The buffered log
     * is discarded.
     *
     * @throws IllegalStateException if this decorator is not active.
     */
    public static void inactivateOnJkLog() {
        AssertUtils.state(instance != null, "This decorator is not currently activated.");
        JkLog.JkLogDecorator delegate = instance.delegate;
        delegate.init(instance.originalOut, instance.originalErr);
        instance = null;
        JkLog.setDecorator(delegate);
    }

    /**
     * Returns <code>true</code> if this decorator is currently used by {@link JkLog}.
     */
    public static boolean isActive() {
        return instance != null;
    }

    /**
     * Writes the buffered log to the output stream of the wrapped decorator.
     *
     * @throws IllegalStateException if this decorator is not active.
     */
    public static void flush() {
        AssertUtils.state(isActive(),"This decorator must be activated in order to flush");
        byte[] bytes = instance.byteArrayBufferStream.toByteArray();
        IOUtils.write(instance.delegate.getTargetOut(), bytes);
    }

    private static ByteArrayOutputStream byteArrayBufferStream() {
        return new ByteArrayOutputStream();
    }
}
