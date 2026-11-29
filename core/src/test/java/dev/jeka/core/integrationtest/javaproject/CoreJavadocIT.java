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

package dev.jeka.core.integrationtest.javaproject;

import dev.jeka.core.api.file.JkPathTree;
import org.junit.jupiter.api.Test;

import javax.tools.DocumentationTool;
import javax.tools.ToolProvider;
import java.io.File;
import java.io.IOException;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Generates the Javadoc of the core sources as their publication does (<code>-Xdoclint:none</code>), and checks that
 * the javadoc tool reports no error. An error made the published <code>-javadoc.jar</code> incomplete, silently.
 */
class CoreJavadocIT {

    private static final Path SOURCE_DIR = Paths.get("src/main/java");

    private static final Path COMPILE_ONLY_LIBS = Paths.get("libs/compile-only");

    @Test
    void coreJavadoc_hasNoError() throws IOException {
        assumeTrue(Files.isDirectory(SOURCE_DIR.resolve("dev/jeka/core")), "Must run from the core directory");
        DocumentationTool tool = ToolProvider.getSystemDocumentationTool();
        String classpath;
        try (Stream<Path> jars = Files.list(COMPILE_ONLY_LIBS)) {
            classpath = jars.filter(jar -> jar.toString().endsWith(".jar")).map(Path::toString)
                    .collect(Collectors.joining(File.pathSeparator));
        }
        Path outputDir = Files.createTempDirectory("jeka-core-javadoc");
        try {
            StringWriter output = new StringWriter();
            List<String> options = List.of("-Xdoclint:none", "-quiet",
                    "-sourcepath", SOURCE_DIR.toString(),
                    "-classpath", classpath,
                    "-d", outputDir.toString(),
                    "-subpackages", "dev.jeka");
            Boolean success = tool.getTask(output, null, null, null, options, null).call();

            assertEquals(Boolean.TRUE, success, "javadoc reported errors:\n" + output);
        } finally {
            JkPathTree.of(outputDir).deleteRoot();
        }
    }

}
