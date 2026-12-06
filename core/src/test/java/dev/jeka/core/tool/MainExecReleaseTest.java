package dev.jeka.core.tool;

import dev.jeka.core.api.system.JkLog;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.lang.ref.WeakReference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/*
 * Builds run in the same JVM, through Main.exec, must not stay in memory: the classes of a base (jeka-src and
 * its classpath) are unloaded once another base is built.
 */
class MainExecReleaseTest {

    @TempDir
    Path tempDir;

    private BehaviorSettings initialBehaviorSettings;

    private LogSettings initialLogSettings;

    private ClassLoader initialClassloader;

    private JkLog.Verbosity initialVerbosity;

    private JkLog.JkLogDecorator initialDecorator;

    @BeforeEach
    void setUp() {
        initialBehaviorSettings = BehaviorSettings.INSTANCE;
        initialLogSettings = LogSettings.INSTANCE;
        initialClassloader = Thread.currentThread().getContextClassLoader();
        initialVerbosity = JkLog.verbosity();
        initialDecorator = JkLog.getDecorator();
    }

    @AfterEach
    void tearDown() {
        Engines.releaseRun();
        BehaviorSettings.INSTANCE = initialBehaviorSettings;
        LogSettings.INSTANCE = initialLogSettings;
        Thread.currentThread().setContextClassLoader(initialClassloader);
        JkLog.restoreToInitialState();
        JkLog.setDecorator(initialDecorator);
        JkLog.setVerbosity(initialVerbosity);
    }

    @Test
    void exec_distinctBases_previousBuildsAreReleased() throws Exception {
        List<WeakReference<ClassLoader>> classloaders = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            classloaders.add(runScript(createScriptBase("base" + i)));
        }

        // A new build releases the previous one
        List<WeakReference<ClassLoader>> previousOnes = classloaders.subList(0, 3);
        assertTrue(areCollected(previousOnes), "The classloaders of the previous builds are still reachable: "
                + reachableCount(previousOnes) + " of " + previousOnes.size());

        // The last build is kept, as its runbase is returned to the caller, until it is released
        Engines.releaseRun();
        assertTrue(areCollected(classloaders), "The classloader of the released build is still reachable.");
    }

    // The shutdown hook of a process started by a build must not keep the classloader of this build
    @Test
    void exec_buildsStartingProcess_areReleased() throws Exception {
        String startProcess = "    dev.jeka.core.api.system.JkProcess.ofJavaTool(\"java\", \"-version\")\n"
                + "        .setDestroyAtJvmShutdown(true).setLogWithJekaDecorator(false).exec();\n";
        List<WeakReference<ClassLoader>> classloaders = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            classloaders.add(runScript(createScriptBase("base" + i, startProcess)));
        }

        List<WeakReference<ClassLoader>> previousOnes = classloaders.subList(0, 2);
        assertTrue(areCollected(previousOnes), "The classloaders of the previous builds are still reachable: "
                + reachableCount(previousOnes) + " of " + previousOnes.size());
    }

    @Test
    void exec_afterAnotherBuild_returnsUsableRunbase() throws Exception {
        runScript(createScriptBase("first"));

        Path parent = createScriptBase("parent");
        write(parent.resolve("jeka.properties"), "_jeka.child-bases=child\n");
        write(parent.resolve("child/jeka.properties"), "");
        write(parent.resolve("child/jeka-src/Child.java"),
                "import dev.jeka.core.tool.KBean;\n" +
                "public class Child extends KBean {\n" +
                "}\n");

        JkRunbase runbase = Main.exec(parent, "hello", "--quiet");

        // Child runbases are created on demand, from the engines of the build
        assertSame(Thread.currentThread().getContextClassLoader(), scriptClassloader(runbase));
        assertEquals(1, runbase.getChildRunbases().size());
        assertEquals("child", runbase.getChildRunbases().get(0).getBaseDir().getFileName().toString());
    }

    @Test
    void releaseRun_restoresContextClassloader() throws Exception {
        runScript(createScriptBase("base"));
        assertNotSame(initialClassloader, Thread.currentThread().getContextClassLoader());

        Engines.releaseRun();

        assertSame(initialClassloader, Thread.currentThread().getContextClassLoader());
    }

    // Runs in its own method, so that no local variable keeps the runbase reachable.
    private static WeakReference<ClassLoader> runScript(Path baseDir) {
        JkRunbase runbase = Main.exec(baseDir, "hello", "--quiet");
        return new WeakReference<>(scriptClassloader(runbase));
    }

    private static ClassLoader scriptClassloader(JkRunbase runbase) {
        return runbase.getBeans().stream()
                .filter(kbean -> kbean.getClass().getSimpleName().equals("Script"))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("No Script KBean found in " + runbase.getBeans()))
                .getClass().getClassLoader();
    }

    private Path createScriptBase(String name) throws IOException {
        return createScriptBase(name, "");
    }

    private Path createScriptBase(String name, String helloBody) throws IOException {
        Path dir = tempDir.toRealPath().resolve(name);
        write(dir.resolve("jeka-src/Script.java"),
                "import dev.jeka.core.tool.KBean;\n" +
                "public class Script extends KBean {\n" +
                "  public void hello() {\n" +
                helloBody +
                "  }\n" +
                "}\n");
        return dir;
    }

    // System.gc() is a hint: retry for a while before giving up.
    private static boolean areCollected(List<WeakReference<ClassLoader>> classloaders) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (reachableCount(classloaders) > 0 && System.nanoTime() < deadline) {
            System.gc();
            Thread.sleep(100);
        }
        return reachableCount(classloaders) == 0;
    }

    private static long reachableCount(List<WeakReference<ClassLoader>> classloaders) {
        return classloaders.stream().filter(ref -> ref.get() != null).count();
    }

    private static void write(Path file, String content) throws IOException {
        Files.createDirectories(file.getParent());
        Files.write(file, content.getBytes());
    }

}
