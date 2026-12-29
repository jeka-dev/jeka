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

import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.api.file.JkPathTreeSet;
import dev.jeka.core.api.java.JkJavaCompileSpec;
import dev.jeka.core.api.project.JkBuildable;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.testing.JkTestProcessor;
import dev.jeka.core.api.tooling.docker.JkDockerBuild;
import dev.jeka.core.internal.utils.AssertUtils;
import dev.jeka.core.internal.utils.StringUtils;
import dev.jeka.core.tool.*;
import dev.jeka.core.tool.builtins.jekasrc.JekasrcKBean;
import dev.jeka.core.tool.builtins.project.ProjectKBean;
import dev.jeka.core.tool.builtins.tooling.docker.DockerKBean;
import dev.jeka.core.tool.builtins.tooling.nativeimage.NativeKBean;

import javax.swing.*;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedList;
import java.util.List;
import java.util.function.Consumer;


/*
 *  Inspired from :
 *     - https://github.com/spring-projects/spring-boot/tree/main/spring-boot-project/spring-boot-tools/spring-boot-maven-plugin/src/main/java/org/springframework/boot/maven
 */
@JkDoc("""
       Adapts `project` or `jekasrc` KBean for Spring Boot.
       
       This plugin:
       
         - Produces bootable JARs
         - Customizes WAR files for the 'project' KBean
         - Adapts scaffolding for creating Spring-Boot projects
         - Includes Spring Maven repositories for dependency resolution
         - Adapts Docker image generator to expose ports
       """
)
@JkDocUrl("https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.springboot")
public final class SpringbootKBean extends KBean {

    @JkDoc("If true, create a bootable jar artifact.")
    private boolean createBootJar = true;

    @JkDoc("If true, create original jar artifact for publication (jar without embedded dependencies)")
    private boolean createOriginalJar;

    @JkDoc("If true, create a .war file.")
    private boolean createWarFile;

    @JkDoc("Specific Spring repo where to download spring artifacts. Not needed if you use official release.")
    private JkSpringRepo springRepo;

    @JkDoc("The springboot profiles that should be activated while processing AOT")
    public String aotProfiles;

    @JkDoc("Space separated string of ports to expose. This is likely to be used by external tool as Docker.")
    public String exposedPorts="8080";

    @JkDoc("Provides info about this plugin configuration")
    public void info() {
        JkLog.info("Create Bootable Jar : " + this.createBootJar);
        JkLog.info("Create original Jar : " + this.createOriginalJar);
        JkLog.info("Create .war file : " + this.createWarFile);
    }

    @JkRequire
    private static Class<? extends KBean> requireBuildable(JkRunbase runbase) {
        return runbase.getBuildableKBeanClass();
    }

    @JkDoc("Sets test progress style to STEP in order to display JVM messages gracefully.")
    @JkPreInit
    private static void initProjectKbean(ProjectKBean projectKBean) {
        projectKBean.project.test.processor.engineBehavior
                .setProgressDisplayer(JkTestProcessor.JkProgressStyle.STEP);
    }

    @JkDoc("Creates a bootable JAR on #pack, detects the main class annotated with '@SpringBootApplication', " +
            "compiles with '-parameters', runs tests in a separate process, adds the Spring repository set by " +
            "'springRepo', and makes 'project: scaffold' create a Spring Boot application.")
    @JkPostInit
    private void postInit(ProjectKBean projectKBean) {
        projectKBean.getProjectScaffold().addCustomizer(SpringbootScaffold::customize);

        JkSpringbootProject springbootProject = JkSpringbootProject.of(projectKBean.project)
                .configure(this.createBootJar, this.createWarFile, this.createOriginalJar);
        if (springRepo != null) {
            springbootProject.addSpringRepo(springRepo);
        }
    }

