import dev.jeka.core.api.project.JkCompileLayout;
import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.api.tooling.intellij.JkIntellijIml;
import dev.jeka.core.tool.JkPostInit;
import dev.jeka.core.tool.KBean;
import dev.jeka.core.tool.builtins.project.ProjectKBean;
import dev.jeka.core.tool.builtins.tooling.ide.IntellijKBean;
import dev.jeka.core.tool.builtins.tooling.maven.MavenKBean;

class OwaspCustom extends KBean {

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
                .setModuleId("dev.jeka:owasp-plugin")
                .setLayoutStyle(JkCompileLayout.Style.SIMPLE)
                .setMixResourcesAndSources()

                // dependency-check-core is resolved at runtime, in the version chosen by the user (see JkOwasp)
                .addCompileOnlyDeps("org.owasp:dependency-check-core:13.1.0")
                .dependencies.compile.add(JkLocator.getJekaJarPath());
        project.flatFacade.dependencies.test
                .add("org.junit.platform:junit-platform-launcher:1.12.0")
                .add("org.junit.jupiter:junit-jupiter:5.12.0");
    }

    @JkPostInit
    private void postInit(MavenKBean mavenKBean) {
        mavenKBean.getPublication()
                .pomMetadata
                    .setProjectName("Jeka plugin for OWASP Dependency-Check")
                    .setProjectDescription("A Jeka plugin finding the known vulnerabilities (CVE) of the project dependencies, with OWASP Dependency-Check");
    }

}
