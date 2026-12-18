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
import dev.jeka.core.internal.utils.StringUtils;
import dev.jeka.core.internal.utils.TimeUtils;

import java.io.PrintStream;
import java.io.Serializable;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.LinkedList;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Provides static methods for logging. <p>
 *
 * Log events are forwarded to a {@link JkLogDecorator}, which displays them, typically on the console, as the
 * JeKa tool does. By default, the decorator does nothing, so logging is a no-op.<p>
 *
 * Logs can be grouped in tasks, which can be nested: a log emitted during a task gets the nesting level of
 * this task, which makes hierarchical logging possible.
 */
public final class JkLog implements Serializable {

    /**
     * Type of events emitted by logs.
     */
    public enum Type {
        ERROR, WARN, INFO, VERBOSE, DEBUG, PROGRESS, START_TASK, END_TASK, START_TASK_VERBOSE;

        /**
         * Returns <code>true</code> for the verbose, warn, error and debug types.
         */
        public boolean isMessageType() {
            return this == VERBOSE || this == WARN || this == ERROR || this == DEBUG;
        }
    }

    /**
     * Levels of logging.
     */
    public enum Verbosity {
        MUTE, WARN_AND_ERRORS, INFO, VERBOSE, DEBUG;

        /**
         * Returns <code>true</code> for the verbose and debug levels.
         */
        public boolean isVerbose() {
            return this == VERBOSE || this == DEBUG;
        }
    }

    /**
     * Available styles of log display.
     */
    public enum Style {
        INDENT(new JkIndentLogDecorator()),
        DEBUG(new JkDebugLogDecorator()),
        NUMBER(new JkNumberLogDecorator()),
        FLAT(new JkFlatLogDecorator());

        private final JkLogDecorator decorator;

        Style(JkLogDecorator decorator) {
            this.decorator = decorator;
        }
    }

    private static final NoOpDecorator NO_OP_DECORATOR = new NoOpDecorator();

    private static final PrintStream NO_OP_STREAM = IOUtils.nopPrintStream();

    static final PrintStream INITIAL_OUT = System.out;

    static final PrintStream INITIAL_ERR = System.err;

    private static JkLogDecorator decorator = NO_OP_DECORATOR;

    private static Verbosity verbosity = Verbosity.INFO;

    private static AtomicInteger currentNestedTaskLevel = new AtomicInteger(0);

    // Log context of the current thread, set when the logs of a thread are buffered (see JkLogBuffer).
    // Inheritable, so that the threads created by this thread, as those reading the output of a process, share it.
    private static final InheritableThreadLocal<JkLogDecorator> THREAD_DECORATOR = new InheritableThreadLocal<>();  //NOSONAR

    private static final InheritableThreadLocal<AtomicInteger> THREAD_NESTED_TASK_LEVEL = new InheritableThreadLocal<>();  //NOSONAR

    private static final ThreadLocal<LinkedList<Long>> START_TIMES = new ThreadLocal<>();  //NOSONAR

    private static Style decoratorStyle;

    // if false, no animation should be displayed.
    private static boolean acceptAnimation = true;

    private static boolean showTaskDuration;

    private static boolean logOnlyOnStdErr;

    private static LinkedList<Long> getStartTimes() {
        LinkedList<Long> result = START_TIMES.get();
        if (result == null) {
            result = new LinkedList<>();
            START_TIMES.set(result);
        }
        return result;
    }

    // The decorator of the current thread if any, the global one otherwise
    private static JkLogDecorator decorator() {
        JkLogDecorator threadDecorator = THREAD_DECORATOR.get();
        return threadDecorator != null ? threadDecorator : decorator;
    }

    // The task nesting level of the current thread if any, the global one otherwise
    private static AtomicInteger nestedTaskLevel() {
        AtomicInteger threadLevel = THREAD_NESTED_TASK_LEVEL.get();
        return threadLevel != null ? threadLevel : currentNestedTaskLevel;
    }

