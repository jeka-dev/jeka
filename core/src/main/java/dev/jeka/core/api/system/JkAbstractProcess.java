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

import dev.jeka.core.api.utils.JkUtilsIO;
import dev.jeka.core.api.utils.JkUtilsString;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Base class for processes executed on the system: command line, working directory, environment, output
 * handling and error behavior.
 *
 * @param <T> the concrete type, returned by the fluent setters.
 */
public abstract class JkAbstractProcess<T extends JkAbstractProcess> implements Runnable {

    /**
     * The <i>bin</i> folder of the JDK running this JVM.
     */
    protected static final Path CURRENT_JAVA_DIR = Paths.get(System.getProperty("java.home")).resolve("bin");

    // Parameters that form the command line to run the process.
    private List<String> processParams = new LinkedList<>();

    private Map<String, String> env = new HashMap<>();

    private Path workingDir;

    private boolean failOnError = true;

    private boolean logCommand;

    private boolean logWithJekaDecorator = true;

    private boolean destroyAtJvmShutdown;

    private boolean redirectErrorStream;

    private boolean collectStdout;

    private boolean collectStderr;

    // By default, streams are redirected with gobbler mechanism to not bypass JkLog decorator.
    private boolean inheritIO = false;

    private boolean printDetailsOnError = true;

    // The shutdown hooks of the running processes started with 'destroyAtJvmShutdown'
    private static final Map<Process, Thread> DESTROY_HOOKS = new ConcurrentHashMap<>();

    /**
     * Creates a process with no parameter.
     */
    protected JkAbstractProcess() {}

    /**
     * Creates a copy of the specified process.
     */
    protected JkAbstractProcess(JkAbstractProcess<?> other) {
        this.processParams = new LinkedList<>(other.processParams);
        this.env = new HashMap<>(other.env);
        this.failOnError = other.failOnError;
        this.logCommand = other.logCommand;
        this.logWithJekaDecorator = other.logWithJekaDecorator;
        this.workingDir = other.workingDir;
        this.destroyAtJvmShutdown = other.destroyAtJvmShutdown;
        this.inheritIO = other.inheritIO;
        this.redirectErrorStream = other.redirectErrorStream;
        this.collectStdout = other.collectStdout;
        this.collectStderr = other.collectStderr;
        this.printDetailsOnError = other.printDetailsOnError;
    }

    /**
     * Returns a copy of this process. Subclasses override it, as {@link #execCmd(String...)} relies on it.
     */
    protected T copy() {
        throw new UnsupportedOperationException(getClass().getName() + " does not override copy().");
    }

    /**
     * Replaces the parameter at the specified index. Index 0 is the command to execute.
     */
    public T setParamAt(int index, String parameter) {
        this.processParams.remove(index);
        this.processParams.add(index, parameter);
        return (T) this;
    }

    /**
     * Sets whether the standard output of the process is collected.
     * <p>
     * This is required to read {@link JkProcResult#getStdout()} after the execution.
     * <p>
     * Initial value is <code>false</code>.
     */
    public T setCollectStdout(boolean collectStdout) {
        this.collectStdout = collectStdout;
        return (T) this;
    }

    /**
     * Sets whether the error output of the process is collected.
     * <p>
     * This is required to read {@link JkProcResult#getStderr()} after the execution.
     * <p>
     * Initial value is <code>false</code>.
     */
    public T setCollectStderr(boolean collectStderr) {
        this.collectStderr = collectStderr;
        return (T) this;
    }

    /**
     * Sets whether the process is destroyed when the JVM shuts down, if still running.
     */
    public T setDestroyAtJvmShutdown(boolean destroy) {
        this.destroyAtJvmShutdown = destroy;
        return (T) this;
    }

    /**
     * Adds the parameters of the specified command line, split on spaces as a shell does.
     *
     * @param cmdLine the parameters as a format string (e.g '-X -e %s').
     * @param tokens the arguments of the format string.
     */
    public T addParamsAsCmdLine(String cmdLine, Object ...tokens) {
        return addParams(JkUtilsString.parseCommandline(String.format(cmdLine, tokens)));
    }

