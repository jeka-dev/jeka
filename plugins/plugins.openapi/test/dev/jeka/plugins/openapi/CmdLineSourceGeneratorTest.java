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

package dev.jeka.plugins.openapi;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

class CmdLineSourceGeneratorTest {

    @TempDir
    Path dir;

    // The last '--additional-properties' wins in the CLI: the default must come before the user's ones.
    @Test
    void hideTimestampByDefault_generate_setBeforeUserArgs() {
        List<String> args = List.of("generate", "-g", "java", "--additional-properties", "hideGenerationTimestamp=false");

        Assertions.assertEquals(
                List.of("generate", "--additional-properties", "hideGenerationTimestamp=true",
                        "-g", "java", "--additional-properties", "hideGenerationTimestamp=false"),
                CmdLineSourceGenerator.hideTimestampByDefault(args));
    }

    @Test
    void hideTimestampByDefault_otherCommand_unchanged() {
        List<String> args = List.of("batch", "config.yaml");

        Assertions.assertEquals(args, CmdLineSourceGenerator.hideTimestampByDefault(args));
    }

    // The command line wins over the configuration file in the CLI.
    @Test
    void hideTimestampByDefault_setInConfigFile_unchanged() throws Exception {
        String config = Files.writeString(dir.resolve("config.yaml"), "hideGenerationTimestamp: false").toString();

        for (List<String> args : List.of(
                List.of("generate", "-c", config),
                List.of("generate", "--config", config),
                List.of("generate", "--config=" + config))) {
            Assertions.assertEquals(args, CmdLineSourceGenerator.hideTimestampByDefault(args));
        }
    }

    @Test
    void hideTimestampByDefault_notInConfigFile_set() throws Exception {
        String config = Files.writeString(dir.resolve("config.yaml"), "library: native").toString();

        Assertions.assertEquals(
                List.of("generate", "--additional-properties", "hideGenerationTimestamp=true", "-c", config),
                CmdLineSourceGenerator.hideTimestampByDefault(List.of("generate", "-c", config)));
    }

}