    /*
     * Makes the current thread, and the threads it creates from now on, log to the specified decorator, starting at
     * the specified task nesting level. The other threads keep the global decorator and level.
     */
    static void setThreadContext(JkLogDecorator threadDecorator, int nestedTaskLevel) {
        THREAD_DECORATOR.set(threadDecorator);
        THREAD_NESTED_TASK_LEVEL.set(new AtomicInteger(nestedTaskLevel));
        START_TIMES.remove();
    }

    // The decorator of the current thread, or null if it logs to the global one
    static JkLogDecorator getThreadDecorator() {
        return THREAD_DECORATOR.get();
    }

    // Makes the current thread log to the global decorator again
    static void clearThreadContext() {
        THREAD_DECORATOR.remove();
        THREAD_NESTED_TASK_LEVEL.remove();
        START_TIMES.remove();
    }

    /**
     * Sets the decorator displaying the log events, and redirects {@link System#out} and {@link System#err} to it.
     * By default, events are not displayed: nothing happens when {@link #info(String, Object...)},
     * {@link #error(String, Object...)}, {@link #warn(String, Object...)} or {@link #verbose(String, Object...)}
     * are invoked, until a decorator is set with this method or {@link #setDecorator(Style)}.
     */
    public static void setDecorator(JkLogDecorator newDecorator) {
        PrintStream out = logOnlyOnStdErr ? INITIAL_ERR : INITIAL_OUT;
        newDecorator.doInit(out, INITIAL_ERR);
        decorator = newDecorator;
        System.setOut(decorator.getOut());
        System.setErr(decorator.getErr());
    }

    /**
     * Sets the decorator of the specified style.
     *
     * @see #setDecorator(JkLogDecorator)
     */
    public static void setDecorator(Style style) {
        setDecorator(style.decorator);
        decoratorStyle = style;
    }

    /**
     * Sets whether all logs are printed on the standard error stream instead of the standard output.
     */
    public static void setLogOnlyOnStdErr(boolean flag) {
        logOnlyOnStdErr = flag;
        setDecorator(decorator);
    }

    /**
     * Restores the initial state: events are not displayed anymore, and {@link System#out} and {@link System#err}
     * are back to the streams found when this class was loaded.
     */
    public static void restoreToInitialState() {
        System.setOut(INITIAL_OUT);
        System.setErr(INITIAL_ERR);
        decorator = NO_OP_DECORATOR;
    }

    /**
     * Makes the current decorator write to the specified streams.
     */
    public static void redirect(PrintStream out, PrintStream err) {
        if (decorator != null) {
            decorator.doInit(out, err);
        }
    }

    /**
     * Sets the verbosity level. Initial value is {@link Verbosity#INFO}.
     */
    public static void setVerbosity(Verbosity verbosityArg) {
        AssertUtils.argument(verbosityArg != null, "Verbosity can not be set to null.");
        verbosity = verbosityArg;
    }

    /**
     * Returns <code>false</code> if animations, such as progress bars or spinners, must not be displayed.
     */
    public static boolean isAcceptAnimation() {
        return acceptAnimation;
    }

    /**
     * Sets whether animations, such as progress bars or spinners, can be displayed.
     */
    public static void setAcceptAnimation(boolean acceptAnimation) {
        JkLog.acceptAnimation = acceptAnimation;
    }

    /**
     * Returns <code>true</code> if the duration of tasks is displayed at their end.
     */
    public static boolean isShowTaskDuration() {
        return showTaskDuration;
    }

    /**
     * Sets whether the duration of tasks is displayed at their end.
     */
    public static void setShowTaskDuration(boolean showTaskDuration) {
        JkLog.showTaskDuration = showTaskDuration;
    }

    static Style getDecoratorStyle() {
        return decoratorStyle;
    }

    /**
     * Returns the nesting level of the current task: 0 when no task is running.
     */
    public static int getCurrentNestedLevel() {
        return nestedTaskLevel().get();
    }

    /**
     * Returns the decorated output stream, or a no-op one if the verbosity is {@link Verbosity#MUTE}.
     */
    public static PrintStream getOutPrintStream() {
        if (Verbosity.MUTE == getVerbosity()) {
            return NO_OP_STREAM;
        }
        return decorator().getOut();
    }

