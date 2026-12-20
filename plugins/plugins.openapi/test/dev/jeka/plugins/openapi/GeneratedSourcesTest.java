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

import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.java.JkJavaProcess;
import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.api.system.JkLocator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

/**
 * The generated sources are compiled as main sources, so they must not contain the generator's tests,
 * unless they are asked for.
 * <p>
 * Downloads openapi-generator-cli and the Spring dependencies: runs only if JEKA_RUN_SLOW_TEST=true.
 */
@EnabledIfEnvironmentVariable(named = "JEKA_RUN_SLOW_TEST", matches = "true")
class GeneratedSourcesTest {

    private static final String SPEC = """
            openapi: 3.0.3
            info:
              title: Pets
              version: 1.0.0
            paths:
              /pets/{id}:
                get:
                  operationId: getPet
                  tags:
                    - pets
                  parameters:
                    - name: id
                      in: path
                      required: true
                      schema:
                        type: integer
                        format: int64
                  responses:
                    '200':
                      description: The pet
                      content:
                        application/json:
                          schema:
                            $ref: '#/components/schemas/Pet'
            components:
              schemas:
                Pet:
                  type: object
                  properties:
                    name:
                      type: string
                    birthDate:
                      type: string
                      format: date
            """;

    // As in 'sample-props'
    private static final String DEPS = """
            [version]
            org.springframework.boot:spring-boot-dependencies:3.4.0@pom

            [compile]
            org.springframework.boot:spring-boot-starter-web
            org.springdoc:springdoc-openapi-common:1.7.0
            org.openapitools:jackson-databind-nullable:0.2.6
            jakarta.annotation:jakarta.annotation-api:2.1.1
            com.fasterxml.jackson.core:jackson-annotations:2.15.2
            """;

    private Path baseDir;

    private String specPath;

    private Path generatedDir;

    @BeforeEach
    void setUp() throws Exception {
        baseDir = Files.createTempDirectory("jk-openapi-");
        Path spec = baseDir.resolve("pets.yaml");
        Files.writeString(spec, SPEC);
        specPath = spec.toString().replace('\\', '/');
        generatedDir = baseDir.resolve("jeka-output/generated-sources/java/openapi");
    }

    @AfterEach
    void tearDown() {
        JkPathTree.of(baseDir).deleteRoot();
    }

    // A project configured as 'sample-props': a Spring server from '@openapi.gen.config'
    // and a Java client from '@openapi.gen.cmdLine'.
    @Test
    void compile_noTestAskedFor_compilesWithoutGeneratedTests() throws Exception {
        Files.writeString(baseDir.resolve("jeka.project.deps"), DEPS);
        writeProperties("""
                @openapi.gen.config.0.inputSpec=%s
                @openapi.gen.config.0.generatorName=spring
                @openapi.gen.config.0.generationPackage=org.example.server
                @openapi.gen.config.0.options.model-name-prefix=Rest
                @openapi.gen.config.0.additionalProperties.useSpringBoot3=true
                @openapi.gen.cmdLine.my-client=generate -g java --model-name-prefix Rest \\
                  --api-package org.example.client --model-package org.example.client \\
                  -i %s --library resttemplate --additional-properties useJakartaEe=true
                """.formatted(specPath, specPath));

        int exitCode = runJeka("project:", "compile");

        assertGenerated("org/example/server/PetsApi.java");
        assertGenerated("org/example/client/PetsApi.java");
        Assertions.assertFalse(Files.exists(generatedDir.resolve("src/test")),
                "Generated tests found in " + generatedDir.resolve("src/test"));
        Assertions.assertEquals(0, exitCode, "Compilation of the generated sources failed");
        Assertions.assertTrue(Files.exists(baseDir.resolve("jeka-output/classes/org/example/client/RestPet.class")));
    }

    @Test
    void generate_testsAskedFor_keepsGeneratedTests() throws Exception {
        writeProperties("""
                @openapi.gen.config.0.inputSpec=%s
                @openapi.gen.config.0.generatorName=spring
                @openapi.gen.config.0.generationPackage=org.example.server
                @openapi.gen.config.0.generateTest=true
                @openapi.gen.cmdLine.my-client=generate -g java \\
                  --api-package org.example.client --model-package org.example.client \\
                  -i %s --library resttemplate --global-property modelTests=true
                """.formatted(specPath, specPath));

        int exitCode = runJeka("openapi:", "generate");

        Assertions.assertEquals(0, exitCode);
        assertGenerated("src/test/java/org/example/server/OpenApiGeneratorApplicationTests.java");
        assertGenerated("src/test/java/org/example/client/PetTest.java");
    }

