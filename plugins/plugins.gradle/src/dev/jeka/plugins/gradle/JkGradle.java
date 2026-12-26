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

package dev.jeka.plugins.gradle;

import dev.jeka.core.api.system.JkAbstractProcess;
import dev.jeka.core.internal.utils.SystemUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * A process running Gradle, with the Gradle wrapper of the working directory if it exists, otherwise with the
 * <code>gradle</code> command of the PATH.
 */
public final class JkGradle extends JkAbstractProcess<JkGradle> {

    /** Gradle argument to log at debug level. */
    public static final String VERBOSE_ARG = "--debug";

    /** Gradle argument to print the stack trace of errors. */
    public static final String STACKTRACE_ARG = "--stacktrace";

    private static final Path USER_HOME = Paths.get(System.getProperty("user.home"));

    /**
     * The user Gradle directory (<code>~/.gradle</code>), holding caches and configuration.
     */
    public static final Path USER_GRADLE_DIR = USER_HOME.resolve(".gradle");

    private JkGradle() {
        super();
    }

    private JkGradle(JkGradle other) {
        super(other);
    }

    /**
     * Creates a Gradle process running in the specified working directory.
     * It uses the Gradle wrapper script of this directory if present, otherwise the <code>gradle</code> command.
     */
    public static JkGradle of(Path workingDir) {
        return new JkGradle().setWorkingDir(workingDir).addParams(gradleCmd(workingDir));
    }

    @Override
    protected JkGradle copy() {
        return new JkGradle(this);
    }

    // The wrapper if present, otherwise the 'gradle' of the PATH
    static String gradleCmd(Path workingDir) {
        if (SystemUtils.IS_WINDOWS) {
            // Absolute: Windows looks for a relative command in the directory JeKa is launched from, not in workingDir
            // The extension of 'gradle.bat' is needed: Windows only completes a command with '.exe'
            Path wrapper = workingDir.resolve("gradlew.bat").toAbsolutePath().normalize();
            return Files.exists(wrapper) ? wrapper.toString() : "gradle.bat";
        }
        return Files.exists(workingDir.resolve("gradlew")) ? "./gradlew" : "gradle";
    }

}
