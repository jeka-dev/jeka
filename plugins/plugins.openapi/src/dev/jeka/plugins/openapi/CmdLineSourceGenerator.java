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

import dev.jeka.core.api.file.JkPathFile;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.api.project.JkProjectSourceGenerator;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.internal.utils.StringUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

// Source Generator from pure command line. Needed only for command expressed through properties.
class CmdLineSourceGenerator implements JkProjectSourceGenerator {

    private static final String NO_TESTS = "modelTests=false,apiTests=false";

    private static final String HIDE_TIMESTAMP = "hideGenerationTimestamp";

    // Identifies the generator in the cache: the same name can be used for a config and for a command line
    private final String id;

    private final String name;

    private final String command;

    private final String cliVersion;

    // If false, no model or api test is generated: the generated sources are compiled as main sources.
    private final boolean generateTests;

    // If true, removes the 'src/test' dir of the output once generated. The generators of a project share the output
    // dir, so this is true only if none of them generates tests.
    private final boolean deleteTests;

    private final boolean useCache;

    CmdLineSourceGenerator(String id, String name, String cliVersion, String command, boolean generateTests,
                           boolean deleteTests, boolean useCache) {
        this.id = id;
        this.command = command;
        this.cliVersion = cliVersion;
        this.name = name;
        this.generateTests = generateTests;
        this.deleteTests = deleteTests;
        this.useCache = useCache;
    }

    @Override
    public String getDirName() {
        return "openapi";
    }

    @Override
    public void generate(JkProject project, Path generatedSourceDir) {
        List<String> args = StringUtils.parseCommandlineAsList(command);
        boolean outputInGeneratedSourceDir = !args.contains(JkOpenapiGenerateBuilder.OUTPUT_PATH);
        Optional<String> key = useCache
                ? GenerationCache.keyOf(args, cliVersion, "tests=" + generateTests + "," + deleteTests) : Optional.empty();
        if (key.isPresent()) {
            GenerationCache.of(project).restoreOrGenerate(id, key.get(), generatedSourceDir,
                    dir -> generate(project, args, dir, true));
        } else {
            generate(project, args, generatedSourceDir, outputInGeneratedSourceDir);
        }
    }

    private void generate(JkProject project, List<String> args, Path generatedSourceDir,
                          boolean outputInGeneratedSourceDir) {
        JkLog.info("Generating OpenApi " + name);
        JkOpenApiGeneratorCli cmd = JkOpenApiGeneratorCli.of(project.dependencyResolver.getRepos(), cliVersion);
        List<String> effectiveArgs = new ArrayList<>(args);
        if (outputInGeneratedSourceDir) {
            effectiveArgs.addAll(List.of(JkOpenapiGenerateBuilder.OUTPUT_PATH, generatedSourceDir.toString()));
        }
        effectiveArgs.add(JkOpenapiGenerateBuilder.ADDITIONAL_PROPERTIES + "=sourceFolder=/");
        if (!generateTests && !command.contains(NO_TESTS)) {
            effectiveArgs.addAll(List.of(JkOpenapiGenerateBuilder.GLOBAL_PROPERTY, NO_TESTS));
        }
        if (JkLog.isDebug() && !args.contains("--verbose")) {
            effectiveArgs.add("--verbose");
        }
        cmd.exec(hideTimestampByDefault(effectiveArgs));

        // Keep only java sources
        JkPathTree.of(generatedSourceDir).andMatching(false, "**/*java").deleteContent();

        // 'modelTests' and 'apiTests' don't cover all tests, e.g. the Spring generator writes
        // 'OpenApiGeneratorApplicationTests'. The generated sources are compiled as main sources, so remove them.
        if (deleteTests && outputInGeneratedSourceDir) {
            deleteGeneratedTests(generatedSourceDir);
        }
    }

    // By default, generators write the generation date in the sources (e.g. in '@Generated'): they would differ on each
    // build, and be compiled again. The last '--additional-properties' wins, so the default is set first. It would also
    // win over a configuration file, so it is not set if that file mentions the property.
    static List<String> hideTimestampByDefault(List<String> args) {
        if (args.isEmpty() || !args.get(0).equals("generate") || configFileMentions(args, HIDE_TIMESTAMP)) {
            return args;
        }
        List<String> result = new ArrayList<>(args);
        result.addAll(1, List.of(JkOpenapiGenerateBuilder.ADDITIONAL_PROPERTIES, HIDE_TIMESTAMP + "=true"));
        return result;
    }

    private static boolean configFileMentions(List<String> args, String property) {
        for (int i = 0; i < args.size(); i++) {
            String arg = args.get(i);
            String file = null;
            if ((arg.equals("-c") || arg.equals("--config")) && i + 1 < args.size()) {
                file = args.get(i + 1);
            } else if (arg.startsWith("--config=")) {
                file = arg.substring("--config=".length());
            }
            if (file != null && Files.isRegularFile(Path.of(file))
                    && JkPathFile.of(Path.of(file)).readAsString().contains(property)) {
                return true;
            }
        }
        return false;
    }

    // Generators of Java code write their tests under 'src/test' of the output dir, whatever the 'sourceFolder'.
    static void deleteGeneratedTests(Path outputDir) {
        Path testDir = outputDir.resolve("src/test");
        if (Files.exists(testDir)) {
            JkLog.verbose("Delete generated tests in %s", testDir);
            JkPathTree.of(testDir).deleteRoot();
        }
    }

    // True if a '--global-property' of the command line sets 'modelTests' or 'apiTests' to another value than 'false'.
    static boolean requestsTests(String command) {
        List<String> args = StringUtils.parseCommandlineAsList(command);
        for (int i = 0; i < args.size(); i++) {
            String arg = args.get(i);
            String value = null;
            if (arg.equals(JkOpenapiGenerateBuilder.GLOBAL_PROPERTY) && i + 1 < args.size()) {
                value = args.get(i + 1);
            } else if (arg.startsWith(JkOpenapiGenerateBuilder.GLOBAL_PROPERTY + "=")) {
                value = arg.substring(JkOpenapiGenerateBuilder.GLOBAL_PROPERTY.length() + 1);
            }
            if (value == null) {
                continue;
            }
            for (String item : value.split(",")) {
                int equalIndex = item.indexOf('=');
                String key = (equalIndex < 0 ? item : item.substring(0, equalIndex)).trim();
                String itemValue = equalIndex < 0 ? "" : item.substring(equalIndex + 1).trim();
                if ((key.equals("modelTests") || key.equals("apiTests")) && !itemValue.equalsIgnoreCase("false")) {
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public String toString() {
        return "OpenapiKBeanGenerator";
    }

}