    /**
     * Returns the decorated error stream, or a no-op one if the verbosity is {@link Verbosity#MUTE}.
     */
    public static PrintStream getErrPrintStream() {
        if (Verbosity.MUTE == getVerbosity()) {
            return NO_OP_STREAM;
        }
        return decorator().getErr();
    }

    /**
     * Logs a message, formatted as by {@link String#format(String, Object...)}, if the verbosity is
     * {@link Verbosity#DEBUG}.
     */
    public static void debug(String message, Object ...params) {
        if (getVerbosity() == Verbosity.DEBUG) {
            consume(JkLogEvent.ofRegular(Type.DEBUG, String.format(message, params)));
        }
    }

    /**
     * Same as {@link #debug(String, Object...)}, but wraps the message to lines of the specified maximum length.
     */
    public static void debug(int maxLength, String message, Object ...params) {
        if (getVerbosity() == Verbosity.DEBUG) {
            consume(JkLogEvent.ofRegular(Type.DEBUG, StringUtils.wrapStringCharacterWise(
                    String.format(message, params), maxLength)));
        }
    }

    /**
     * Logs a message, formatted as by {@link String#format(String, Object...)}, if the verbosity is
     * {@link Verbosity#VERBOSE} or {@link Verbosity#DEBUG}.
     */
    public static void verbose(String message, Object ...params) {
        if (getVerbosity().isVerbose()) {
            consume(JkLogEvent.ofRegular(Type.VERBOSE, String.format(message, params)));
        }
    }

    /**
     * Logs a message, formatted as by {@link String#format(String, Object...)}, unless the verbosity is
     * {@link Verbosity#MUTE} or {@link Verbosity#WARN_AND_ERRORS}.
     */
    public static void info(String message, Object... params) {
        consume(JkLogEvent.ofRegular(Type.INFO, String.format(message, params)));
    }

    /**
     * Logs a warning, formatted as by {@link String#format(String, Object...)}, unless the verbosity is
     * {@link Verbosity#MUTE}.
     */
    public static void warn(String message, Object ... params) {
        consume(JkLogEvent.ofRegular(Type.WARN, String.format(message, params)));
    }

    /**
     * Logs an error, formatted as by {@link String#format(String, Object...)}, unless the verbosity is
     * {@link Verbosity#MUTE}.
     */
    public static void error(String message, Object ...params) {
        consume(JkLogEvent.ofRegular(Type.ERROR, String.format(message, params)));
    }

    private static boolean shouldPrint(Type type) {
        if (Verbosity.MUTE == getVerbosity()) {
            return false;
        }
        return Verbosity.WARN_AND_ERRORS != getVerbosity() || (type == Type.ERROR || type == Type.WARN);
    }

    /**
     * Logs the start of a task. Subsequent logs are nested in this task until {@link #endTask()} is invoked.
     */
    public static void startTask(String message, Object ... params) {
        doStartTask(Type.START_TASK, message, params);
    }

    /**
     * Same as {@link #startTask(String, Object...)}, but only if the verbosity is verbose or debug.
     * Must be closed by {@link #verboseEndTask()}.
     */
    public static void verboseStartTask(String message, Object ... params) {
        if (verbosity.isVerbose()) {
            doStartTask(Type.START_TASK_VERBOSE, message, params);
        }
    }

    /**
     * Same as {@link #startTask(String, Object...)}, but only if the verbosity is debug.
     * Must be closed by {@link #debugEndTask()}.
     */
    public static void debugStartTask(String message, Object ... params) {
        if (verbosity == Verbosity.DEBUG) {
            doStartTask(Type.START_TASK_VERBOSE, message, params);
        }
    }

