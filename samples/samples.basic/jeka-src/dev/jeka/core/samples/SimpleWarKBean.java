package dev.jeka.core.samples;

import dev.jeka.core.api.depmanagement.JkRepoProperties;
import dev.jeka.core.api.depmanagement.publication.JkMavenPublication;
import dev.jeka.core.api.j2e.JkJ2eWarProjectAdapter;
import dev.jeka.core.api.java.JkJavaProcess;
import dev.jeka.core.api.java.JkJavaVersion;
import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.tool.JkLauncher;
import dev.jeka.core.tool.JkInject;
import dev.jeka.core.tool.JkPostInit;
import dev.jeka.core.tool.KBean;
import dev.jeka.core.tool.builtins.project.ProjectKBean;

import java.nio.file.Path;

/**
 * This builds a Java library and publish it on a maven repo using Project plugin. A Java library means a jar that
 * is not meant to be consumed by end-user but as a dependency of other Java projects.<p>
 *
 * @author Jerome Angibaud
 * @formatter:off
 */
public class SimpleWarKBean extends KBean {

    public String port = "8080";

    public String jettyRunnerVersion = "10.0.26";

    @JkInject
    ProjectKBean projectKBean;

    @JkPostInit
    private void postInit(ProjectKBean projectKBean) {
        JkProject project = projectKBean.project;
        project.setModuleId("dev.jeka.samples:war-project")
                .setVersion("1.0-SNAPSHOT")
                .setJvmTargetVersion(JkJavaVersion.V8)
                .compilation.layout.clearSources().addSources("src/main/javaweb");
        project.test.setSkipped(true);

        project.flatFacade.dependencies.compile.modify(deps -> deps
                .and("com.google.guava:guava:33.8.0-jre")
                .and("javax.servlet:javax.servlet-api:4.0.1"));
        project.flatFacade.dependencies.runtime
                .remove("javax.servlet:javax.servlet-api");
        JkJ2eWarProjectAdapter.of().configure(project);
    }

    public void cleanPackRun() {
        JkProject project = projectKBean.project;
        project.clean();
        project.pack.run();
        JkMavenPublication.of(project.asBuildable()).publishLocal();
    }

    public void check() {
        runWarWithJetty();
    }

    public void runWarWithJetty() {
        projectKBean.pack();
        Path jettyRunner = JkRepoProperties.of(getRunbase().getProperties()).getDownloadRepos().get("org.eclipse.jetty:jetty-runner:"
                + jettyRunnerVersion);
        JkJavaProcess.ofJavaJar(jettyRunner, null)
                .addParams(projectKBean.project.artifactLocator.getMainArtifactPath().toString(), "--port", port).exec();
    }

    public static void main(String[] args) {
	    JkLauncher.kbean(SimpleWarKBean.class, args, "-LS=DEBUG").cleanPackRun();
    }

}
