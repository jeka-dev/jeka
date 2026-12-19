package dev.jeka.core.tool;

import dev.jeka.core.api.system.JkException;
import dev.jeka.core.api.depmanagement.JkDependencySet;
import dev.jeka.core.api.depmanagement.JkRepoSet;
import dev.jeka.core.api.system.JkIndentLogDecorator;
import dev.jeka.core.api.system.JkLog;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Runs child bases in parallel, in-process. See also e2e.ParallelChildBasesTest, which runs the jeka command.
 */
class ParallelChildBasesTest {

    // base name -> [start, end] in nanoseconds
    private static final Map<String, long[]> TIMES = new ConcurrentHashMap<>();

    // 'a' and 'b' wait for each other: they only end if they run at the same time
    private static CyclicBarrier barrier;

    private static String failingBase;

    @TempDir
    Path baseDir;

    private Path dir;

    private BehaviorSettings initialSettings;

    private ClassLoader initialClassloader;

    private PrintStream initialOut;

    private PrintStream initialErr;

    private final ByteArrayOutputStream out = new ByteArrayOutputStream();

    private Engine engine;

    @BeforeEach
    void setUp() throws IOException {
        TIMES.clear();
        barrier = new CyclicBarrier(2);
        failingBase = null;
        initialSettings = BehaviorSettings.INSTANCE;
        initialClassloader = Thread.currentThread().getContextClassLoader();
        initialOut = System.out;
        initialErr = System.err;
        JkLog.JkState.save();
        JkLog.setDecorator(new JkIndentLogDecorator());
        JkLog.redirect(new PrintStream(out, true), new PrintStream(out, true));
        BehaviorSettings.INSTANCE = BehaviorSettings.ofDefault();

        dir = baseDir.toRealPath();
        write(dir.resolve("jeka.properties"), "_jeka.child-bases=a, b, c\njeka.parallel=3\n");
        write(dir.resolve("a/jeka.properties"), "");
        write(dir.resolve("b/jeka.properties"), "");
        write(dir.resolve("c/jeka.properties"), "");
        write(dir.resolve("c/jeka.project.deps"), "../a\n");  // Module dependency

        engine = Engine.of(true, dir, JkRepoSet.ofLocal(), JkDependencySet.of());
        engine.resolveKBeans();
        Engines.registerMaster(engine);
        Thread.currentThread().setContextClassLoader(
                new AppendableClassloader(engine.getClasspathSetupResult().runClasspath));
    }

    @AfterEach
    void tearDown() {
        JkLog.JkState.restore();
        System.setOut(initialOut);
        System.setErr(initialErr);
        BehaviorSettings.INSTANCE = initialSettings;
        Thread.currentThread().setContextClassLoader(initialClassloader);
    }

    @Test
    void parallel_respectsDependencies_logsInBlocks() {
        JkRunbase runbase = engine.getOrCreateRunbase(new KBeanAction.Container(), true);
        assertEquals(3, runbase.parallelThreadCount());

        runbase.run(actions(), true);

        assertEquals(Set.of("a", "b", "c"), TIMES.keySet());
        assertTrue(TIMES.get("c")[0] >= TIMES.get("a")[1], "c started before a, which it depends on, ended");

        String log = out.toString(StandardCharsets.UTF_8);
        assertTrue(log.contains("Run child bases in parallel (3 threads)"), log);
        for (String base : List.of("a", "b", "c")) {
            assertBlock(log, base);
        }
    }

    @Test
    void parallel_failure_cancelsNotStarted_andIsThrown() {
        failingBase = "a";
        barrier = null;
        JkRunbase runbase = engine.getOrCreateRunbase(new KBeanAction.Container(), true);

        IllegalStateException e = assertThrows(IllegalStateException.class, () -> runbase.run(actions(), true));

        assertEquals("boom in a", e.getMessage());
        assertFalse(TIMES.containsKey("c"), "c depends on a, which failed");
        String log = out.toString(StandardCharsets.UTF_8);
        assertTrue(log.contains("Child base a failed: boom in a"), log);
        // 'b' may be cancelled too, if 'a' fails before it starts
        assertTrue(log.matches("(?s).*Child bases not run, because another one failed: (b, c|c, b|c)\\R.*"), log);
    }

    @Test
    void parallel_childBaseFilter_runsOnlyThisBase() {
        BehaviorSettings.INSTANCE = new BehaviorSettings(null, false, false, false, false, "b", false, false).withParallel(true);
        barrier = null;
        JkRunbase runbase = engine.getOrCreateRunbase(new KBeanAction.Container(), true);

        runbase.run(actions(), true);

        assertEquals(Set.of("b"), TIMES.keySet());
    }