    /**
     * Adds the specified parameters to the command line. <code>null</code> and empty values are ignored.
     */
    public T addParams(String... parameters) {
        return addParams(Arrays.asList(parameters));
    }

    /**
     * Removes the first occurrence of the specified parameter from the command line.
     */
    public T removeParam(String parameter) {
        processParams.remove(parameter);
        return (T) this;
    }

    /**
     * Adds the specified parameters to the command line if the condition is <code>true</code>.
     */
    public T addParamsIf(boolean condition, String... parameters) {
        if (condition) {
            return addParams(parameters);
        }
        return (T) this;
    }

    /**
     * Adds the specified parameters to the command line.
     *
     * @see  #addParams(String...)
     */
    public T addParams(Collection<String> parameters) {
        List<String> sanitizedParams = sanitized(parameters);
        List<String> params = new LinkedList<>(this.processParams);
        params.addAll(sanitizedParams);
        this.processParams = params;
        return (T) this;
    }

    /**
     * Inserts the specified parameters in the command line at the specified index.
     * <code>null</code> and empty values are ignored.
     */
    public T addParamsAt(int index, Collection<String> parameters) {
        List<String> sanitizedParams = sanitized(parameters);
        List<String> params = new LinkedList<>(this.processParams);
        params.addAll(index, sanitizedParams);
        this.processParams = params;
        return (T) this;
    }

    /**
     * Inserts the specified parameters in the command line at the specified index.
     * @see #addParamsAt(int, Collection)
     */
    public T addParamsAt(int index, String ...parameters) {
        return addParamsAt(index, Arrays.asList(parameters));
    }

    /**
     * Sets the working directory of the process. If not set, the process runs in the current working directory.
     */
    public T setWorkingDir(Path workingDir) {
        this.workingDir = workingDir;
        return (T) this;
    }

    /**
     * Sets the working directory of the process.
     *
     * @see #setWorkingDir(Path)
     */
    public T setWorkingDir(String workingDir) {
        return setWorkingDir(Paths.get(workingDir));
    }

    /**
     * Adds an environment variable to the process, in addition to those inherited from the current process.
     */
    public T addEnv(String name, String value) {
        this.env.put(name, value);
        return (T) this;
    }

    /**
     * Sets whether the execution throws an {@link IllegalStateException} when the process exits with a code other
     * than 0.<p>
     * Initial value is <code>true</code>.
     */
    public T setFailOnError(boolean fail) {
        this.failOnError = fail;
        return (T) this;
    }

    /**
     * Sets whether the working directory, the command and the collected outputs are logged when the process
     * fails. Initial value is <code>true</code>.
     */
    public T setPrintDetailsOnError(boolean print) {
        this.printDetailsOnError = print;
        return (T) this;
    }

    /**
     * Sets whether the command line is logged when the process starts.
     */
    public  T setLogCommand(boolean logCommand) {
        this.logCommand = logCommand;
        return (T) this;
    }

    /**
     * Sets whether the output streams of the process are written to the {@link JkLog} streams, so that they honor
     * the indentation and verbosity of the JeKa log decorator. This has a small extra cost, acceptable in most
     * situations.
     * <p>
     * When disabled, the output is not displayed, unless {@link #setInheritIO(boolean)} is used.
     * <p>
     * Initial value is <code>true</code>.
     */
    public T setLogWithJekaDecorator(boolean logOutputWithLogDecorator) {
        this.logWithJekaDecorator = logOutputWithLogDecorator;
        return (T) this;
    }

    /**
     * Makes the process use the same streams as its parent. <p>
     * This can not be used with {@link #setLogWithJekaDecorator(boolean)}, which is disabled when this method is
     * invoked with <code>true</code>. The output can not be collected.
     * <p>
     * Initial value is <code>false</code>.
     *
     * @see ProcessBuilder#inheritIO()
     */
    public T setInheritIO(boolean value) {
        if (value) {
            this.logWithJekaDecorator = false;
        }
        this.inheritIO = value;
        return (T) this;
    }