    // 'globalProperties' must reach the generator as '--global-property': 'models' alone generates only the models.
    @Test
    void generate_globalProperties_passedToGenerator() throws Exception {
        writeProperties("""
                @openapi.gen.config.0.inputSpec=%s
                @openapi.gen.config.0.generatorName=java
                @openapi.gen.config.0.generationPackage=org.example.client
                @openapi.gen.config.0.globalProperties.models=
                """.formatted(specPath));

        int exitCode = runJeka("openapi:", "generate");

        Assertions.assertEquals(0, exitCode, "Generation failed");
        assertGenerated("org/example/client/Pet.java");
        Assertions.assertFalse(Files.exists(generatedDir.resolve("org/example/client/PetsApi.java")),
                "'models' global property not applied: the api was generated");
    }

    // Identical sources are not compiled again.
    @Test
    void generate_twice_sameSources() throws Exception {
        writeProperties("""
                @openapi.gen.config.0.inputSpec=%s
                @openapi.gen.config.0.generatorName=spring
                @openapi.gen.config.0.generationPackage=org.example.server
                @openapi.gen.cmdLine.my-client=generate -g java \\
                  --api-package org.example.client --model-package org.example.client -i %s
                """.formatted(specPath, specPath));

        Assertions.assertEquals(0, runJeka("openapi:", "generate"));
        String first = javaSourcesChecksum();
        Assertions.assertEquals(0, runJeka("openapi:", "generate"));

        assertGenerated("org/example/server/PetsApi.java");
        assertGenerated("org/example/client/PetsApi.java");
        Assertions.assertEquals(first, javaSourcesChecksum());
    }

    @Test
    void generate_timestampAskedFor_writesIt() throws Exception {
        writeProperties("""
                @openapi.gen.config.0.inputSpec=%s
                @openapi.gen.config.0.generatorName=java
                @openapi.gen.config.0.generationPackage=org.example.client
                @openapi.gen.config.0.additionalProperties.hideGenerationTimestamp=false
                """.formatted(specPath));

        Assertions.assertEquals(0, runJeka("openapi:", "generate"));

        Assertions.assertTrue(Files.readString(generatedDir.resolve("org/example/client/Pet.java")).contains("date = \""));
    }

    @Test
    void generateSources_programmaticTwice_sameSources() {
        JkProject project = JkProject.of().setBaseDir(baseDir);
        JkOpenApi.ofDefaultVersion().addSpringbootServerGenerator(project, specPath, "org.example.server");

        project.compilation.generateSources();
        String first = javaSourcesChecksum();
        project.compilation.generateSources();

        assertGenerated("org/example/server/PetsApi.java");
        Assertions.assertEquals(first, javaSourcesChecksum());
    }

    @Test
    void generateSources_programmaticSpringServer_noGeneratedTests() {
        JkProject project = JkProject.of().setBaseDir(baseDir);
        JkOpenApi.ofDefaultVersion().addSpringbootServerGenerator(project, specPath, "org.example.server");

        project.compilation.generateSources();

        assertGenerated("org/example/server/PetsApi.java");
        Assertions.assertFalse(Files.exists(generatedDir.resolve("src/test")),
                "Generated tests found in " + generatedDir.resolve("src/test"));
    }

    private void writeProperties(String openapiProperties) throws Exception {
        String pluginClasses = pluginClassesDir().toString().replace('\\', '/');
        Files.writeString(baseDir.resolve("jeka.properties"), "jeka.classpath=" + pluginClasses + "\n"
                + "@project=on\n"
                + "@openapi=on\n"
                + openapiProperties);
    }

    // Runs the JeKa running this test, as the 'jeka' script does.
    private int runJeka(String... args) {
        return JkJavaProcess.ofJava("dev.jeka.core.tool.Main")
                .setClasspath(List.of(JkLocator.getJekaJarPath()))
                .addJavaOptions("-Djeka.current.basedir=" + baseDir)
                .setWorkingDir(baseDir)
                .addParams(args)
                .addParams("--stacktrace")
                .setInheritIO(true)
                .setFailOnError(false)
                .exec()
                .getExitCode();
    }

    // Only the Java files: the generator also writes metadata that differ between a first and a second run.
    private String javaSourcesChecksum() {
        return JkPathTree.of(generatedDir).andMatching("**/*.java").checksum("SHA-256");
    }

    private void assertGenerated(String relativePath) {
        Assertions.assertTrue(Files.exists(generatedDir.resolve(relativePath)),
                relativePath + " not generated in " + generatedDir);
    }

    // The directory of the compiled plugin classes, as 'sample-props' uses it.
    private static Path pluginClassesDir() throws Exception {
        return Paths.get(OpenapiKBean.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    }

}
