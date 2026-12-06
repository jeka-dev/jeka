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

package dev.jeka.core.api.utils;

import dev.jeka.core.api.file.JkPathFile;
import dev.jeka.core.api.file.JkZipTree;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.system.JkProcess;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Enumeration;
import java.util.LinkedList;
import java.util.List;
import java.util.jar.JarFile;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;


/**
 * Low-level utility methods to deal with zip files.
 */
public final class JkUtilsZip {

    private JkUtilsZip() {
    }

    /**
     * Returns all the entries of the specified zip file.
     */
    @SuppressWarnings("unchecked")
    public static List<ZipEntry> getZipEntries(ZipFile zipFile) {
        final List<ZipEntry> result = new LinkedList<>();
        final Enumeration<ZipEntry> en = (Enumeration<ZipEntry>) zipFile.entries();
        while (en.hasMoreElements()) {
            result.add(en.nextElement());
        }
        return result;
    }

    /**
     * Opens the specified file as a {@link ZipFile}, throwing an unchecked exception on failure.
     */
    public static ZipFile getZipFile(File file) {
        try {
            return new ZipFile(file);
        } catch (final Exception e) {
            throw JkUtilsThrowable.unchecked(e);
        }
    }

    /**
     * Opens the specified file as a {@link JarFile}, throwing an {@link UncheckedIOException} on failure.
     */
    public static JarFile jarFile(Path path) {
        try {
            return new JarFile(path.toFile());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Downloads the zip file at the specified URL and extracts its content into the target folder,
     * replacing existing files.
     *
     * @param url The URL of the zip file.
     * @param zipSubPath The folder inside the zip file to extract. Pass <code>null</code> or an empty string to
     *                   extract the whole zip file.
     * @param target The folder where the files are extracted.
     */
    public static void unzipUrl(String url, String zipSubPath, Path target) {
        Path temp = JkPathFile.ofTemp("jk-unzip", ".zip").fetchContentFrom(url).get();
        try (JkZipTree zip = JkZipTree.of(temp)) {
            zip.goTo(zipSubPath).copyTo(target, StandardCopyOption.REPLACE_EXISTING);
        }
        JkUtilsPath.deleteFile(temp);
    }

    /**
     * Extracts the content of the specified zip file into the target folder, replacing existing files.
     */
    public static void unzip(Path zipFile, Path target) {
        try (JkZipTree zip = JkZipTree.of(zipFile)) {
            zip.copyTo(target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /**
     * Extracts the specified tar.gz file into the target folder, using the <code>tar</code> command of the
     * system.
     */
    public static void expandTarGz(Path tarGzFile, Path target) {
        JkProcess.of("tar", "-xf", tarGzFile.toString(), "-C", target.toString())
                .setLogCommand(JkLog.isVerbose())
                .run();
    }
}