    /**
     * Adds the JeKa log options matching the current {@link JkLog} settings: <code>-ls=[style]</code>,
     * <code>-lv</code> if verbose and <code>-lna</code> if animations are disabled. Used to launch JeKa as a
     * sub-process.
     */
    public T inheritJkLogOptions() {
        if (JkLog.getDecoratorStyle() != null) {
            addParams("-ls=" + JkLog.getDecoratorStyle().name());
        }
        if (JkLog.isVerbose()) {
            addParams("-lv");
        }
        if(!JkLog.isAcceptAnimation()) {
            addParams("-lna");
        }
        return (T) this;
    }

    /**
     * Same as {@link ProcessBuilder#redirectErrorStream(boolean)}.
     * <p>
     * Initial value is <code>false</code>.
     */
    public T setRedirectErrorStream(boolean value) {
        this.redirectErrorStream = value;
        return (T) this;
    }

    /**
     * Returns the working directory of this process, or <code>null</code> if not set.
     */
    public Path getWorkingDir() {
        return workingDir;
    }

    /**
     * Returns the parameter at the specified index. Index 0 is the command.
     */
    public String getParamAt(int index) {
        return this.processParams.get(index);
    }

    /**
     * Returns the parameters of the command line, starting with the command.
     */
    public List<String> getParams() {
        return Collections.unmodifiableList(processParams);
    }

    /**
     * Returns <code>true</code> if the execution throws an exception when the process exits with a code other
     * than 0.
     */
    public boolean isFailOnError() {
        return failOnError;
    }

    @Override
    public String toString() {
        int maxLength = 150;
        if (JkLog.isVerbose()) {
            return JkUtilsString.readableCommandAgs("", processParams);
        }
        String shortCommand = shortenCommand();
        return JkUtilsString.ellipse(shortCommand + " " + String.join(" ", processParams), maxLength);
    }

    /**
     * Modifies the command and its execution parameters.
     * <p>
     * This method provides a way for subclasses to adjust the process before it is run.
     */
    protected void customizeCommand() {
    }

    @Override
    public void run() {
        this.exec();
    }

    /**
     * Starts this process and waits for it to finish. The output of the process is written to the
     * {@link JkLog} streams, unless configured otherwise.
     *
     * @throws IllegalStateException if the process fails and {@link #isFailOnError()} is <code>true</code>.
     */
    public JkProcResult exec() {
        customizeCommand();
        if (logCommand) {
            String cmd = shortenCommand() +  " " + shortenArgs(100);
            JkLog.startTask("start-program >" + cmd);
            if (JkLog.isVerbose()) {
                printContextualInfo();
            }
        }
        if (inheritIO) {
            JkLog.getOutPrintStream().flush();
            JkLog.getErrPrintStream().flush();
        }

        ByteArrayOutputStream collectOutBaos = new ByteArrayOutputStream();
        ByteArrayOutputStream collectErrBaos = new ByteArrayOutputStream();
        final OutputStream collectStdoutStream = collectStdout ? collectOutBaos : OutputStream.nullOutputStream();
        final OutputStream collectStderrStream = collectStderr ? collectErrBaos : OutputStream.nullOutputStream();
        int exitCode = runProcess(collectStdoutStream, collectStderrStream);
        if (logCommand) {
            JkLog.endTask();
        }
        return new JkProcResult(
                exitCode,
                collectStdout ? collectOutBaos.toByteArray() : null,
                collectStderr ? collectErrBaos.toByteArray() : null);
    }

    /**
     * Executes a copy of this process with the specified parameters appended, and returns its result. This
     * instance is left unchanged, so it can run several commands sharing the same configuration.
     */
    public JkProcResult execCmd(String ...commandParams) {
        return this.copy().addParams(commandParams).exec();
    }

    /**
     * Executes a copy of this process with the specified parameters appended, and returns its result. This
     * instance is left unchanged, so it can be run again with other parameters.
     */
    public JkProcResult execWith(List<String> extraParams) {
        T copy = this.copy();
        if (copy == null) {
            throw new UnsupportedOperationException(getClass().getName() + " does not implement copy().");
        }
        return copy.addParams(extraParams).exec();
    }



