/*
 * Copyright 2014-2025  the original author or authors.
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

package _dev.test;

import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.system.JkProcess;
import dev.jeka.core.internal.utils.AssertUtils;
import dev.jeka.core.internal.utils.StringUtils;
import dev.jeka.core.internal.utils.SystemUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Base class for running jeka executables.
 */
final class JekaCmdLineExecutor {

    private final Path jekaShellCmd;

    private Path jacocoAgentPath;

    private Path jacocoReportFile;

    JekaCmdLineExecutor() {
        super();
        String relPath = "jeka-output/distrib/bin/" + scriptName();
        Path candidate = Paths.get(relPath).toAbsolutePath().normalize();
        if (Files.exists(candidate)) {
            jekaShellCmd = candidate;
        } else {
            jekaShellCmd = Paths.get("core").resolve(relPath).toAbsolutePath().normalize();
            AssertUtils.state(Files.exists(jekaShellCmd), "Cannot find Jeka shell %s", jekaShellCmd);
        }
    }

    public Path getJekaShellPath() {
        return jekaShellCmd;
    }

    public void setJacoco(Path agent, Path report) {
        jacocoAgentPath = agent.toAbsolutePath().normalize();
        jacocoReportFile = report.toAbsolutePath().normalize();
    }

    void runWithBaseDirJekaShell(Path baseDir, String cmdLine) {
        runJeka(true, baseDir, cmdLine);
    }

    JkProcess prepareWithBaseDirJekaShell(Path baseDir, String cmdLine) {
       return prepareJeka(true, baseDir, cmdLine);
    }

    void runWithDistribJekaShell(Path baseDir, String cmdLine) {
        runJeka(false, baseDir, cmdLine);
    }

    JkProcess prepareJeka(boolean useBaseDirJeka, Path baseDir, String cmdLine) {
        Path cmd = useBaseDirJeka ? baseDir.resolve(scriptName()) : jekaShellCmd;
        boolean usePowerShell = SystemUtils.IS_WINDOWS && useBaseDirJeka;
        if (usePowerShell) {
            cmd = Paths.get("powershell.exe");
        }
        boolean showOutput = JkLog.isVerbose();
        //boolean showOutput = true;
        String javaVersion = "21";
        JkProcess process = JkProcess.of(cmd.toString())
                .setWorkingDir(baseDir)
                .setDestroyAtJvmShutdown(true)
                .setLogCommand(false)
                .setLogWithJekaDecorator(showOutput)
                .setCollectStdout(!showOutput)
                .setCollectStderr(!showOutput)
                .setFailOnError(true)
                .addParamsIf(!cmdLine.contains("-Djeka.java.version="), "-Djeka.java.version=" + javaVersion)
                .addParams(StringUtils.parseCommandline(cmdLine))
                //.inheritJkLogOptions()
                .addParams("--stacktrace")


                // set explicitly jeka-core.jar to use, otherwise it may fetch a Jeka version from maven
                // if jeka.properties contains a jeka.version prop, has it happens when scaffolding.
                .addEnv("jeka.distrib.location", jekaShellCmd.toAbsolutePath().getParent().normalize().toString());

        if (usePowerShell) {
            // As jeka.bat does: without -File, PowerShell parses the arguments as PowerShell code, and splits
            // '-Djeka.java.version=25' at the first dot.
            process.addParamsAt(1, "-ExecutionPolicy", "ByPass", "-File", baseDir.resolve("jeka.ps1").toString());
        }

        // Add jacoco agent for gathering test coverage info
        if (jacocoAgentPath != null) {
            String arg = "-javaagent:" + jacocoAgentPath + "=destfile=" + jacocoReportFile + ",append=true";
            process.addEnv("JEKA_OPTS", arg);
        }
        return process;
    }

    void runJeka(boolean useBaseDirJeka, Path baseDir, String cmdLine) {
        JkLog.startTask("Run in [%s]: jeka %s", baseDir, cmdLine);
        prepareJeka(useBaseDirJeka, baseDir, cmdLine).exec();
        JkLog.endTask();
    }

    private static String scriptName() {
        return SystemUtils.IS_WINDOWS ? "jeka.bat" : "jeka";
    }

}
