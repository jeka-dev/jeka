package dev.jeka.core.api.tooling.nativeimage;

import dev.jeka.core.api.java.JkJavaProcess;
import dev.jeka.core.api.system.JkProcResult;
import dev.jeka.core.api.system.JkProcess;
import dev.jeka.core.internal.utils.SystemUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class JkNativeCompilationParamsTest {

    private static final String INCLUDE_RESOURCES = "-H:IncludeResources=";

    @Test
    void params_noBuildReportByDefault(@TempDir Path dir) {
        List<String> params = compilation(dir, List.of(dir)).getNativeImageParams("out", "cp");

        assertFalse(params.contains("--emit"), params.toString());
        assertFalse(params.contains("build-report"), params.toString());
    }

    @Test
    void params_includeAllResources_matchesClasspathResourcesOnly(@TempDir Path dir) throws IOException {
        Path classDir = Files.createDirectories(dir.resolve("classes"));
        write(classDir.resolve("app/Main.class"));
        write(classDir.resolve("greeting.txt"));
        write(classDir.resolve("sub dir/a+b.properties"));
        Path jar = dir.resolve("lib.jar");
        zip(jar, "fonts/standard.flf", "com/lib/Lib.class", "META-INF/MANIFEST.MF", "META-INF/");

        List<String> params = compilation(dir, List.of(classDir, jar))
                .setIncludesAllResources(true)
                .getNativeImageParams("out", "cp");

        Pattern regex = Pattern.compile(includeResources(params));
        for (String name : List.of("greeting.txt", "sub dir/a+b.properties", "fonts/standard.flf",
                "META-INF/MANIFEST.MF")) {
            assertTrue(regex.matcher(name).matches(), name);
        }
        for (String name : List.of("app/Main.class", "com/lib/Lib.class", "java/lang/uniName.dat",
                "sun/net/www/content-types.properties", "META-INF/")) {
            assertFalse(regex.matcher(name).matches(), name);
        }
    }

    @Test
    void params_includeAllResources_regexNeedsNoEscaping(@TempDir Path dir) throws IOException {
        write(dir.resolve("a dir/my file (1).txt"));

        String regex = includeResources(compilation(dir, List.of(dir))
                .setIncludesAllResources(true)
                .getNativeImageParams("out", "cp"));

        assertFalse(regex.contains(" "), regex);
        assertFalse(regex.contains("\\"), regex);
    }

    @Test
    void params_withoutIncludeAllResources_hasNoResourceRegex(@TempDir Path dir) throws IOException {
        write(dir.resolve("greeting.txt"));

        List<String> params = compilation(dir, List.of(dir)).getNativeImageParams("out", "cp");

        assertTrue(params.stream().noneMatch(param -> param.startsWith(INCLUDE_RESOURCES)), params.toString());
    }

    // native-image reads argument files as the java launcher does
    @Test
    void exec_longParams_passedInArgFileAsIs() throws IOException {
        String value = "repo#ref/my dir/C:\\new\\\"q\"" + "x".repeat(2100);
        List<Path> argFilesBefore = argFiles();

        JkProcResult result = JkNativeCompilation.exec(javaProcess(),
                List.of("-Dkey=" + value, "-XshowSettings:properties", "-version"));

        assertEquals(0, result.getExitCode(), result.getStderrAsString());
        assertTrue(result.getStderrAsString().contains("key = " + value), result.getStderrAsString());
        assertEquals(argFilesBefore, argFiles(), "The argument file should be deleted");
    }

    @Test
    void exec_shortParams_passedOnCommandLineAsIs() {
        String value = "repo#ref/my dir";

        JkProcResult result = JkNativeCompilation.exec(javaProcess(),
                List.of("-Dkey=" + value, "-XshowSettings:properties", "-version"));

        assertEquals(0, result.getExitCode(), result.getStderrAsString());
        assertTrue(result.getStderrAsString().contains("key = " + value), result.getStderrAsString());
    }

    private static JkProcess javaProcess() {
        String java = JkJavaProcess.CURRENT_JAVA_HOME.resolve("bin")
                .resolve(SystemUtils.IS_WINDOWS ? "java.exe" : "java").toString();
        return JkProcess.of(java).setCollectStderr(true).setFailOnError(false);
    }

    private static List<Path> argFiles() throws IOException {
        try (Stream<Path> files = Files.list(Paths.get(System.getProperty("java.io.tmpdir")))) {
            return files.filter(file -> file.getFileName().toString().startsWith("jeka-native-image-cp"))
                    .sorted()
                    .toList();
        }
    }

    private static String includeResources(List<String> params) {
        return params.stream()
                .filter(param -> param.startsWith(INCLUDE_RESOURCES))
                .map(param -> param.substring(INCLUDE_RESOURCES.length()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No " + INCLUDE_RESOURCES + " in " + params));
    }

    // Each test extracts the metadata repository in its own folder: tests may run in parallel JVMs
    private static JkNativeCompilation compilation(Path dir, List<Path> classpath) {
        JkNativeCompilation compilation = JkNativeCompilation.ofClasspath(classpath);
        compilation.reachabilityMetadata.setExtractDir(dir.resolve("reachability-metadata"));
        return compilation;
    }

    private static void write(Path file) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, "x");
    }

    private static void zip(Path zip, String... entries) throws IOException {
        try (OutputStream out = Files.newOutputStream(zip); ZipOutputStream zipOut = new ZipOutputStream(out)) {
            for (String entry : entries) {
                zipOut.putNextEntry(new ZipEntry(entry));
                if (!entry.endsWith("/")) {
                    zipOut.write('x');
                }
                zipOut.closeEntry();
            }
        }
    }
}
