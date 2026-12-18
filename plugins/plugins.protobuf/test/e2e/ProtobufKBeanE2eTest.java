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
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Runs the 'protobuf' KBean with the jeka command line of the repo, on a small project: protoc and
 * protobuf-java, of the default version, are downloaded from Maven Central.
 */
@EnabledIfEnvironmentVariable(named = "JEKA_RUN_SLOW_TEST", matches = "true")
class ProtobufKBeanE2eTest {

    private static final String PROPERTIES = """
            @project=on
            @project.layout.style=SIMPLE
            @protobuf=on
            @protobuf.protoPath=proto
            """;

    private static final String PROTO = """
            syntax = "proto3";
            option java_package = "sample";
            import "google/protobuf/timestamp.proto";
            message SearchRequest {
              string query = 1;
              int32 page_number = 2;
              google.protobuf.Timestamp time = 3;
            }
            """;

    private static final String JAVA = """
            package sample;
            public class Main {
                public static void main(String[] args) {
                    System.out.println(SearchRequestOuterClass.SearchRequest.newBuilder().setQuery("foo").build());
                }
            }
            """;

    private static Path jekaCmd;

    private static Path pluginClasses;

    @TempDir
    Path baseDir;

    @BeforeAll
    static void beforeAll() {
        // Windows can't run the 'jeka' shell script: jeka.bat runs jeka.ps1, as for Windows users
        jekaCmd = findFirstExisting("core/jeka-output/distrib/bin/" + (SystemUtils.IS_WINDOWS ? "jeka.bat" : "jeka"));
        pluginClasses = findFirstExisting("plugins/plugins.protobuf/jeka-output/classes");
    }

    @BeforeEach
    void setUp() throws IOException {
        Files.writeString(baseDir.resolve("jeka.properties"), PROPERTIES);
        Files.createDirectories(baseDir.resolve("proto"));
        Files.writeString(baseDir.resolve("proto/searchRequest.proto"), PROTO);
        Files.createDirectories(baseDir.resolve("src/sample"));
        Files.writeString(baseDir.resolve("src/sample/Main.java"), JAVA);
    }

    @Test
    void compile_defaultVersions_generatesAndCompiles() {
        JkProcResult result = jeka("project: compile -D@protobuf.extraProtocOptions=--include_std_types");

        assertEquals(0, result.getExitCode(), () -> output(result));
        assertTrue(Files.exists(baseDir.resolve(
                "jeka-output/generated-sources/java/protobuf/sample/SearchRequestOuterClass.java")), output(result));
        assertTrue(Files.exists(baseDir.resolve("jeka-output/classes/sample/Main.class")), output(result));
        assertTrue(Files.exists(baseDir.resolve("jeka-output/classes/sample/SearchRequestOuterClass.class")),
                output(result));
    }

    @Test
    void compile_invalidProto_failsWithProtocError() throws IOException {
        Files.writeString(baseDir.resolve("proto/searchRequest.proto"), "syntax = \"proto3\";\nmessage {\n");

        JkProcResult result = jeka("project: compile");

        assertNotEquals(0, result.getExitCode(), () -> output(result));
        assertTrue(output(result).contains("exited with code 1"), output(result));
        assertTrue(output(result).contains("searchRequest.proto:2"), output(result));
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

    private static String output(JkProcResult result) {
        return result.getStdoutAsString() + result.getStderrAsString();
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
