import dev.jeka.core.api.depmanagement.JkDependencySet;
import dev.jeka.core.api.project.JkCompileLayout;
import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.api.tooling.intellij.JkIntellijIml;
import dev.jeka.core.tool.JkPostInit;
import dev.jeka.core.tool.KBean;
import dev.jeka.core.tool.builtins.project.ProjectKBean;
import dev.jeka.core.tool.builtins.tooling.ide.IntellijKBean;
import dev.jeka.core.tool.builtins.tooling.maven.MavenKBean;

/*
 * The plugin jar is a shade jar (@project.pack.jarType=SHADE in jeka.properties): jib-core and its dependencies
 * (Guava, Jackson, Google HTTP client, Apache HttpClient, Commons Compress...) are embedded and relocated under
 * 'dev.jeka.plugins.jib._shaded', so that they don't clash with the classpath of the builds using the plugin.
 * The published POM declares none of them.
 *
 * zstd-jni is the exception: its classes bind to native methods by name, so relocating them would break them.
 * It is kept out of the jar and declared as a regular dependency in the POM.
 */
class JibCustom extends KBean {

    static final String JIB_CORE = "com.google.cloud.tools:jib-core:0.28.3";

    private static final String ZSTD_JNI_MODULE = "com.github.luben:zstd-jni";

    // Version required by jib-core above
    static final String ZSTD_JNI = ZSTD_JNI_MODULE + ":1.5.5-5";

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
                .setModuleId("dev.jeka:jib-plugin")
                .setLayoutStyle(JkCompileLayout.Style.SIMPLE)
                .setMixResourcesAndSources();
        project.flatFacade.dependencies.compile
                .add(JkLocator.getJekaJarPath())
                .add(JIB_CORE);

        // The runtime dependencies are those embedded in the shade jar: neither JeKa, provided by the running JeKa,
        // nor zstd-jni, declared in the POM
        project.flatFacade.dependencies.runtime
                .remove(JkLocator.getJekaJarPath())
                .modify(deps -> deps.andGlobalExclusion(ZSTD_JNI_MODULE));

        project.flatFacade.dependencies.test
                .add(ZSTD_JNI)
                .add("org.junit.platform:junit-platform-launcher:1.12.0")
                .add("org.junit.jupiter:junit-jupiter:5.12.0");

        // Tests of the 'e2e' package run the jeka command line of the repo on the shade jar: they run with 'e2eTest'
        project.e2eTest.setupBasic();
    }

    @JkPostInit
    private void postInit(MavenKBean mavenKBean) {
        mavenKBean.getPublication()
                .customizeDependencies(deps -> JkDependencySet.of().and(ZSTD_JNI))
                .pomMetadata
                    .setProjectName("Jeka plugin for Jib")
                    .setProjectDescription("A Jeka plugin to build container images with Jib, without a Docker daemon");
    }

}
