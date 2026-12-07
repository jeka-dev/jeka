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
import dev.jeka.core.api.marshalling.xml.JkDomElement;
import dev.jeka.core.api.system.JkAbstractProcess;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.system.JkProcess;
import dev.jeka.core.api.utils.JkUtilsString;
import dev.jeka.core.api.utils.JkUtilsSystem;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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

    private static final Pattern ENV_VARIABLE = Pattern.compile("\\$\\{env\\.([^}]+)}");

    private JkMvn() {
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
        return new JkMvn().setWorkingDir(workingDir).addParams(mvnCmd(workingDir));
    }

    /**
     * Returns the path of the local Maven repository, as Maven finds it: the <code>maven.repo.local</code> system
     * property if set, otherwise the <code>localRepository</code> element of <code>~/.m2/settings.xml</code>,
     * otherwise <code>~/.m2/repository</code>. In <code>settings.xml</code>, <code>${user.home}</code> and
     * <code>${env.NAME}</code> are replaced by their values.
     */
    public static Path getM2LocalRepo() {
        return localRepo(System.getProperty("maven.repo.local"), USER_M2_DIR.resolve("settings.xml"), USER_HOME,
                System::getenv);
    }

    // Non-private for testing
    static Path localRepo(String mavenRepoLocalProp, Path settingsFile, Path userHome,
                          UnaryOperator<String> env) {
        if (!JkUtilsString.isBlank(mavenRepoLocalProp)) {
            return Paths.get(mavenRepoLocalProp.trim());
        }
        String settingsValue = localRepositoryOf(settingsFile);
        if (!JkUtilsString.isBlank(settingsValue)) {
            String value = settingsValue.trim().replace("${user.home}", userHome.toString());
            Matcher matcher = ENV_VARIABLE.matcher(value);
            StringBuilder result = new StringBuilder();
            while (matcher.find()) {
                String envValue = env.apply(matcher.group(1));
                matcher.appendReplacement(result, Matcher.quoteReplacement(envValue == null ? "" : envValue));
            }
            matcher.appendTail(result);
            return Paths.get(result.toString());
        }
        return userHome.resolve(".m2").resolve("repository");
    }

    // Returns null if the file or the element does not exist, or if the file can't be read
    private static String localRepositoryOf(Path settingsFile) {
        if (!Files.isRegularFile(settingsFile)) {
            return null;
        }
        try {
            JkDomElement localRepositoryEl = JkDomDocument.parse(settingsFile).root().child("localRepository");
            return localRepositoryEl == null ? null : localRepositoryEl.text();
        } catch (RuntimeException e) {
            JkLog.warn("Cannot read %s: %s. Use the default local repository.", settingsFile, e.getMessage());
            return null;
        }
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
