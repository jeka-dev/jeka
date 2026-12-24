package dev.jeka.core.tool.builtins.project;

import dev.jeka.core.api.java.JkJavaVersion;
import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.api.system.JkProcess;
import dev.jeka.core.internal.java.tools.Jpackage;
import dev.jeka.core.internal.utils.SystemUtils;
import dev.jeka.core.tool.KBeanTestLoader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BundleKBeanTest {

    @TempDir
    Path tempDir;

    @Test
    void pack_customJreNoDeclaredModules_modulesAreComputed() throws Exception {
        Path baseDir = tempDir.toRealPath();
        String release = packAndReadRelease(baseDir, "");
        assertTrue(release.contains("java.logging"), release);
        assertFalse(release.contains("java.sql"), release);
    }

    @Test
    void pack_customJreModulesSetByUser_modulesAreKept() throws Exception {
        Path baseDir = tempDir.toRealPath();
        String release = packAndReadRelease(baseDir,
                "@bundle.jlink.options.all.--add-modules=java.base,java.xml\n");
        assertTrue(release.contains("java.xml"), release);
        assertFalse(release.contains("java.logging"), release);
    }

    @Test
    void jdkHome_jdkSetInProperties_isUsed() throws Exception {
        Path baseDir = tempDir.toRealPath();
        Path jdkHome = Files.createDirectories(baseDir.resolve("my-jdk"));
        String javaVersion = JkJavaVersion.ofCurrent().toString();
        write(baseDir.resolve("jeka.properties"), "@project=on\n@bundle=on\njeka.jdk." + javaVersion + "="
                + jdkHome.toString().replace("\\", "/") + "\n");
        assertEquals(jdkHome, KBeanTestLoader.load(baseDir, BundleKBean.class).jdkHome());
    }

    @Test
    void selectForOs_eachOs_returnsItsValue() {
        assertEquals("win", BundleKBean.selectForOs(true, false, "win", "mac", "linux"));
        assertEquals("mac", BundleKBean.selectForOs(false, true, "win", "mac", "linux"));
        assertEquals("linux", BundleKBean.selectForOs(false, false, "win", "mac", "linux"));
    }

    @Test
    void jlinkProjectOptions_projectHasModulePath_passesIt() throws Exception {
        Path baseDir = tempDir.toRealPath();
        Path modDir = Files.createDirectories(baseDir.resolve("mods"));
        write(baseDir.resolve("jeka.properties"), "@project=on\n@bundle=on\n@bundle.customJre=true\n"
                + "@bundle.jlink.options.all.--add-modules=java.base\n");
        BundleKBean bundle = KBeanTestLoader.load(baseDir, BundleKBean.class);
        bundle.getRunbase().load(ProjectKBean.class).project.jpmsModules.modulePathCustomizer
                .append(paths -> paths.add(modDir));

        List<String[]> options = bundle.jlinkProjectOptions();

        String[] modulePath = options.stream().filter(o -> o[0].equals("--module-path")).findFirst().orElseThrow();
        assertTrue(modulePath[1].contains(modDir.toString()), Arrays.toString(modulePath));
        assertFalse(options.stream().anyMatch(o -> o[0].equals("--add-modules")), "set by user, not computed");
    }

    @Test
    void setProjectOptions_noCustomJreWithModulePathAndJdeps_addsBoth() throws Exception {
        Path baseDir = tempDir.toRealPath();
        Path modDir = Files.createDirectories(baseDir.resolve("mods"));
        write(baseDir.resolve("jeka.properties"), "@project=on\n@project.pack.mainClass=app.Main\n@bundle=on\n"
                + "@bundle.jpackage.options.all.--add-modules=JDEPS-COMPUTE\n");
        write(baseDir.resolve("src/main/java/app/Main.java"),
                "package app; public class Main { public static void main(String[] args) { "
                        + "java.util.logging.Logger.getGlobal(); } }");
        BundleKBean bundle = KBeanTestLoader.load(baseDir, BundleKBean.class);
        ProjectKBean projectKBean = bundle.getRunbase().load(ProjectKBean.class);
        projectKBean.project.jpmsModules.modulePathCustomizer.append(paths -> paths.add(modDir));
        projectKBean.project.pack.run();
        Jpackage jpackage = Jpackage.of();

        bundle.setProjectOptions(jpackage, projectKBean.project.artifactLocator.getMainArtifactPath());

        List<String> modulePath = jpackage.findOptionValues("--module-path").orElseThrow();
        assertTrue(modulePath.get(0).contains(modDir.toString()), modulePath.toString());
        List<String> addModules = jpackage.findOptionValues("--add-modules").orElseThrow();
        assertTrue(addModules.get(0).contains("java.logging"), addModules.toString());
    }

    // As the javafx plugin does: declares a module path, and the modules to add
    @Test
    void pack_projectHasModules_appFindsThemAndTheDefaultJdkModules() throws Exception {
        Path baseDir = tempDir.toRealPath();
        BundleKBean bundle = loadAppUsingModule(baseDir, "");
        bundle.pack();
        assertEquals("fxlib=true java.sql=true", runBundledApp(baseDir));
    }

    @Test
    void pack_projectHasModulesAndJdepsCompute_appFindsThem() throws Exception {
        Path baseDir = tempDir.toRealPath();
        BundleKBean bundle = loadAppUsingModule(baseDir,
                "@bundle.jpackage.options.all.--add-modules=JDEPS-COMPUTE,java.xml\n");
        bundle.pack();
        assertEquals("fxlib=true java.sql=false", runBundledApp(baseDir));
        String release = Files.readString(findFile(baseDir.resolve("jeka-output/app"), "release"));
        assertTrue(release.contains("java.xml"), release);
        assertTrue(release.contains("java.logging"), release);
    }

    @Test
    void pack_jdepsComputeWithoutModulePath_bundlesComputedModules() throws Exception {
        Path baseDir = tempDir.toRealPath();
        write(baseDir.resolve("jeka.properties"), "@project=on\n@project.pack.mainClass=app.Main\n@bundle=on\n"
                + APP_IMAGE_PROPS + "@bundle.jpackage.options.all.--add-modules=JDEPS-COMPUTE\n");
        writeMain(baseDir);
        KBeanTestLoader.load(baseDir, BundleKBean.class).pack();
        String release = Files.readString(findFile(baseDir.resolve("jeka-output/app"), "release"));
        assertTrue(release.contains("java.logging"), release);
        assertFalse(release.contains("java.sql"), release);
    }

    @Test
    void pack_customJreAndJdepsCompute_isIgnored() throws Exception {
        String release = packAndReadRelease(tempDir.toRealPath(),
                "@bundle.jpackage.options.all.--add-modules=JDEPS-COMPUTE\n");
        assertTrue(release.contains("java.logging"), release);
    }

    // As logback, a module requiring slf4j
    @Test
    void pack_customJreAndDependencyRequiringAnotherOne_bundlesTheirJdkModules() throws Exception {
        Path baseDir = tempDir.toRealPath();
        Path api = createLib(baseDir, "api", "module api { exports api; }",
                "package api; public class Api { }");
        Path impl = createLib(baseDir, "impl", "module impl { requires api; requires java.sql; exports impl; }",
                "package impl; public class Impl { public api.Api api; public java.sql.Connection connection; }", api);
        write(baseDir.resolve("jeka.properties"), "@project=on\n@project.pack.mainClass=app.Main\n@bundle=on\n"
                + "@bundle.customJre=true\n" + APP_IMAGE_PROPS);
        write(baseDir.resolve("src/main/java/app/Main.java"), """
                package app;
                public class Main {
                    public static void main(String[] args) {
                        System.out.println(new impl.Impl().connection + " "
                            + ModuleLayer.boot().findModule("java.sql").isPresent());
                    }
                }
                """);
        BundleKBean bundle = KBeanTestLoader.load(baseDir, BundleKBean.class);
        bundle.getRunbase().load(ProjectKBean.class).project.compilation.dependencies.add(api).add(impl);
        bundle.pack();
        assertEquals("null true", runBundledApp(baseDir));
        String release = Files.readString(baseDir.resolve("jeka-output/jlink/custom-jre/release"));
        assertFalse(release.contains("java.desktop"), release);
    }

    private static Path createLib(Path baseDir, String name, String moduleInfo, String source, Path... deps)
            throws Exception {
        Path dir = baseDir.resolve("lib-" + name);
        String className = Character.toUpperCase(name.charAt(0)) + name.substring(1);
        write(dir.resolve("src/main/java/module-info.java"), moduleInfo);
        write(dir.resolve("src/main/java/" + name + "/" + className + ".java"), source);
        JkProject project = JkProject.of().setBaseDir(dir);
        for (Path dep : deps) {
            project.compilation.dependencies.add(dep);
        }
        project.pack.run();
        return project.artifactLocator.getMainArtifactPath().toAbsolutePath();
    }

    private static final String APP_IMAGE_PROPS = "@bundle.jpackage.options.all.--type=app-image\n"
            + "@bundle.jpackage.options.all.--name=app\n"
            + "@bundle.jpackage.options.windows.--win-console=\n";

    // The 'fxlib' module is only on the module path, not in the runtime libs
    private BundleKBean loadAppUsingModule(Path baseDir, String extraProps) throws Exception {
        Path libJar = createLib(baseDir, "fxlib", "module fxlib { exports fxlib; }",
                "package fxlib; public class Fxlib { }");

        write(baseDir.resolve("jeka.properties"), "@project=on\n@project.pack.mainClass=app.Main\n@bundle=on\n"
                + APP_IMAGE_PROPS + extraProps);
        write(baseDir.resolve("src/main/java/app/Main.java"), """
                package app;
                public class Main {
                    public static void main(String[] args) {
                        java.util.logging.Logger.getGlobal();
                        System.out.println("fxlib=" + new fxlib.Fxlib().getClass().getModule().isNamed()
                            + " java.sql=" + ModuleLayer.boot().findModule("java.sql").isPresent());
                    }
                }
                """);
        BundleKBean bundle = KBeanTestLoader.load(baseDir, BundleKBean.class);
        JkProject project = bundle.getRunbase().load(ProjectKBean.class).project;
        project.compilation.dependencies.add(libJar);
        project.jpmsModules.modulePathCustomizer.append(paths -> paths.add(libJar));
        project.jpmsModules.addModulesCustomizer.append(modules -> modules.add("fxlib"));
        return bundle;
    }

    private static String runBundledApp(Path baseDir) throws Exception {
        Path launcher = findFile(baseDir.resolve("jeka-output"), SystemUtils.IS_WINDOWS ? "app.exe" : "app");
        return JkProcess.of(launcher).setCollectStdout(true).exec().getStdoutAsString().trim();
    }

    private static Path findFile(Path dir, String name) throws Exception {
        Path root = SystemUtils.IS_MACOS && !Files.exists(dir) ? Path.of(dir + ".app") : dir;
        try (Stream<Path> files = Files.walk(root)) {
            return files.filter(file -> file.getFileName().toString().equals(name))
                    .filter(Files::isRegularFile)
                    .findFirst().orElseThrow();
        }
    }

    private static void writeMain(Path baseDir) throws Exception {
        write(baseDir.resolve("src/main/java/app/Main.java"),
                "package app; public class Main { public static void main(String[] args) { "
                        + "java.util.logging.Logger.getGlobal(); } }");
    }

    private static String packAndReadRelease(Path baseDir, String extraProps) throws Exception {
        write(baseDir.resolve("jeka.properties"),
                "@project=on\n@project.pack.mainClass=app.Main\n@bundle=on\n@bundle.customJre=true\n"
                        + "@bundle.jpackage.options.all.--type=app-image\n" + extraProps);
        write(baseDir.resolve("src/main/java/app/Main.java"),
                "package app; public class Main { public static void main(String[] args) { "
                        + "java.util.logging.Logger.getGlobal(); } }");
        KBeanTestLoader.load(baseDir, BundleKBean.class).pack();
        return new String(Files.readAllBytes(baseDir.resolve("jeka-output/jlink/custom-jre/release")));
    }

    private static void write(Path file, String content) throws Exception {
        Files.createDirectories(file.getParent());
        Files.write(file, content.getBytes());
    }

}
