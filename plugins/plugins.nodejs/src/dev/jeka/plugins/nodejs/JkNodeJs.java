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

package dev.jeka.plugins.nodejs;

import dev.jeka.core.api.depmanagement.JkDepSuggest;
import dev.jeka.core.api.file.JkPathFile;
import dev.jeka.core.api.file.JkZipTree;
import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.system.JkProcess;
import dev.jeka.core.api.utils.JkUtilsPath;
import dev.jeka.core.api.utils.JkUtilsString;
import dev.jeka.core.api.utils.JkUtilsSystem;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;

/**
 * Runs <i>npm</i> and <i>npx</i> commands with a given Node.js distribution. When created from a version, the
 * distribution is downloaded from nodejs.org into the JeKa cache on first use.
 */
public class JkNodeJs {

    /** The Node.js version used by default. */
    public static final String DEFAULT_NODE_VERSION = "26.14.0";

    private static final String DOWNLOAD_BASE_URL = "https://nodejs.org/dist/";

    // Directory of NodeJs distribution
    private Path installDir;

    private String version = DEFAULT_NODE_VERSION;

    private Path workingDir = Paths.get("");

    private boolean showOutput;

    private JkNodeJs(Path installDir) {
        this.installDir = installDir;
    }

    /**
     * Creates a {@link JkNodeJs} using the Node.js distribution installed in the specified directory.
     * @param nodeJsInstallDir The Node.js installation directory
     */
    public static JkNodeJs of(Path nodeJsInstallDir) {
        return new JkNodeJs(nodeJsInstallDir);
    }

    /**
     * Creates a {@link JkNodeJs} using the specified Node.js version.
     * <p>
     * JeKa caches Node.js distributions in its cache directory. If the specified version is not
     * in the cache, it is downloaded on first use.
     *
     * @param version The Node.js version to use.
     */
    public static JkNodeJs ofVersion(
            @JkDepSuggest(versionOnly = true, hint = "20.10.0,18.19.0,16.20.2") String version) {
        JkNodeJs result = of(null);
        result.version = version;
        return result;
    }

    /**
     * Creates a {@link JkNodeJs} using {@link #DEFAULT_NODE_VERSION}.
     * @see #ofVersion(String)
     */
    public static JkNodeJs ofDefaultVersion() {
        return ofVersion(DEFAULT_NODE_VERSION);
    }

    /**
     * Sets the directory where {@link #npm(String, Object...)} and {@link #npx(String, Object...)} run.
     * Defaults to the current directory.
     */
    public JkNodeJs setWorkingDir(Path workingDir) {
        this.workingDir = workingDir;
        return this;
    }

    /**
     * Sets whether the output of npm and npx commands is displayed. Whatever this setting, it is displayed in
     * verbose mode.
     */
    public JkNodeJs setShowOutput(boolean showOutput) {
        this.showOutput = showOutput;
        return this;
    }

    /**
     * Returns the directory where npm and npx commands run.
     */
    public Path getWorkingDir() {
        return workingDir;
    }

    /**
     * Returns the Node.js version used when no installation directory is specified.
     */
    public String getVersion() {
        return version;
    }

    /**
     * Executes the specified npm command line.
     * @param commandLine The arguments of the <i>npm</i> command, without 'npm' itself. It is a format string,
     *                    as for {@link String#format(String, Object...)}.
     * @param items The arguments of the format string.
     * @throws IllegalStateException if the command fails.
     */
    public JkNodeJs npm(String commandLine, Object... items) {
        String cmd = JkUtilsSystem.IS_WINDOWS ? "npm.cmd" : "bin/npm";
        String[] params = JkUtilsString.parseCommandline(String.format(commandLine, items));
        createProcess(cmd).addParams(params).exec();
        return this;
    }

    /**
     * Executes the specified npx command line.
     * @param commandLine The arguments of the <i>npx</i> command, without 'npx' itself. It is a format string,
     *                    as for {@link String#format(String, Object...)}.
     * @param items The arguments of the format string.
     * @throws IllegalStateException if the command fails.
     */
    public JkNodeJs npx(String commandLine, Object... items) {
        String cmd = JkUtilsSystem.IS_WINDOWS ? "npx.cmd" : "bin/npx";
        String[] params = JkUtilsString.parseCommandline(String.format(commandLine, items));
        createProcess(cmd).addParams(params).exec();
        return this;
    }

