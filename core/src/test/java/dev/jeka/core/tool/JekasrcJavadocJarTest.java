package dev.jeka.core.tool;

import dev.jeka.core.api.depmanagement.JkDependencySet;
import dev.jeka.core.api.depmanagement.JkRepoSet;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.tool.builtins.jekasrc.JekasrcKBean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarFile;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The Javadoc jar of a base project whose jeka-src uses the JeKa API, as external plugins do.
 */
class JekasrcJavadocJarTest {

    @TempDir
    Path baseDir;

    private BehaviorSettings initialSettings;

    private ClassLoader initialClassloader;

    // Holds the jars of the base open: closed after the test, so that the temp dir can be deleted on Windows
    private AppendableClassloader runClassloader;

    @BeforeEach
    void setUp() {
        initialSettings = BehaviorSettings.INSTANCE;
        initialClassloader = Thread.currentThread().getContextClassLoader();
        BehaviorSettings.INSTANCE = BehaviorSettings.ofDefault();
    }

    @AfterEach
    void tearDown() throws IOException {
        BehaviorSettings.INSTANCE = initialSettings;
        Thread.currentThread().setContextClassLoader(initialClassloader);
        if (runClassloader != null) {
            runClassloader.close();
        }
    }

    @Test
    void createJavadocJar_jekaApiAndPrivateDep_ok() throws IOException {
        Path dir = baseDir.toRealPath();
        write(dir.resolve("jeka.properties"), "@jekasrc=on\n@jekasrc.moduleId=org.example:my-plugin\n");

        // A private dependency: the exported classpath no longer holds the JeKa jar
        Path privateLibContent = Files.createDirectories(dir.resolve("private-lib-content"));
        write(privateLibContent.resolve("readme.txt"), "private lib");
        JkPathTree.of(privateLibContent).zipTo(dir.resolve("libs/private-lib.jar"));
        write(dir.resolve("jeka-src/_dev/Custom.java"), """
                package _dev;
                import dev.jeka.core.tool.*;
                @JkDep("libs/private-lib.jar")
                class Custom extends KBean {
                }
                """);
        write(dir.resolve("jeka-src/org/example/myplugin/MyKBean.java"), """
                package org.example.myplugin;
                import dev.jeka.core.api.system.JkLog;
                import dev.jeka.core.tool.JkDoc;
                import dev.jeka.core.tool.KBean;

                /** A plugin KBean. */
                public class MyKBean extends KBean {

                    /** Says hello. */
                    @JkDoc("Says hello")
                    public void hello() {
                        JkLog.info("Hello");
                    }
                }
                """);

        Engine engine = Engine.of(true, dir, JkRepoSet.ofLocal(), JkDependencySet.of());
        engine.resolveKBeans();
        Engines.registerMaster(engine);
        runClassloader = new AppendableClassloader(engine.getClasspathSetupResult().runClasspath);
        Thread.currentThread().setContextClassLoader(runClassloader);
        JkRunbase runbase = engine.getOrCreateRunbase(new KBeanAction.Container(), true);
        JekasrcKBean base = runbase.load(JekasrcKBean.class);

        Path javadocJar = dir.resolve("jeka-output/my-plugin-javadoc.jar");
        base.createJavadocJar(javadocJar);

        try (JarFile jarFile = new JarFile(javadocJar.toFile())) {
            assertNotNull(jarFile.getEntry("org/example/myplugin/MyKBean.html"),
                    "Javadoc of MyKBean is missing in " + javadocJar);
        }

        // The JeKa jar stays out of the libraries that are published or put in the fat jar
        Path jekaJar = JkLocator.getJekaJarPath().toAbsolutePath().normalize();
        assertTrue(base.getAppLibs().stream().noneMatch(path -> path.toAbsolutePath().normalize().equals(jekaJar)),
                "JeKa jar should not be an application library: " + base.getAppLibs());
    }

    private static void write(Path file, String content) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }
}
