package dev.jeka.core.tool;

import dev.jeka.core.api.depmanagement.JkDependencySet;
import dev.jeka.core.api.depmanagement.JkRepo;
import dev.jeka.core.api.system.JkProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Tests the options making JeKa print a help and exit, without exiting the JVM.
 */
class MainExitCodeTest {

    @TempDir
    Path tempDir;

    private BehaviorSettings initialSettings;

    private ClassLoader initialClassloader;

    private Engine engine;

    @BeforeEach
    void setUp() throws Exception {
        initialSettings = BehaviorSettings.INSTANCE;
        initialClassloader = Thread.currentThread().getContextClassLoader();
        BehaviorSettings.INSTANCE = BehaviorSettings.ofDefault();
        engine = Engine.of(true, tempDir.toRealPath(), JkRepo.ofMavenCentral().toSet(), JkDependencySet.of());
        engine.resolveKBeans();
        Engines.registerMaster(engine);
        Thread.currentThread().setContextClassLoader(
                new AppendableClassloader(engine.getClasspathSetupResult().runClasspath));
        engine.getOrCreateRunbase(new KBeanAction.Container(), true);
    }

    @AfterEach
    void tearDown() {
        Engines.releaseRun();
        BehaviorSettings.INSTANCE = initialSettings;
        Thread.currentThread().setContextClassLoader(initialClassloader);
    }

    @Test
    void helpOrVersionExitCode() {
        assertEquals(0, Main.helpOrVersionExitCode(new CmdLineArgs("--help")));
        assertEquals(0, Main.helpOrVersionExitCode(new CmdLineArgs("--version")));
        assertNull(Main.helpOrVersionExitCode(new CmdLineArgs("jekasrc:", "info")));
    }

    @Test
    void globalDocExitCode() {
        JkProperties props = JkProperties.ofMap("test", java.util.Map.of());
        KBeanResolution resolution = engine.getKbeanResolution();
        assertEquals(0, Main.globalDocExitCode(new CmdLineArgs("--doc"), engine, resolution, props));
        assertEquals(0, Main.globalDocExitCode(new CmdLineArgs("--doc-plugins"), engine, resolution, props));
        assertNull(Main.globalDocExitCode(new CmdLineArgs("jekasrc:", "info"), engine, resolution, props));
    }

    @Test
    void kbeanDocExitCode() {
        assertEquals(0, Main.kbeanDocExitCode(new CmdLineArgs("project:", "--doc"), engine, "project"));
        assertEquals(1, Main.kbeanDocExitCode(new CmdLineArgs("nothere:", "--doc"), engine, "nothere"));
        assertEquals(0, Main.kbeanDocExitCode(new CmdLineArgs("project:", "--doc-md"), engine, null));
        assertEquals(1, Main.kbeanDocExitCode(new CmdLineArgs("nothere:", "--doc-md"), engine, null));
        assertNull(Main.kbeanDocExitCode(new CmdLineArgs("jekasrc:", "info"), engine, null));
    }

}
