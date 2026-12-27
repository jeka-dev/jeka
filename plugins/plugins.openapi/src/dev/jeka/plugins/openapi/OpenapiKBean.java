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

import dev.jeka.core.api.depmanagement.JkDepSuggest;
import dev.jeka.core.api.depmanagement.JkRepoProperties;
import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.internal.utils.StringUtils;
import dev.jeka.core.tool.*;
import dev.jeka.core.tool.builtins.project.ProjectKBean;

import java.nio.file.Path;
import java.util.LinkedList;
import java.util.List;

@JkDoc("Provides project configuration for generating code from openApi specifications.")
public class OpenapiKBean extends KBean {

    @JkDoc("The command line arguments in conjunction with 'exec' method.")
    @JkSuggest({"generate -g spring ", "generate -g java "})
    public String cmdLine;

    @JkDoc("Version of openapi-generator-cli to use.")
    @JkDepSuggest(versionOnly = true, hint = "org.openapitools:openapi-generator:")
    public String cliVersion = JkOpenApiGeneratorCli.DEFAULT_CLI_VERSION;

    @JkDoc("The generator whose options 'helpGenerator' displays.")
    @JkSuggest({"java", "spring", "java-micronaut", "java-spring", "jaxrs", "java-vertx"})
    public String generatorName = "java";

    @JkDoc("If true, the specified cmdLine will be run to generate sources at compile time")
    public boolean configureProject = true;

    @JkDoc("If true, a generator is not launched when its spec and options are unchanged: its last generated sources are " +
            "restored from .jeka-work/openapi. Set to false to always launch it.")
    public boolean useCache = true;

    @JkDoc("The generation configuration container, keys can be anything meaningful for you ar just digits as 0,1,...")
    @JkSuggest({"0", "1", "2"})
    public final GeneratorOption gen = new GeneratorOption();

    @JkDoc("Executes openApi cli with argument specified in 'cmdArgs'.")
    public void exec() {
        exec(this.cmdLine, true);
    }

    @JkDoc("Displays generic help about openApi cli options")
    public void helpCli() {
        exec("help", true);
    }

    @JkDoc("Displays help about available for 'generate' options")
    public void helpGenerate() {
        exec("help generate", true);
    }

    @JkDoc("Displays the available generators")
    public void helpListGenerators() {
        exec("list", true);
    }

    @JkDoc("Displays config-help for spring server")
    public void helpGenerator() {
        String msg = "Generator: " + this.generatorName;
        System.out.println("_".repeat(msg.length()));
        System.out.println("Generator: " + this.generatorName);
        System.out.print("_".repeat(msg.length()));

        exec("config-help -g " + this.generatorName, true);
    }

    @JkDoc("Runs all defined generators")
    public void generate() {
        JkProject project = load(ProjectKBean.class).project;
        Path generatedSourceDir = this.getOutputDir().resolve("generated-sources/java/openapi");
        sourceGenerators().forEach(generator -> generator.generate(project, generatedSourceDir));
    }

    @JkDoc("Generates the code from the OpenAPI definitions before each compilation of the project.")
    @JkPostInit
    private void postInit(ProjectKBean projectKBean) {
        if (configureProject) {
            sourceGenerators().forEach(projectKBean.project.compilation::addSourceGenerator);
        }
    }

    // Tests are generated only if asked for: 'generateTest' for a config, '--global-property' for a command line.
    private List<CmdLineSourceGenerator> sourceGenerators() {
        boolean someGenerateTests = gen.cmdLine.getKeys().stream()
                        .anyMatch(key -> CmdLineSourceGenerator.requestsTests(gen.cmdLine.get(key)))
                || gen.config.getKeys().stream().anyMatch(key -> gen.config.get(key).generateTest);
        List<CmdLineSourceGenerator> result = new LinkedList<>();
        for (String key : gen.cmdLine.getKeys()) {
            JkLog.verbose("OpenApi generator command line %s", key);
            String cmdLine = gen.cmdLine.get(key);
            result.add(new CmdLineSourceGenerator("cmdLine-" + key, key, cliVersion, cmdLine,
                    CmdLineSourceGenerator.requestsTests(cmdLine), !someGenerateTests, useCache));
        }
        for (String key : gen.config.getKeys()) {
            JkLog.verbose("OpenApi generator config %s", key);
            Config config = gen.config.get(key);
            result.add(new CmdLineSourceGenerator("config-" + key, key, cliVersion, config.toCmdLine(),
                    config.generateTest, !someGenerateTests, useCache));
        }
        return result;
    }

    @JkDoc
    public static final class GeneratorOption {

        @JkDoc("OpenApi command line to execute.")
        @JkSuggest(value = {"0", "1", "2"}, multiValues = {"generate -g spring", "generate -g java"})
        public final JkMultiValue<String> cmdLine = JkMultiValue.of(String.class);

        @JkDoc("OpenApi command line to execute.")
        @JkSuggest({"0", "1", "2"})
        public final JkMultiValue<Config> config = JkMultiValue.of(Config.class);

    }

    private int exec(String cmdLine, boolean printOutPut) {
        JkRepoProperties repoProperties = JkRepoProperties.of(this.getRunbase().getProperties());
        JkOpenApiGeneratorCli cmd = JkOpenApiGeneratorCli.of(repoProperties.getDownloadRepos(), cliVersion)
                .setPrintOutput(printOutPut);
        return cmd.execCmdLine(cmdLine);
    }

    public static class Config {