    @Test
    void dependencies_moduleDepsAndJkInjectOfChildren() throws IOException {
        write(dir.resolve("b/jeka-src/BuildB.java"),
                "import dev.jeka.core.tool.*;\n" +
                "class BuildB extends KBean {\n" +
                "  @JkInject(\"../c\") JkRunbase cBase;\n" +
                "}\n");
        JkRunbase runbase = engine.getOrCreateRunbase(new KBeanAction.Container(), true);
        Map<String, JkRunbase> children = new HashMap<>();
        runbase.getChildRunbases().forEach(child -> children.put(child.getBaseDir().getFileName().toString(), child));

        assertEquals(Set.of(), RunbaseGraph.getDependencies(children.get("a")));
        assertEquals(Set.of(children.get("a")), RunbaseGraph.getDependencies(children.get("c")));

        // 'b' injects 'c', which depends on 'a'
        assertEquals(Set.of(children.get("c"), children.get("a")), RunbaseGraph.getDependencies(children.get("b")));
    }

    @Test
    void parallelThreadCount() throws IOException {
        JkRunbase runbase = new JkRunbase(dir);
        assertEquals(3, runbase.parallelThreadCount());

        write(dir.resolve("jeka.properties"), "_jeka.child-bases=a, b, c\n");
        assertEquals(1, new JkRunbase(dir).parallelThreadCount());

        BehaviorSettings.INSTANCE = new BehaviorSettings(null, false, false, false, false, null, false, false).withParallel(true);
        assertEquals(Runtime.getRuntime().availableProcessors(), new JkRunbase(dir).parallelThreadCount());

        write(dir.resolve("jeka.properties"), "jeka.parallel=5\n");
        assertEquals(5, new JkRunbase(dir).parallelThreadCount());

        write(dir.resolve("jeka.properties"), "jeka.parallel=many\n");
        assertThrows(JkException.class, () -> new JkRunbase(dir).parallelThreadCount());
    }

    // The lines of a base come together, after its 'run-child-base' line
    private static void assertBlock(String log, String base) {
        List<String> lines = Arrays.asList(log.split("\\R"));
        int start = -1;
        for (int i = 0; i < lines.size(); i++) {
            String noAnsi = lines.get(i).replaceAll("\u001B\\[[;\\d]*m", "");
            if (noAnsi.contains("run-child-base " + base + " ")) {
                start = i;
            }
        }
        assertTrue(start >= 0, "No run-child-base line for " + base + " in\n" + log);
        assertTrue(lines.get(start + 1).contains("Task: ") && lines.get(start + 1).contains("work-" + base),
                log);
        String startLine = lines.get(start);
        String margin = startLine.substring(0, startLine.length() - startLine.stripLeading().length())
                + "            ";  // Other tests may leave tasks open
        assertEquals(margin + "first line of " + base, lines.get(start + 2), log);
        assertEquals(margin + "sysout of " + base, lines.get(start + 3), log);
        assertEquals(margin + "syserr of a thread of " + base, lines.get(start + 4), log);
        assertEquals(margin + "last line of " + base, lines.get(start + 5), log);
    }

    private static KBeanAction.Container actions() {
        KBeanAction.Container result = new KBeanAction.Container();
        result.add(KBeanAction.ofInvoke(Recorder.class, "work"));
        return result;
    }

    private static void write(Path file, String content) throws IOException {
        Files.createDirectories(file.getParent());
        Files.write(file, content.getBytes());
    }

    public static class Recorder extends KBean {

        public void work() throws Exception {
            String name = getBaseDir().getFileName().toString();
            long start = System.nanoTime();
            JkLog.startTask("work-" + name);
            JkLog.info("first line of " + name);
            System.out.println("sysout of " + name);  // As tests do
            Thread thread = new Thread(() -> System.err.println("syserr of a thread of " + name));  // As processes
            thread.start();
            thread.join();
            if (name.equals(failingBase)) {
                throw new IllegalStateException("boom in " + name);
            }
            if (barrier != null && !name.equals("c")) {
                barrier.await(20, TimeUnit.SECONDS);
            }
            Thread.sleep(50);  // NOSONAR: simulates work, so that the bases overlap in time
            JkLog.info("last line of " + name);
            JkLog.endTask();
            TIMES.put(name, new long[] {start, System.nanoTime()});
        }
    }

}