    /**
     * Same as {@link #execCmd(String...)}, with parameters given as a command line format string, split on spaces
     * as a shell does.
     */
    public JkProcResult execCmdLine(String format, String... tokens) {
        String cmdLne = String.format(format, (Object[]) tokens);
        return execCmd(JkUtilsString.parseCommandline(cmdLne));
    }

    /**
     * Starts the process without waiting for it, and returns a handler to wait for it and read its collected
     * standard output. The failure settings do not apply.
     */
    public JkProcHandler execAsync() {
        customizeCommand();
        if (logCommand) {
            String cmd = shortenCommand() +  " " + shortenArgs(100);
            JkLog.info("start-async-program >" + cmd);
            if (JkLog.isVerbose()) {
                printContextualInfo();
            }
        }
        if (inheritIO) {
            JkLog.getOutPrintStream().flush();
            JkLog.getErrPrintStream().flush();
        }
        Process process = runProcessAsync(false, false);
        if (destroyAtJvmShutdown) {
            process.onExit().thenRun(() -> removeDestroyHook(process));
        }

        // Collect the output of sub-process if it has been required to.
        ByteArrayOutputStream baos = null;
        if (!inheritIO && this.collectStdout) {
            baos = new ByteArrayOutputStream();
            JkUtilsIO.newStreamGobbler(process, process.getInputStream(), OutputStream.nullOutputStream(), baos);
        }

        return new JkProcHandler(process, baos);
    }

