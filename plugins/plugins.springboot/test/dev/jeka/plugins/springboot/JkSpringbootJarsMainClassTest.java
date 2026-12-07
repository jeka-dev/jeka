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

package dev.jeka.plugins.springboot;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.ToolProvider;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class JkSpringbootJarsMainClassTest {

    private static final String ANNOTATION = "package org.springframework.boot.autoconfigure;\n"
            + "import java.lang.annotation.*;\n"
            + "@Retention(RetentionPolicy.RUNTIME) public @interface SpringBootApplication {}";

    @TempDir
    Path dir;

    @Test
    void findMainClassName_staticMain_found() throws Exception {
        Path classes = compile("package app; @org.springframework.boot.autoconfigure.SpringBootApplication\n"
                + "public class Application { static void main(String[] args) {} }");
        markJava25(classes.resolve("app/Application.class"));

        assertEquals("app.Application", JkSpringbootJars.findMainClassName(classes));
    }

    // Java 25 allows instance main methods, which Spring Boot's launcher can't invoke
    @Test
    void findMainClassName_instanceMain_failsAtPackTime() throws Exception {
        Path classes = compile("package app; @org.springframework.boot.autoconfigure.SpringBootApplication\n"
                + "public class Application { void main(String[] args) {} }");
        markJava25(classes.resolve("app/Application.class"));

        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> JkSpringbootJars.findMainClassName(classes));

        assertTrue(exception.getMessage().contains("app.Application"), exception.getMessage());
        assertTrue(exception.getMessage().contains("static void main(String[] args)"), exception.getMessage());
    }

    private Path compile(String applicationSource) throws IOException {
        Path sourceDir = dir.resolve("src");
        Path annotation = sourceDir.resolve("org/springframework/boot/autoconfigure/SpringBootApplication.java");
        Path application = sourceDir.resolve("app/Application.java");
        Files.createDirectories(annotation.getParent());
        Files.createDirectories(application.getParent());
        Files.writeString(annotation, ANNOTATION);
        Files.writeString(application, applicationSource);
        Path classDir = Files.createDirectories(dir.resolve("classes"));
        List<String> args = new ArrayList<>(List.of("-d", classDir.toString(), annotation.toString(),
                application.toString()));
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, args.toArray(new String[0])));
        return classDir;
    }

    // Same bytes, but marked as compiled for Java 25, whose launcher accepts non-public and instance main methods
    private static void markJava25(Path classFile) throws IOException {
        byte[] bytes = Files.readAllBytes(classFile);
        bytes[6] = 0;
        bytes[7] = 69;
        Files.write(classFile, bytes);
    }

}
