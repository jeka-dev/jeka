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

package dev.jeka.core.api.tooling.maven;

import dev.jeka.core.api.marshalling.xml.JkDomDocument;
import dev.jeka.core.api.system.JkAbstractProcess;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.system.JkProcess;
import dev.jeka.core.api.utils.JkUtilsSystem;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.function.Predicate;

/**
 * Process wrapping the Maven command. It runs the Maven wrapper of the working dir when present,
 * the <code>mvn</code> command of the PATH otherwise.
 *
 * @author Jerome Angibaud
 */
public final class JkMvn extends JkAbstractProcess<JkMvn> {

    /**
     * Maven argument to run in debug (verbose) mode.
     */
    public static final String VERBOSE_ARG = "-X";

    /**
     * Maven argument to force the update of snapshots and releases.
     */
    public static final String FORCE_UPDATE_ARG = "-U";

    private static final Path USER_HOME = Paths.get(System.getProperty("user.home"));

    /**
     * Path of the user Maven dir (<code>~/.m2</code>), holding the user settings and the local repository.
     */
    public static final Path USER_M2_DIR = USER_HOME.resolve(".m2");

    private JkMvn(Path workingDir) {
        super();
    }

    private JkMvn(JkMvn other) {
        super(other);
    }

    /**
     * Creates a Maven process running in the specified working dir.
     *
     * @throws IllegalStateException if neither a Maven wrapper nor <code>mvn</code> is found.
     */
    public static JkMvn of(Path workingDir) {
        return new JkMvn(workingDir).setWorkingDir(workingDir).addParams(mvnCmd(workingDir));
    }

    /**
     * Returns the path of the local Maven repository. It is always <code>~/.m2/repository</code>:
     * a location set in <code>settings.xml</code> is not taken into account.
     */
    public static Path getM2LocalRepo() {
        return USER_M2_DIR.resolve("repository");  // TODO naive implementation : handle settings.xml
    }

    /**
     * Returns the XML document of the user Maven settings file, or <code>null</code> if the file does not exist.
     */
    public static JkDomDocument settingsXmlDoc() {
        Path file = USER_M2_DIR.resolve("settings.xml");
        if (!Files.exists(file)) {
            return null;
        }
        return JkDomDocument.parse(file);
    }

    @Override
    protected JkMvn copy() {
        return new JkMvn(this);
    }

    /**
     * Returns a new {@link JkProcess} running the Maven command in the working dir, logging its command.
     */
    public JkProcess mvnProcess() {
        return JkProcess.of(mvnCmd(this.getWorkingDir()))
                .setLogCommand(true)
                .setLogWithJekaDecorator(true);
    }

    // TODO handle mvn wrapper
    private static String mvnCmd(Path workingDir) {
        return mvnCmd(workingDir, JkUtilsSystem.IS_WINDOWS, JkMvn::exist);
    }

    // Non-private for testing
    static String mvnCmd(Path workingDir, boolean windows, Predicate<String> exist) {
        if (windows) {
            if (Files.exists(workingDir.resolve("mvnw.cmd"))) {
                return "mvnw.cmd";
            }
            if (exist.test("mvn.bat")) {
                return "mvn.bat";
            }
            if (exist.test("mvn.cmd")) {
                return "mvn.cmd";
            }
            throw mavenNotFound(workingDir);
        }

        // non windows
        if (Files.exists(workingDir.resolve("mvnw"))) {
            return "./mvnw";
        }
        if (exist.test("mvn")) {
            return "mvn";
        }
        throw mavenNotFound(workingDir);
    }

    private static IllegalStateException mavenNotFound(Path workingDir) {
        return new IllegalStateException(String.format("This command needs Maven: no 'mvn' found in the PATH, "
                + "nor Maven wrapper in %s.", workingDir.toAbsolutePath().normalize()));
    }

    private static boolean exist(String mvnCmd) {
        String command = mvnCmd + " -version";
        try {
            final int result = Runtime.getRuntime().exec(command).waitFor();
            return result == 0;
        } catch (final Exception e) {  //NOSONAR
            JkLog.verbose("Error while executing command '%s' : %s", command, e.getMessage());
            return false;
        }
    }

}
