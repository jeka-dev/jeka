import dev.jeka.core.api.depmanagement.JkRepoSet;
import dev.jeka.core.api.depmanagement.JkTransitivity;
import dev.jeka.core.api.depmanagement.publication.JkMavenPublication;
import dev.jeka.core.api.depmanagement.resolution.JkResolutionParameters;
import dev.jeka.core.api.file.JkPathMatcher;
import dev.jeka.core.api.project.*;
import dev.jeka.core.api.testing.JkTestProcessor;
import dev.jeka.core.api.testing.JkTestSelection;
import dev.jeka.core.internal.utils.PathUtils;
import dev.jeka.core.tool.JkDoc;
import dev.jeka.core.tool.JkDep;
import dev.jeka.core.tool.JkPostInit;
import dev.jeka.core.tool.KBean;
import dev.jeka.core.tool.builtins.tooling.ide.IntellijKBean;
import org.eclipse.jdt.internal.compiler.tool.EclipseCompiler;


import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.LocalDateTime;

/**
 * A pretty exhaustive usage of {@link JkProject} api.
 */
@JkDep("../../plugins/plugins.jacoco/jeka-output/dev.jeka.jacoco-plugin.jar")
@JkDep("org.eclipse.jdt:ecj:3.47.0")  // Inject Eclipse compiler that we are using in this build
class JkProjectCustom extends KBean implements JkIdeSupportSupplier {

    JkProject project = project();

    JkMavenPublication mavenPublication = mavenPublication(project);

    @JkPostInit
    private void postInt(IntellijKBean intellijKBean) {
        intellijKBean.replaceLibByModule("dev.jeka.jacoco-plugin.jar", "plugins.jacoco")
                .replaceLibByModule("dev.jeka.jeka-core.jar", "core");
    }

    @JkDoc("Clean output and create the bin jar for this project")
    public void cleanPack() {
        project().clean().pack.run();
    }

    @JkDoc("Pulish on Maven repo")
    public void publish() {
        mavenPublication.publish();
    }

    @Override
    public JkIdeSupport getJavaIdeSupport() {
        return project().getJavaIdeSupport();
    }


    /*
     * Configures plugins to be bound to this command class. When this method is called, option
     * fields have already been injected from command line.
     */
    private JkProject project() {
        JkProject project = JkProject.of().setBaseDir(getBaseDir());

        // we want to create regular and fat jar, when 'pack' is invoked.
        project.pack.actions.append(project.pack::createFatJar);

        // Control on how dependency resolver behavior
        project
            .dependencyResolver
                .setUseInMemoryCache(true)
                .getDefaultParams()
                    .setRefreshed(true)
                    .setFailOnDependencyResolutionError(false)
                    .setConflictResolver(JkResolutionParameters.JkConflictResolver.STRICT);

        // Control on overall compiler
        project
            .compilerToolChain
                .setCompileTool(new EclipseCompiler(), "-warn:nullDereference,unusedPrivate");

        // Control on 'production code' compilation
        project
            .compilation
                .addJavaCompilerOptions("-g")
                .addSourceGenerator(new MySourceGenerator()) /// Custom basic source generator
                .dependencies
                    // The STRICT conflict resolver fails on any module required in several versions:
                    // exclude the transitive ones that conflict with each other or with guava.
                    .addWithExclusions("com.google.api-client:google-api-client:2.9.3",
                        "com.google.guava:guava",
                        "com.google.errorprone:error_prone_annotations",
                        "com.google.j2objc:j2objc-annotations",
                        "com.google.oauth-client:google-oauth-client",
                        "com.google.auth:google-auth-library-oauth2-http",
                        "io.grpc:grpc-context",
                        "commons-codec:commons-codec")
                    .add("com.google.guava:guava:33.8.0-jre")
                    .add("org.codehaus.plexus:plexus-container-default:2.1.1");


        // Control on 'test code compilation' (same as for 'prod code')
        project.test.compilation.addJavaCompilerOptions("-g");
        project.test.compilation.dependencies   // guava requires a newer jspecify
                .addWithExclusions("org.junit.jupiter:junit-jupiter:6.1.3", "org.jspecify:jspecify");

        // test settings
        project.test.selection.addIncludePatterns(JkTestSelection.IT_PATTERN);
        project.test.processor
                    .setFork(true)
                    // ...
                    .engineBehavior
                        //...
                        .setProgressDisplayer(JkTestProcessor.JkProgressStyle.FULL);

        project.pack.javadocProcessor.addOptions("--enable-preview");
        project.pack
                .customizeFatJarContent(pathTreeSet ->  pathTreeSet
                        .withMatcher(JkPathMatcher.of(false, "**/*.jks")))
                .runtimeDependencies
                        .remove("org.codehaus.plexus:plexus-container-default")
                        .add("com.h2database:h2:2.5.252");
        return project;
    }

    private JkMavenPublication mavenPublication(JkProject project) {

        JkMavenPublication mavenPublication = JkMavenPublication.of(project.asBuildable());
        mavenPublication
                .setModuleId("dev.jeka.examples:my-sample")
                .setVersion("1.0.0")
                .setDefaultSigner((path1, path2) -> {})   // sign published artifact
                .setRepos(JkRepoSet.of("https://my.org.repository/internal"))

                .customizeDependencies(deps -> deps  // Fine tune published transitive dependencies
                        .withTransitivity("com.google.guava:guava", JkTransitivity.RUNTIME)
                )
                .pomMetadata   // Metadata required to publish on Maven Central
                .addLicense("A licence", "https://org.my.license")
                .addDeveloper("John", "Doe", "g-mol", "johndoe@gmol.com")
                .setProjectName("My project name")
                .setProjectDescription("My project description")
                .setProjectUrl("https://my.project.url")
                .setScmConnection("git://my.git.repo/for.project")
                .setScmDeveloperConnection("https://my.scn.dev.connectyion");
        return mavenPublication;
    }

    public static class MySourceGenerator implements JkProjectSourceGenerator {

        @Override
        public String getDirName() {
            return "my-generated-prop-resources";
        }

        @Override
        public void generate(JkProject project, Path generatedSourceDir) {
            Path resources = generatedSourceDir.resolve("org/example/my-resources.properties");
            PathUtils.createDirectories(resources.getParent());
            PathUtils.write(resources, (
                    "my-value=2\n" +
                    "my-build-time=" + LocalDateTime.now())
                .getBytes(StandardCharsets.UTF_8));
        }
    }

}