    /**
     * Logs the end of the current task with the specified message. If the message contains '%d', it is replaced
     * by the duration of the task, in milliseconds.
     *
     * @throws IllegalStateException if no task has been started.
     */
    public static void endTask(String message) {
        if (shouldPrint(Type.END_TASK)) {
            nestedTaskLevel().decrementAndGet();
            Long startTime = getStartTimes().pollLast();
            if (startTime == null) {
                for (StackTraceElement ste : Thread.currentThread().getStackTrace()) {
                    System.err.println(ste);
                }
                throw new IllegalStateException("No start task found matching with this endTask. Check that you don't have " +
                        "used an 'endTask' without matching #startTaskMethod.");

            }
            long durationMillis = TimeUtils.durationInMillis(startTime);
            String actualMessage = message.contains("%d") ? String.format(message, durationMillis) : message;
            consume(JkLogEvent.ofEndTask(Type.END_TASK, actualMessage, durationMillis));
        }
    }

    /**
     * Same as {@link #endTask(String)}, with an empty message.
     */
    public static void endTask() {
        endTask("");
    }

    /**
     * Ends a task started with {@link #verboseStartTask(String, Object...)}.
     */
    public static void verboseEndTask() {
        if (verbosity.isVerbose()) {
            endTask();
        }
    }

    /**
     * Ends a task started with {@link #debugStartTask(String, Object...)}.
     */
    public static void debugEndTask() {
        if (verbosity == Verbosity.DEBUG) {
            endTask();
        }
    }

    /**
     * Ends a task started with {@link #debugStartTask(String, Object...)}, with the specified message.
     *
     * @see #endTask(String)
     */
    public static void debugEndTask(String message) {
        if (verbosity == Verbosity.DEBUG) {
            endTask(message);
        }
    }

    /**
     * Returns <code>true</code> if the verbosity is verbose or debug.
     */
    public static boolean isVerbose() {
        return isDebug() || verbosity == Verbosity.VERBOSE;
    }

    /**
     * Returns <code>true</code> if the verbosity is debug.
     */
    public static boolean isDebug() {
        return  verbosity == Verbosity.DEBUG;
    }

    private static void doStartTask(Type type, String message, Object... params)  {
        consume(JkLogEvent.ofRegular(type, String.format(message, params)));
        if (shouldPrint(type)) {
            nestedTaskLevel().incrementAndGet();
            getStartTimes().addLast(System.nanoTime());
        }
    }

    private static void consume(JkLogEvent event) {
        if (!shouldPrint(event.getType()) ){
            return;
        }
        JkLogDecorator current = decorator();

        // This is necessary for avoiding class cast exception when run in other classloader (unit tests)
        if (event.getClass().getClassLoader() != current.getClass().getClassLoader()) {  // survive to classloader change
            final Object evt = IOUtils.cloneBySerialization(event, current.getClass().getClassLoader());
            try {
                Method handle = handleMethod(current.getClass(), evt.getClass());
                handle.setAccessible(true);
                handle.invoke(current, evt);
            } catch (ReflectiveOperationException e) {
                throw new RuntimeException(e);
            }
        } else {
            current.handle(event);
        }
    }

    // The 'handle' method may be package-private, so it is searched in the class hierarchy
    private static Method handleMethod(Class<?> decoratorClass, Class<?> eventClass) throws NoSuchMethodException {
        for (Class<?> clazz = decoratorClass; clazz != null; clazz = clazz.getSuperclass()) {
            try {
                return clazz.getDeclaredMethod("handle", eventClass);
            } catch (NoSuchMethodException e) {
                // search in the superclass
            }
        }
        throw new NoSuchMethodException("No handle(" + eventClass.getName() + ") method on " + decoratorClass);
    }

    /**
     * Returns the current decorator: the one of the current thread when its logs are buffered
     * (see {@link JkLogBuffer}), the global one otherwise.
     */
    public static JkLogDecorator getDecorator() {
        return decorator();
    }

    /**
     * A log event, passed to the decorator.
     */
    public static class JkLogEvent implements Serializable {

        private JkLogEvent(Type type, String message, long duration) {
            this.type = type;
            this.message = message;
            this.duration = duration;
        }

        static JkLogEvent ofRegular(Type type, String message) {
            return new JkLogEvent(type, message,  -1);
        }

        static JkLogEvent ofEndTask(Type type, String message, long duration) {
            return new JkLogEvent(type, message,  duration);
        }

        private final Type type;

