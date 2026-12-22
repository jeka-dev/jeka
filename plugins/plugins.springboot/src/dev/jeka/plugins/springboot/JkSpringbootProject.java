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

import dev.jeka.core.api.depmanagement.JkVersionProvider;
import dev.jeka.core.api.depmanagement.artifact.JkArtifactId;
import dev.jeka.core.api.depmanagement.resolution.JkDependencyResolver;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.war.JkWarProjectAdapter;
import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.api.project.JkProjectCompilation;
import dev.jeka.core.api.project.JkProjectPackaging;
import dev.jeka.core.api.system.JkLog;

import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;

/**
 * Configures a {@link JkProject} to build a Spring Boot application.
 */
public final class JkSpringbootProject {

    /**
     * Templates to scaffold Spring Boot projects. Not used anymore.
     */
    public enum SpringbootScaffoldTemplate {
        LIB,
        PROPS
    }

    /**
     * Artifact id of the original jar: the jar containing the application classes, without dependencies.
     */
    public static final JkArtifactId ORIGINAL_ARTIFACT = JkArtifactId.of("original", "jar");

    /**
     * Name of the system property overriding the Spring Boot plugin dependency written in scaffolded projects.
     * Used by tests to inject a specific build of the plugin, generally a jar file.
     */
    public static final String OVERRIDE_SCAFFOLDED_SPRINGBOOT_PLUGIN_DEPENDENCY_PROP_NAME
            = "jeka.springboot.plugin.dependency";

    static final String BOM_COORDINATE = "org.springframework.boot:spring-boot-dependencies:";

    private static final String PARAMETERS_OPTION = "-parameters";

    private final JkProject project;


    private JkSpringbootProject(JkProject project) {
        this.project = project;
    }

    /**
     * Creates a {@link JkSpringbootProject} from the specified {@link JkProject}.
     */
    public static JkSpringbootProject of(JkProject project) {
        return new JkSpringbootProject(project);
    }

    /**
     * Configures the underlying project for Spring Boot: production and test code is compiled with
     * <code>-parameters</code>, tests run in a forked process, the main class is the one annotated with
     * <code>@SpringBootApplication</code>, and packaging creates the specified artifacts instead of
     * the regular jar. If no artifact is requested, the manifest is just copied into the class directory, which
     * suits building container images from the exploded application.
     *
     * @param createBootJar       Whether to create an executable jar, as the main artifact.
     * @param createWarFile       Whether to create a .war file, to deploy in an application server.
     * @param createOriginalJar   Whether to create the original jar, containing the application classes without
     *                            dependencies.
     */
    public JkSpringbootProject configure(boolean createBootJar, boolean createWarFile,
                          boolean createOriginalJar) {

        // Spring reads parameter names by reflection, e.g. for '@PathVariable long id'
        keepParameterNames(project.compilation);
        keepParameterNames(project.test.compilation);

        // run tests in forked mode
        project.test.processor.setFork(true);

        project.pack.actions.replaceOrAppend(JkProjectPackaging.CREATE_JAR_ACTION, () -> {});

        // define bootable jar as main artifact
        if (createBootJar) {
            JkArtifactId artifactId = JkArtifactId.MAIN_JAR_ARTIFACT_ID;
            Path artifactFile = project.artifactLocator.getArtifactPath(artifactId);
            project.pack.setJarMaker(this::createBootJar);
            project.pack.actions.replaceOrAppend(JkProjectPackaging.CREATE_JAR_ACTION, () -> createBootJar(artifactFile));
        }
        if (createWarFile) {
            JkArtifactId artifactId = JkArtifactId.ofMainArtifact("war");
            Path artifactFile = project.artifactLocator.getArtifactPath(artifactId);
            Consumer<Path> warMaker = path -> JkWarProjectAdapter.of().generateWar(project, path);
            project.pack.actions.replaceOrAppend("make-war-file", () -> warMaker.accept(artifactFile) );
        }
        if (createOriginalJar) {
            Path artifactFile = project.artifactLocator.getArtifactPath(ORIGINAL_ARTIFACT);
            Consumer<Path> makeBinJar = project.pack::createBinJar;
            project.pack.actions.replaceOrAppend("make-original-jar", () -> makeBinJar.accept(artifactFile));
        }

        // To deploy spring-Boot app in a container, we don't need to create a jar
        // This is more efficient to keep the structure exploded to have efficient image layering.
        // In this case, just copy manifest in class dir is enough.
        if (!createBootJar && !createOriginalJar && !createWarFile) {
            project.pack.actions.replaceOrAppend("include-manifest", project.pack::copyManifestInClassDir);
        }

        project.pack.setDetectMainClass(true);
        project.pack.setMainClassFinder(() -> {
            try {
                return JkSpringbootJars.findMainClassName(project.compilation.layout.resolveClassDir());
            } catch (IllegalStateException e) {
                JkLog.info("No Springboot application class found in class dir. Force recompile and re-search.");
                project.compilation.runIfNeeded();
                return JkSpringbootJars.findMainClassName(project.compilation.layout.resolveClassDir());
            }

        });

        return this;
    }

    private static void keepParameterNames(JkProjectCompilation compilation) {
        if (!compilation.getExtraJavaCompilerOptions().contains(PARAMETERS_OPTION)) {
            compilation.addJavaCompilerOptions(PARAMETERS_OPTION);
        }
    }

    /**
     * Configures the underlying project for Spring Boot, creating only the executable jar.
     * @see #configure(boolean, boolean, boolean)
     */
    public JkSpringbootProject configure() {
        return configure(true, false, false);
    }

    /**
     * Imports the org.springframework.boot:spring-boot-dependencies BOM in the project compile dependencies.
     * Its version determines the Spring Boot version used.
     * @param version The Spring Boot version to use.
     */
    public JkSpringbootProject includeParentBom(String version) {
        project.compilation.dependencies
                .addVersionProvider(JkVersionProvider.of().andBom(BOM_COORDINATE + version));
        return this;
    }

    /**
     * Adds the specified Spring repository to the download repositories of the project. This is needed to use
     * snapshot or milestone versions.
     */
    public JkSpringbootProject addSpringRepo(JkSpringRepo springRepo) {
        JkDependencyResolver dependencyResolver = project.dependencyResolver;
        dependencyResolver.addRepos(springRepo.get());
        return this;
    }

    /**
     * Creates the executable jar at the location of the main artifact, and returns its path.
     * @see #createBootJar(Path)
     */
    public Path createBootJar() {
        Path target = project.artifactLocator.getMainArtifactPath();
        createBootJar(target);
        return target;
    }

    /**
     * Creates the executable jar at the specified location. Compiles the project if its class directory does not
     * exist.
     */
    public void createBootJar(Path target) {
        JkPathTree classTree = JkPathTree.of(project.compilation.layout.resolveClassDir());
        if (!classTree.exists()) {
            project.compilation.runIfNeeded();
        }
        JkDependencyResolver dependencyResolver = project.dependencyResolver;
        final List<Path> embeddedJars = project.pack.resolveRuntimeDependenciesAsFiles();
        JkSpringbootJars.createBootJar(classTree, embeddedJars, dependencyResolver.getRepos(), target,
                project.pack.getManifest());
    }

}
