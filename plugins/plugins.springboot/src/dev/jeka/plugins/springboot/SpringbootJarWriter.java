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

package dev.jeka.plugins.springboot;

import dev.jeka.core.api.depmanagement.JkCoordinateFileProxy;
import dev.jeka.core.api.depmanagement.JkRepoProperties;
import dev.jeka.core.api.depmanagement.JkRepoSet;
import dev.jeka.core.api.file.JkPathSequence;
import dev.jeka.core.api.java.JkClassLoader;
import dev.jeka.core.api.java.JkInternalChildFirstClassLoader;
import dev.jeka.core.api.system.JkProperties;
import dev.jeka.core.api.utils.JkUtilsReflect;
import dev.jeka.core.api.utils.JkUtilsSystem;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.jar.Manifest;

/**
 * Writes the entries of a Spring Boot executable jar. The implementation relies on Apache Commons Compress, loaded
 * in a dedicated class loader, so it does not leak into the build classpath.
 */
public interface SpringbootJarWriter {

    /** Coordinate of the Commons IO library required by the implementation. */
    String COMMONS_IO = "commons-io:commons-io:2.16.1";

    /** Coordinate of the Commons Compress library required by the implementation. */
    String COMMONS_COMPRESS = "org.apache.commons:commons-compress:1.26.1";

    /** Fully qualified name of the implementation class. */
    String IMPL_CLASS = "dev.jeka.plugins.springboot.embedded.CompressSpringbootJarWriter";

    /** Makes the specified file executable by its owner. Failures are ignored. */
    void setExecutableFilePermission(Path path);

    /** Writes the manifest entry. */
    void writeManifest(Manifest manifest);

    /** Writes the class files of the specified Spring Boot loader jar. */
    void writeLoaderClasses(URL loaderJar);

    /** Writes an entry with the content of the specified stream, which is closed afterward. */
    void writeEntry(String entryName, InputStream inputStream);

    /** Writes the specified jar, uncompressed, as a nested library at the specified location. */
    void writeNestedLibrary(String destination, Path library);

    /** Writes the end of the jar and closes it. */
    void close() throws IOException;

    /**
     * Creates a writer of the specified jar file. The libraries required by the implementation are fetched from
     * the download repositories of the standard JeKa properties.
     */
    static SpringbootJarWriter of(Path path) {
        JkProperties properties = JkProperties.ofStandardProperties();
        JkRepoSet downloadRepos = JkRepoProperties.of(properties).getDownloadRepos();
        Path commonsIoJar = JkCoordinateFileProxy.of(downloadRepos, COMMONS_IO).get();
        Path commonsCompressJar = JkCoordinateFileProxy.of(downloadRepos, COMMONS_COMPRESS).get();
        Path thisJar = thisJarPath();
        JkPathSequence classpath = JkPathSequence.of(commonsIoJar, commonsCompressJar, thisJar);
        ClassLoader parentClassloader = SpringbootJarWriter.class.getClassLoader();
        JkInternalChildFirstClassLoader childFirstClassLoader = JkInternalChildFirstClassLoader.of(classpath,
                parentClassloader);
        Class<SpringbootJarWriter> clazz = JkClassLoader.of(childFirstClassLoader).load(IMPL_CLASS);
        Object targetInstance = JkUtilsReflect.newInstance(clazz, Path.class, path);
        return JkUtilsReflect.createReflectionProxy(SpringbootJarWriter.class, targetInstance);
    }

    /**
     * Returns the path of the jar, or class directory, containing this class.
     */
    static Path thisJarPath() {
        String thisJarLoc = SpringbootJarWriter.class.getProtectionDomain().getCodeSource().getLocation().getPath();
        String sanitizedJarLoc = JkUtilsSystem.IS_WINDOWS ? thisJarLoc.substring(1) : thisJarLoc;
        return Paths.get(sanitizedJarLoc);
    }


}
