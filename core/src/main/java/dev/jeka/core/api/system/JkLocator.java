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

import dev.jeka.core.internal.utils.PathUtils;
import dev.jeka.core.internal.utils.StringUtils;

import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Provides the locations used by the running JeKa instance: its jar, user home and cache folders.
 *
 * @author Jerome Angibaud
 */
public final class JkLocator {

    private JkLocator() {
        // Not meant to be instantiated
    }

    private static final String JK_USER_HOME_ENV_NAME = "JEKA_USER_HOME";

    private static final String JK_CACHE_DIR_ENV_NAME = "JEKA_CACHE_DIR";

    private static Path JEKA_JAR_FILE;

    // ------------ Standard file names and locations, relative to the base directory ------------

    /**
     * Path of the folder where output files are generated, relative to the base directory.
     */
    public static final String OUTPUT_PATH = "jeka-output";

    /**
     * Path of the folder where JeKa work files are generated, relative to the base directory.
     */
    public static final String JEKA_WORK_PATH = ".jeka-work";

    /**
     * Path of the folder where the jeka-src classes are compiled, relative to the base directory.
     */
    public static final String JEKA_SRC_CLASSES_DIR = JEKA_WORK_PATH + "/jeka-src-classes";

    /**
     * Path of the jeka-src folder, relative to the base directory.
     */
    public static final String JEKA_SRC_DIR = "jeka-src";

    /**
     * Path of the JeKa properties file, relative to the base directory.
     */
    public static final String PROPERTIES_FILE = "jeka.properties";

    /**
     * Name of the global properties file, located in the JeKa user home.
     */
    public static final String GLOBAL_PROPERTIES_FILENAME = "global.properties";

    /**
     * Returns the JeKa jar used by the running process, or the class folder if the classes are not
     * packaged in a jar.
     */
    public static Path getJekaJarPath() {
        if (JEKA_JAR_FILE != null) {
            return JEKA_JAR_FILE;
        }
        Path result;
        try {
            URI uri = JkLocator.class.getProtectionDomain().getCodeSource().getLocation().toURI();
            result = Paths.get(uri);
        } catch (final Exception e) {
            try {
                URI uri = JkLocator.class.getResource('/' + JkLocator.class.getName()
                        .replace('.', '/') + ".class").toURI();
                String uriString = StringUtils.substringAfterFirst(uri.toString(), "jar:");
                uriString = StringUtils.substringBeforeFirst(uriString, "!");
                result = Paths.get(URI.create(uriString));
            } catch (URISyntaxException ex) {
                throw new IllegalStateException("Cannot find location of jeka jar", ex);
            }
        }
        JEKA_JAR_FILE = result;
        return result;
    }

    /**
     * Returns the folder where the running JeKa is installed, meaning the folder containing its jar.
     */
    public static Path getJekaHomeDir() {
        return getJekaJarPath().getParent();
    }

    /**
     * Returns the JeKa user home: the <code>JEKA_USER_HOME</code> environment variable if set,
     * <i>[user home]/.jeka</i> otherwise. The folder is created if it does not exist.
     */
    public static Path getJekaUserHomeDir() {
        final Path result;
        final String env = System.getenv(JK_USER_HOME_ENV_NAME);
        if (!StringUtils.isBlank(env)) {
            result = Paths.get(env);
        } else {
            result = Paths.get(System.getProperty("user.home")).resolve(".jeka");
        }
        return ensureCreated(result);
    }

    /**
     * Returns the global properties file, located in the JeKa user home. The file may not exist.
     */
    public static Path getGlobalPropertiesFile() {
        return JkLocator.getJekaUserHomeDir().resolve(GLOBAL_PROPERTIES_FILENAME);
    }

    /**
     * Returns the cache folder of the artifacts downloaded from repositories, creating it if needed. It follows the
     * Maven repository layout.
     */
    public static Path getJekaRepositoryCacheDir() {
        return ensureCreated(getCacheDir().resolve("maven-repo"));
    }

    /**
     * Returns the JeKa cache folder: the <code>JEKA_CACHE_DIR</code> environment variable if set,
     * <i>[JeKa user home]/cache</i> otherwise. The folder is created if it does not exist.
     */
    public static Path getCacheDir() {
        final Path result;
        final String env = System.getenv(JK_CACHE_DIR_ENV_NAME);
        if (!StringUtils.isBlank(env)) {
            result = Paths.get(env);
        } else {
            result = getJekaUserHomeDir().resolve("cache");
        }
        return ensureCreated(result);
    }

    /**
     * Returns the cache folder of the files downloaded from URLs, creating it if needed.
     */
    public static Path getCachedUrlContentDir() {
        return ensureCreated(getCacheDir().resolve("url-content"));
    }

    /**
     * Returns <code>true</code> if the specified folder is a JeKa project, meaning it contains a
     * <i>jeka.properties</i> file or a <i>jeka-src</i> folder.
     *
     * @param baseDir The folder to check, not <code>null</code>.
     */
    public static boolean isJekaProject(Path baseDir) {
        if (!Files.isDirectory(baseDir)) {
            return false;
        }
        Path jekaPropertiesFile = baseDir.resolve(PROPERTIES_FILE);
        if (Files.exists(jekaPropertiesFile) && Files.isRegularFile(jekaPropertiesFile)) {
            return true;
        }
        Path jekaSrcDir = baseDir.resolve(JEKA_SRC_DIR);
        return Files.exists(jekaSrcDir) && Files.isDirectory(jekaSrcDir);
    }

    private static Path ensureCreated(Path path) {
        if (!Files.exists(path)) {
            PathUtils.createDirectories(path);
        } else if (Files.isRegularFile(path)) {
            PathUtils.deleteFile(path);
            PathUtils.createDirectories(path);
        }
        return path;
    }


}
