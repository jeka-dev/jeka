package e2e;

import dev.jeka.core.api.system.JkProcResult;
import dev.jeka.core.api.system.JkProcess;
import dev.jeka.core.internal.utils.StringUtils;
import dev.jeka.core.internal.utils.SystemUtils;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Runs the 'jib' KBean with the jeka command line of the repo and the shade jar of the plugin, on a small project.
 * Images are written to tar files: no Docker is needed.
 */
class JibKBeanE2eTest {

    private static final String PROPERTIES = """
            @project=on
            @project.layout.style=SIMPLE
            @project.moduleId=acme:jib-e2e
            @project.version=1.0
            @project.pack.mainClass=sample.Main
            @jib.imageName=jk-test-jib-e2e:$version
            @jib.jvmOptions=-Xmx64m
            """;

    private static final String JAVA = """
            package sample;
            public class Main {
                public static void main(String[] args) {
                    System.out.println("Hello Jib");
                }
            }
            """;

    private static Path jekaCmd;

    private static Path pluginJar;

    @TempDir
    Path baseDir;

    @BeforeAll
    static void beforeAll() {
        // Windows can't run the 'jeka' shell script: jeka.bat runs jeka.ps1, as for Windows users
        jekaCmd = findFirstExisting("core/jeka-output/distrib/bin/" + (SystemUtils.IS_WINDOWS ? "jeka.bat" : "jeka"));
        pluginJar = findFirstExisting("plugins/plugins.jib/jeka-output/dev.jeka.jib-plugin.jar");
    }

    @BeforeEach
    void setUp() throws IOException {
        Files.writeString(baseDir.resolve("jeka.properties"), PROPERTIES);
        Files.createDirectories(baseDir.resolve("src/sample"));
        Files.writeString(baseDir.resolve("src/sample/Main.java"), JAVA);
        Files.writeString(baseDir.resolve("src/app.properties"), "foo=bar");
    }

    @Test
    void pluginJar_containsOnlyRelocatedClasses() throws IOException {
        try (JarFile jar = new JarFile(pluginJar.toFile())) {
            List<String> notRelocated = jar.stream()
                    .map(JarEntry::getName)
                    .filter(name -> name.endsWith(".class"))
                    .filter(name -> !name.startsWith("META-INF/"))
                    .filter(name -> !name.startsWith("dev/jeka/plugins/jib/"))
                    .collect(Collectors.toList());
            assertEquals(List.of(), notRelocated);
            assertNotNull(jar.getEntry("dev/jeka/plugins/jib/_shaded/com/google/cloud/tools/jib/api/Jib.class"));
            assertNotNull(jar.getEntry("dev/jeka/plugins/jib/JibKBean.class"));
        }
    }

    @Test
    void buildToTar_scratchBaseImage_writesImage() {
        JkProcResult result = jeka("jib: buildToTar baseImage=scratch");

        assertEquals(0, result.getExitCode(), () -> output(result));
        assertTrue(Files.isRegularFile(baseDir.resolve("jeka-output/jib-image.tar")), output(result));
        assertTrue(output(result).contains("Image jk-test-jib-e2e:1.0 built"), output(result));
        // No '/app/libs/*': the project has no dependencies
        assertTrue(output(result).contains("[java, -Xmx64m, -cp, /app/resources:/app/classes, sample.Main]"),
                output(result));
    }

    @Test
    void buildToRegistry_noImageName_failsWithHint() {
        JkProcResult result = jeka("jib: buildToRegistry baseImage=scratch imageName=");

        assertNotEquals(0, result.getExitCode(), () -> output(result));
        assertTrue(output(result).contains("Set the image to push with @jib.imageName"), output(result));
    }

    // Pulls the default base image from Docker Hub
    @Test
    @EnabledIfEnvironmentVariable(named = "JEKA_RUN_SLOW_TEST", matches = "true")
    void buildToTar_defaultBaseImage_writesImage() {
        JkProcResult result = jeka("jib: buildToTar");

        assertEquals(0, result.getExitCode(), () -> output(result));
        assertTrue(Files.isRegularFile(baseDir.resolve("jeka-output/jib-image.tar")), output(result));
        assertTrue(output(result).contains("Using base image with digest"), output(result));
    }

    private JkProcResult jeka(String cmdLine) {
        return JkProcess.of(jekaCmd.toString())
                .setWorkingDir(baseDir)
                .addParams("-cp=" + pluginJar)
                .addParams(StringUtils.parseCommandline(cmdLine))
                .addParams("--stacktrace")
                .addEnv("jeka.distrib.location", jekaCmd.getParent().toString())
                .setDestroyAtJvmShutdown(true)
                .setLogCommand(false)
                .setCollectStdout(true)
                .setCollectStderr(true)
                .setFailOnError(false)
                .exec();
    }

    private static String output(JkProcResult result) {
        return result.getStdoutAsString() + result.getStderrAsString();
    }

    // Tests run from the plugin dir or from the repo root
    private static Path findFirstExisting(String pathFromRepoRoot) {
        Path fromPluginDir = Paths.get("../..").resolve(pathFromRepoRoot).toAbsolutePath().normalize();
        if (Files.exists(fromPluginDir)) {
            return fromPluginDir;
        }
        Path fromRoot = Paths.get(pathFromRepoRoot).toAbsolutePath().normalize();
        assertTrue(Files.exists(fromRoot), "Cannot find " + fromPluginDir + " nor " + fromRoot);
        return fromRoot;
    }

}
