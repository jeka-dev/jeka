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

package dev.jeka.core.api.testing;

import dev.jeka.core.api.java.JkJavaProcess;
import dev.jeka.core.api.system.JkAnsi;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.system.JkProcResult;
import dev.jeka.core.api.utils.JkUtilsIO;
import dev.jeka.core.api.utils.JkUtilsPath;
import dev.jeka.core.api.utils.JkUtilsString;
import dev.jeka.core.api.utils.JkUtilsSystem;

import java.io.*;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;
import java.util.stream.Stream;

/*
 * Runs tests in several forked JVMs in parallel. The forks discover the tests, register the units found (typically
 * top-level test classes), then take them one at a time from a queue held here, longest first according to the
 * durations of the previous runs. Forks talk to this pool through a socket on the loopback interface.
 *
 * Each fork sends the output of a unit once it is done, so that the outputs of different forks don't interleave.
 */
final class TestForkPool {

    static final String FORK_NUMBER_PROP = "jeka.test.forkNumber";

    // Commands sent by the forks
    static final String CMD_UNITS = "UNITS";
    static final String CMD_NEXT = "NEXT";
    static final String CMD_DONE = "DONE";
    static final String CMD_QUOTA = "QUOTA";

    private static final SecureRandom RANDOM = new SecureRandom();

    private final JkJavaProcess baseProcess;

    private final int forkCount;

    private final int forkEvery;

    private final JkTestProcessor.Args argsTemplate;  // without dispatch info

    private final Map<String, Long> previousDurations;

    private final Map<String, Long> durations = new ConcurrentHashMap<>();

    private final Map<Integer, Session> sessions = new ConcurrentHashMap<>();

    private final String token = newToken();

    private Renderer renderer;

    private ForkLauncher forkLauncher = this::launchForkedJvm;

    private List<String> queue;  // guarded by this

    private Map<String, String> labels;  // guarded by this

    private int nextIndex;  // guarded by this

    private int sessionCounter;  // guarded by this

    private boolean mismatchWarned;  // guarded by this

    TestForkPool(JkJavaProcess baseProcess, int forkCount, int forkEvery,
                 JkTestProcessor.JkEngineBehavior engineBehavior, JkTestProcessor.Args argsTemplate,
                 Map<String, Long> previousDurations) {
        this.baseProcess = baseProcess;
        this.forkCount = forkCount;
        this.forkEvery = forkEvery;
        this.argsTemplate = argsTemplate;
        this.previousDurations = previousDurations;
        this.renderer = new Renderer(engineBehavior.getProgressStyle(), forkCount);
    }

    /*
     * Returns the durations, in milliseconds, of the units run, by unique id.
     */
    Map<String, Long> getDurations() {
        return durations;
    }

    /*
     * Replaces the progress display. For testing.
     */
    TestForkPool setRenderer(Renderer renderer) {
        this.renderer = renderer;
        return this;
    }

    /*
     * Replaces the launch of forked JVMs. For testing.
     */
    TestForkPool setForkLauncher(ForkLauncher forkLauncher) {
        this.forkLauncher = forkLauncher;
        return this;
    }

    JkTestResult run() {
        List<Thread> slotThreads = new ArrayList<>();
        try (ServerSocket serverSocket = new ServerSocket(0, 50, InetAddress.getLoopbackAddress())) {
            Thread acceptor = daemonThreadFactory("jeka-test-dispatcher").newThread(() -> accept(serverSocket));
            acceptor.start();
            List<FutureTask<JkTestResult>> slots = new ArrayList<>();
            for (int i = 1; i <= forkCount; i++) {
                int forkNumber = i;
                FutureTask<JkTestResult> slot = new FutureTask<>(
                        () -> runSlot(forkNumber, serverSocket.getLocalPort()));
                slots.add(slot);
                Thread slotThread = daemonThreadFactory("jeka-test-fork-" + forkNumber).newThread(slot);
                slotThreads.add(slotThread);
                slotThread.start();
            }
            JkTestResult result = JkTestResult.of();
            for (FutureTask<JkTestResult> slot : slots) {
                result = result.and(slot.get());
            }
            renderer.end();
            return result;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } catch (ExecutionException e) {
            throw new IllegalStateException(e.getCause());
        } finally {
            slotThreads.forEach(Thread::interrupt);  // No-op on the finished ones
        }
    }

