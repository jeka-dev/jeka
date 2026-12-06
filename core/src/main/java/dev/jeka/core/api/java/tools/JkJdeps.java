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

package dev.jeka.core.api.java.tools;


import dev.jeka.core.api.file.JkPathSequence;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.system.JkProcess;
import dev.jeka.core.api.utils.JkUtilsJdk;
import dev.jeka.core.api.utils.JkUtilsSystem;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Runs the <code>jdeps</code> tool, which analyzes the dependencies of Java classes, mainly to find the JDK
 * modules a jar needs.
 */
public final class JkJdeps {

    private static final String EXEC_NAME = "jdeps" + (JkUtilsSystem.IS_WINDOWS ? ".exe" : "");

    private static final Path EXEC_PATH = Paths.get(System.getProperty("java.home")).resolve("bin").resolve(EXEC_NAME);

    private final Path execPath;

    private final List<String> options =  new LinkedList<>();

    private String multiRelease = "base";

    private JkJdeps(Path execPath) {
        this.execPath = execPath;
    }

    /**
     * Creates an instance running the <code>jdeps</code> of the running JDK.
     */
    public static JkJdeps of() {
        return new JkJdeps(EXEC_PATH);
    }

    /**
     * Creates an instance running the specified <code>jdeps</code> executable.
     */
    public static JkJdeps of(Path execPath) {
        return new JkJdeps(execPath);
    }

    /**
     * Creates an instance running the <code>jdeps</code> of a JDK of the specified version and distribution,
     * downloaded if needed.
     */
    public static JkJdeps ofJavaVersion(String javaVersion, String distribution) {
        Path jdkPath = JkUtilsJdk.getJdk(distribution, javaVersion);
        return new JkJdeps(jdkPath.resolve("bin").resolve(EXEC_NAME));
    }

    /**
     * Sets the version of the classes to analyze in multi-release jars, as '21'. Default is 'base',
     * which ignores the classes specific to Java versions, and so the modules they use.
     */
    public JkJdeps setMultiRelease(String multiRelease) {
        this.multiRelease = multiRelease;
        return this;
    }

    /**
     * Adds options to pass to <code>jdeps</code> when calling {@link #run()}.
     */
    public JkJdeps addOptions(String... options) {
        this.options.addAll(Arrays.asList(options));
        return this;
    }

    /**
     * Runs <code>jdeps</code> with the options added to this instance, printing its output to the console.
     */
    public void run() {
        options.forEach(JkLog::info);
        JkProcess.of(execPath)
                .addParams(options)
                .setInheritIO(true)
                .exec();
    }

    /**
     * Returns the names of the JDK modules the specified jar depends on, as given by
     * <code>jdeps --print-module-deps</code>. Missing dependencies are ignored.
     *
     * @param modulePaths The jars the specified jar depends on, passed as module path and classpath.
     */
    public List<String> getModuleDeps(Path jar, JkPathSequence modulePaths) {
        JkLog.verbose("Running jdeps with options:");
        options.forEach(JkLog::verbose);
        return Arrays.stream(JkProcess.of(execPath)
                .addParamsIf(!JkLog.isVerbose(), "-quiet")
                .addParams("--ignore-missing-deps")
                .addParams("--multi-release", multiRelease)  // otherwise, jdeps fails on multi-release jars
                .addParamsIf(!modulePaths.isEmpty(), "--module-path", modulePaths.toPath())
                .addParamsIf(!modulePaths.isEmpty(), "--class-path", modulePaths.toPath())
                .addParams(options)
                .addParams("--print-module-deps", jar.toString())

                .setLogCommand(JkLog.isVerbose())
                .setCollectStdout(JkLog.isVerbose())
                .setCollectStdout(true)
                .exec()
                .getStdoutAsString().split(","))
                .toList().stream()
                    .map(String::strip)  // jdeps ends its output with '\r\n' on Windows
                    .toList();
    }

    /**
     * Prints the help of <code>jdeps</code> to the console.
     */
    public void printHelp() {
        JkProcess.of(execPath)
                .addParams("--help")
                .setInheritIO(true)
                .exec();
    }

}
