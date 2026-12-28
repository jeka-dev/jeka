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
 * limitations under the License.
 */

package dev.jeka.core.api.kotlin;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JkKotlinCompilerInstallTest {

    @TempDir
    Path dir;

    @Test
    void install_whenAlreadyInstalledByAnotherProcess_keepsItsFiles() throws IOException {
        Path target = dir.resolve("kotlinc/2.5.0");
        JkKotlinCompiler.install(jars(), target);
        JkKotlinCompiler.install(jars(), target);

        assertEquals(List.of("a.jar", "b.jar"), names(target));
        assertEquals(List.of("2.5.0"), names(target.getParent()));  // nothing left behind
    }

    @Test
    void install_inAnEmptyDirectoryLeftByAnInterruptedRun_succeeds() throws IOException {
        Path target = Files.createDirectories(dir.resolve("kotlinc/2.5.0"));

        JkKotlinCompiler.install(jars(), target);

        assertEquals(List.of("a.jar", "b.jar"), names(target));
    }

    @Test
    void install_atTheSameTime_succeedsForAll() throws Exception {
        List<Path> jars = jars();
        int count = 8;
        try (ExecutorService executor = Executors.newFixedThreadPool(count)) {
            for (int round = 0; round < 20; round++) {
                Path target = dir.resolve("kotlinc-" + round + "/2.5.0");
                CyclicBarrier barrier = new CyclicBarrier(count);
                List<Future<List<String>>> results = new ArrayList<>();
                for (int i = 0; i < count; i++) {
                    results.add(executor.submit(() -> {
                        barrier.await();
                        JkKotlinCompiler.install(jars, target);
                        return names(target);
                    }));
                }
                for (Future<List<String>> result : results) {
                    assertEquals(List.of("a.jar", "b.jar"), result.get());
                }
                assertEquals(List.of("2.5.0"), names(target.getParent()));
            }
        }
    }

    private List<Path> jars() throws IOException {
        Path source = Files.createDirectories(dir.resolve("repo"));
        return List.of(Files.writeString(source.resolve("a.jar"), "a"), Files.writeString(source.resolve("b.jar"), "b"));
    }

    private static List<String> names(Path directory) throws IOException {
        try (Stream<Path> files = Files.list(directory)) {
            return files.map(file -> file.getFileName().toString()).sorted().toList();
        }
    }
}