        private final String message;

        private final long duration;

        /**
         * Returns the type of this event.
         */
        public Type getType() {
            return type;
        }

        /**
         * Returns the message, already formatted.
         */
        public String getMessage() {
            return message;
        }

        /**
         * Returns the duration of the task, in milliseconds, for an end-of-task event; -1 otherwise.
         */
        public long getDurationMs() {
            return duration;
        }
    }

    /**
     * Returns the current verbosity level.
     */
    public static Verbosity getVerbosity() {
        return verbosity;
    }

    /**
     * Displays log events on output streams, and provides the streams replacing {@link System#out} and
     * {@link System#err}.
     */
    public abstract static class JkLogDecorator implements Serializable {

        private transient PrintStream targetOut;

        private transient PrintStream targetErr;

        final void doInit(PrintStream targetOut, PrintStream targetErr) {
            this.targetOut = targetOut;
            this.targetErr = targetErr;
            init(targetOut, targetErr);
        }

        /**
         * Invoked by JkLog when this decorator is set, passing the streams to write the decorated log events to.
         */
        protected abstract void init(PrintStream out, PrintStream err);

        /**
         * Returns the output stream passed at initialization.
         */
        protected final PrintStream getTargetOut() {
            return targetOut;
        }

        /**
         * Returns the error stream passed at initialization.
         */
        protected final PrintStream getTargetErr() {
            return targetErr;
        }

        /**
         * Returns the decorated output {@link PrintStream}, to be used as {@link System#out}.
         */
        abstract PrintStream getOut();

        /**
         * Returns the decorated error {@link PrintStream}, to be used as {@link System#err}.
         */
        abstract PrintStream getErr();

        /**
         * Displays the specified event on the streams passed to {@link #init(PrintStream, PrintStream)}.
         */
        abstract void handle(JkLogEvent event);

        /*
         * Returns a new decorator of the same style, not initialized yet, to display the logs of another thread.
         * Decorators keeping a state, as the task numbers, copy it.
         */
        JkLogDecorator copy() {
            try {
                Constructor<? extends JkLogDecorator> constructor = getClass().getConstructor();
                return constructor.newInstance();
            } catch (ReflectiveOperationException | RuntimeException e) {
                return new JkIndentLogDecorator();
            }
        }

        /*
         * Tells this decorator, once initialized, that its streams start at the beginning of a line, so that the
         * first line written gets its margin.
         */
        void notifyLineStart() {
            // Nothing to do for decorators without margin
        }

    }

    private static class NoOpDecorator extends JkLogDecorator {

        @Override
        JkLogDecorator copy() {
            return new NoOpDecorator();
        }

        @Override
        protected void init(PrintStream out, PrintStream err) {
            // do nothing
        }

        @Override
        public PrintStream getOut() {
            return NO_OP_STREAM;
        }

        @Override
        public PrintStream getErr() {
            return NO_OP_STREAM;
        }

        @Override
        public void handle(JkLogEvent event) {
            // do nothing
        }
    }

    /**
     * Saves and restores the state of {@link JkLog} (decorator, verbosity and task nesting level), for code that
     * may change it, such as tests run in the same JVM.
     */
    public static class JkState {

        private JkState() {
            // Not meant to be instantiated
        }

        private static JkLogDecorator decorator;

        private static Verbosity verbosity;

        private static Integer currentNestedTaskLevel;

        /**
         * Saves the current state.
         */
        public static void save() {
            decorator = JkLog.decorator;
            verbosity = JkLog.verbosity;
            // The value: the counter itself goes on changing with the tasks started and ended
            currentNestedTaskLevel = JkLog.currentNestedTaskLevel.get();
        }

        /**
         * Restores the state saved by {@link #save()}. Does nothing if no state has been saved.
         */
        public static void restore() {
            if (currentNestedTaskLevel == null) {  // state has never been saved
                return;
            }
            JkLog.decorator = decorator;
            JkLog.verbosity = verbosity;
            JkLog.currentNestedTaskLevel = new AtomicInteger(currentNestedTaskLevel);
        }
    }

}
