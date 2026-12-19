/*
 * Copyright 2014-2024  the original author or authors.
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

package dev.jeka.core.api.system;

import dev.jeka.core.internal.utils.AssertUtils;
import dev.jeka.core.internal.utils.PathUtils;
import dev.jeka.core.internal.utils.StringUtils;
import dev.jeka.core.internal.utils.SystemUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedList;
import java.util.List;

/**
 * A process to execute on the system: a command and its parameters, with configuration inherited from
 * {@link JkAbstractProcess} (working directory, environment, output collection...).
 * <p>
 * Mutable: a build-structure object, configured in place with its <code>set…</code> and <code>add…</code> methods,
 * which return this object (see {@linkplain dev.jeka.core.api the rule of the API}).
 */
public class JkProcess extends JkAbstractProcess<JkProcess> {

    /**
     * Creates an empty process. Subclasses use it, others use the factory methods.
     */
    protected JkProcess() {}

    /**
     * Creates a copy of the specified process.
     */
    protected JkProcess(JkProcess other) {
        super(other);
    }

    @Override
    protected JkProcess copy() {
        return new JkProcess(this);
    }

    /**
     * Creates a <code>JkProcess</code> from the specified command followed by its parameters.
     */
    public static JkProcess of(String... parameters) {
        return new JkProcess().addParams(parameters);
    }

    /**
     * Creates a new {@link JkProcess} object using the specified command path and parameters.
     *
     * @param commandPath The path to the command to be executed.
     * @param parameters  The parameters to be passed to the command.
     * @return A new {@link JkProcess} instance configured with the specified command and parameters.
     */
    public static JkProcess of(Path commandPath, String... parameters) {
        return new JkProcess()
                .addParams(commandPath.toString())
                .addParams(parameters);
    }



    /**
     * Creates a new {@link JkProcess} object using the specified command line.
     *
     * @param commandLine The command line to execute, as a format string (see {@link String#format}). It is split
     *                    into arguments on spaces, as a shell does.
     * @param tokens The arguments of the format string.
     */
    public static JkProcess ofCmdLine(String commandLine, String ...tokens) {
        String[] params = StringUtils.parseCommandline(String.format(commandLine, (Object[]) tokens));
        AssertUtils.argument(params.length > 0, "Cannot accept empty command line.");
        return of(params);
    }

    /**
     * Creates a new {@link JkProcess} object with the appropriate command based on the operating system.
     *
     * @param windowsCommand The command to be executed on Windows.
     * @param unixCommand    The command to be executed on Unix-like systems.
     * @param parameters     The parameters to be passed to the command.
     */
    public static JkProcess ofWinOrUx(String windowsCommand, String unixCommand,
            String... parameters) {
        final String cmd = SystemUtils.IS_WINDOWS ? windowsCommand : unixCommand;
        List<String> effectiveParams = new LinkedList<>();
        effectiveParams.add(cmd);
        effectiveParams.addAll(Arrays.asList(parameters));
        return of(effectiveParams.toArray(new String[0]));
    }

    /**
     * Creates a <code>JkProcess</code> running the specified tool of the current JDK (e.g. 'javac') with the
     * specified parameters.
     *
     * @throws IllegalArgumentException if the tool is not found in the JDK.
     */
    public static JkProcess ofJavaTool(String javaTool, String... parameters) {
        Path candidate = CURRENT_JAVA_DIR;
        final boolean exist = findTool(candidate, javaTool);
        if (!exist) {
            candidate = CURRENT_JAVA_DIR.getParent().getParent().resolve("bin");
            if (!findTool(candidate, javaTool)) {
                throw new IllegalArgumentException("No tool " + javaTool + " found neither in "
                        + CURRENT_JAVA_DIR + " nor in "
                        + candidate);
            }
        }
        final String command = candidate.toAbsolutePath().normalize().resolve(javaTool).toString();
        List<String> effectiveParams = new LinkedList<>();
        effectiveParams.add(command);
        effectiveParams.addAll(Arrays.asList(parameters));
        return of(effectiveParams.toArray(new String[0]));
    }

    private static boolean findTool(Path dir, String name) {
        if (!Files.exists(dir)) {
            return false;
        }
        for (final Path file : PathUtils.listDirectChildren(dir)) {
            if (Files.isDirectory(file)) {
                continue;
            }
            if (file.getFileName().toString().equals(name)) {
                return true;
            }
            final String fileToolName = StringUtils.substringBeforeLast(file.getFileName().toString(), ".");
            if (fileToolName.equals(name)) {
                return true;
            }
        }
        return false;
    }

}
