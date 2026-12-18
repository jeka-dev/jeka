/*
 * Copyright 2014-2024  the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package dev.jeka.core.internal.scaffold;

import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.internal.utils.PathUtils;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;

/**
 * Copies the <i>jeka.ps1</i> and <i>jeka</i> shell scripts of the JeKa installation to a base directory.
 */
public final class ShellScripts {

    private static final String JEKA_PS1 = "jeka.ps1";

    private ShellScripts() {
    }

    /**
     * Copies the shell scripts of the JeKa installation to the specified folder.
     *
     * @param replaceExisting <code>false</code> to keep the scripts already present.
     */
    public static void copy(Path baseDir, boolean replaceExisting) {
        copy(JkLocator.getJekaHomeDir(), baseDir, replaceExisting);
    }

    static void copy(Path jekaHomeDir, Path baseDir, boolean replaceExisting) {
        final Path jekaBat = jekaHomeDir.resolve(JEKA_PS1);
        if (Files.exists(jekaBat) && (replaceExisting || !keepExisting(baseDir.resolve(JEKA_PS1)))) {
            JkLog.verbose("Create jeka.ps1 file");
            PathUtils.copy(jekaBat, baseDir.resolve(JEKA_PS1), StandardCopyOption.REPLACE_EXISTING);
        }
        Path jekaShell = jekaHomeDir.resolve("jeka");
        if (Files.isDirectory(jekaShell)) {
            JkLog.warn("%s directory is still present. Cannot create jeka shell file in base directory.", jekaShell);
        } else if (Files.exists(jekaShell) && (replaceExisting || !keepExisting(baseDir.resolve("jeka")))) {
            JkLog.verbose("Create jeka shell file");
            Path baseDirJekaShell = baseDir.resolve("jeka");
            PathUtils.copy(jekaShell, baseDirJekaShell, StandardCopyOption.REPLACE_EXISTING);
            setScriptMode(baseDirJekaShell);
        }
    }

    private static boolean keepExisting(Path file) {
        if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
            return false;
        }
        JkLog.info("Keep existing %s", file.toAbsolutePath().normalize());
        return true;
    }

    // The mode Git gives to executable files, whatever the mode of the installed script
    private static void setScriptMode(Path file) {
        if (!file.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            return;
        }
        try {
            Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rwxr-xr-x"));  // NOSONAR: the mode Git gives executables
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