    // Runs forks in this slot until no unit is left: a fork stops after 'forkEvery' units, or if it crashes.
    private JkTestResult runSlot(int forkNumber, int port) {
        JkTestResult result = JkTestResult.of();
        while (true) {
            Session session = newSession(forkNumber);
            Path argFile = JkUtilsPath.createTempFile("testArgs-", ".ser");
            try {
                JkTestProcessor.Args args = argsTemplate.withDispatch(
                        new DispatchInfo(port, token, session.id, forkEvery));
                JkUtilsIO.serialize(args, argFile);
                boolean crashed = false;
                int exitCode = forkLauncher.launch(forkNumber, argFile);
                session.awaitClosed();

                // Results are sent unit by unit: those of the units done before a crash are kept
                result = result.and(session.result());
                if (exitCode != 0) {
                    crashed = true;
                    result = result.and(crashResult(forkNumber, exitCode, session));
                    if (session.taken == 0) {  // No progress: starting it again would crash the same way
                        return result;
                    }
                }
                // Another fork takes the next units when this one reached its quota, or crashed
                if (isExhausted() || !(crashed || session.quotaReached)) {
                    return result;
                }
            } finally {
                JkUtilsPath.deleteIfExists(argFile);
                sessions.remove(session.id);
            }
        }
    }

    private int launchForkedJvm(int forkNumber, Path argFile) {
        JkJavaProcess process = baseProcess.copy()
                .setLogCommand(false)
                .setFailOnError(false)
                .addJavaOptions("-D" + FORK_NUMBER_PROP + "=" + forkNumber)
                .addParams(argFile.toAbsolutePath().toString());
        if (!renderer.isLive()) {
            return process.exec().getExitCode();
        }

        // What the JVM writes outside of the test classes (e.g. JVM warnings) would break the block redrawn in place
        JkProcResult result = process
                .setLogWithJekaDecorator(false)
                .setCollectStdout(true)
                .setCollectStderr(true)
                .exec();
        renderer.processOutput(result.getStdoutAsString() + result.getStderrAsString());
        return result.getExitCode();
    }

    private synchronized Session newSession(int forkNumber) {
        Session session = new Session(++sessionCounter, forkNumber);
        sessions.put(session.id, session);
        return session;
    }

    private JkTestResult crashResult(int forkNumber, int exitCode, Session session) {
        String unit = session.current;
        String label = unit == null ? "Test fork #" + forkNumber : labelOf(unit);
        String message = String.format("The forked JVM #%s exited with code %s%s.", forkNumber, exitCode,
                unit == null ? "" : " while running this test class");
        JkTestResult.JkTestIdentifier id = JkTestResult.JkTestIdentifier.of(
                JkTestResult.JkTestIdentifier.JkType.CONTAINER,
                unit == null ? "fork-" + forkNumber : unit, label, Collections.emptySet());
        JkTestResult.JkFailure failure = JkTestResult.JkFailure.of(id, IllegalStateException.class.getName(),
                message, new StackTraceElement[0]);
        long now = System.currentTimeMillis();
        JkTestResult.JkCount noTest = JkTestResult.JkCount.of(0, 0, 0, 0, 0, 0);
        return JkTestResult.of(now, now, noTest, noTest, Collections.singletonList(failure));
    }

    // ------------------------------ Dispatching ----------------------------------

    private void accept(ServerSocket serverSocket) {
        while (!serverSocket.isClosed()) {
            try {
                Socket socket = serverSocket.accept();
                daemonThreadFactory("jeka-test-fork-connection").newThread(() -> serve(socket)).start();
            } catch (SocketException e) {
                return;  // Server closed
            } catch (IOException e) {
                JkLog.warn("Test dispatcher: %s", e.getMessage());
            }
        }
    }

