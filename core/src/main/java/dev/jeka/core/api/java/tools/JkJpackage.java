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
import dev.jeka.core.api.java.JkJdkCache;
import dev.jeka.core.internal.utils.PathUtils;
import dev.jeka.core.internal.utils.SystemUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;

/**
 * Runs the <code>jpackage</code> tool, which packages a Java application as a native installer or
 * application image.
 */
public final class JkJpackage {

    private static final String EXEC_NAME = "jpackage" + (SystemUtils.IS_WINDOWS ? ".exe" : "");

    private static final Path EXEC_PATH = Paths.get(System.getProperty("java.home")).resolve("bin").resolve(EXEC_NAME);

    private final Path execPath;

    private final List<OptionGroup> options =  new ArrayList<>();

    private JkJpackage(Path execPath) {
        this.execPath = execPath;
    }

    /**
     * Creates an instance running the <code>jpackage</code> of the running JDK.
     */
    public static JkJpackage of() {
        return new JkJpackage(EXEC_PATH);
    }

    /**
     * Creates an instance running the specified <code>jpackage</code> executable.
     */
    public static JkJpackage of(Path execPath) {
        return new JkJpackage(execPath);
    }

    /**
     * Creates an instance running the <code>jpackage</code> of a JDK of the specified version and distribution,
     * downloaded if needed.
     */
    public static JkJpackage ofJavaVersion(String javaVersion, String distribution) {
        Path jdkPath = JkJdkCache.getJdk(distribution, javaVersion);
        return new JkJpackage(jdkPath.resolve("bin").resolve(EXEC_NAME));
    }



    private List<String> toOptions() {
        return options.stream()
                .flatMap(optionGroup -> optionGroup.toList().stream())
                .toList();
    }

    /**
     * Adds an option to pass to <code>jpackage</code>: the option name followed by its values, if any
     * (e.g. <code>"--dest", "build/app"</code>).
     */
    public JkJpackage addOptions(String... options) {
        this.options.add(OptionGroup.of(options));
        return this;
    }

    /**
     * Runs <code>jpackage</code> with the options added to this instance, printing its output to the console.
     */
    public void run() {
        JkLog.info("Running jpackage %s with options:", execPath);
        options.forEach(option -> JkLog.info(String.join(" ", option.toList())));
        JkProcess.of(execPath)
                .addParams(toOptions())
                .setInheritIO(true)
                .exec();
    }

    /**
     * Returns the values passed with the specified option. Returns an optional holding an empty list if the
     * option was specified without any value, and an empty optional if the option is not present.
     *
     * @param optionName The option name, such as "--dest".
     */
    public Optional<List<String>> findOptionValues(String optionName) {
        return options.stream()
                .filter(optionGroup -> optionName.equals(optionGroup.name))
                .map(OptionGroup::values)
                .findFirst();
    }

    /**
     * Prints the help of <code>jpackage</code> to the console.
     */
    public void printHelp() {
        JkProcess.of(execPath)
                .setLogCommand(JkLog.isVerbose())
                .addParams("--help")
                .setInheritIO(true)
                .exec();
    }


    private record OptionGroup(String name, List<String> values) {

        static OptionGroup of(String... args) {
            if (args.length == 1) {
                return new OptionGroup(args[0], List.of());
            }
            return new OptionGroup(args[0], Arrays.asList(args).subList(1, args.length));
        }

        List<String> toList() {
            List<String> result = new LinkedList<>();
            result.add(name);
            result.addAll(values);
            return result;
        }
    }

    /**
     * Deletes the application directory a previous run left at the destination, as <code>jpackage</code> fails if
     * it already exists. Only acts for the <code>app-image</code> type, on the <code>[dest]/[name].app</code>
     * directory (macOS layout).
     */
    public void prepareOutputDir() {
        String typeOption = getOptionValue("--type");

        // On macOs the destination folder for the package app is expected to not already exist.
        if ("app-image".equals(typeOption)) {
            Path dest = getOptionValue("--dest") == null ? Paths.get("") : Paths.get(getOptionValue("--dest"));
            String appName = getOptionValue("--name");
            if (appName == null) {
                JkLog.warn("jpackage --name option not specified");
                return;
            }
            Path destAppDir = dest.resolve(appName + ".app");
            if (Files.exists(destAppDir)) {
                JkLog.verbose("Clean %s app directory", destAppDir);
                PathUtils.deleteQuietly(destAppDir, true);
            }
        }
    }

    private String getOptionValue(String optionName) {
        return findOptionValues(optionName)
                .filter(list -> !list.isEmpty())
                .map(List::getFirst)
                .orElse(null);
    }



}
