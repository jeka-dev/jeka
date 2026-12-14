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
 * Anonymous subclasses of a test class inherit its test methods, but cannot run: they are left out of the discovery,
 * so that JUnit Jupiter does not report them. The discovery issues are made critical here: reported, they would fail
 * the run. The fixture is compiled at runtime against the JUnit version that reports such issues (5.13+), and runs
 * in a forked JVM: run in this process, it would use the older JUnit of the core tests, which reports nothing.
 */
class AnonymousTestClassTest {

    private static final String FIXTURE = String.join("\n",
            "package fixture;",
            "import org.junit.jupiter.api.Test;",
            "public class WithAnonymousSubclassTest {",
            "    @Test public void one() {",
            "        Object anonymous = new WithAnonymousSubclassTest() {};",
            "        Object nestedInAnonymous = new Object() {",
            "            class Inner extends WithAnonymousSubclassTest {}",
            "        };",
            "    }",
            "}");

    private static Path workDir;

    private static Path classDir;

    private static List<Path> libs;

    @BeforeAll
    static void compileFixture() throws Exception {
        workDir = JkUtilsPath.createTempDirectory("jeka-test-anonymous-");
        libs = JkDependencyResolver.of(JkRepo.ofMavenCentral())
                .resolveFiles("org.junit.jupiter:junit-jupiter:5.14.4");
        Path source = workDir.resolve("src/fixture/WithAnonymousSubclassTest.java");
        Files.createDirectories(source.getParent());
        Files.write(source, FIXTURE.getBytes());
        classDir = Files.createDirectories(workDir.resolve("classes"));
        String classpath = libs.stream().map(Path::toString).collect(Collectors.joining(File.pathSeparator));
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        int status = compiler.run(null, null, null, "-cp", classpath, "-d", classDir.toString(),
                source.toString());
        assertEquals(0, status, "Fixture compilation failed");
        assertTrue(Files.exists(classDir.resolve("fixture/WithAnonymousSubclassTest$1.class")));
        assertTrue(Files.exists(classDir.resolve("fixture/WithAnonymousSubclassTest$2$Inner.class")));
    }

    @AfterAll
    static void cleanup() {
        JkUtilsPath.deleteIfExistsSafely(workDir);
    }

    @Test
    void anonymousClassesNotDiscovered() {
        JkTestProcessor processor = JkTestProcessor.of(JkPathSequence.of(classDir).and(libs), List.of(classDir))
                .setForkingProcess(true)
                .setRepoSetSupplier(() -> JkRepo.ofMavenCentral().toSet());
        processor.engineBehavior.setProgressDisplayer(JkTestProcessor.JkProgressStyle.MUTE);
        JkTestSelection selection = JkTestSelection.of().setDiscoveryConfigurer(builder -> builder
                .configurationParameter("junit.platform.discovery.issue.severity.critical", "WARNING"));
        JkTestResult result = processor.run(selection);
        assertTrue(result.getFailures().isEmpty(), result.getFailures().toString());
        assertEquals(1, result.getTestCount().getFound());
        assertEquals(1, result.getTestCount().getSucceeded());
    }

}