    private void serve(Socket socket) {
        Session session = null;
        try (Socket s = socket;
             DataInputStream in = new DataInputStream(new BufferedInputStream(s.getInputStream()));
             DataOutputStream out = new DataOutputStream(new BufferedOutputStream(s.getOutputStream()))) {
            if (!token.equals(in.readUTF())) {
                return;
            }
            session = sessions.get(in.readInt());
            if (session == null) {
                return;
            }
            while (handleCommand(in.readUTF(), session, in, out)) {
                // Next command
            }
        } catch (EOFException e) {
            // Fork closed the connection
        } catch (IOException e) {
            JkLog.verbose("Test dispatcher: connection lost: %s", e.getMessage());
        } finally {
            if (session != null) {
                session.closed.countDown();
            }
        }
    }

    // Returns false on an unknown command
    private boolean handleCommand(String command, Session session, DataInputStream in, DataOutputStream out)
            throws IOException {
        switch (command) {
            case CMD_UNITS:
                int count = in.readInt();
                List<String> ids = new ArrayList<>(count);
                List<String> unitLabels = new ArrayList<>(count);
                for (int i = 0; i < count; i++) {
                    ids.add(in.readUTF());
                    unitLabels.add(in.readUTF());
                }
                register(ids, unitLabels);
                return true;
            case CMD_NEXT:
                String next = take(session);
                out.writeUTF(next == null ? "" : next);
                out.flush();
                renderer.unitStarted(session.forkNumber, next == null ? null : labelOf(next));
                return true;
            case CMD_DONE:
                String id = in.readUTF();
                long millis = in.readLong();
                byte[] serializedResult = new byte[in.readInt()];
                in.readFully(serializedResult);
                byte[] output = new byte[in.readInt()];
                in.readFully(output);
                JkTestResult unitResult = deserialize(serializedResult);
                durations.put(id, millis);
                session.addResult(unitResult);
                session.current = null;
                renderer.unitDone(session.forkNumber, labelOf(id), !unitResult.getFailures().isEmpty(), output);
                return true;
            case CMD_QUOTA:
                session.quotaReached = true;
                return true;
            default:
                return false;
        }
    }

    private synchronized void register(List<String> ids, List<String> unitLabels) {
        if (queue != null) {
            if (queue.size() != ids.size() && !mismatchWarned) {
                mismatchWarned = true;
                JkLog.warn("Forked JVMs discovered different tests (%s and %s test classes). Some may not run.",
                        queue.size(), ids.size());
            }
            return;
        }
        labels = new HashMap<>();
        for (int i = 0; i < ids.size(); i++) {
            labels.put(ids.get(i), unitLabels.get(i));
        }
        queue = order(ids, previousDurations);
        renderer.start(queue.size());
    }

    private synchronized String take(Session session) {
        if (queue == null || nextIndex >= queue.size()) {
            return null;
        }
        String id = queue.get(nextIndex++);
        session.current = id;
        session.taken++;
        return id;
    }

    private synchronized boolean isExhausted() {
        return queue != null && nextIndex >= queue.size();
    }

    private synchronized String labelOf(String id) {
        return labels == null ? id : labels.getOrDefault(id, id);
    }

    /*
     * Orders the units so that forks finish at about the same time: units of unknown duration (new ones, which may
     * be long) first, then by decreasing duration of the previous run. Non-private for testing.
     */
    static List<String> order(List<String> ids, Map<String, Long> previousDurations) {
        List<String> result = new ArrayList<>(ids);
        result.sort(Comparator.comparing(previousDurations::containsKey)
                .thenComparing(id -> -previousDurations.getOrDefault(id, 0L)));
        return result;
    }

    // ------------------------------ Fork count ----------------------------------

