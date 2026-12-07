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

package dev.jeka.core.api.tooling.docker;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

class JkDockerBuildTest {

    @Test
    void testMoveCursor() {
        JkDockerBuild dockerBuild = JkDockerBuild.of();

        // Add Root
        dockerBuild.dockerfileTemplate.moveCursorBeforeUserNonRoot().moveCursorNext()
            .add("## 1")
            .add("## 2")
            .add("## 3")
            .add("## 4");
        String result = getResult(dockerBuild);
        Assertions.assertTrue(result.contains("## 1\n## 2\n## 3\n## 4"));

        // Remove Last
        dockerBuild.dockerfileTemplate
                .moveCursorBefore("## 4")
                .remove();
        result = getResult(dockerBuild);
        Assertions.assertFalse(result.contains("## 4"));

        // Add it back
        dockerBuild.dockerfileTemplate.add("## 4bis");
        result = getResult(dockerBuild);
        Assertions.assertTrue(result.endsWith("## 4bis"));

        // Insert a step
        dockerBuild.dockerfileTemplate.moveCursorBefore("## 3")
            .add("## 2.5")
            .add("## 2.6");
        result = getResult(dockerBuild);
        Assertions.assertTrue(result.contains("## 2\n## 2.5\n## 2.6\n## 3"));
    }

    @Test
    public void testAddNonRootUser() {

        // In default mode the nonroot user is created on ubuntu
        JkDockerBuild dockerBuild = JkDockerBuild.of();
        dockerBuild.setBaseImage("ubuntu:latest");
        String result = getResult(dockerBuild);
        Assertions.assertTrue(result.contains("USER nonroot"));

        // In default mode the nonroot user is not created on distroless non-root
        dockerBuild.setBaseImage("gcr.io/distroless/static-debian12:nonroot");
        result = getResult(dockerBuild);
        Assertions.assertFalse(result.contains("USER nonroot"));
    }

    @Test
    void addCopy_sameFileNames_copiedToDistinctPaths(@TempDir Path tempDir) throws IOException {
        // As the metadata folders of kotlin-stdlib/1.7.10 and kotlin-reflect/1.7.10
        Path stdlibDir = Files.createDirectories(tempDir.resolve("kotlin-stdlib/1.7.10"));
        Files.write(stdlibDir.resolve("reflect-config.json"), "stdlib".getBytes());
        Path reflectDir = Files.createDirectories(tempDir.resolve("kotlin-reflect/1.7.10"));
        Files.write(reflectDir.resolve("reflect-config.json"), "reflect".getBytes());
        JkDockerBuild dockerBuild = JkDockerBuild.of();
        dockerBuild.dockerfileTemplate
                .addCopy(stdlibDir, "/metadata/kotlin-stdlib/1.7.10")
                .addCopy(reflectDir, "/metadata/kotlin-reflect/1.7.10");
        Path contextDir = tempDir.resolve("context");

        dockerBuild.generateContextDir(contextDir);

        String dockerfile = new String(Files.readAllBytes(contextDir.resolve("Dockerfile")));
        String stdlibSource = copySource(dockerfile, "/metadata/kotlin-stdlib/1.7.10");
        String reflectSource = copySource(dockerfile, "/metadata/kotlin-reflect/1.7.10");
        Assertions.assertNotEquals(stdlibSource, reflectSource);
        Assertions.assertEquals("stdlib", new String(Files.readAllBytes(
                contextDir.resolve(stdlibSource).resolve("reflect-config.json"))));
        Assertions.assertEquals("reflect", new String(Files.readAllBytes(
                contextDir.resolve(reflectSource).resolve("reflect-config.json"))));
    }

    @Test
    void addCopy_chownNonroot_usesNonrootGroup(@TempDir Path tempDir) throws IOException {
        Path file = Files.write(tempDir.resolve("a.txt"), "a".getBytes());
        JkDockerBuild dockerBuild = JkDockerBuild.of();
        dockerBuild.dockerfileTemplate.addCopy(file, "/app/a.txt", true);
        Assertions.assertTrue(dockerBuild.renderDockerfile().contains("--chown=nonroot:nonrootgroup "));
    }

    @Test
    void addCopy_optionalMissingFile_isLeftOut(@TempDir Path tempDir) {
        JkDockerBuild dockerBuild = JkDockerBuild.of();
        dockerBuild.dockerfileTemplate.addCopy(tempDir.resolve("missing.txt"), "/app/missing.txt", false, true);
        Path contextDir = tempDir.resolve("context");

        dockerBuild.generateContextDir(contextDir);  // does not throw

        Assertions.assertFalse(dockerBuild.renderDockerfile().contains("/app/missing.txt"));
    }

    @Test
    void addCopy_mandatoryMissingFile_fails(@TempDir Path tempDir) {
        JkDockerBuild dockerBuild = JkDockerBuild.of();
        dockerBuild.dockerfileTemplate.addCopy(tempDir.resolve("missing.txt"), "/app/missing.txt");
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> dockerBuild.generateContextDir(tempDir.resolve("context")));
    }

    private static String copySource(String dockerfile, String containerPath) {
        return dockerfile.lines()
                .filter(line -> line.startsWith("COPY ") && line.endsWith(" " + containerPath))
                .map(line -> line.split(" ")[1])
                .findFirst()
                .orElseThrow(() -> new AssertionError("No COPY to " + containerPath + " in\n" + dockerfile));
    }

    private String getResult(JkDockerBuild dockerBuild) {
        String result = dockerBuild.renderDockerfile();
        System.out.println(dockerBuild.dockerfileTemplate.render(dockerBuild));
        System.out.println("----------------------------- baseImage=" + dockerBuild.getBaseImage());
        System.out.println(result);
        System.out.println("-----------------------------");
        System.out.println("-----------------------------");
        System.out.println();
        return result;
    }

}