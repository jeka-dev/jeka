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
import dev.jeka.core.api.file.JkPathFile;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.project.JkCompileLayout;
import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.api.project.scaffold.JkProjectScaffold;
import dev.jeka.core.internal.utils.PathUtils;
import dev.jeka.core.tool.JkConstants;
import dev.jeka.core.tool.builtins.jekasrc.JekasrcKBean;
import dev.jeka.core.tool.builtins.jekasrc.JkJekasrcScaffold;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class SpringbootScaffoldTest {

    @Test
    public void scaffoldProject_regular_ok() throws Exception {
        Path baseDir = PathUtils.createTempDirectory("jk-test-");
        System.out.println("Scaffolding springboot project in " + baseDir);
        JkProject project = JkProject.of().setBaseDir(baseDir);
        JkProjectScaffold projectScaffold = JkProjectScaffold.of(project);
        projectScaffold.compileDeps.add("toto:titi:0.0.1");
        projectScaffold.runtimeDeps.add("foo:bar");
        projectScaffold
                .setKind(JkProjectScaffold.Kind.REGULAR)
                .addCustomizer(SpringbootScaffold::customize)
                .run();

        // check .gitIgnore
        String gitIgnoreContent = JkPathFile.of(baseDir.resolve(".gitignore")).readAsString();
        assertTrue(gitIgnoreContent.contains("/.jeka-work"));
        assertTrue(gitIgnoreContent.contains("/jeka-output"));

        // Check Build class is present
        assertTrue(Files.exists(baseDir.resolve(JkLocator.JEKA_SRC_DIR).resolve("Custom.java")));

        // Check project layout
        assertTrue(Files.exists(baseDir.resolve("src/main/java/app/Application.java")));
        assertTrue(Files.isDirectory(baseDir.resolve("src/main/resources")));
        assertTrue(Files.isDirectory(baseDir.resolve("src/test/java")));
        assertTrue(Files.isDirectory(baseDir.resolve("src/test/resources")));

        // cleanup
        //Desktop.getDesktop().open(baseDir.toFile());
        JkPathTree.of(baseDir).deleteRoot();
    }

    @Test
    public void scaffoldProject_empty_noSampleCode() {
        Path baseDir = PathUtils.createTempDirectory("jk-test-");
        JkProjectScaffold.of(JkProject.of().setBaseDir(baseDir))
                .setKind(JkProjectScaffold.Kind.EMPTY)
                .addCustomizer(SpringbootScaffold::customize)
                .run();

        assertFalse(Files.exists(baseDir.resolve("src/main/java/app")));
        assertFalse(Files.exists(baseDir.resolve("src/test/java/app")));
        assertFalse(Files.exists(baseDir.resolve(JkLocator.JEKA_SRC_DIR).resolve("Custom.java")));
        assertTrue(Files.exists(baseDir.resolve("src/main/resources/application.properties")));

        String props = JkPathFile.of(baseDir.resolve(JkLocator.PROPERTIES_FILE)).readAsString();
        assertTrue(props.contains("@springboot=on"), props);
        assertFalse(props.contains("@custom=on"), props);
        String deps = JkPathFile.of(baseDir.resolve(JkProject.PROJECT_DEPENDENCIES_FILE)).readAsString();
        assertTrue(deps.contains("spring-boot-starter-webmvc"), deps);
        JkPathTree.of(baseDir).deleteRoot();
    }

    @Test
    public void scaffoldProject_regularWithSimpleLayout_ok() {
        Path baseDir = PathUtils.createTempDirectory("jk-test-");
        JkProject project = JkProject.of().setBaseDir(baseDir);
        project.flatFacade.setLayoutStyle(JkCompileLayout.Style.SIMPLE);
        JkProjectScaffold.of(project)
                .setKind(JkProjectScaffold.Kind.REGULAR)
                .setUseSimpleStyle(true)
                .addCustomizer(SpringbootScaffold::customize)
                .run();

        // Check project layout
        assertFalse(Files.isDirectory(baseDir.resolve("src/main/java")));
        assertTrue(Files.exists(baseDir.resolve("src/app/Application.java")));
        assertTrue(Files.isDirectory(baseDir.resolve("res")));

        // Check default KBean is present
        String jekaContent = JkPathFile.of(baseDir.resolve(JkLocator.PROPERTIES_FILE)).readAsString();
        assertTrue(jekaContent.contains(JkConstants.KBEAN_DEFAULT_PROP + "=project"));

        // cleanup
        //Desktop.getDesktop().open(baseDir.toFile());
        JkPathTree.of(baseDir).deleteRoot();
    }



    @Test
    public void scaffoldSelf_withBuildClass_ok() throws Exception {
        Path baseDir = PathUtils.createTempDirectory("jk-test-");
        JekasrcKBean.JekasrcScaffoldOptions options = new JekasrcKBean.JekasrcScaffoldOptions();
        JkJekasrcScaffold.of(baseDir, options)
                .addCustomizer(SpringbootScaffold::customize)
                .run();

        // Should not include script class defined by default
        assertFalse(Files.exists(baseDir.resolve(JkJekasrcScaffold.SCRIPT_CLASS_PATH)));

        // cleanup
        //Desktop.getDesktop().open(baseDir.toFile());
        JkPathTree.of(baseDir).deleteRoot();
    }

}
