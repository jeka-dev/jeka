package dev.jeka.core.tool.builtins.app;

import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.utils.JkUtilsSystem;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

class AppBuilderTest {

    @Test
    void createShellFile_passesArgumentsAsIs() throws Exception {
        Assumptions.assumeFalse(JkUtilsSystem.IS_WINDOWS);
        Path dir = Files.createTempDirectory("jk-app-builder");
        Path workDir = Files.createDirectories(dir.resolve("work"));
        Files.createFile(workDir.resolve("file-to-not-expand"));

        // A fake 'jeka' printing its arguments, one per line
        Path binDir = Files.createDirectories(dir.resolve("bin"));
        Path fakeJeka = Files.writeString(binDir.resolve("jeka"),
                "#!/bin/sh\nfor arg in \"$@\"; do echo \"$arg\"; done\n");
        fakeJeka.toFile().setExecutable(true);
        Path shellFile = AppBuilder.createShellFile(dir.resolve("app"), dir.resolve("cowsay.jar"));

        ProcessBuilder processBuilder = new ProcessBuilder(shellFile.toString(), "*", "a b")
                .directory(workDir.toFile())
                .redirectErrorStream(true);
        processBuilder.environment().put("PATH", binDir + ":" + System.getenv("PATH"));
        Process process = processBuilder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        process.waitFor();

        List<String> args = Arrays.asList(output.split("\n"));
        Assertions.assertEquals(List.of("-r", dir.resolve("app").toString(), "-p", "*", "a b"), args);
        JkPathTree.of(dir).deleteRoot();
    }

    @Test
    void findRunnableJar_skipsNonRunnableJars() throws Exception {
        Path dir = Files.createTempDirectory("jk-app-builder-jars");
        for (String name : List.of("original-zapp.jar", "zapp-plain.jar", "zapp-sources.jar", "zapp-javadoc.jar",
                "zapp.sh", "zapp.jar")) {
            Files.createFile(dir.resolve(name));
        }
        Assertions.assertEquals(dir.resolve("zapp.jar"), AppBuilder.findRunnableJar(dir));
        JkPathTree.of(dir).deleteRoot();
    }

    @Test
    void findNativeExecutable_skipsSharedLibraries() throws Exception {
        Assumptions.assumeFalse(JkUtilsSystem.IS_WINDOWS);
        Path dir = Files.createTempDirectory("jk-app-builder-native");

        // native-image writes the JDK libraries an application needs besides the executable, e.g. for AWT
        for (String name : List.of("libawt.dylib", "libjava.dylib", "libawt.so", "libjava.so", "zapp", "zapp.jar",
                "run.jvmoptions")) {
            Files.createFile(dir.resolve(name));
        }
        for (String name : List.of("libjava.dylib", "libjava.so", "zapp")) {
            dir.resolve(name).toFile().setExecutable(true);
        }
        Assertions.assertEquals(dir.resolve("zapp"), AppBuilder.findNativeExecutable(dir));
        JkPathTree.of(dir).deleteRoot();
    }

    @Test
    void findNativeExecutable_onlySharedLibraries_fails() throws Exception {
        Assumptions.assumeFalse(JkUtilsSystem.IS_WINDOWS);
        Path dir = Files.createTempDirectory("jk-app-builder-native-libs");
        for (String name : List.of("libjava.dylib", "libjava.so", "zapp.jar")) {
            Files.createFile(dir.resolve(name)).toFile().setExecutable(true);
        }
        Assertions.assertThrows(IllegalStateException.class, () -> AppBuilder.findNativeExecutable(dir));
        JkPathTree.of(dir).deleteRoot();
    }

    @Test
    void findSharedLibraries_listsLibrariesBesidesExecutable() throws Exception {
        Path dir = Files.createTempDirectory("jk-app-builder-shared-libs");
        for (String name : List.of("zapp", "zapp.exe", "zapp.jar", "libjava.dylib", "libawt.so", "awt.dll")) {
            Files.createFile(dir.resolve(name));
        }
        Files.createDirectories(dir.resolve("classes.so"));
        Assertions.assertEquals(List.of(dir.resolve("awt.dll"), dir.resolve("libawt.so"), dir.resolve("libjava.dylib")),
                AppBuilder.findSharedLibraries(dir));
        JkPathTree.of(dir).deleteRoot();
    }

    @Test
    void findSharedLibraries_none_isEmpty() throws Exception {
        Path dir = Files.createTempDirectory("jk-app-builder-no-shared-libs");
        Files.createFile(dir.resolve("zapp"));
        Assertions.assertEquals(List.of(), AppBuilder.findSharedLibraries(dir));
        JkPathTree.of(dir).deleteRoot();
    }

    @Test
    void findRunnableJar_onlyNonRunnableJars_fails() throws Exception {
        Path dir = Files.createTempDirectory("jk-app-builder-no-jar");
        Files.createFile(dir.resolve("original-zapp.jar"));
        Assertions.assertThrows(IllegalStateException.class, () -> AppBuilder.findRunnableJar(dir));
        JkPathTree.of(dir).deleteRoot();
    }

}