    // The callers of execAsync may read the process streams: they are discarded only for exec, when not read
    private Process runProcessAsync(boolean discardStdout, boolean discardStderr) {
        final ProcessBuilder processBuilder = processBuilder(this.processParams);
        if (discardStdout) {
            processBuilder.redirectOutput(ProcessBuilder.Redirect.DISCARD);
        }
        if (discardStderr) {
            processBuilder.redirectError(ProcessBuilder.Redirect.DISCARD);
        }
        final Process process;
        try {
            process = processBuilder.start();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (destroyAtJvmShutdown) {
            Thread hook = new Thread(() -> {
                if (process.isAlive()) {
                    process.destroyForcibly();
                }
            });
            Runtime.getRuntime().addShutdownHook(hook);
            DESTROY_HOOKS.put(process, hook);
        }
        return process;
    }

    /*
     * Removes the shutdown hook of an ended process: otherwise, each process started leaves a hook, holding
     * the process, until the JVM stops. Does nothing if the process has no hook, or if it is already removed.
     */
    private static void removeDestroyHook(Process process) {
        Thread hook = DESTROY_HOOKS.remove(process);
        if (hook == null) {
            return;
        }
        try {
            Runtime.getRuntime().removeShutdownHook(hook);
        } catch (IllegalStateException e) {
            // The JVM is shutting down: hooks can't be removed anymore, and this one is harmless.
        }
    }

    // Non-private for testing
    static int destroyHookCount() {
        return DESTROY_HOOKS.size();
    }

    // Non-private for testing
    static Thread destroyHook(Process process) {
        return DESTROY_HOOKS.get(process);
    }

    private int runProcess(OutputStream collectStdoutStream, OutputStream collectStderrStream) {

        // The output of the process goes to a pipe with a small buffer: if nobody reads it, the process blocks
        // once the buffer is full. A stream displayed or collected is read by a thread (gobbler), which writes it
        // on the JkLog decorator, so that it is not bypassed, and in the collecting stream. Otherwise, the OS
        // discards it, with no thread. With redirectErrorStream, the error stream is empty: it is not read.
        boolean readStdout = !inheritIO && (logWithJekaDecorator || collectStdout);
        boolean readStderr = !inheritIO && !redirectErrorStream && (logWithJekaDecorator || collectStderr);
        final Process process = runProcessAsync(!inheritIO && !readStdout,
                !inheritIO && !redirectErrorStream && !readStderr);
        JkUtilsIO.JkStreamGobbler outputStreamGobbler = readStdout
                ? gobbler(process, process.getInputStream(), false, collectStdoutStream)
                : null;
        JkUtilsIO.JkStreamGobbler errorStreamGobbler = readStderr
                ? gobbler(process, process.getErrorStream(), true, collectStderrStream)
                : null;

        int exitCode = waitFor(process);
        removeDestroyHook(process);
        join(outputStreamGobbler);
        join(errorStreamGobbler);
        if (exitCode != 0 && failOnError) {
            if (printDetailsOnError) {
                printErrorDetails(exitCode, collectStdoutStream, collectStderrStream);
            }
            throw new IllegalStateException("Process has returned with error code " + exitCode);
        }
        return exitCode;
    }

    // Reads the stream, writing it on the JkLog decorator if logged with it, and in the collecting stream
    private JkUtilsIO.JkStreamGobbler gobbler(Process process, java.io.InputStream stream, boolean errorStream,
                                              OutputStream collectStream) {
        OutputStream consoleStream;
        if (!logWithJekaDecorator) {
            consoleStream = OutputStream.nullOutputStream();
        } else {
            consoleStream = errorStream ? JkLog.getErrPrintStream() : JkLog.getOutPrintStream();
        }
        return JkUtilsIO.newStreamGobbler(process, stream, consoleStream, collectStream);
    }

    private static int waitFor(Process process) {
        try {
            return process.waitFor();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException(e);
        }
    }

    private static void join(JkUtilsIO.JkStreamGobbler gobbler) {
        if (gobbler != null) {
            gobbler.join();
        }
    }

    private void printErrorDetails(int exitCode, OutputStream collectStdoutStream, OutputStream collectStderrStream) {
        JkLog.error("Process exited with error code %s", exitCode);
        printContextualInfo();
        if (collectStdout) {
            ByteArrayOutputStream collectedStdout = (ByteArrayOutputStream) collectStdoutStream;
            JkLog.error("Std out was ===============================================");
            System.out.println(JkAnsi.of().fgBright(JkAnsi.Color.BLACK));
            JkUtilsIO.write(JkLog.getOutPrintStream(), collectedStdout.toByteArray());
            System.out.println(JkAnsi.of().reset());
            if (!collectStderr) {
                JkLog.error("===========================================================");
            }
            JkLog.getOutPrintStream().flush();
        }
        if (collectStderr) {
            ByteArrayOutputStream collectedStdErr = (ByteArrayOutputStream) collectStderrStream;
            JkLog.error("Std err was ===============================================");
            System.out.println(JkAnsi.of().fgBright(JkAnsi.Color.BLACK));
            JkUtilsIO.write(JkLog.getOutPrintStream(), collectedStdErr.toByteArray());
            System.out.println(JkAnsi.of().reset());
            JkLog.error("===========================================================");
            JkLog.getErrPrintStream().flush();
        }
    }

    private ProcessBuilder processBuilder(List<String> command) {
        if (inheritIO && logWithJekaDecorator) {
            throw new IllegalStateException("inheritIO and logWithJekaDecorator can not be used in conjunction. " +
                    "You have to choose between one of them.");
        }
        final ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(redirectErrorStream);
        if (inheritIO) {
            builder.inheritIO();
        }
        builder.environment().putAll(env);
        if (this.workingDir != null) {
            builder.directory(workingDir.toAbsolutePath().normalize().toFile());
        }
        return builder;
    }

    private static List<String> sanitized(Collection<String> params) {
        return params.stream()
                .filter(Objects::nonNull)
                .filter(param -> !param.isEmpty())
                .collect(Collectors.toList());
    }

    private String shortenArgs(int maxWidth) {
        if (processParams.size() == 1) {
            return "";
        }
        String singleLine = String.join(" ", processParams.subList(1, processParams.size()));
        return JkUtilsString.ellipse(singleLine, maxWidth);
    }

    private String shortenCommand() {
        Path path = Paths.get(processParams.get(0) );
        return path.getFileName().toString();
    }

    private void printContextualInfo() {
        String workingDirName = this.workingDir == null ? "." : workingDir.toString();
        JkLog.info("working dir   : %s", workingDirName);
        String cmdPath = processParams.isEmpty() ? "" : processParams.get(0);
        String formattedCmdArgs = JkUtilsString.formatOptions(processParams.subList(1, this.processParams.size()));
        JkLog.info("command path  : %s", cmdPath);
        JkLog.info("command args  : %s", formattedCmdArgs);
        JkLog.getOutPrintStream().flush();
    }



}
