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

import dev.jeka.core.api.depmanagement.JkDependencySet.Hint;
import dev.jeka.core.api.depmanagement.JkPopularLibs;
import dev.jeka.core.api.depmanagement.JkTransitivity;
import dev.jeka.core.api.java.JkJavaVersion;
import dev.jeka.core.api.project.*;
import dev.jeka.core.tool.JkDoc;
import dev.jeka.core.tool.JkDep;
import dev.jeka.core.tool.JkPostInit;
import dev.jeka.core.tool.KBean;
import dev.jeka.core.tool.builtins.tooling.ide.IntellijKBean;

/**
 * This build illustrate partially what is doable to configure through the project flat facade.
 * <p>
 * The dependencies declared here are only for demonstration purpose and not necessary to build.
 * the project.
 */
@JkDep("../../plugins/plugins.jacoco/jeka-output/dev.jeka.jacoco-plugin.jar")
class FlatFacadeBuild extends KBean implements JkIdeSupportSupplier {

    @JkDoc("Sets if the Integration Tests should be run.")
    public boolean runIT = true;

    @JkPostInit
    private void postInit(IntellijKBean intellijKBean) {
        intellijKBean
                .replaceLibByModule("dev.jeka.jacoco-plugin.jar", "plugins.jacoco")
                .replaceLibByModule("dev.jeka.jeka-core.jar", "core");
    }

    @JkDoc("Clean, test and pack")
    public void cleanPack() {
        JkProject project = project();
        project.clean();
        project.test.run();
        project.pack.run();
    }

    @Override
    public JkIdeSupport getJavaIdeSupport() {
        return project().getJavaIdeSupport();
    }

    private JkProject project() {
        JkProject project =JkProject.of();
        project.flatFacade

                // Control on JDK version for compilation
                .setJvmTargetVersion(JkJavaVersion.V8)

                // Control on project Layout
                .setLayoutStyle(JkCompileLayout.Style.SIMPLE) // don't use maven layout
                .setMixResourcesAndSources()  // java sources and resources are located in same folder

                // Control on produced artifacts
                .setMainArtifactJarType(JkProjectPackaging.JarType.FAT)

                // An include pattern replaces the default selection (all classes): keep the unit tests
                .addTestMavenIncludePattern(true)
                .addTestIncludeSuffixIf(runIT, "IT")

                // Control on published artifact and versions
                .setModuleId("org.jerkar:examples-java-flat-facade")
                .setVersionFromGitTag();

                // Simple declaration of project dependencies

        project.flatFacade
                .addCompileOnlyDeps("javax.servlet:javax.servlet-api:4.0.1");
        project.flatFacade.dependencies.compile
                    .add("com.google.code.gson:gson:2.15.0")
                    .add("org.apache.logging.log4j:log4j-api:2.26.1")
                    .addWithExclusions("com.google.guava:guava:33.8.0-jre",
                                "com.google.j2objc:j2objc-annotations",
                                "com.google.code.findbugs")
                    .add("com.github.djeang:vincer-dom:2.0.0")
                    .add("org.projectlombok:lombok:1.18.48")

                    .add("com.fasterxml.jackson:jackson-bom::pom:2.23.0")
                    .add("com.fasterxml.jackson.core:jackson-core", JkTransitivity.NONE)
                    .add("com.fasterxml.jackson.core:jackson-databind", JkTransitivity.RUNTIME);
        project.flatFacade.dependencies.runtime
                    .add(Hint.before("com.github.djeang:vincer-dom"),
                            "commons-codec:commons-codec:1.23.0")
                    .remove("org.projectlombok:lombok")
                    .move("com.fasterxml.jackson.core:jackson-databind", Hint.first());
        project.flatFacade.dependencies.test
                    // JUnit 5.x: the last line that runs on Java 8, the JVM target of this project (JUnit 6 needs Java 17)
                    .add(JkPopularLibs.JUNIT_5.toCoordinate("5.14.5"));
        return project;
    }


}

