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

package dev.jeka.core.api.java;

import dev.jeka.core.api.file.JkPathSequence;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.file.JkPathTreeSet;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.internal.java.javac.JavacFileManagers;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.*;

/** javac keeps the libraries opened between the compilations of a build: each one must see its own classpath, up to date. */
class JkJavaCompilerSharedFilesTest {

    private static final String USE_V = "public class App { Object o = new Lib().v(); }";

    @TempDir
    Path dir;

    @Test
    void libraryMadeAgain_isSeen() throws Exception {
        Path lib = library("lib", "public class Lib { public int v() { return 1; } }");
        assertTrue(compile("one", USE_V, lib));
        assertTrue(compile("two", USE_V, lib));
        library("lib", "public class Lib { public int w() { return 1; } }");
        assertFalse(compile("three", USE_V, lib));
        assertTrue(compile("four", "public class App { Object o = new Lib().w(); }", lib));
    }

    @Test
    void libraryMissingThenMade_isSeen() throws Exception {
        Path lib = dir.resolve("late.jar");
        assertTrue(compile("one", "public class App { }", lib));
        library("late", "public class Lib { public int v() { return 1; } }");
        assertTrue(compile("two", USE_V, lib));
    }

    @Test
    void otherClasspath_doesNotSeeThePreviousOne() throws Exception {
        Path lib = library("lib", "public class Lib { public int v() { return 1; } }");
        Path other = library("other", "public class Other { }");
        assertTrue(compile("one", USE_V, lib));
        assertFalse(compile("two", USE_V, other));
        assertFalse(compile("three", USE_V));
        assertTrue(compile("four", USE_V, other, lib));
        assertFalse(Files.exists(dir.resolve("two/classes/App.class")));
    }

    @Test
    void release_closesTheLibrary() throws Exception {
        Path lib = library("lib", "public class Lib { public int v() { return 1; } }");
        assertTrue(compile("one", USE_V, lib));
        JavacFileManagers.release(lib);
        Files.delete(lib);
        assertFalse(compile("two", USE_V, lib));
    }

    @Test
    void classpathProcessor_runsForEachCompilation() throws Exception {
        Path processor = library("processor", """
                import java.io.*; import java.util.*; import javax.annotation.processing.*; import javax.lang.model.element.*;
                import javax.lang.model.SourceVersion;
                @SupportedAnnotationTypes("*") public class Proc extends AbstractProcessor {
                    private boolean done;
                    public SourceVersion getSupportedSourceVersion() { return SourceVersion.latest(); }
                    public boolean process(Set<? extends TypeElement> annotations, RoundEnvironment env) {
                        if (done) return false;
                        done = true;
                        try (Writer writer = processingEnv.getFiler().createSourceFile("Generated").openWriter()) {
                            writer.write("class Generated { }");
                        } catch (IOException e) { throw new UncheckedIOException(e); }
                        return false;
                    }
                }
                """, "META-INF/services/javax.annotation.processing.Processor", "Proc");
        for (String name : List.of("one", "two")) {
            assertTrue(compile(name, "public class App { Generated g; }", processor));
            assertTrue(Files.exists(dir.resolve(name).resolve("classes/Generated.class")), name);
        }
        assertFalse(compile("three", "public class App { Generated g; }"));
    }

    @Test
    void parallelCompilations_ok() throws Exception {
        Path lib = library("lib", "public class Lib { public int v() { return 1; } }");
        List<Future<Boolean>> results = new ArrayList<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(6)) {
            for (int i = 0; i < 40; i++) {
                String name = "p" + i;
                boolean valid = i % 4 != 0;
                results.add(executor.submit(() -> valid == (valid ? compile(name, USE_V, lib) : compile(name, USE_V))));
            }
            for (Future<Boolean> result : results) {
                assertTrue(result.get());
            }
        }
    }

    private Path library(String name, String source, String... resource) throws IOException {
        Path classes = dir.resolve("libs").resolve(name);
        if (Files.exists(classes)) {
            JkPathTree.of(classes).deleteRoot();
        }
        String className = source.replaceFirst("(?s).*?public class (\\w+).*", "$1");
        assertTrue(compile("libs/" + name, className, source, List.of("-proc:none")));
        Path classDir = classes.resolve("classes");
        if (resource.length > 0) {
            Files.createDirectories(classDir.resolve(resource[0]).getParent());
            Files.writeString(classDir.resolve(resource[0]), resource[1]);
        }
        Path jar = dir.resolve(name + ".jar");
        JavacFileManagers.release(jar);
        Files.deleteIfExists(jar);
        JkPathTree.of(classDir).zipTo(jar);
        return jar;
    }

    private boolean compile(String name, String source, Path... classpath) {
        return compile(name, "App", source, List.of(), classpath);
    }

    private boolean compile(String name, String className, String source, List<String> options, Path... classpath) {
        Path base = dir.resolve(name);
        try {
            Files.createDirectories(base.resolve("src"));
            Files.writeString(base.resolve("src").resolve(className + ".java"), source);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        JkJavaCompileSpec spec = JkJavaCompileSpec.of()
                .setSources(JkPathTreeSet.ofRoots(base.resolve("src")))
                .setOutputDir(base.resolve("classes"))
                .setClasspath(JkPathSequence.of(List.of(classpath)))
                .addOptions(options.toArray(new String[0]));
        JkLog.JkState.save();
        try {
            return JkJavaCompilerToolChain.of().compile(spec) == JkJavaCompilerToolChain.Status.SUCCESS;
        } finally {
            JkLog.JkState.restore();
        }
    }

}