    /*
     * Returns the number of forks for the specified value: an integer, a number of forks per core ('0.5C'), or
     * 'auto'. Never more than the number of test classes. Non-private for testing.
     */
    static int effectiveForkCount(String spec, int cores, int testClassCount, Collection<Long> knownDurations) {
        int requested;
        String value = spec == null ? "1" : spec.trim();
        if ("auto".equalsIgnoreCase(value)) {
            requested = autoForkCount(cores, testClassCount, knownDurations);
        } else if (value.toUpperCase(Locale.ROOT).endsWith("C")) {
            double perCore = parseNumber(spec, value.substring(0, value.length() - 1));
            requested = (int) Math.round(perCore * cores);
        } else {
            requested = (int) parseNumber(spec, value);
            if (requested != parseNumber(spec, value)) {
                throw new IllegalArgumentException("Test fork count must be an integer, a number per core as '0.5C', " +
                        "or 'auto', but was '" + spec + "'.");
            }
        }
        return Math.max(1, Math.min(requested, testClassCount));
    }

    private static double parseNumber(String spec, String number) {
        try {
            double result = Double.parseDouble(number);
            if (result <= 0 || Double.isNaN(result) || Double.isInfinite(result)) {
                throw new NumberFormatException();
            }
            return result;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Test fork count must be a positive integer, a number per core as " +
                    "'0.5C', or 'auto', but was '" + spec + "'.");
        }
    }

    // Threshold of test classes under which 'auto' runs a single fork, when no duration is known
    static final int AUTO_MIN_CLASSES = 50;

    // Extra time of a run with several forks: discovery in each fork, a test plan per class
    static final long AUTO_PARALLEL_OVERHEAD_MILLIS = 1500;

    private static int autoForkCount(int cores, int testClassCount, Collection<Long> knownDurations) {
        int max = Math.max(1, cores / 2);
        if (knownDurations.isEmpty()) {
            return testClassCount < AUTO_MIN_CLASSES ? 1 : max;
        }
        List<Long> sorted = new ArrayList<>(knownDurations);
        sorted.sort(Comparator.reverseOrder());
        long best = Long.MAX_VALUE;
        long[] times = new long[max + 1];
        for (int n = 1; n <= max; n++) {
            times[n] = makespan(sorted, n) + (n == 1 ? 0 : AUTO_PARALLEL_OVERHEAD_MILLIS);
            best = Math.min(best, times[n]);
        }
        // The fewest forks within 5% of the best time: more forks compete for the CPU for little gain
        for (int n = 1; n <= max; n++) {
            if (times[n] <= best * 1.05) {
                return n;
            }
        }
        return max;
    }

    // Time to run the durations, sorted longest first, on n forks taking the next one when free
    private static long makespan(List<Long> sortedDurations, int n) {
        PriorityQueue<Long> forks = new PriorityQueue<>();
        for (int i = 0; i < n; i++) {
            forks.add(0L);
        }
        for (long duration : sortedDurations) {
            forks.add(forks.poll() + duration);
        }
        long result = 0;
        for (long end : forks) {
            result = Math.max(result, end);
        }
        return result;
    }

    // ------------------------------ Durations ----------------------------------

    static Map<String, Long> loadDurations(Path file) {
        Map<String, Long> result = new HashMap<>();
        if (file == null || !Files.isRegularFile(file)) {
            return result;
        }
        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            properties.load(reader);
        } catch (IOException | IllegalArgumentException e) {
            JkLog.verbose("Cannot read test durations from %s: %s", file, e.getMessage());
            return result;
        }
        for (String id : properties.stringPropertyNames()) {
            try {
                result.put(id, Long.parseLong(properties.getProperty(id)));
            } catch (NumberFormatException e) {
                // ignore the entry
            }
        }
        return result;
    }

    static void saveDurations(Path file, Map<String, Long> previous, Map<String, Long> current) {
        if (file == null || current.isEmpty()) {
            return;
        }
        Map<String, Long> merged = new TreeMap<>(previous);
        merged.putAll(current);
        Properties properties = new Properties();
        merged.forEach((id, millis) -> properties.setProperty(id, Long.toString(millis)));
        JkUtilsPath.createDirectories(file.getParent());
        try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            properties.store(writer, "Duration in milliseconds of test classes, to run the longest first");
        } catch (IOException e) {
            JkLog.verbose("Cannot write test durations to %s: %s", file, e.getMessage());
        }
    }

    // ------------------------------ Misc ----------------------------------

    // Only the classes of a test result are accepted
    private static JkTestResult deserialize(byte[] bytes) throws IOException {
        try (ObjectInputStream objectIn = new ObjectInputStream(new ByteArrayInputStream(bytes))) {
            objectIn.setObjectInputFilter(info -> {
                Class<?> clazz = info.serialClass();
                if (clazz == null) {
                    return ObjectInputFilter.Status.UNDECIDED;
                }
                while (clazz.isArray()) {
                    clazz = clazz.getComponentType();
                }
                String name = clazz.getName();
                boolean allowed = clazz.isPrimitive() || name.startsWith("java.")
                        || name.startsWith(JkTestResult.class.getName());
                return allowed ? ObjectInputFilter.Status.ALLOWED : ObjectInputFilter.Status.REJECTED;
            });
            return (JkTestResult) objectIn.readObject();
        } catch (ClassNotFoundException e) {
            throw new IOException(e);
        }
    }

    private static String newToken() {
        byte[] bytes = new byte[16];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static ThreadFactory daemonThreadFactory(String name) {
        return runnable -> {
            Thread thread = new Thread(runnable, name);
            thread.setDaemon(true);
            return thread;
        };
    }

    private static final class Session {

        final int id;

        final int forkNumber;

        final CountDownLatch closed = new CountDownLatch(1);

        volatile String current;  // unit taken and not finished

        volatile int taken;

        volatile boolean quotaReached;

        private JkTestResult result = JkTestResult.of();  // guarded by this

        Session(int id, int forkNumber) {
            this.id = id;
            this.forkNumber = forkNumber;
        }

        synchronized void addResult(JkTestResult unitResult) {
            result = result.and(unitResult);
        }

        synchronized JkTestResult result() {
            return result;
        }

        // The connection may still be read after the process exits
        void awaitClosed() {
            try {
                if (!closed.await(10, TimeUnit.SECONDS)) {
                    JkLog.verbose("Test dispatcher: connection of fork #%s still open 10s after its exit.",
                            forkNumber);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /*
     * Runs a fork on the serialized arguments, and returns its exit code.
     */
    @FunctionalInterface
    interface ForkLauncher {

        int launch(int forkNumber, Path argFile);
    }

    /*
     * How a fork reaches this pool. Sent to the fork in its arguments.
     */
    static final class DispatchInfo implements Serializable {

        private static final long serialVersionUID = 1L;

        final int port;

        final String token;

        final int sessionId;

        final int forkEvery;

        DispatchInfo(int port, String token, int sessionId, int forkEvery) {
            this.port = port;
            this.token = token;
            this.sessionId = sessionId;
            this.forkEvery = forkEvery;
        }
    }

    /*
     * Displays the progress. With the BAR style on an ANSI console, a block redrawn in place: a progress bar, then
     * the test class each fork runs. Otherwise, the output of each unit as a whole, or a bar redrawn with backspaces.
     * Lines are written to the JeKa log stream, so they are indented as the task running the tests.
     */
    static final class Renderer {

        private static final int BAR_LENGTH = 30;

        private static final long TICK_MILLIS = 1000;

        private static final int MARGIN_UNIT_LENGTH = 6;  // that of the indent log decorator

        private static final String ESC = "\u001B[";

        private final JkTestProcessor.JkProgressStyle style;

        private final int forkCount;

        private final PrintStream out;

        private final boolean live;

        private final String[] running;  // label of the unit run by each fork, null if none

        private final long[] runningSince;

        private final Set<String> printedProcessOutputs = new HashSet<>();

        private final long startTime = System.currentTimeMillis();

        private int total;

        private int done;

        private int failed;

        private int drawnLines;  // lines of the live block on screen

        private int width;

        private Timer ticker;

        private int barCharCount;

        private boolean stepPrinted;

        Renderer(JkTestProcessor.JkProgressStyle style, int forkCount) {
            this(style, forkCount, JkLog.getOutPrintStream(), style == JkTestProcessor.JkProgressStyle.BAR
                    && JkLog.isAnimationAccepted() && JkUtilsSystem.CONSOLE != null && JkAnsi.isEnabled());
        }

        Renderer(JkTestProcessor.JkProgressStyle style, int forkCount, PrintStream out, boolean live) {
            this.style = style;
            this.forkCount = forkCount;
            this.out = out;
            this.live = live;
            this.running = new String[forkCount];
            this.runningSince = new long[forkCount];
        }

        boolean isLive() {
            return live;
        }

        synchronized void start(int total) {
            this.total = total;
            if (style == JkTestProcessor.JkProgressStyle.MUTE) {
                return;
            }
            out.println("Found " + total + " test containers, run in " + forkCount + " forked JVMs.");
            if (live) {
                width = terminalWidth();
                draw();
                ticker = new Timer("jeka-test-progress", true);
                ticker.scheduleAtFixedRate(new TimerTask() {
                    @Override
                    public void run() {
                        redraw();
                    }
                }, TICK_MILLIS, TICK_MILLIS);
            }
            out.flush();
        }

        synchronized void unitStarted(int forkNumber, String label) {
            if (live && forkNumber >= 1 && forkNumber <= forkCount) {
                running[forkNumber - 1] = label;
                runningSince[forkNumber - 1] = System.currentTimeMillis();
                redraw();
            }
        }

        synchronized void unitDone(int forkNumber, String label, boolean unitFailed, byte[] output) {
            done++;
            if (unitFailed) {
                failed++;
            }
            if (style == JkTestProcessor.JkProgressStyle.MUTE) {
                return;
            }
            if (live) {
                if (forkNumber >= 1 && forkNumber <= forkCount) {
                    running[forkNumber - 1] = null;
                }
                redraw();
                return;
            }
            if (style == JkTestProcessor.JkProgressStyle.BAR) {
                deleteBar();
                String line = barLine(label);
                barCharCount = line.length();
                out.print(line);
                out.flush();
                return;
            }
            if (style == JkTestProcessor.JkProgressStyle.STEP) {
                stepPrinted = stepPrinted || output.length > 0;
            }
            out.write(output, 0, output.length);
            out.flush();
        }

        // Output of a forked JVM outside of the test classes, e.g. a JVM warning: printed once, above the block
        synchronized void processOutput(String text) {
            String trimmed = text.trim();
            if (trimmed.isEmpty() || !printedProcessOutputs.add(trimmed)) {
                return;
            }
            erase();
            out.println(trimmed);
            draw();
            out.flush();
        }

        synchronized void end() {
            if (ticker != null) {
                ticker.cancel();
            }
            if (live) {
                erase();
            } else if (style == JkTestProcessor.JkProgressStyle.BAR) {
                deleteBar();
            } else if (style == JkTestProcessor.JkProgressStyle.STEP && stepPrinted) {
                out.println();
            }
            out.flush();
        }

        private synchronized void redraw() {
            if (drawnLines == 0) {  // not started, or ended
                return;
            }
            erase();
            draw();
            out.flush();
        }

        // The block ends with a line break: the log stream indents each of its lines
        private void draw() {
            List<String> lines = new ArrayList<>();
            lines.add(headLine());
            long now = System.currentTimeMillis();
            for (int i = 0; i < forkCount; i++) {
                String label = running[i] == null ? "-" : simpleName(running[i])
                        + " (" + seconds(now - runningSince[i]) + ")";
                lines.add("  #" + (i + 1) + " " + label);
            }
            int maxLength = Math.max(20, width - JkLog.getCurrentNestedLevel() * MARGIN_UNIT_LENGTH - 1);
            for (String line : lines) {
                out.print(line.length() > maxLength ? line.substring(0, maxLength - 1) + "~" : line);
                out.print('\n');
            }
            drawnLines = lines.size();
        }

        // Goes back to the first line of the block, and clears to the end of the screen. The cursor stays after the
        // margin the log stream writes at the start of a line, so the next line written is indented.
        private void erase() {
            if (drawnLines == 0) {
                return;
            }
            out.print("\r" + ESC + (drawnLines + 1) + "A\n" + ESC + "J");
            drawnLines = 0;
        }

        private String headLine() {
            int count = Math.min(BAR_LENGTH, BAR_LENGTH * done / Math.max(total, 1));
            String bar = "[" + JkUtilsString.repeat("=", count) + JkUtilsString.repeat(" ", BAR_LENGTH - count) + "]";
            String failures = failed == 0 ? "" : ", " + JkAnsi.colorize(JkAnsi.Color.RED, failed + " failed");
            return String.format("Testing %s %s/%s classes, %s%s", bar, done, total,
                    seconds(System.currentTimeMillis() - startTime), failures);
        }

        private void deleteBar() {
            if (barCharCount > 0) {
                out.print(JkUtilsString.repeat("\b", barCharCount));
                out.print(JkUtilsString.repeat(" ", barCharCount));
                out.print(JkUtilsString.repeat("\b", barCharCount));
                barCharCount = 0;
            }
        }

        private String barLine(String label) {
            int digits = Integer.toString(total).length();
            int count = Math.min(50, 50 * done / Math.max(total, 1));
            String bar = "[" + JkUtilsString.repeat("=", count) + JkUtilsString.repeat(" ", 50 - count) + "]";
            return String.format("Executed test %s/%s %s %s",
                    JkUtilsString.padStart(Integer.toString(done), digits, '0'),
                    JkUtilsString.padStart(Integer.toString(total), digits, '0'),
                    bar,
                    simpleName(label));
        }

        // e.g. 7s, 2m05s: redrawn every second, so no milliseconds
        private static String seconds(long millis) {
            long secs = millis / 1000;
            return secs < 60 ? secs + "s" : String.format("%sm%02ds", secs / 60, secs % 60);
        }

        private static String simpleName(String label) {
            return label.substring(label.lastIndexOf('.') + 1);
        }

        private static int terminalWidth() {
            return terminalWidth(System.getenv("COLUMNS"), Renderer::sttySize);
        }

        // The COLUMNS variable, or the size given by stty ('<rows> <columns>'), or 120. Non-private for testing.
        static int terminalWidth(String columnsVariable, Supplier<String> sttySize) {
            Integer columns = parsePositive(columnsVariable);
            if (columns != null) {
                return columns;
            }
            String size = sttySize.get();
            if (size != null) {
                Integer sttyColumns = parsePositive(JkUtilsString.substringAfterLast(size.trim(), " "));
                if (sttyColumns != null) {
                    return sttyColumns;
                }
            }
            return 120;
        }

        // Runs stty from a fixed location, not looked up in the PATH. Null if unavailable.
        private static String sttySize() {
            if (JkUtilsSystem.IS_WINDOWS) {
                return null;
            }
            Path stty = Stream.of("/bin/stty", "/usr/bin/stty")
                    .map(Paths::get)
                    .filter(Files::isExecutable)
                    .findFirst().orElse(null);
            if (stty == null) {
                return null;
            }
            try {
                Process process = new ProcessBuilder(stty.toString(), "size")
                        .redirectInput(new File("/dev/tty"))
                        .redirectErrorStream(true)
                        .start();
                if (process.waitFor(2, TimeUnit.SECONDS) && process.exitValue() == 0) {
                    return JkUtilsIO.readAsString(process.getInputStream());
                }
                process.destroy();
            } catch (IOException e) {
                // No terminal size
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return null;
        }

        private static Integer parsePositive(String value) {
            if (value == null || !value.trim().matches("\\d+")) {
                return null;
            }
            int result = Integer.parseInt(value.trim());
            return result > 0 ? result : null;
        }
    }

}
