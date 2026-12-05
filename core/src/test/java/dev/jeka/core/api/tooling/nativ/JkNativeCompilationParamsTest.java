package dev.jeka.core.api.tooling.nativ;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class JkNativeCompilationParamsTest {

    private static final String INCLUDE_RESOURCES = "-H:IncludeResources=";

    @Test
    void params_noBuildReportByDefault(@TempDir Path dir) {
        List<String> params = JkNativeCompilation.ofClasspath(List.of(dir)).getNativeImageParams("out", "cp");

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

        List<String> params = JkNativeCompilation.ofClasspath(List.of(classDir, jar))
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

        String regex = includeResources(JkNativeCompilation.ofClasspath(List.of(dir))
                .setIncludesAllResources(true)
                .getNativeImageParams("out", "cp"));

        assertFalse(regex.contains(" "), regex);
        assertFalse(regex.contains("\\"), regex);
    }

    @Test
    void params_withoutIncludeAllResources_hasNoResourceRegex(@TempDir Path dir) throws IOException {
        write(dir.resolve("greeting.txt"));

        List<String> params = JkNativeCompilation.ofClasspath(List.of(dir)).getNativeImageParams("out", "cp");

        assertTrue(params.stream().noneMatch(param -> param.startsWith(INCLUDE_RESOURCES)), params.toString());
    }

    private static String includeResources(List<String> params) {
        return params.stream()
                .filter(param -> param.startsWith(INCLUDE_RESOURCES))
                .map(param -> param.substring(INCLUDE_RESOURCES.length()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No " + INCLUDE_RESOURCES + " in " + params));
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
