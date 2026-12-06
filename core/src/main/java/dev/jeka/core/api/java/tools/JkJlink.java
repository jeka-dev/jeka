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


import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.system.JkProcess;
import dev.jeka.core.api.utils.JkUtilsJdk;
import dev.jeka.core.api.utils.JkUtilsSystem;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Supplier;

/**
 * Runs the <code>jlink</code> tool, which assembles a custom Java runtime image from a set of modules.
 */
public final class JkJlink {

    private static final String EXEC_NAME = "jlink" + (JkUtilsSystem.IS_WINDOWS ? ".exe" : "");

    private static final Path EXEC_PATH = Paths.get(System.getProperty("java.home")).resolve("bin").resolve(EXEC_NAME);

    private final Path execPath;

    private final List<Supplier<List<String>>> options =  new ArrayList<>();

    private JkJlink(Path execPath) {
        this.execPath = execPath;
    }

    /**
     * Creates an instance running the <code>jlink</code> of the running JDK.
     */
    public static JkJlink of() {
        return new JkJlink(EXEC_PATH);
    }

    /**
     * Creates an instance running the specified <code>jlink</code> executable.
     */
    public static JkJlink of(Path execPath) {
        return new JkJlink(execPath);
    }

    /**
     * Creates an instance running the <code>jlink</code> of a JDK of the specified version and distribution,
     * downloaded if needed.
     */
    public static JkJlink ofJavaVersion(String javaVersion, String distribution) {
        Path jdkPath = JkUtilsJdk.getJdk(distribution, javaVersion);
        return new JkJlink(jdkPath.resolve("bin").resolve(EXEC_NAME));
    }

    private List<String> toOptions() {
        return options.stream()
                .flatMap(supplier -> supplier.get().stream())
                .toList();
    }

    /**
     * Adds options to pass to <code>jlink</code>, typically an option name followed by its values.
     */
    public JkJlink addOptions(String... options) {
        this.options.add(new ArrayOpts(options));
        return this;
    }

    /**
     * Runs <code>jlink</code> with the options added to this instance, printing its output to the console.
     */
    public void run() {
        JkLog.info("Running jlink with options:");
        options.forEach(option -> JkLog.info(String.join(" ", option.get())));
        JkProcess.of(execPath)
                .addParams(toOptions())
                .setInheritIO(true)
                .exec();
    }

    /**
     * Prints the help of <code>jlink</code> to the console.
     */
    public void printHelp() {
        JkProcess.of(execPath)
                .addParams("--help")
                .setInheritIO(true)
                .exec();
    }


    private record ArrayOpts(String[] opts) implements Supplier<List<String>> {

        @Override
        public List<String> get() {
            return Arrays.asList(opts);
        }
    }
}
