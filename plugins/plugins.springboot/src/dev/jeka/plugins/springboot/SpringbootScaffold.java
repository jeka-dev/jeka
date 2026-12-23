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
import dev.jeka.core.api.depmanagement.JkDepSuggest;
import dev.jeka.core.api.project.scaffold.JkProjectScaffold;
import dev.jeka.core.internal.utils.IOUtils;
import dev.jeka.core.tool.JkConstants;
import dev.jeka.core.tool.builtins.jekasrc.JkJekasrcScaffold;

import java.nio.file.Paths;
import java.util.List;

/**
 * Adapts project and base scaffolding to create Spring Boot applications.
 */
class SpringbootScaffold {

    @JkDepSuggest(versionOnly = true, hint = "org.springframework.boot:spring-boot-dependencies:")
    private static final String DEFAULT_SPRINGBOOT_VERSION = "4.2.0";

    /**
     * Customizes the project scaffold: adds the plugin, the Spring Boot BOM and web dependencies, and sample code
     * unless the kind of the scaffold is <code>EMPTY</code>.
     */
    public static void customize(JkProjectScaffold projectScaffold) {

        boolean sampleCode = projectScaffold.getTemplate() != JkProjectScaffold.Kind.EMPTY;
        projectScaffold.setKind(JkProjectScaffold.Kind.EMPTY);  // the sample code is the one below

        // Add springboot-plugin to jeka.classpath
        projectScaffold.addJekaPropValue(JkConstants.CLASSPATH_PROP + "=dev.jeka:springboot-plugin");
        projectScaffold.addJekaPropValue(JkConstants.KBEAN_DEFAULT_PROP + "=project");
        projectScaffold.addJekaPropsContent("\n");
        if (sampleCode) {
            projectScaffold.addJekaPropValue("@custom=on");
            projectScaffold.addCustomKbeanFileEntry();
        }
        projectScaffold.addJekaPropValue("@springboot=on");

        String lastSpringbootVersion = projectScaffold.findLatestStableVersion(
                JkSpringModules.Boot.STARTER_PARENT.toColonNotation(),
                DEFAULT_SPRINGBOOT_VERSION);

        // For testability purpose
        String overriddenPluginDep = System.getProperty(JkSpringbootProject
                .OVERRIDE_SCAFFOLDED_SPRINGBOOT_PLUGIN_DEPENDENCY_PROP_NAME);
        if (overriddenPluginDep != null) {
            String pluginDep = overriddenPluginDep.replace("\\", "/");
            projectScaffold.setJekaPropsCustomizer(content -> content.replace("dev.jeka:springboot-plugin", pluginDep));
        }

        // Add dependencies
        projectScaffold.compileDeps.add("org.springframework.boot:spring-boot-starter-webmvc");
        projectScaffold.testDeps.add("org.springframework.boot:spring-boot-starter-webmvc-test");
        projectScaffold.versionDeps.add(JkSpringbootProject.BOM_COORDINATE + lastSpringbootVersion + "@pom");

        projectScaffold.addFileEntry(projectScaffold.getResRelPath() + "/application.properties", "");
        if (!sampleCode) {
            return;
        }

        // Add sample code
        String basePackage = "app";

        // -- src
        String pack = projectScaffold.getSrcRelPath() + "/" + basePackage;
        projectScaffold.addFileEntry(pack + "/Application.java", readSnippet("Application.java"));
        projectScaffold.addFileEntry(pack + "/Controller.java", readSnippet("Controller.java"));

        // -- test
        pack = projectScaffold.getTestRelPath() + "/" + basePackage;
        projectScaffold.addFileEntry(pack + "/ControllerIT.java", readSnippet("ControllerIT.java"));
    }

    static void customize(JkJekasrcScaffold baseScaffold) {

        baseScaffold.baseScaffoldOption.kind = null; // to generate README.MD

        // Remove the build class defined by default
        baseScaffold.removeFileEntriesStartingWith(Paths.get(JkLocator.JEKA_SRC_DIR));

        String lastSpringbootVersion = baseScaffold.findLatestStableVersion(
                JkSpringModules.Boot.STARTER_PARENT.toColonNotation(),
                DEFAULT_SPRINGBOOT_VERSION);

        List<String> deps = List.of(
                JkSpringbootProject.BOM_COORDINATE + lastSpringbootVersion + "@pom",
                "org.springframework.boot:spring-boot-starter-webmvc");

        List<String> devDeps = List.of(
                "org.springframework.boot:spring-boot-starter-webmvc-test");

        // Build class code
        String buildClassCode = readSnippet("BaseBuild.java");

        // -- For testability purpose
        String overriddenPluginDep = System.getProperty(JkSpringbootProject
                .OVERRIDE_SCAFFOLDED_SPRINGBOOT_PLUGIN_DEPENDENCY_PROP_NAME);
        String injectClasspath = overriddenPluginDep != null ?
                overriddenPluginDep.replace("\\", "/") : "dev.jeka:springboot-plugin";
        buildClassCode = buildClassCode.replace("${springboot-plugin}", injectClasspath);

        buildClassCode = buildClassCode.replace("${inject}", JkJekasrcScaffold.toJkInject(devDeps));
        baseScaffold.addFileEntry(JkJekasrcScaffold.BUILD_CLASS_PATH, buildClassCode);

        // Test code
        baseScaffold.addFileEntry(JkLocator.JEKA_SRC_DIR + "/_dev/test/ControllerIT.java", readSnippet("BaseControllerIT.java"));

        // App code
        String appCode = readSnippet("BaseApplication.java");
        appCode = appCode.replace("${inject}", JkJekasrcScaffold.toJkInject(deps));
        baseScaffold.addFileEntry(JkJekasrcScaffold.APP_CLASS_PATH, appCode);
        baseScaffold.addFileEntry(JkLocator.JEKA_SRC_DIR + "/app/Controller.java", readSnippet("Controller.java"));

    }

    private static String readSnippet(String name) {
        // Snippets have a '.snippet' extension so that they are neither compiled nor filtered out of the resources
        return IOUtils.read(SpringbootScaffold.class.getResource("snippet/" + name + ".snippet"));
    }
}
