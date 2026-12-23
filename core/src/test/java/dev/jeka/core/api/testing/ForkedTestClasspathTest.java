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
import dev.jeka.core.api.file.JkPathSequence;
import dev.jeka.core.api.function.JkUnaryOperator;
import dev.jeka.core.api.java.JkClassLoader;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.internal.utils.PathUtils;
import org.junit.jupiter.api.Test;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class ForkedTestClasspathTest {

    static final String CALLBACK_RAN_PROP = "jeka.test.callbackRan";

    private static final String FIXTURE = "dev/jeka/core/api/testing/ForkedTestClasspathFixture";

    // The classpath of this JVM plays the one running JeKa. The fork must see only the test classpath, yet run the
    // discovery configurer defined in a class out of it, as a lambda of jeka-src.
    @Test
    void forkedTests_seeOnlyTheTestClasspath_andRunTheCallbacksOfTheBuild() throws Exception {
        Path testClasses = Paths.get(getClass().getProtectionDomain().getCodeSource().getLocation().toURI())
                .toAbsolutePath().normalize();
        Path archUnitJar = JkClassLoader.ofCurrent().getClasspath()
                .findEntryContainingClass("com.tngtech.archunit.ArchConfiguration")
                .orElseThrow(() -> new AssertionError("ArchUnit should be on the classpath of the core tests"));
        Path fixtureRoot = PathUtils.createTempDirectory("jeka-fork-classpath-test-");
        try {
            for (String classFile : List.of(FIXTURE + ".class", FIXTURE + "$NonPublic.class")) {
                Path fixture = fixtureRoot.resolve(classFile);
                Files.createDirectories(fixture.getParent());
                Files.copy(testClasses.resolve(classFile), fixture);
            }
            List<Path> testClasspath = JkClassLoader.ofCurrent().getClasspath().toList().stream()
                    .map(path -> path.toAbsolutePath().normalize())
                    .filter(path -> !path.equals(testClasses))
                    .filter(path -> !path.equals(archUnitJar.toAbsolutePath().normalize()))
                    .collect(Collectors.toList());
            JkTestProcessor processor = JkTestProcessor.of(
                            () -> JkPathSequence.of(fixtureRoot).and(testClasspath), () -> fixtureRoot)
                    .setFork(true)
                    .setRepoSetSupplier(() -> JkRepo.ofMavenCentral().toSet());
            processor.engineBehavior.setProgressDisplayer(JkTestProcessor.JkProgressStyle.MUTE);
            JkTestSelection selection = JkTestSelection.of()
                    .addIncludePatterns(".*ForkedTestClasspathFixture")
                    .setDiscoveryConfigurer(markCallbackRan());

            ByteArrayOutputStream log = new ByteArrayOutputStream();
            PrintStream initialOut = JkLog.getOutPrintStream();
            PrintStream initialErr = JkLog.getErrPrintStream();
            final JkTestResult result;
            try (PrintStream stream = new PrintStream(log, true)) {
                JkLog.redirect(stream, stream);
                result = processor.run(selection);
            } finally {
                JkLog.redirect(initialOut, initialErr);
            }

            // Run only if the discovery configurer ran in the fork
            assertEquals(2, result.getTestCount().getSucceeded(), result.getFailures() + "\n" + log);
        } finally {
            PathUtils.deleteIfExistsSafely(fixtureRoot);
        }
    }

    // Defined in this class, which is not on the test classpath of the fork
    private static JkUnaryOperator<LauncherDiscoveryRequestBuilder> markCallbackRan() {
        return builder -> {
            System.setProperty(CALLBACK_RAN_PROP, "true");
            return builder;
        };
    }

}
