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

package dev.jeka.plugins.gradle;

import dev.jeka.core.internal.utils.SystemUtils;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class JkGradleProjectTest {

    @TempDir
    Path baseDir;

    @Test
    void of_noBuildFile_fails() {
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> JkGradleProject.of(baseDir));
        assertTrue(e.getMessage().contains("No build.gradle or build.gradle.kts"), e.getMessage());
    }

    @Test
    void of_kotlinBuildFile_givesGradleOutputDirs() throws IOException {
        Files.writeString(baseDir.resolve("build.gradle.kts"), "");
        JkGradleProject project = JkGradleProject.of(baseDir);
        assertEquals(baseDir.resolve("build"), project.getBuildDir());
        assertEquals(baseDir.resolve("build/libs"), project.getBuildLibsDir());
        assertEquals(baseDir.resolve("build/native/nativeCompile"), project.getNativeCompileDir());
    }

    @Test
    void gradle_wrapperPresent_usesWrapperWithTaskParams() throws IOException {
        Files.writeString(baseDir.resolve("build.gradle"), "");
        Files.writeString(baseDir.resolve(SystemUtils.IS_WINDOWS ? "gradlew.bat" : "gradlew"), "");
        JkGradleProject project = JkGradleProject.of(baseDir);
        String wrapper = SystemUtils.IS_WINDOWS
                ? baseDir.resolve("gradlew.bat").toAbsolutePath().normalize().toString() : "./gradlew";

        assertEquals(List.of(wrapper, "build"), project.build().getParams());
        assertEquals(List.of(wrapper, "clean", "build"), project.cleanBuild().getParams());
        assertEquals(List.of(wrapper, "publishToMavenLocal"), project.publishToMavenLocal().getParams());
        assertEquals(baseDir, project.gradle().getWorkingDir());
    }

    @Test
    void exec_wrapperPresent_runsWrapperInProjectDir() throws IOException {
        Assumptions.assumeFalse(SystemUtils.IS_WINDOWS);
        Files.writeString(baseDir.resolve("build.gradle"), "");
        Path gradlew = baseDir.resolve("gradlew");
        Files.writeString(gradlew, "#!/bin/sh\nprintf '%s|' \"$@\" > gradle-args.txt\n");
        assertTrue(gradlew.toFile().setExecutable(true));

        JkGradle.of(baseDir).addParams("tasks", "--all").exec();

        assertEquals("tasks|--all|", Files.readString(baseDir.resolve("gradle-args.txt")));
    }

    // The tests don't run in the directory of the wrapper, as 'jeka -r' doesn't
    @Test
    void exec_windowsWrapperOfAnotherDir_runs() throws IOException {
        Assumptions.assumeTrue(SystemUtils.IS_WINDOWS);
        Path dir = Files.createDirectory(baseDir.resolve("my project"));
        Files.writeString(dir.resolve("build.gradle"), "");
        Files.writeString(dir.resolve("gradlew.bat"), "@echo %*> gradle-args.txt\r\n");

        JkGradle.of(dir).addParams("clean", "build", "-x", "test").exec();

        assertEquals("clean build -x test", Files.readString(dir.resolve("gradle-args.txt")).trim());
    }

}
