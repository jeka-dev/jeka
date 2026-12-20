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

import dev.jeka.core.api.depmanagement.JkCoordinateFileProxy;
import dev.jeka.core.api.depmanagement.JkDepSuggest;
import dev.jeka.core.api.depmanagement.JkRepoSet;
import dev.jeka.core.api.java.JkJavaProcess;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.internal.utils.StringUtils;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

/**
 * Provides convenient methods to invoke openApi CLI.
 */
public class JkOpenApiGeneratorCli {

    @JkDepSuggest(versionOnly = true, hint = "org.openapitools:openapi-generator-cli")
    public static final String DEFAULT_CLI_VERSION = "7.13.0";

    // The CLI is a short-lived process that spends most of its time starting up: the C2 compiler costs more than it
    // saves, except on specs of several MB.
    private static final String FAST_STARTUP_OPTION = "-XX:TieredStopAtLevel=1";

    private final JkRepoSet repos;

    private final String cliVersion;

    private boolean printOutput;

    private JkOpenApiGeneratorCli(JkRepoSet repos,
                                  @JkDepSuggest(versionOnly = true, hint = "org.openapitools:openapi-generator-cli:")
                                  String cliVersion) {
        this.repos = repos;
        this.cliVersion = cliVersion;
    }

    public final static JkOpenApiGeneratorCli of(JkRepoSet repoSet,
                                                 @JkDepSuggest(versionOnly = true,
                                                         hint = "org.openapitools:openapi-generator-cli:")
                                                 String cliVersion) {
        return new JkOpenApiGeneratorCli(repoSet, cliVersion);
    }

    public int exec(String ...args) {
        return javaProcess()
                .addParams(args)
                .setLogCommand(JkLog.isVerbose())
                .setLogWithJekaDecorator(printOutput)
                .exec().getExitCode();
    }

    public int exec(List<String> args) {
        return exec(args.toArray(new String[0]));
    }

    /**
     * Executes the specified command line as <li>generate -g go
     * --additional-properties=prependFormOrBodyParameters=true -o out -i petstore.yaml</li>
     */
    public int execCmdLine(String args) {
        return exec(Arrays.asList(StringUtils.parseCommandline(args)));
    }

    public JkOpenApiGeneratorCli setPrintOutput(boolean printOutput) {
        this.printOutput = printOutput;
        return this;
    }

    private JkJavaProcess javaProcess() {
        return JkJavaProcess.ofJavaJar(cliJar(), null)
                .addJavaOptions(FAST_STARTUP_OPTION)
                .setLogCommand(true)
                .setLogWithJekaDecorator(true);
    }

    private Path cliJar() {
        return JkCoordinateFileProxy.of(repos, "org.openapitools:openapi-generator-cli:"
                + cliVersion).get();
    }


}
