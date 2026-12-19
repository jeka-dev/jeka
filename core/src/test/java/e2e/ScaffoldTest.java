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

package e2e;

import dev.jeka.core.api.file.JkPathFile;
import dev.jeka.core.internal.java.JarPacker;
import dev.jeka.core.api.java.JkManifest;
import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.internal.utils.PathUtils;
import dev.jeka.core.tool.JkJekaVersionRanges;
import dev.jeka.core.tool.builtins.tooling.ide.IntellijKBean;
import org.junit.jupiter.api.*;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * End-to-end tests about scaffolding.
 * Supposed to be run in dev.jeka.core working dir.
 */
class ScaffoldTest {

    private Path runDir;

    private final JekaCmdLineExecutor executor = new JekaCmdLineExecutor();

    @BeforeAll
    public static void beforeAll() {
        JkLog.setDecorator(JkLog.Style.INDENT);
    }

    @BeforeEach
    public void beforeEach() {
        runDir = newTempDir();
    }

    @AfterEach
    public void afterEach() {
        PathUtils.deleteIfExistsSafely(runDir);
    }

    @Test
    void helpAndVersion_ok() {
        jeka("--version");
        jeka("--help");
    }

    @Test
    void scaffoldBase_script_ok() {
        jeka("jekasrc: scaffold scaffold.jekaVersion=NO");
        jeka("hello jekasrc: info -v -Djeka.java.version=25");
    }

    @Test
    void scaffoldBase_app_ok() {
        jeka("jekasrc: scaffold scaffold.kind=APP scaffold.jekaVersion=NO -vi");
        jeka("jekasrc: test runMain");
    }

    @Test
    void scaffoldProject_ok() {
        jeka("project: scaffold scaffold.kind=REGULAR scaffold.jekaVersion=NO");
        jeka(": --help");
        jeka("runJar");
    }

    @Test
    void scaffoldProject_layoutSimple_ok() {
        jeka("project: scaffold.kind=REGULAR scaffold.jekaVersion=NO layout.style=SIMPLE scaffold");
        jeka("test pack --verbose");
        Assertions.assertTrue(Files.exists(runDir.resolve(JkProject.PROJECT_DEPENDENCIES_FILE)),
                JkProject.PROJECT_DEPENDENCIES_FILE + " has not been generated");
    }

    @Test
    void scaffoldProject_plugin_ok() {
        jeka("project: scaffold scaffold.kind=PLUGIN scaffold.jekaVersion=NO");
        jeka("test pack");
        Path jar = runDir.resolve("jeka-output/your.org.plugin-name.jar");
        assertCompatibilityRangeInManifest(jar);
        assertKBeanDeclaredAndFound(jar, "your.basepackage.XxxxxKBean", "xxxxx");
    }

    @Test
    void scaffoldBase_plugin_ok() {
        jeka("jekasrc: scaffold scaffold.kind=PLUGIN scaffold.jekaVersion=NO");
        jeka("jekasrc: test pack");
        Path jar = runDir.resolve("jeka-output").resolve(runDir.getFileName() + ".jar");
        assertCompatibilityRangeInManifest(jar);
        assertKBeanDeclaredAndFound(jar, "org.example.MyPlugin", "myPlugin");
    }

    @Test
    void scaffoldProject_existingFilesKept_updateLocalScriptsReplacesScripts() {
        List<String> fileNames = List.of("README.md", "AGENTS.md", "jeka.properties", "jeka.project.deps", "jeka", "jeka.ps1");
        fileNames.forEach(name -> JkPathFile.of(runDir.resolve(name)).write("# my " + name));
        jeka("project: scaffold scaffold.kind=EMPTY scaffold.jekaVersion=NO");
        fileNames.forEach(name ->
                Assertions.assertEquals("# my " + name, JkPathFile.of(runDir.resolve(name)).readAsString()));

        jeka("setup: updateLocalScripts");
        Assertions.assertTrue(JkPathFile.of(runDir.resolve("jeka")).readAsString().startsWith("#!/bin/bash"));
        Assertions.assertNotEquals("# my jeka.ps1", JkPathFile.of(runDir.resolve("jeka.ps1")).readAsString());
        Assertions.assertEquals("# my README.md", JkPathFile.of(runDir.resolve("README.md")).readAsString());
    }

    @Test
    void scaffoldProject_eclipseAndIntellijSyncWork() {
        jeka("project: scaffold scaffold.jekaVersion=NO");
        jeka("eclipse: sync");
        jeka("intellij: sync  -D" + IntellijKBean.IML_SKIP_MODULE_XML_PROP + "=true");
        Assertions.assertTrue(Files.exists(runDir.resolve("src/main/java")),
                "No source tree has been created when scaffolding Java.");
    }

    private static void assertCompatibilityRangeInManifest(Path jar) {
        Assertions.assertTrue(Files.exists(jar), "No jar found at " + jar);
        JkManifest manifest = JkManifest.ofJar(jar);
        Assertions.assertNotNull(manifest.getMainAttribute(
                JkJekaVersionRanges.MANIFEST_LOWEST_JEKA_COMPATIBLE_VERSION_ENTRY),
                "Manifest lacks the lowest compatible JeKa version.");
        Assertions.assertNotNull(manifest.getMainAttribute(
                JkJekaVersionRanges.MANIFEST_BREAKING_CHANGE_URL_ENTRY),
                "Manifest lacks the breaking change URL.");
    }

    // The jar declares its KBean in META-INF/jeka-kbeans, so that JeKa finds it when the jar is on its classpath
    private void assertKBeanDeclaredAndFound(Path jar, String kbeanClassName, String kbeanName) {
        try (JarFile jarFile = new JarFile(jar.toFile())) {
            JarEntry entry = jarFile.getJarEntry(JarPacker.KBEAN_DECLARATION_ENTRY);
            Assertions.assertNotNull(entry, "No KBean declaration in " + jar);
            String declaration = new String(jarFile.getInputStream(entry).readAllBytes(), StandardCharsets.UTF_8);
            Assertions.assertTrue(declaration.lines().anyMatch(kbeanClassName::equals), declaration);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        Path userDir = newTempDir();
        executor.runWithDistribJekaShell(userDir, "-cp=" + jar.toAbsolutePath() + " " + kbeanName + ": --doc");
        PathUtils.deleteIfExistsSafely(userDir);
    }

    private void jeka(String cmdLine) {
        executor.runWithDistribJekaShell(runDir, cmdLine);
    }

    private static Path newTempDir() {
        return PathUtils.createTempDirectory("jeka-scaffold-test-");
    }

}
