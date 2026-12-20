import dev.jeka.core.api.project.JkCompileLayout;
import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.api.tooling.intellij.JkIntellijIml;
import dev.jeka.core.tool.JkPostInit;
import dev.jeka.core.tool.KBean;
import dev.jeka.core.tool.builtins.project.ProjectKBean;
import dev.jeka.core.tool.builtins.tooling.ide.IntellijKBean;
import dev.jeka.core.tool.builtins.tooling.maven.MavenKBean;

class SpotlessCustom extends KBean {

    @JkPostInit
    private void postInit(IntellijKBean intellijKBean) {
        intellijKBean
                .replaceLibByModule("dev.jeka.jeka-core.jar", "core")
                .setModuleAttributes("core", JkIntellijIml.Scope.COMPILE, null);
    }

    @JkPostInit(required = true)
    private void postInit(ProjectKBean projectKBean) {
        JkProject project = projectKBean.project;
        project.flatFacade
                .setModuleId("dev.jeka:spotless-plugin")
                .setLayoutStyle(JkCompileLayout.Style.SIMPLE)
                .setMixResourcesAndSources()

                // spotless-lib is resolved at runtime, in the version chosen by the user (see JkSpotless)
                .addCompileOnlyDeps("com.diffplug.spotless:spotless-lib:4.12.0")
                .dependencies.compile.add(JkLocator.getJekaJarPath());
        project.flatFacade.dependencies.test
                .add("org.junit.platform:junit-platform-launcher:1.12.0")
                .add("org.junit.jupiter:junit-jupiter:5.12.0");
    }

    @JkPostInit
    private void postInit(MavenKBean mavenKBean) {
        mavenKBean.getPublication()
                .pomMetadata
                    .setProjectName("Jeka plugin for Spotless")
                    .setProjectDescription("A Jeka plugin checking and fixing the formatting of Java sources, with Spotless");
    }

}
