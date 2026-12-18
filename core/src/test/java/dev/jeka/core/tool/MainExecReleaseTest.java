package dev.jeka.core.tool;

import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.tooling.git.JkVersionFromGit;
import dev.jeka.core.tool.builtins.project.ProjectKBean;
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
 * Builds run in the same JVM, through Main.run, must not stay in memory: the classes of a base (jeka-src and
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
        initialVerbosity = JkLog.getVerbosity();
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

        JkRunbase runbase = Main.run(parent, "hello", "--quiet");

        // Child runbases are created on demand, from the engines of the build
        assertSame(Thread.currentThread().getContextClassLoader(), scriptClassloader(runbase));
        assertEquals(1, runbase.getChildRunbases().size());
        assertEquals("child", runbase.getChildRunbases().get(0).getBaseDir().getFileName().toString());

        // Lookups return an Optional
        JkRunbase child = runbase.findChildRunbase("child").orElseThrow();
        assertEquals("child", child.getRelativeBaseDirName());
        assertTrue(runbase.findChildRunbase("missing").isEmpty());
        assertSame(child, runbase.findRunbase("child").orElseThrow());
        assertSame(runbase, child.findRunbase("..").orElseThrow());
        assertTrue(child.findRunbase("missing").isEmpty());
        KBean bean = runbase.getBeans().get(0);
        assertEquals(bean.getBaseDir().resolve("x.txt"), bean.resolve("x.txt"));
    }

    // --inspect logs the properties, the classpath and the KBean initializations before running
    @Test
    void exec_inspect_runs() throws Exception {
        JkRunbase runbase = Main.run(createScriptBase("inspected"), "hello", "--inspect");
        assertNotNull(runbase);
    }

    // main() takes the base directory from the system property set by the shell scripts
    @Test
    void main_baseDirFromProperty_runs() throws Exception {
        Path baseDir = createScriptBase("from-main");
        String initialProp = System.getProperty("jeka.current.basedir");
        System.setProperty("jeka.current.basedir", baseDir.toString());
        try {
            Main.main(new String[] {"hello", "--quiet"});
        } finally {
            if (initialProp == null) {
                System.clearProperty("jeka.current.basedir");
            } else {
                System.setProperty("jeka.current.basedir", initialProp);
            }
        }
        JkLauncher.release();
    }

    @Test
    void jkInitRunbase_returnsTheRunbase() throws Exception {
        Path baseDir = createScriptBase("from-jkinit");
        JkRunbase runbase = JkLauncher.runbase(baseDir, false, "hello", "--quiet");
        assertEquals(baseDir, runbase.getBaseDir());
        JkLauncher.release();
    }

    @Test
    void release_lastBuild_isCollected() throws Exception {
        WeakReference<ClassLoader> classloader = runScript(createScriptBase("base"));

        JkLauncher.release();

        assertTrue(areCollected(List.of(classloader)), "The classloader of the released build is still reachable.");
        assertSame(initialClassloader, Thread.currentThread().getContextClassLoader());
    }

    @Test
    void release_lastBuild_closesItsClassloader() throws Exception {
        JkRunbase runbase = Main.run(createScriptBase("base"), "hello", "--quiet");
        java.net.URLClassLoader classloader = (java.net.URLClassLoader) scriptClassloader(runbase);
        assertNotNull(classloader.findResource("Script.class"));

        JkLauncher.release();

        assertNull(classloader.findResource("Script.class"), "The classloader of the released build is open.");
        JkLauncher.release();  // nothing kept: does nothing
    }

    @Test
    void release_whileBuildRunning_fails() throws Exception {
        Engines.startRun(createScriptBase("running"));
        try {
            assertThrows(IllegalStateException.class, JkLauncher::release);
        } finally {
            Engines.endRun();
        }
    }

    @Test
    void releaseRun_restoresContextClassloader() throws Exception {


        runScript(createScriptBase("base"));
        assertNotSame(initialClassloader, Thread.currentThread().getContextClassLoader());

        Engines.releaseRun();

        assertSame(initialClassloader, Thread.currentThread().getContextClassLoader());
    }

    // The Git state shared by the bases of a build must not outlive this build
    @Test
    void exec_repoChangedBetweenBuilds_gitVersionReadAgain() throws Exception {
        Path repo = tempDir.toRealPath().resolve("repo");
        Path baseA = createScriptBase("repo/a");
        Path baseB = createScriptBase("repo/b");
        for (Path base : List.of(baseA, baseB)) {
            write(base.resolve("jeka.properties"), "@project.gitVersioning.enable=true\n");
        }
        write(repo.resolve(".gitignore"), "jeka-output\n.jeka-work\n");
        for (String args : new String[] {"init -q", "symbolic-ref HEAD refs/heads/main", "config user.email a@b.c",
                "config user.name a", "config commit.gpgsign false", "config tag.gpgsign false", "add .",
                "commit -q -m first"}) {
            git(repo, args);
        }

        assertEquals("main-SNAPSHOT", projectVersion(Main.run(baseA, "project:", "info", "--quiet")));

        // Another base of the same repository
        git(repo, "tag 1.0");
        assertEquals("1.0", projectVersion(Main.run(baseB, "project:", "info", "--quiet")));
        assertEquals("1.0", JkVersionFromGit.ofShared(baseB, "").getVersion().getValue());

        // The same base again: the Git state is read again
        git(repo, "commit -q --allow-empty -m second");
        Main.run(baseB, "hello", "--quiet");
        assertEquals("main-SNAPSHOT", JkVersionFromGit.ofShared(baseB, "").getVersion().getValue());
    }

    @Test
    void exec_sameBaseOtherCommands_runsTheNewCommands() throws Exception {
        Path dir = tempDir.toRealPath().resolve("same");
        write(dir.resolve("jeka-src/Script.java"),
                "import dev.jeka.core.tool.KBean;\n" +
                "import java.nio.file.*;\n" +
                "public class Script extends KBean {\n" +
                "  public void first() throws Exception { Files.writeString(getBaseDir().resolve(\"first.txt\"), \"\"); }\n" +
                "  public void second() throws Exception { Files.writeString(getBaseDir().resolve(\"second.txt\"), \"\"); }\n" +
                "}\n");

        Main.run(dir, "first", "--quiet");
        Files.delete(dir.resolve("first.txt"));
        Main.run(dir, "second", "--quiet");

        assertTrue(Files.exists(dir.resolve("second.txt")), "The second commands did not run");
        assertFalse(Files.exists(dir.resolve("first.txt")), "The first commands ran again");
    }

    @Test
    void exec_jkPropValueSetInJekaProperties_isInjected() throws Exception {
        Path dir = tempDir.toRealPath().resolve("injected");
        write(dir.resolve("jeka.properties"), "jk.test.injected.prop=my-value\n");
        write(dir.resolve("jeka-src/Script.java"),
                "import dev.jeka.core.tool.*;\n" +
                "import java.nio.file.*;\n" +
                "public class Script extends KBean {\n" +
                "  @JkPropValue(\"jk.test.injected.prop\")\n" +
                "  public String value;\n" +
                "  public void hello() throws Exception {\n" +
                "    Files.writeString(getBaseDir().resolve(\"value.txt\"), String.valueOf(value));\n" +
                "  }\n" +
                "}\n");

        Main.run(dir, "hello", "--quiet");

        assertEquals("my-value", Files.readString(dir.resolve("value.txt")));
    }

    @Test
    void exec_sameBaseSameCommands_reusesRunbase() throws Exception {

        Path dir = createScriptBase("reused");
        JkRunbase first = Main.run(dir, "hello", "--quiet");
        assertSame(first, Main.run(dir, "hello", "--quiet"));
    }

    private static String projectVersion(JkRunbase runbase) {

        return runbase.load(ProjectKBean.class).project.getVersion().getValue();
    }

    private static void git(Path dir, String args) throws Exception {
        List<String> command = new ArrayList<>(List.of("git"));
        command.addAll(List.of(args.split(" ")));
        assertEquals(0, new ProcessBuilder(command).directory(dir.toFile())
                // stdout only holds informational messages (e.g. "Deleted tag"): errors stay visible
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.INHERIT)
                .start().waitFor());
    }

    // Runs in its own method, so that no local variable keeps the runbase reachable.
    private static WeakReference<ClassLoader> runScript(Path baseDir) {
        JkRunbase runbase = Main.run(baseDir, "hello", "--quiet");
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

    // While the runbase initializes, find() returns only the KBeans already loaded, even those activated in
    // properties; once initialized, it finds them.
    @Test
    void find_duringInit_returnsOnlyLoadedKBeans() throws Exception {
        Path dir = createScriptBase("find-init");
        write(dir.resolve("jeka.properties"), "@other=on\n");
        write(dir.resolve("jeka-src/Other.java"),
                "import dev.jeka.core.tool.KBean;\n" +
                "public class Other extends KBean {\n" +
                "}\n");
        write(dir.resolve("jeka-src/Finder.java"),
                "import dev.jeka.core.tool.KBean;\n" +
                "public class Finder extends KBean {\n" +
                "  public static Boolean foundInInit;\n" +
                "  public static Boolean loadedInInit;\n" +
                "  @Override protected void init() {\n" +
                "    loadedInInit = getRunbase().getBeans().stream().anyMatch(b -> b instanceof Other);\n" +
                "    foundInInit = getRunbase().find(Other.class).isPresent();\n" +
                "  }\n" +
                "  public void check() {\n" +
                "  }\n" +
                "}\n");

        JkRunbase runbase = Main.run(dir, "finder:", "check", "--quiet");

        ClassLoader classLoader = runbase.getBeans().stream()
                .filter(bean -> bean.getClass().getName().equals("Finder"))
                .findFirst().orElseThrow().getClass().getClassLoader();
        Class<?> finderClass = classLoader.loadClass("Finder");
        assertEquals(finderClass.getField("loadedInInit").get(null), finderClass.getField("foundInInit").get(null),
                "During init, find() must return the KBean only if it is already loaded.");
        Class<? extends KBean> otherClass = (Class<? extends KBean>) classLoader.loadClass("Other");
        assertTrue(runbase.find(otherClass).isPresent());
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
