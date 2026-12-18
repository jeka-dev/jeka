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

import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.tool.KBean;
import dev.jeka.core.tool.builtins.project.ProjectKBean;
import dev.jeka.plugins.openapi.OpenapiKBean;

/**
 * Sample using only properties of OpenApiJkBean
 */
public class SampleBuild_PropertiesOnly extends KBean {

    JkProject project = load(ProjectKBean.class).project;

    OpenapiKBean openApi = load(OpenapiKBean.class);

    SampleBuild_PropertiesOnly() {

        // we cannot inject properties from code, so we need to test using field value only.
        openApi.cmdLine =
                "generate -g spring " +
                "--model-name-prefix Rest " +
                "-i https://petstore.swagger.io/v2/swagger.json " +
                "--additional-properties=base.package=org.myapp,useBeanValidation=true,sourceFolder=/," +
                "useSwaggerUI=false,interfaceOnly=true";
    }

    // For testing purpose only
    public void gen() {
        JkPathTree.of(project.getOutputDir()).deleteContent();
        project.compilation.setSkipJavaCompilation(true);
        project.compilation.run();
    }

}
