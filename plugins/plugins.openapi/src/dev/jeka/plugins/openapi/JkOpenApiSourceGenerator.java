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

import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.api.project.JkProjectSourceGenerator;
import dev.jeka.core.api.system.JkLog;

import java.nio.file.Path;

/**
 * A {@link JkProjectSourceGenerator} to be added to projects needing an openApi source
 * generation.
 */
public final class JkOpenApiSourceGenerator implements JkProjectSourceGenerator {

    private String cliVersion = JkOpenApiGeneratorCli.DEFAULT_CLI_VERSION;

    /**
     * Represents a pre-configured instance of {@link JkOpenapiGenerateBuilder}
     * designed to facilitate the construction of OpenAPI 'generate' command-line arguments.
     */
    public final JkOpenapiGenerateBuilder openapiCmd = JkOpenapiGenerateBuilder.of();

    private JkOpenApiSourceGenerator(String generatorName, String inputSpecLocation) {
        openapiCmd.setInputSpec(inputSpecLocation);
        openapiCmd.setGeneratorName(generatorName);
    }

    /**
     * Creates a {@link JkProjectSourceGenerator} instance, specifying the generator to use, and
     * the specification location.
     * @param generatorName on generator selected from <a href="https://openapi-generator.tech/docs/generators">this list</a>
     * @param specLocation a file path or an url
     */
    public static JkOpenApiSourceGenerator of(String generatorName, String specLocation) {
        return new JkOpenApiSourceGenerator(generatorName, specLocation);
    }

    /**
     * Creates a {@link JkProjectSourceGenerator} instance for generating spring server code.
     * @param specLocation a file path or an url
     */
    public static JkOpenApiSourceGenerator ofSpringServer(String specLocation) {
        return new JkOpenApiSourceGenerator("spring", specLocation);
    }

    /**
     * Creates a {@link JkProjectSourceGenerator} instance for generating Java client code.
     * @param specLocation a file path or an url
     */
    public static JkOpenApiSourceGenerator ofJavaClient(String specLocation) {
        return new JkOpenApiSourceGenerator("java", specLocation);
    }

    /**
     * Sets the OpenApi generator cli version to invoke.
     */
    public JkOpenApiSourceGenerator setCliVersion(String cliVersion) {
        this.cliVersion = cliVersion;
        return this;
    }

    @Override
    public String getDirName() {
        return "openapi";
    }

    @Override
    public void generate(JkProject project, Path generatedSourceDir) {
        JkOpenApiGeneratorCli cli = JkOpenApiGeneratorCli.of(project.dependencyResolver.getRepos(), cliVersion);
        JkOpenapiGenerateBuilder cmd = openapiCmd.copy()
                .add(JkOpenapiGenerateBuilder.OUTPUT_PATH, generatedSourceDir.toString())
                .addAdditionalProperties("sourceFolder", "/")
                .addGlobalProperties("modelTests", "false")
                .addGlobalProperties("apiTests", "false");
        if (JkLog.isDebug()) {
            cmd.add("--verbose");
        }
        cli.exec(CmdLineSourceGenerator.hideTimestampByDefault(cmd.build()));

        // 'modelTests' and 'apiTests' don't cover all tests, e.g. the Spring generator writes
        // 'OpenApiGeneratorApplicationTests'. The generated sources are compiled as main sources, so remove them.
        CmdLineSourceGenerator.deleteGeneratedTests(generatedSourceDir);
    }

    @Override
    public String toString() {
        return this.getClass().getSimpleName() + " " + cliVersion;
    }

}
