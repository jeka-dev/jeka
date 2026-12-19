package dev.jeka.core.tool;

import dev.jeka.core.api.depmanagement.JkDependencySet;
import dev.jeka.core.api.depmanagement.JkRepoSet;
import dev.jeka.core.tool.builtins.jekasrc.JekasrcKBean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

/**
 * 'jekasrc: test' in a base without a jeka-src folder has no test to run.
 */
class JekasrcTestWithoutJekaSrcTest {

    @TempDir
    Path baseDir;

    private BehaviorSettings initialSettings;

    private ClassLoader initialClassloader;

    @BeforeEach
    void setUp() {
        initialSettings = BehaviorSettings.INSTANCE;
        initialClassloader = Thread.currentThread().getContextClassLoader();
        BehaviorSettings.INSTANCE = BehaviorSettings.ofDefault();
    }

    @AfterEach
    void tearDown() {
        BehaviorSettings.INSTANCE = initialSettings;
        Thread.currentThread().setContextClassLoader(initialClassloader);
    }

    @Test
    void test_noJekaSrc_noFailure() throws IOException {
        Path dir = baseDir.toRealPath();
        Files.writeString(dir.resolve("jeka.properties"), "@jekasrc=on\n");

        Engine engine = Engine.of(true, dir, JkRepoSet.ofLocal(), JkDependencySet.of());
        engine.resolveKBeans();
        Engines.registerMaster(engine);
        JkRunbase runbase = engine.getOrCreateRunbase(new KBeanAction.Container(), true);
        JekasrcKBean base = runbase.load(JekasrcKBean.class);

        assertDoesNotThrow(base::test);
    }

}
