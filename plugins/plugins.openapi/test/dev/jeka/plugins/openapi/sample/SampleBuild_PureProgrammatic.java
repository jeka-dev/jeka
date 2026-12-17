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

package dev.jeka.plugins.openapi.sample;

import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.plugins.openapi.JkOpenApiSourceGenerator;
import dev.jeka.plugins.openapi.JkOpenapiGenerateBuilder;

/**
 * Sample using only properties of OpenApiJkBean
 */
public class SampleBuild_PureProgrammatic {

    private static final String SPEC_URL = "https://petstore.swagger.io/v2/swagger.json";

    public static void main(String[] args) {
        JkLog.setDecorator(JkLog.Style.DEBUG);
        JkProject project = JkProject.of();
        JkOpenApiSourceGenerator generator = JkOpenApiSourceGenerator.of("spring", SPEC_URL)
                .setCliVersion("7.0.1");
        generator.openapiCmd
                .addApiAndModelPackage("com.mycompany")
                .add(JkOpenapiGenerateBuilder.MODEL_NAME_PREFIX, "Rest")
                .add("--language-specific-primitives=Pet")
                .addImportMapping("Pet", "com.yourpackage.models.Pet")
                .addImportMapping("DateTime", "java.time.LocalDateTime")
                .addTypeMapping("DateTime", "java.time.LocalDateTime");
        project.compilation.addSourceGenerator(generator);
        project.compilation.generateSources();
    }


}