    @JkDoc("Without a project: creates a bootable JAR on #pack, detects the main class annotated with " +
            "'@SpringBootApplication', and makes 'jekasrc: scaffold' create a Spring Boot application.")
    @JkPostInit
    private void postInit(JekasrcKBean jekasrcKBean) {
        if (find(ProjectKBean.class).isPresent()) {
            return;
        }
        jekasrcKBean.getJekasrcScaffold().addCustomizer(SpringbootScaffold::customize);

        jekasrcKBean.setMainClassFinder(() -> JkSpringbootJars.findMainClassName(
                getBaseDir().resolve(JkLocator.JEKA_SRC_CLASSES_DIR)));

        jekasrcKBean.setJarMaker(path -> JkSpringbootJars.createBootJar(
                jekasrcKBean.getAppClasses(),
                jekasrcKBean.getAppLibs(),
                getRunbase().getDependencyResolver().getRepos(),
                path,
                jekasrcKBean.getManifest())
        );
    }

    @JkDoc("Adds exposed ports to the built images.")
    @JkPostInit
    private void postInit(DockerKBean dockerKBean) {
        dockerKBean.customizeJvmImage(this::customizeDockerBuild);
        dockerKBean.customizeNativeImage(this::customizeDockerBuild);
    }

    @JkDoc("Adds the Spring Boot AOT step when building a native executable, and applies the reachability metadata " +
            "of the Native Build Tools version managed by Spring Boot, as Maven and Gradle do.")
    @JkPostInit
    private void postInit(NativeKBean nativeKBean) {
        nativeKBean.includeMainClassArg = false;

        // As the GraalVM Maven and Gradle plugins, apply the reachability metadata of the Native Build Tools
        // version that Spring Boot manages. An explicit native.metadataRepo.version wins.
        nativeKBean.setDefaultMetadataRepoVersion(() -> NativeBuildToolsVersion.of(getRunbase().getBuildable()));
        nativeKBean.setAotAssetDirs(() -> {
            JkBuildable buildable = getRunbase().getBuildable();
            return this.generateAotEnrichment(buildable);
        });
    }

    /**
     * Creates a {@link JkSpringbootAppTester} to test end to end the application of the project or jekasrc KBean: it starts
     * the application, runs the specified tests against it, then stops it.
     * <p>
     * The application must have Spring Boot Actuator in its classpath.
     *
     * @param tester the tests to run. It receives the base URL of the running application, as
     *               <code>http://localhost:8080</code>.
     */
    public JkSpringbootAppTester createE2eAppTester(Consumer<String> tester) {
        return JkSpringbootAppTester.of(() -> this.getRunbase().getBuildable(), tester);
    }

    private List<Path> generateAotEnrichment(JkBuildable buildable) {
        JkLog.startTask("process-springboot-aot");
        AotPreProcessor aotPreProcessor = AotPreProcessor.of(buildable);
        if (hasAotProfile()) {
            aotPreProcessor.profiles.addAll(Arrays.asList(aotProfiles()));
        }
        aotPreProcessor.generate();

        List<Path> classpath = new LinkedList<>(aotPreProcessor.getClasspath());
        classpath.add(aotPreProcessor.getGeneratedClassesDir());
        Path compiledGeneratedSources = buildable.getOutputDir()
                .resolve("spring-aot/compiled-generated-sources");
        JkLog.verbose("Compile generated sources to %s",  compiledGeneratedSources);
        JkJavaCompileSpec compileSpec = JkJavaCompileSpec.of()
                .setSources(JkPathTreeSet.ofRoots(aotPreProcessor.getGeneratedSourcesDir()))
                .setClasspath(classpath)
                .setOutputDir(compiledGeneratedSources);
        AssertUtils.state(buildable.compile(compileSpec),
                "Error while compiling classes generated for AOT");
        JkLog.endTask();

        List<Path> result = new LinkedList<>();
        result.add(aotPreProcessor.getGeneratedClassesDir());
        result.add(aotPreProcessor.getGeneratedResourcesDir());
        result.add(compiledGeneratedSources);
        return result;
    }

    private void customizeDockerBuild(JkDockerBuild dockerBuild) {
        if (dockerBuild.getExposedPorts().isEmpty()) {
            dockerBuild.setExposedPorts(exposedPortAsArray());
        }
    }

    private boolean hasAotProfile() {
        return !StringUtils.isBlank(this.aotProfiles);
    }

    private String[] aotProfiles() {
        if (hasAotProfile()) {
            return aotProfiles.split(",");
        }
        return new String[0];
    }

    private int[] exposedPortAsArray() {
        return Arrays.stream(exposedPorts.split(" "))
                .mapToInt(Integer::parseInt)
                .toArray();
    }

}
