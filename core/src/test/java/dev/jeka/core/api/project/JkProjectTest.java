package dev.jeka.core.api.project;

import dev.jeka.core.api.depmanagement.JkVersion;
import dev.jeka.core.api.depmanagement.*;
import dev.jeka.core.api.depmanagement.JkDependencySet.Hint;
import dev.jeka.core.api.depmanagement.publication.JkMavenPublication;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.file.JkZipTree;
import dev.jeka.core.api.java.JkJavaCompilerToolChain;
import dev.jeka.core.api.file.JkPathTreeSet;
import dev.jeka.core.api.java.JkJavaCompileSpec;
import dev.jeka.core.api.java.JkJavaVersion;
import org.junit.jupiter.api.Assertions;
import dev.jeka.core.api.system.JkException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JkProjectTest {

    @Test
    void displayName_jarOfAnExtractedAndroidLibrary_tellsTheLibrary() {
        assertEquals("okhttp-android-5.4.0-0a1b/classes.jar",
                JkProject.displayName(Path.of("aars", "okhttp-android-5.4.0-0a1b", "classes.jar")));
        assertEquals("okio-jvm-3.17.0.jar", JkProject.displayName(Path.of("repo", "okio-jvm-3.17.0.jar")));
        assertEquals("classes.jar", JkProject.displayName(Path.of("classes.jar")));
    }

    @Test
    void getTestDependencies_containsCompileDependencies() {
        JkProject javaProject = JkProject.of();
        javaProject.compilation.dependencies.add(("a:a"));
        javaProject.test.compilation.dependencies.add("b:b");
        JkDependencySet compileDeps = javaProject.compilation.dependencies.get();
        JkDependencySet testCompileDeps = javaProject.test.compilation.dependencies.get();
        assertEquals(1, compileDeps.getEntries().stream()
                .filter(JkCoordinateDependency.class::isInstance).count());
        assertNotNull(compileDeps.findByModuleId("a:a").orElse(null));
        assertEquals(2, testCompileDeps.getEntries().stream()
                .filter(JkCoordinateDependency.class::isInstance).count());
        assertNotNull(testCompileDeps.findByModuleId("a:a").orElse(null));
        assertNotNull(testCompileDeps.findByModuleId("b:b").orElse(null));
    }

    @Test
    void addDependencies() {
        JkProject project = JkProject.of();
        project.setIncludeTextAndLocalDependencies(false);

        project.compilation.dependencies.add("a:a").add("a:a1");
        project.flatFacade.addCompileOnlyDeps("a:a2");

        project.flatFacade.dependencies.runtime.add("c:c");

        project.flatFacade.dependencies.test.add("b:b");

        assertEquals(3, project.compilation.dependencies.get().getEntries().size());
        assertEquals(3, project.pack.runtimeDependencies.get().getEntries().size());
        assertEquals(5, project.test.compilation.dependencies.get().getEntries().size());
    }

    @Test
    void getTestDependencies_usingSetTestDependency_ok() {
        JkProject project = JkProject.of();
        project.compilation.dependencies
                        .add("com.google.guava:guava:23.0", JkTransitivity.NONE)
                        .add("javax.servlet:javax.servlet-api:4.0.1");
        project.flatFacade.dependencies.runtime
                        .add("org.postgresql:postgresql:42.2.19")
                        .modify(deps -> deps.withTransitivity("com.google.guava:guava", JkTransitivity.RUNTIME))
                        .remove("javax.servlet:javax.servlet-api");
        project.flatFacade.dependencies.test
                        .modify(deps -> deps.and(Hint.first(), "org.mockito:mockito-core:2.10.0"));
        project.setModuleId("my:project").setVersion("MyVersion");
        JkDependencySet testDependencies = project.test.compilation.dependencies.get();
        System.out.println(project.getInfo());
        assertEquals(JkTransitivity.RUNTIME, testDependencies.findByModuleId("com.google.guava:guava").orElse(null).getTransitivity());
        assertNotNull(testDependencies.findByModuleId("javax.servlet:javax.servlet-api").orElse(null));
        assertEquals("org.mockito:mockito-core", testDependencies.getCoordinateDependencies().get(0)
                .getCoordinate().getModuleId().toString());
    }

    @Test
    void addVersionProviderOnCompile_testAndRuntimeHaveVersionProvider() {
        JkVersionProvider versionProvider = JkVersionProvider.of()
                .and("javax.servlet:javax.servlet-api", "4.0.1");
        JkProject project = JkProject.of();
        project.flatFacade.dependencies.runtime
                        .addVersionProvider(versionProvider)
                        .add("javax.servlet:javax.servlet-api");
        JkDependencySet testDeps = project.test.compilation.dependencies.get();
        assertEquals(JkVersion.of("4.0.1"),
                testDeps.getVersionProvider().findVersionOf("javax.servlet:javax.servlet-api").orElse(null));
    }

    @Test
    void getTestDependencies_usingAddTestDependency_ok() {
        JkProject project = JkProject.of();
        project.compilation.dependencies
                    .add("com.google.guava:guava:23.0", JkTransitivity.NONE)
                    .add("javax.servlet:javax.servlet-api:4.0.1");
        project.pack.runtimeDependencies
                    .add("org.postgresql:postgresql:42.2.19")
                    .modify(deps -> deps.withTransitivity("com.google.guava:guava", JkTransitivity.RUNTIME))
                    .remove("javax.servlet:javax.servlet-api");
        project.test.compilation.dependencies
                    .modify(deps -> deps.and(Hint.first(), "io.rest-assured:rest-assured:4.3.3"))
                    .modify(deps -> deps.and(Hint.first(), "org.mockito:mockito-core:2.10.0"));
        project.setModuleId("my:project").setVersion("MyVersion");

        JkDependencySet testDependencies = project.test.compilation.dependencies.get();
        System.out.println(project.getInfo());
        assertEquals(JkTransitivity.RUNTIME, testDependencies.findByModuleId("com.google.guava:guava").orElse(null).getTransitivity());
        assertNotNull(testDependencies.findByModuleId("javax.servlet:javax.servlet-api").orElse(null));
        assertEquals("org.mockito:mockito-core", testDependencies.getCoordinateDependencies().get(0)
                .getCoordinate().getModuleId().toString());
        assertEquals("io.rest-assured:rest-assured", testDependencies.getCoordinateDependencies().get(1)
                .getCoordinate().getModuleId().toString());
    }

    @Test
    void getPublishMavenDependencies_ok() {
        JkProject project = JkProject.of();
        project.compilation.dependencies
                        .add("com.google.guava:guava:23.0", JkTransitivity.NONE)
                        .add("javax.servlet:javax.servlet-api:4.0.1");
        project.pack.runtimeDependencies
                        .add("org.postgresql:postgresql:42.2.19")
                        .modify(deps -> deps.withTransitivity("com.google.guava:guava", JkTransitivity.RUNTIME))
                        .remove("javax.servlet:javax.servlet-api");
        project.test.compilation.dependencies
                        .modify(deps -> deps.and(Hint.first(), "org.mockito:mockito-core:2.10.0"))
                        .modify(deps -> deps.and(Hint.first(), "io.rest-assured:rest-assured:4.3.3"));
        project.setModuleId("my:project").setVersion("MyVersion");

        JkMavenPublication mavenPublication = JkMavenPublication.of(project.asBuildable());
        mavenPublication.customizeDependencies(deps -> deps.minus("org.postgresql:postgresql"));
        JkDependencySet publishDeps = mavenPublication.getDependencies();
        publishDeps.getEntries().forEach(System.out::println);
        assertEquals(1, publishDeps.getEntries().size());
        assertEquals(JkTransitivity.COMPILE, publishDeps.findByModuleId("com.google.guava:guava").orElse(null).getTransitivity());

        // Not part of the runtime dependencies
        Assertions.assertNull(publishDeps.findByModuleId("javax.servlet:javax.servlet-api").orElse(null));
    }

    @Test
    void getPublishMavenDependencies_withSiblingProject_containsSiblingCoordinate() {
        JkProject sibling = JkProject.of().setModuleId("org.example:sibling");
        JkProject project = JkProject.of().setModuleId("org.example:project").setVersion("1.0");
        project.compilation.dependencies.add(sibling.toDependency());
        sibling.setVersion("1.0-sibling");  // the version is taken at publication time

        JkDependencySet publishDeps = JkMavenPublication.of(project.asBuildable()).getDependencies();

        JkCoordinateDependency siblingDep = publishDeps.findByModuleId("org.example:sibling").orElse(null);
        assertNotNull(siblingDep, publishDeps.toString());
        assertEquals("1.0-sibling", siblingDep.getCoordinate().getVersion().getValue());
        assertEquals(JkTransitivity.COMPILE, siblingDep.getTransitivity());
    }

    @Test
    void getPublishMavenDependencies_withSiblingWithoutModuleId_skipsIt() {
        JkProject sibling = JkProject.of();
        JkProject project = JkProject.of().setModuleId("org.example:project").setVersion("1.0");
        project.compilation.dependencies
                .add(sibling.toDependency())
                .add("com.google.guava:guava:23.0");

        JkDependencySet publishDeps = JkMavenPublication.of(project.asBuildable()).getDependencies();

        assertEquals(1, publishDeps.getEntries().size(), publishDeps.toString());
        assertNotNull(publishDeps.findByModuleId("com.google.guava:guava").orElse(null));
    }

    @Test
    void buildableCompile_inProcess_compilesSources() throws Exception {
        Path base = Files.createTempDirectory("jk-buildable-compile");
        Path srcDir = Files.createDirectories(base.resolve("src"));
        Files.writeString(srcDir.resolve("A.java"), "public class A {}");
        Path classDir = base.resolve("classes");
        JkProject project = JkProject.of().setBaseDir(base);
        JkJavaCompileSpec spec = JkJavaCompileSpec.of()
                .setSources(JkPathTreeSet.ofRoots(srcDir))
                .setOutputDir(classDir);

        Assertions.assertTrue(project.asBuildable().compile(spec));
        Assertions.assertTrue(Files.exists(classDir.resolve("A.class")));
        JkPathTree.of(base).deleteRoot();
    }

    @Test
    void fullBuild_runsQualityCheckThenE2eTest() throws Exception {
        Path base = Files.createTempDirectory("jk-full-build");
        List<String> steps = new ArrayList<>();
        JkProject project = fullBuildProject(base, steps);

        project.fullBuild();

        assertEquals(List.of("test", "pack", "quality", "e2e"), steps);
        JkPathTree.of(base).deleteRoot();
    }

    @Test
    void fullBuild_testsSkipped_runsQualityCheckButNotE2eTest() throws Exception {
        Path base = Files.createTempDirectory("jk-full-build-skip");
        List<String> steps = new ArrayList<>();
        JkProject project = fullBuildProject(base, steps);
        project.test.setSkipped(true);

        project.fullBuild();

        assertEquals(List.of("pack", "quality"), steps);
        JkPathTree.of(base).deleteRoot();
    }

    private static JkProject fullBuildProject(Path base, List<String> steps) {
        JkProject project = JkProject.of().setBaseDir(base);
        project.test.postActions.append("record-test", () -> steps.add("test"));
        project.pack.actions.append("record-pack", () -> steps.add("pack"));
        project.qualityCheck.add("record-quality", () -> steps.add("quality"));
        project.e2eTest.add("record-e2e", () -> steps.add("e2e"));
        return project;
    }

    @Test
    void toDependency_compileOnlyDependencies_notExported() {
        JkProject project = JkProject.of();
        project.compilation.dependencies
                .add("com.google.guava:guava:23.0")
                .add("org.projectlombok:lombok:1.18.38");
        project.pack.runtimeDependencies
                .remove("org.projectlombok:lombok")
                .add("org.postgresql:postgresql:42.2.19");

        JkDependencySet exportedDeps = project.toDependency().getExportedDependencies();

        assertNotNull(exportedDeps.findByModuleId("com.google.guava:guava").orElse(null));
        assertNotNull(exportedDeps.findByModuleId("org.postgresql:postgresql").orElse(null));
        Assertions.assertNull(exportedDeps.findByModuleId("org.projectlombok:lombok").orElse(null), exportedDeps.toString());
    }

    @Test
    void runDisplayDependencies() {
        JkProject project = JkProject.of();
        project.compilation.dependencies
                .add("com.google.guava:guava:23.0", JkTransitivity.NONE)
                .add("javax.servlet:javax.servlet-api:4.0.1");
        project.pack.runtimeDependencies
                .add("org.postgresql:postgresql:42.2.19")
                .modify(deps -> deps.withTransitivity("com.google.guava:guava", JkTransitivity.RUNTIME))
                .remove("javax.servlet:javax.servlet-api");
        project.compilation.dependencies.modify(deps -> deps
                .and(Hint.first(), "org.mockito:mockito-core:2.10.0")
                .and(Hint.first(), "io.rest-assured:rest-assured:4.3.3"));
        project.displayDependencyTree();
    }

    @Test
    void addCompileOnlyDependency_ok() {
        JkProject project = JkProject.of();
        project.flatFacade.addCompileOnlyDeps("org.projectlombok:lombok:1.18.30");
        Assertions.assertTrue(project.pack.runtimeDependencies.get().getEntries().isEmpty());
    }

    @Test
    void makeAllArtifacts() throws Exception {
        final Path top = unzipToDir();

        Path base = top.resolve("base");
        JkProject baseProject = JkProject.of().setBaseDir(base);
        baseProject.flatFacade.dependencies.compile
                    .add(JkPopularLibs.APACHE_HTTP_CLIENT.toCoordinate("4.5.14"));
        baseProject.compilation.layout
                .clearSources().addSources("src")
                .clearResources().addResources("res")
                .setMixResourcesAndSources();
        baseProject.pack.run();

        final Path core = top.resolve("core");
        final JkProject coreProject = JkProject.of();
        coreProject.setBaseDir(core);
        coreProject.compilation.dependencies
                .add(baseProject.toDependency());
        coreProject.compilation.layout
                .setSourceSimpleStyle(JkCompileLayout.Concern.PROD);

        coreProject.pack.run();

        final Path desktop = top.resolve("desktop");
        final JkProject desktopProject = JkProject.of();
        desktopProject
                .setBaseDir(desktop);
        desktopProject.compilation.dependencies
                    .add(coreProject.toDependency());
        desktopProject.compilation.layout
                    .setSourceSimpleStyle(JkCompileLayout.Concern.PROD);

        JkPathTree.of(top).deleteRoot();
    }

    @Test
    void pack_afterSourceDeletion_jarsDoNotContainDeletedFiles() throws Exception {
        Path base = Files.createTempDirectory("jk-stale-classes");
        Path srcDir = base.resolve("src/main/java/app");
        Files.createDirectories(srcDir);
        Files.writeString(srcDir.resolve("Kept.java"), "package app; public class Kept {}");
        Path deleted = srcDir.resolve("Deleted.java");
        Files.writeString(deleted, "package app; public class Deleted {}");
        createJars(base);

        Files.delete(deleted);
        JkProject project = createJars(base);   // a new project, as for a second 'jeka' run

        Path binJar = project.getOutputDir().resolve("bin.jar");
        Path fatJar = project.getOutputDir().resolve("fat.jar");
        Path sourceJar = project.getOutputDir().resolve("sources.jar");
        Assertions.assertFalse(Files.exists(project.compilation.layout.resolveClassDir().resolve("app/Deleted.class")));
        try (JkZipTree bin = JkZipTree.of(binJar); JkZipTree fat = JkZipTree.of(fatJar);
             JkZipTree sources = JkZipTree.of(sourceJar)) {
            Assertions.assertTrue(Files.exists(bin.get("app/Kept.class")));
            Assertions.assertFalse(Files.exists(bin.get("app/Deleted.class")));
            Assertions.assertFalse(Files.exists(fat.get("app/Deleted.class")));
            Assertions.assertFalse(Files.exists(sources.get("app/Deleted.java")));
        }
        JkPathTree.of(base).deleteRoot();
    }

    private static JkProject createJars(Path base) {
        JkProject project = JkProject.of().setBaseDir(base);
        project.pack.createBinJar(project.getOutputDir().resolve("bin.jar"));
        project.pack.createFatJar(project.getOutputDir().resolve("fat.jar"));
        project.pack.createSourceJar(project.getOutputDir().resolve("sources.jar"));
        return project;
    }

    @Test
    void prepareRunMain_otherJavaVersionWithExplicitJdk_usesIt() throws Exception {
        Path base = Files.createTempDirectory("jk-run-jdk");
        Path jdkHome = Files.createDirectories(base.resolve("my-jdk"));
        JkJavaVersion otherVersion = JkJavaVersion.ofCurrent().equals(JkJavaVersion.V17)
                ? JkJavaVersion.V21 : JkJavaVersion.V17;
        JkProject project = JkProject.of().setBaseDir(base).setJvmTargetVersion(otherVersion);
        project.compilerToolChain.setJdkHints(JkJavaCompilerToolChain.JkJdks.ofJdkHomeProps(
                java.util.Map.of(otherVersion.toString(), jdkHome.toString())), false);
        project.pack.setMainClass("app.Main");
        Path classDir = Files.createDirectories(project.compilation.layout.resolveClassDir());
        Files.writeString(classDir.resolve("Main.class"), "");  // avoid compilation

        String javaCmd = project.prepareRunMain().getParamAt(0);

        Assertions.assertTrue(javaCmd.startsWith(jdkHome.toString()), javaCmd);
        JkPathTree.of(base).deleteRoot();
    }

    private static Path unzipToDir() throws IOException, URISyntaxException {
        final Path dest = Files.createTempDirectory(JkProjectTest.class.getName());
        final Path zip = Paths.get(JkProjectTest.class.getResource("sample-multi-scriptless.zip").toURI());
        JkZipTree.of(zip).copyTo(dest);
        System.out.println("unzipped in " + dest);
        return dest;
    }

    @Test
    void getRuntimeDependencies_usingDependenciesTxt_ok() {
        JkProject project = JkProject.of()
                    .setIncludeTextAndLocalDependencies(true);
        URL dependencyTxtUrl = JkProjectTest.class.getResource("simple-dependencies-simple.txt");
        project.setDependencyTxtUrl(dependencyTxtUrl);
        JkDependencySet runtimeDependencies = project.pack.runtimeDependencies.get();
        JkCoordinateDependency lombokDep = runtimeDependencies.findMatching(JkCoordinateDependency.of("org.projectlombok:lombok")).orElse(null);
        runtimeDependencies.getEntries().forEach(System.out::println);
        Assertions.assertNull(lombokDep);  // expect lombok not included
    }


    @Test
    void dependenciesTxtFile_failsNamingReplacement(@TempDir Path baseDir) throws IOException {
        Files.writeString(baseDir.resolve("dependencies.txt"), "[compile]\n");
        JkProject project = JkProject.of().setBaseDir(baseDir);
        JkException e = assertThrows(JkException.class, () -> project.compilation.dependencies.get());
        assertTrue(e.getMessage().contains("'jeka.project.deps'"), e.getMessage());
    }

    @Test
    void dependenciesTxtFile_ignoredWhenProjectDepsFilePresent(@TempDir Path baseDir) throws IOException {
        Files.writeString(baseDir.resolve("dependencies.txt"), "[compile]\n");
        Files.writeString(baseDir.resolve(JkProject.PROJECT_DEPENDENCIES_FILE), "[compile]\n");
        JkProject project = JkProject.of().setBaseDir(baseDir);
        assertTrue(project.compilation.dependencies.get().getEntries().isEmpty());
    }

    @Test
    void displayDependencyTree_eachScope_ok(@TempDir Path baseDir) {
        JkProject project = JkProject.of().setBaseDir(baseDir);
        for (String scope : List.of("compile", "runtime", "test", "processor")) {
            project.displayDependencyTree(scope);
        }
    }

    @Test
    void ideSupportCustomizer_appliesEachCustomizer(@TempDir Path baseDir) {
        JkProject project = JkProject.of().setBaseDir(baseDir);
        List<String> calls = new ArrayList<>();
        project.ideSupportCustomizer.append(ideSupport -> calls.add("first"));
        project.ideSupportCustomizer.append(ideSupport -> calls.add("second"));
        assertNotNull(project.getJavaIdeSupport());
        assertEquals(List.of("first", "second"), calls);
    }

    @Test
    void setSkipJavaCompilation_isReversible(@TempDir Path baseDir) {
        JkProject project = JkProject.of().setBaseDir(baseDir);
        assertTrue(!project.compilation.isSkipJavaCompilation());
        project.compilation.setSkipJavaCompilation(true);
        assertTrue(project.compilation.isSkipJavaCompilation());
        project.compilation.setSkipJavaCompilation(false);
        assertTrue(!project.compilation.isSkipJavaCompilation());
    }

    @Test
    void setSkipJavaCompilation_compilesNothing(@TempDir Path baseDir) throws IOException {
        Path src = baseDir.resolve("src/main/java/foo");
        Files.createDirectories(src);
        Files.writeString(src.resolve("Foo.java"), "package foo; public class Foo {}");
        JkProject project = JkProject.of().setBaseDir(baseDir);
        project.compilation.setSkipJavaCompilation(true);
        project.compilation.run();
        assertTrue(!Files.exists(project.compilation.layout.resolveClassDir().resolve("foo/Foo.class")));
    }

    @Test
    void flatFacade_setJvmTargetVersionFromInt(@TempDir Path baseDir) {
        JkProject project = JkProject.of().setBaseDir(baseDir);
        project.flatFacade.setJvmTargetVersion(17);
        assertEquals(JkJavaVersion.V17, project.getJvmTargetVersion());
        project.flatFacade.setBaseDir(baseDir.resolve("other").toString());
        assertEquals(baseDir.resolve("other").toAbsolutePath().normalize(),
                project.getBaseDir().toAbsolutePath().normalize());
    }

    @Test
    void compileLayout_clearSourcesAndResources(@TempDir Path baseDir) {
        JkProject project = JkProject.of().setBaseDir(baseDir);
        JkCompileLayout layout = project.compilation.layout;
        layout.clearSources().clearResources();
        assertTrue(layout.getSources().toList().isEmpty());
        assertTrue(layout.getResources().toList().isEmpty());
    }
}