    /**
     * Executes the specified npm or npx command line.
     * @param commandLine The command line, starting with either 'npm' or 'npx'.
     * @throws IllegalArgumentException if the command line starts with neither 'npm' nor 'npx'.
     */
    public JkNodeJs exec(String commandLine) {
        String command = JkUtilsString.substringBeforeFirst(commandLine," ").trim();
        String args = JkUtilsString.substringAfterFirst(commandLine," ").trim();
        if ("npm".equals(command)) {
            return npm(args);
        } else if ("npx".equals(command)) {
            return npx(args);
        } else {
            throw new IllegalArgumentException("For nodeJs, command line should start with either 'npm' nor 'npx'. Was '"
                    + commandLine + "'");
        }
    }

    private synchronized Path installDir() {
        if (installDir == null) {
            installDir = getDistribPath(version);
            if (!isBinaryPresent(installDir)) {
                download(version);
            }
        }
        return installDir;
    }

    private JkProcess createProcess(String cmdName) {
        String path = System.getenv("PATH");
        Path commandFile = installDir().resolve(cmdName);
        Path nodeDir = commandFile.getParent();
        String pathVar = nodeDir.toString() + File.pathSeparator + path;
        return JkProcess.of(commandFile)
                .setWorkingDir(workingDir)
                .setFailOnError(true)
                .setLogCommand(JkLog.isDebug())
                .setInheritIO(false)
                .setLogWithJekaDecorator(showOutput || JkLog.isVerbose())
                .setEnv("PATH", pathVar);
    }

    private static boolean isBinaryPresent(Path installDir) {
        if (JkUtilsSystem.IS_WINDOWS) {
            return Files.exists(installDir.resolve("npm.cmd"));
        }
        return Files.exists(installDir.resolve("bin/npm"));
    }

    private static void download(String version) {
        JkPathFile tempZip = JkPathFile.of(JkUtilsPath.createTempFile("nodejs-downloded", ""));
        String url = constructDownloadUrl(version);
        JkLog.verbose("Downloading %s...", url);
        tempZip.fetchContentFrom(constructDownloadUrl(version));
        Path distribPath = getDistribPath(version);
        JkLog.verbose("unpack %s to %s", url, distribPath);
        if (JkUtilsSystem.IS_WINDOWS) {
            try (JkZipTree zipTree = JkZipTree.of(tempZip.get())) {
                zipTree.goTo(nodeArchiveFolderName(version)).copyTo(distribPath, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                JkUtilsPath.deleteFile(tempZip.get());
            }
        } else {
            Path distribParent = distribPath.getParent();
            JkUtilsPath.createDirectories(distribParent);
            JkProcess.of("tar", "-xf", tempZip.toString(), "-C", distribParent.toString())
                    .setLogCommand(true)
                    .run();
            Path extractDir = distribParent.resolve(nodeArchiveFolderName(version));
            try {
                Files.move(extractDir, extractDir.resolveSibling(version), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            JkUtilsPath.deleteFile(tempZip.get());
        }
    }

    private static String constructDownloadUrl(String version) {
        String baseUrl = DOWNLOAD_BASE_URL + "v" + version + "/" + nodeArchiveFolderName(version);
        if (JkUtilsSystem.IS_WINDOWS) {
            return baseUrl + ".zip";
        }
        return baseUrl + ".tar.gz";
    }

    private static String nodeArchiveFolderName(String version) {
        String baseName = "node-v" + version + "-";
        if (JkUtilsSystem.IS_WINDOWS) {
            baseName = baseName + "win-";
            String arch = JkUtilsSystem.getProcessor().is64Bit() ? "x64" : "x86";
            return baseName + arch;
        } else if (JkUtilsSystem.IS_MACOS) {
            baseName = baseName + "darwin-";
            String arch = JkUtilsSystem.getProcessor().isAarch64() ? "arm64" : "x64";
            return baseName + arch;
        } else if (JkUtilsSystem.IS_LINUX) {
            baseName = baseName + "linux-";
            String arch = JkUtilsSystem.getProcessor().isAarch64() ? "arm64" : "x64";
            return baseName + arch;
        } else {
            throw new IllegalStateException("Unknown operating system " + System.getProperty("os.name"));
        }
    }

    private static Path getDistribPath(String version) {
        return JkLocator.getCacheDir().resolve("nodejs").resolve(version);
    }

}
