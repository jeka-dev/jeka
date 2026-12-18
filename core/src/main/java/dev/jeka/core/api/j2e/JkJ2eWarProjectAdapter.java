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

import dev.jeka.core.internal.j2e.J2eWarArchiver;
import dev.jeka.core.api.depmanagement.artifact.JkArtifactId;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.api.project.JkProjectPackaging;
import dev.jeka.core.internal.utils.PathUtils;

import java.nio.file.Path;
import java.util.function.Consumer;

/**
 * Configures a {@link JkProject} to produce a WAR archive instead of a regular jar.
 */
public class JkJ2eWarProjectAdapter {

    private Path extraStaticResourcePath;

    private String webappPath;

    private boolean generateExploded;

    private JkJ2eWarProjectAdapter() {
    }

    /**
     * Creates an adapter with default settings.
     */
    public static JkJ2eWarProjectAdapter of() {
        return new JkJ2eWarProjectAdapter();
    }

    /**
     * Sets an extra directory of static resources, whose content is copied to the root of the WAR.
     */
    public JkJ2eWarProjectAdapter setExtraStaticResourcePath(Path extraStaticResourcePath) {
        this.extraStaticResourcePath = extraStaticResourcePath;
        return this;
    }

    /**
     * Sets the webapp directory, relative to the project base dir. By default, it is the <code>webapp</code>
     * sibling of the first source directory (e.g. <code>src/main/webapp</code>).
     */
    public JkJ2eWarProjectAdapter setWebappPath(String webappPath) {
        this.webappPath = webappPath;
        return this;
    }


    /**
     * Sets whether the exploded WAR directory is also generated, in <code>[output dir]/j2e-war</code>.
     */
    public JkJ2eWarProjectAdapter setGenerateExploded(boolean generateExploded) {
        this.generateExploded = generateExploded;
        return this;
    }

    /**
     * Configures the specified project to produce a WAR archive, as its main artifact with the <code>war</code>
     * extension, in place of the regular jar.
     */
    public void configure(JkProject project) {
        JkArtifactId warArtifact = JkArtifactId.ofMainArtifact("war");
        Path warFile = project.artifactLocator.getArtifactPath(warArtifact);
        Consumer<Path> warMaker = path -> generateWar(project, path);
        project.pack.actions.replaceOrAppend(JkProjectPackaging.CREATE_JAR_ACTION,
                () -> warMaker.accept(warFile));
    }

    /**
     * Compiles the project if needed, then generates its WAR archive at the specified path.
     */
    public void generateWar(JkProject project, Path targetPath) {
        final Path effectiveWebappPath;
        if (webappPath != null) {
            effectiveWebappPath = project.getBaseDir().resolve(webappPath);
        } else {
            Path src =  project.compilation.layout.getSources().toList().get(0).getRoot();
            effectiveWebappPath = src.resolveSibling("webapp");
        }
        generateWar(project, targetPath, effectiveWebappPath, extraStaticResourcePath, generateExploded);
    }

    private static void generateWar(JkProject project, Path targetFile, Path webappPath, Path extraStaticResourcePath,
                                    boolean generateDir) {

        J2eWarArchiver archiver = J2eWarArchiver.of()
                .setClassDir(project.compilation.layout.resolveClassDir())
                .setExtraStaticResourceDir(extraStaticResourcePath)
                .setLibs(project.pack.resolveRuntimeDependenciesAsFiles())
                .setWebappDir(webappPath);
        project.compilation.runIfNeeded();
        if (generateDir) {
            Path dirPath = project.getOutputDir().resolve("j2e-war");

            // Files of a previous run must not stay in the war
            JkPathTree.of(dirPath).deleteContent();
            PathUtils.deleteIfExists(targetFile);
            archiver.generateWarDir(dirPath);
            JkPathTree.of(dirPath).zipTo(targetFile);
        } else {
            archiver.generateWarFile(targetFile);
        }
    }



}