        @JkDoc("The options as mentioned in 'helpGeneral")
        @JkSuggest({
                "authorization",
                "api-name-suffix",
                "api-package",
                "artifact-id",
                "artifact-version",
                "config",
                "dry-run",
                "engine",
                "enable-post-process-file",
                "generate-alias-as-model",
                "http-user-agent",
                "ignore-file-override",
                "import-mappings",
                "input-spec-root-directory",
                "invoker-package",
                "language-specific-primitives",
                "legacy-discriminator-behavior",
                "library",
                "merged-spec-filename",
                "minimal-update",
                "model-name-prefix",
                "model-name-suffix",
                "model-package",
                "openapi-generator-ignore-list",
                "package-name",
                "release-note",
                "remove-operation-id-prefix",
                "reserved-words-mappings",
                "skip-overwrite",
                "server-variables",
                "skip-operation-example",
                "skip-validate-spec",
                "strict-spec",
                "template-dir",
                "verbose"
        })
        public JkMultiValue<String> options = JkMultiValue.of(String.class);

        @JkDoc("Path or URL to the OpenAPI specification file used for code generation")
        public String inputSpec;

        @JkSuggest({"java", "spring", "java-micronaut", "java-spring", "jaxrs", "java-vertx"})
        public String generatorName;

        @JkDoc("Package into generate invoker, api and model")
        public String generationPackage;

        @JkDoc("If true, the generator also writes its tests. They are compiled with the main sources, " +
                "so they need the test libraries in the compile dependencies.")
        public boolean generateTest;

        @JkDoc("Use it only if you don't want to generate the code at the standard location.")
        public Path outputDir;

        @JkSuggest({"string", "date", "integer", "number", "array"})
        public final JkMultiValue<String> typeMappings = JkMultiValue.of(String.class);

        @JkDoc("Specifies mappings between the model name and the new name as 'model_name=AnotherName'")
        public final JkMultiValue<String> modelNameMappings = JkMultiValue.of(String.class);

        @JkDoc("Specifies mappings between the property name and the new name in the format of 'prop_name=PropName'")
        public final JkMultiValue<String> nameMappings = JkMultiValue.of(String.class);

        @JkDoc("Specifies mappings between the operation id name and the new name in the format of " +
                "'operation_id_name=AnotherName'")
        public final JkMultiValue<String> operationIdNameMappings = JkMultiValue.of(String.class);

        @JkDoc("Specifies mappings between the parameter name and the new name in the format of param_name=paramName")
        public final JkMultiValue<String> parameterNameMappings = JkMultiValue.of(String.class);

        @JkDoc("Specifies mappings between the schema and the new name in the format of schema_a=Cat")
        public final JkMultiValue<String> schemaMappings = JkMultiValue.of(String.class);

        @JkDoc("The values to pass to the --global-property option. Leave an empty value after '=' to skip the '=' value.")
        @JkSuggest({
                "models",
                "apis",
                "supportingFiles",
                "modelTests",
                "modelDocs",
                "apiTests",
                "apiDocs",
                "skipFormModel",
                "excludeSchemas",
                "verbose"
        })
        public final JkMultiValue<String> globalProperties = JkMultiValue.of(String.class);

        @JkDoc("Generator specific options to pass to --additional-properties, as mentioned in 'helpGenerator'")
        @JkSuggest({
                "apiFirst",
                "booleanGetterPrefix",
                "dateLibrary",
                "useBeanValidation",
                "performBeanValidation",
                "serializableModel",
                "interfaceOnly",
                "library",
                "useTags",
                "skipDefaultInterface",
                "hideGenerationTimestamp"})
        public final JkMultiValue<String> additionalProperties = JkMultiValue.of(String.class);



        private String toCmdLine() {
            return "generate " + String.join(" ", toArgs());
        }

        private List<String> toArgs() {
            List<String> args = new LinkedList<>();
            if (!StringUtils.isBlank(this.inputSpec)) {
                args.add("--input-spec");
                args.add(this.inputSpec);
            }
            if (!StringUtils.isBlank(this.generatorName)) {
                args.add("--generator-name");
                args.add(this.generatorName);
            }
            if (!StringUtils.isBlank(this.generationPackage)) {
                args.add("--api-package");
                args.add(this.generationPackage);
                args.add("--invoker-package");
                args.add(this.generationPackage);
                args.add("--model-package");
                args.add(this.generationPackage);
            }
            if (!generateTest) {
                args.add("--global-property");
                args.add("modelTests=false,apiTests=false");
            }
            if (this.outputDir != null && !StringUtils.isBlank(this.outputDir.toString())) {
                args.add("--output");
                args.add(this.outputDir.toString());
            }
            for(String optionName : options.getKeys()) {
                args.add("--" + optionName);
                args.add(options.get(optionName));
            }
            add(args, "--type-mappings", typeMappings);
            add(args, "--model-name-mappings", modelNameMappings);
            add(args, "--name-mappings", nameMappings);
            add(args, JkOpenapiGenerateBuilder.GLOBAL_PROPERTY, globalProperties);
            add(args, "--additional-properties", additionalProperties);
            add(args, "--operation-id-name-mappings", operationIdNameMappings);
            add(args, "--parameter-name-mappings", parameterNameMappings);
            add(args, "--schema-mappings", schemaMappings);

            if (!additionalProperties.getKeys().contains("sourceFolder")) {
                args.add("--additional-properties");
                args.add("sourceFolder=/");
            }
            return args;
        }

        private static void add(List<String> args, String name, JkMultiValue<String> multiValue) {
            if (!multiValue.getKeys().isEmpty()) {
                args.add(name);
                args.add(flatten(multiValue));
            }
        }

        private static String flatten(JkMultiValue<String> multiValue) {
            List<String> items = new LinkedList<>();
            for (String key : multiValue.getKeys()) {
                String value = multiValue.get(key);
                if (StringUtils.isBlank(value)) {
                    items.add(key);
                } else {
                    items.add(key + "=" + value);
                }
            }
            return String.join(",", items);
        }

    }

}
