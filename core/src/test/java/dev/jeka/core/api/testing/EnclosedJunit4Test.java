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

package dev.jeka.core.api.testing;

import dev.jeka.core.api.depmanagement.JkRepo;
import dev.jeka.core.api.depmanagement.resolution.JkDependencyResolver;
import dev.jeka.core.api.file.JkPathSequence;
import dev.jeka.core.api.utils.JkUtilsPath;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The nested classes of a JUnit 4 class run with {@code @RunWith(Enclosed.class)} run once, within their enclosing
 * class, not a second time on their own. The JUnit 4 fixture is compiled at runtime: JUnit 4 is not on the class path
 * of core tests.
 */
class EnclosedJunit4Test {

    private static final String FIXTURE = String.join("\n",
            "package fixture;",
            "import org.junit.Test;",
            "import org.junit.experimental.runners.Enclosed;",
            "import org.junit.runner.RunWith;",
            "@RunWith(Enclosed.class)",
            "public class EnclosedFixtureTest {",
            "    public static class FirstTest {",
            "        @Test public void one() {}",
            "        @Test public void two() {}",
            "    }",
            "    public static class SecondTest {",
            "        @Test public void three() {}",
            "    }",
            "}");

    private static Path workDir;

    private static Path classDir;

    private static List<Path> libs;

    @BeforeAll
    static void compileFixture() throws Exception {
        workDir = JkUtilsPath.createTempDirectory("jeka-test-enclosed-");
        libs = JkDependencyResolver.of(JkRepo.ofMavenCentral())
                .resolveFiles("org.junit.vintage:junit-vintage-engine:5.9.3");
        Path source = workDir.resolve("src/fixture/EnclosedFixtureTest.java");
        Files.createDirectories(source.getParent());
        Files.write(source, FIXTURE.getBytes());
        classDir = Files.createDirectories(workDir.resolve("classes"));
        String classpath = libs.stream().map(Path::toString).collect(Collectors.joining(File.pathSeparator));
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        int status = compiler.run(null, null, null, "-cp", classpath, "-d", classDir.toString(),
                source.toString());
        assertEquals(0, status, "Fixture compilation failed");
    }

    @AfterAll
    static void cleanup() {
        JkUtilsPath.deleteIfExistsSafely(workDir);
    }

    @Test
    void nestedClassesRunOnce_inProcess() {
        assertEquals(3, run(false, ".*EnclosedFixtureTest.*").getTestCount().getSucceeded());
    }

    @Test
    void nestedClassesRunOnce_forked() {
        assertEquals(3, run(true, ".*EnclosedFixtureTest.*").getTestCount().getSucceeded());
    }

    @Test
    void nestedClassSelectedAlone_stillRuns() {
        assertEquals(2, run(false, ".*EnclosedFixtureTest\\$FirstTest").getTestCount().getSucceeded());
    }

    private static JkTestResult run(boolean fork, String includePattern) {
        JkTestProcessor processor = JkTestProcessor.of(JkPathSequence.of(classDir).and(libs), List.of(classDir))
                .setForkingProcess(fork)
                .setRepoSetSupplier(() -> JkRepo.ofMavenCentral().toSet());
        processor.engineBehavior.setProgressDisplayer(JkTestProcessor.JkProgressStyle.MUTE);
        JkTestResult result = processor.run(JkTestSelection.of().addIncludePatterns(includePattern));
        assertTrue(result.getFailures().isEmpty(), result.getFailures().toString());
        assertEquals(result.getTestCount().getFound(), result.getTestCount().getSucceeded());
        return result;
    }

}
