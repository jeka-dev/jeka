/*
 * Copyright 2014-2025  the original author or authors.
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
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.system.JkProcHandler;
import dev.jeka.core.api.system.JkProcess;
import dev.jeka.core.api.tooling.nativeimage.JkNativeCompilation;
import dev.jeka.core.internal.utils.NetUtils;
import dev.jeka.core.internal.utils.PathUtils;
import dev.jeka.core.internal.utils.SystemUtils;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Checks that 'native' applies the same reachability metadata as the GraalVM Maven and Gradle plugins (#495), on
 * a scaffolded Spring Boot 4.2.0 app using springdoc 3.2.1:
 * - the repository version is the Native Build Tools version managed by Spring Boot (1.1.18 for 4.2.0), unless set;
 * - the springdoc folder is the one the Maven plugin picks (3.0.3, the latest, as 3.2.1 is untested);
 * - the executable built with the documented springdoc exclusion works.
 */
class NativeMetadataTest {

    private static final String SPRINGDOC = "org.springdoc:springdoc-openapi-starter-webmvc-ui";

    private static final String SPRINGDOC_FOLDER = "org.springdoc/springdoc-openapi-starter-webmvc-ui/3.0.3";

    private static final JekaCmdLineExecutor executor = new JekaCmdLineExecutor();

    private static Path appDir;

    @BeforeAll
    static void beforeAll() {
        JkLog.setDecorator(JkLog.Style.INDENT);
        String relPath = "jeka-output/dev.jeka.springboot-plugin.jar";
        Path pluginJar = Paths.get(relPath);
        if (!Files.exists(pluginJar)) {
            pluginJar = Paths.get("plugins/plugins.springboot").resolve(relPath);
        }
        pluginJar = pluginJar.toAbsolutePath().normalize();
        appDir = PathUtils.createTempDirectory("jeka-native-metadata-test-");
        executor.runWithDistribJekaShell(appDir, String.format(
                "springboot: project: scaffold -Djeka.springboot.plugin.dependency=%s -cp=%s", pluginJar, pluginJar));
        JkPathFile deps = JkPathFile.of(appDir.resolve("jeka.project.deps"));
        String content = deps.readAsString();

        // The scaffold takes the latest Spring Boot of Maven Central: pin the version these tests are written for
        String pinned = content.replaceFirst("spring-boot-dependencies:[^@\\s]+@pom", "spring-boot-dependencies:4.2.0@pom");
        assertTrue(content.contains("spring-boot-dependencies:"), content);
        deps.write(pinned.replace("[compile]\n", "[compile]\n" + SPRINGDOC + ":3.2.1\n"));
    }

    @AfterAll
    static void afterAll() {
        JkPathTree.of(appDir).deleteRoot();
    }

    @Test
    void info_springboot_usesTheRepositoryOfItsNativeBuildTools() {
        String output = jeka(appDir, "native: info");

        assertTrue(output.contains("Reachability metadata repository: 1.1.18"), output);
        assertTrue(output.contains(SPRINGDOC_FOLDER), output);
    }

    @Test
    void info_explicitVersion_wins() {
        assertTrue(jeka(appDir, "native: info metadataRepo.version=1.1.20")
                .contains("Reachability metadata repository: 1.1.20"));
        assertTrue(jeka(appDir, "native: info -D@native.metadataRepo.version=1.1.20")
                .contains("Reachability metadata repository: 1.1.20"));
    }

    @Test
    void info_excludedModule_hasNoFolder() {
        String output = jeka(appDir, "native: info metadataRepo.excludedModules=" + SPRINGDOC);

        assertFalse(output.contains("org.springdoc/"), output);
    }

    @Test
    void info_withoutSpringboot_usesDefaultVersion() {
        Path dir = PathUtils.createTempDirectory("jeka-native-metadata-test-plain-");
        try {
            executor.runWithDistribJekaShell(dir, "project: scaffold");
            String output = jeka(dir, "native: info");

            assertTrue(output.contains("Reachability metadata repository: " + JkNativeCompilation.DEFAULT_REPO_VERSION),
                    output);
        } finally {
            JkPathTree.of(dir).deleteRoot();
        }
    }

    // Slow: downloads GraalVM if needed and builds the executable. The springdoc folder breaks executables built
    // on macOS: it is excluded, as documented (see KNOWN_BUGS.md). The CI runs it on Linux only: run it on macOS by
    // hand (JEKA_RUN_NATIVE_TEST=true) when the native metadata changes.
    @Test
    @EnabledIfEnvironmentVariable(named = "JEKA_RUN_NATIVE_TEST", matches = "true")
    void compile_executableServesSpringdocEndpoints() throws Exception {
        String output = jeka(appDir, "native: compile metadataRepo.excludedModules=" + SPRINGDOC + " --verbose");
        assertTrue(output.contains("Use GraalVM reachability metadata repository 1.1.18."), output);
        assertTrue(output.contains("Reachability metadata of " + SPRINGDOC + " is excluded"), output);

        Path executable = findExecutable(appDir.resolve("jeka-output"));
        int port = NetUtils.findFreePort(18000, 19000);
        JkProcHandler handler = JkProcess.of(executable.toString(), "--server.port=" + port)
                .setLogCommand(true)
                .setRedirectErrorStream(true)
                .setCollectStdout(true)
                .setDestroyAtJvmShutdown(true)
                .execAsync();
        String baseUrl = "http://localhost:" + port;
        try {
            NetUtils.checkUntilOk(baseUrl + "/", 20000, 500);
            assertTrue(NetUtils.isStatusOk(baseUrl + "/v3/api-docs", true));
            assertTrue(NetUtils.isStatusOk(baseUrl + "/swagger-ui/index.html", true));
        } catch (RuntimeException | AssertionError e) {
            System.out.println("======= Output of the executable ================= ");
            System.out.println(handler.getStdoutAsString());
            throw e;
        } finally {
            handler.getProcess().destroy();
        }
    }

    // The command output: stdout and stderr, collected
    private static String jeka(Path dir, String cmdLine) {
        return executor.prepareJeka(false, dir, cmdLine)
                .setLogWithJekaDecorator(false)
                .setRedirectErrorStream(true)
                .setCollectStdout(true)
                .exec()
                .getStdoutAsString();
    }

    private static Path findExecutable(Path dir) throws Exception {
        try (Stream<Path> files = Files.list(dir)) {
            List<Path> candidates = files
                    .filter(Files::isRegularFile)
                    .filter(file -> SystemUtils.IS_WINDOWS ? file.toString().endsWith(".exe")
                            : !file.getFileName().toString().contains(".") && Files.isExecutable(file))
                    .toList();
            assertEquals(1, candidates.size(), candidates.toString());
            return candidates.get(0);
        }
    }

}
