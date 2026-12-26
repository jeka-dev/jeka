/*
 * Copyright 2014-2026  the original author or authors.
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

import dev.jeka.core.api.system.JkProcResult;
import dev.jeka.core.api.system.JkProcess;
import dev.jeka.core.internal.utils.StringUtils;
import dev.jeka.core.internal.utils.SystemUtils;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.jar.JarOutputStream;
import java.util.zip.ZipEntry;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/**
 * Runs the 'gradle' KBean with the jeka command line of the repo, on a Gradle project whose
 * 'gradlew' is a fake: it records its arguments and writes a jar in 'build/libs' of the root and 'app' modules.
 */
class GradleKBeanE2eTest {

    private static final String FAKE_GRADLEW = """
            #!/bin/sh
            printf '%s|' "$@" > gradle-args.txt
            echo "$JAVA_HOME" > gradle-java-home.txt
            if [ -f no-output ]; then exit 0; fi
            mkdir -p build/libs app/build/libs
            echo root > build/libs/root-1.0.jar
            if [ -f built.jar ]; then cp built.jar build/libs/root-1.0.jar; fi
            echo app > app/build/libs/app-1.0.jar
            """;

    private static Path jekaCmd;

    private static Path pluginClasses;

    @TempDir
    Path baseDir;

    @BeforeAll
    static void beforeAll() {
        jekaCmd = findFirstExisting("core/jeka-output/distrib/bin/jeka");
        pluginClasses = findFirstExisting("plugins/plugins.gradle/jeka-output/classes");
    }

    @BeforeEach
    void setUp() throws IOException {
        assumeFalse(SystemUtils.IS_WINDOWS, "The fake gradlew is a shell script");
        Files.writeString(baseDir.resolve("build.gradle"), "");
        Files.createDirectories(baseDir.resolve("app"));
        Files.writeString(baseDir.resolve("app/build.gradle"), "");
        Path gradlew = baseDir.resolve("gradlew");
        Files.writeString(gradlew, FAKE_GRADLEW);
        assertTrue(gradlew.toFile().setExecutable(true));
    }

    @Test
    void wrapPackage_rootModule_buildsWithoutTestsAndCopiesRootJar() throws IOException {
        runJeka("gradle: wrapPackage args=--offline");

        assertEquals("--no-daemon|clean|build|-x|test|--offline|", Files.readString(baseDir.resolve("gradle-args.txt")));
        assertFalse(Files.readString(baseDir.resolve("gradle-java-home.txt")).isBlank(),
                "JAVA_HOME should be passed to Gradle");
        assertTrue(Files.exists(baseDir.resolve("jeka-output/root-1.0.jar")));
        assertFalse(Files.exists(baseDir.resolve("jeka-output/app-1.0.jar")));
    }

    @Test
    void wrapPackage_appModule_copiesAppModuleJar() throws IOException {
        runJeka("gradle: wrapPackage appModule=app");

        assertEquals("--no-daemon|clean|build|-x|test|", Files.readString(baseDir.resolve("gradle-args.txt")));
        assertTrue(Files.exists(baseDir.resolve("jeka-output/app-1.0.jar")));
        assertFalse(Files.exists(baseDir.resolve("jeka-output/root-1.0.jar")));
    }

    @Test
    void wrapPackage_previousOutput_removed() throws IOException {
        Path staleJar = baseDir.resolve("jeka-output/app-0.9.jar");
        Files.createDirectories(staleJar.getParent());
        Files.writeString(staleJar, "old");

        runJeka("gradle: wrapPackage appModule=app");

        assertFalse(Files.exists(staleJar), "jar of a previous build left in jeka-output");
        assertTrue(Files.exists(baseDir.resolve("jeka-output/app-1.0.jar")));
    }

    @Test
    void wrapPackage_noProducedFile_keepsPreviousOutput() throws IOException {
        Path previousJar = baseDir.resolve("jeka-output/app-0.9.jar");
        Files.createDirectories(previousJar.getParent());
        Files.writeString(previousJar, "old");
        Files.writeString(baseDir.resolve("no-output"), "");

        jeka("gradle: wrapPackage appModule=app");

        assertTrue(Files.exists(previousJar), "jeka-output emptied although the build produced nothing");
    }

    @Test
    void wrapPackage_noProducedFile_fails() throws IOException {
        Files.writeString(baseDir.resolve("no-output"), "");

        JkProcResult result = jeka("gradle: wrapPackage appModule=app");

        assertNotEquals(0, result.getExitCode());
        String output = result.getStdoutAsString() + result.getStderrAsString();
        assertTrue(output.contains("No output files found in"), output);
    }

    // The jar has no main class: the error tells which jar 'native: compile' takes, without running native-image
    @Test
    void wrapPackage_thenNativeCompile_takesTheJarOfGradle() throws IOException {
        try (JarOutputStream jar = new JarOutputStream(Files.newOutputStream(baseDir.resolve("built.jar")))) {
            jar.putNextEntry(new ZipEntry("app.txt"));
            jar.closeEntry();
        }

        JkProcResult result = jeka("gradle: wrapPackage native: compile");

        assertNotEquals(0, result.getExitCode());
        String output = result.getStdoutAsString() + result.getStderrAsString();
        assertTrue(output.contains("root-1.0.jar has no Main-Class"), output);
    }

    @Test
    void wrap_args_runsGradleWithArgsOnly() throws IOException {
        runJeka("gradle: wrap args=\"tasks --all\"");

        assertEquals("--no-daemon|tasks|--all|", Files.readString(baseDir.resolve("gradle-args.txt")));
        assertFalse(Files.exists(baseDir.resolve("jeka-output")));
    }

    private void runJeka(String cmdLine) {
        JkProcResult result = jeka(cmdLine);
        assertEquals(0, result.getExitCode(),
                () -> "jeka " + cmdLine + " failed:\n" + result.getStdoutAsString() + result.getStderrAsString());
    }

    private JkProcResult jeka(String cmdLine) {
        return JkProcess.of(jekaCmd.toString())
                .setWorkingDir(baseDir)
                .addParams("-cp=" + pluginClasses)
                .addParams(StringUtils.parseCommandline(cmdLine))
                .addParams("--stacktrace")
                .addEnv("jeka.distrib.location", jekaCmd.getParent().toString())
                .setDestroyAtJvmShutdown(true)
                .setLogCommand(false)
                .setCollectStdout(true)
                .setCollectStderr(true)
                .setFailOnError(false)
                .exec();
    }

    // Tests run from the plugin dir or from the repo root
    private static Path findFirstExisting(String pathFromRepoRoot) {
        Path fromPluginDir = Paths.get("../..").resolve(pathFromRepoRoot).toAbsolutePath().normalize();
        if (Files.exists(fromPluginDir)) {
            return fromPluginDir;
        }
        Path fromRoot = Paths.get(pathFromRepoRoot).toAbsolutePath().normalize();
        assertTrue(Files.exists(fromRoot), "Cannot find " + fromPluginDir + " nor " + fromRoot);
        return fromRoot;
    }

}
