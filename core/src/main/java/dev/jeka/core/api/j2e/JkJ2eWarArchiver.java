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

package dev.jeka.core.api.j2e;

import dev.jeka.core.api.file.JkPathFile;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.utils.JkUtilsPath;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Creates a WAR archive, or its exploded directory, from compiled classes, a webapp directory
 * and library jars.
 */
public class JkJ2eWarArchiver {

    private Path classDir;

    private Path webappDir;

    private List<Path> libs;

    private Path extraStaticResourceDir;

    private JkJ2eWarArchiver() {
    }

    /**
     * Creates an unconfigured archiver.
     */
    public static JkJ2eWarArchiver of() {
        return new JkJ2eWarArchiver();
    }


    /**
     * Sets the directory of the compiled classes, copied to <code>WEB-INF/classes</code>. Mandatory.
     */
    public JkJ2eWarArchiver setClassDir(Path classDir) {
        this.classDir = classDir;
        return this;
    }

    /**
     * Sets the webapp directory, whose content is copied to the root of the archive. Optional.
     */
    public JkJ2eWarArchiver setWebappDir(Path webappDir) {
        this.webappDir = webappDir;
        return this;
    }

    /**
     * Sets the library jars to include in the archive. Mandatory.
     */
    public JkJ2eWarArchiver setLibs(List<Path> libs) {
        this.libs = libs;
        return this;
    }

    /**
     * Sets an extra directory of static resources, whose content is copied to the root of the archive. Optional.
     */
    public JkJ2eWarArchiver setExtraStaticResourceDir(Path extraStaticResourceDir) {
        this.extraStaticResourceDir = extraStaticResourceDir;
        return this;
    }

    /**
     * Generates the exploded WAR content in the specified directory.
     */
    public void generateWarDir(Path destDir) {
        JkPathTree webappTree = webappDir != null ? JkPathTree.of(webappDir) : null;
        if (webappTree == null || !webappTree.exists() || !webappTree.containFiles()) {

            // Not needed by all web applications, as Spring Boot ones
            JkLog.verbose("No webapp files found in %s.", webappDir);
        } else {
            webappTree.copyTo(destDir);
        }
        if (extraStaticResourceDir != null && Files.exists(extraStaticResourceDir)) {
            JkPathTree.of(extraStaticResourceDir).copyTo(destDir);
        }
        JkPathTree.of(classDir).copyTo(destDir.resolve("WEB-INF/classes"));
        Path libDir = destDir.resolve("WEB-INF/lib");
        JkPathTree.of(libDir).deleteContent();
        libs.forEach(path -> JkPathFile.of(path).copyToDir(libDir));
    }

    /**
     * Generates the WAR archive at the specified location, replacing any existing file.
     */
    public void generateWarFile(Path destFile) {
        Path temp = JkUtilsPath.createTempDirectory("jeka-war");
        generateWarDir(temp);
        JkUtilsPath.deleteIfExists(destFile);  // zipTo() appends to an existing archive
        JkPathTree.of(temp).zipTo(destFile);
        JkPathTree.of(temp).deleteRoot();
    }

}
