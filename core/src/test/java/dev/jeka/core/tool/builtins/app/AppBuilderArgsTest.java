package dev.jeka.core.tool.builtins.app;

import dev.jeka.core.internal.utils.SystemUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AppBuilderArgsTest {

    @Test
    void defaultBuildArgs_script_packsBase(@TempDir Path base) {
        assertEquals(List.of("jekasrc:", "pack"), AppBuilder.defaultBuildArgs(base, RuntimeMode.JVM));
    }

    @Test
    void defaultBuildArgs_project_packsFatJar(@TempDir Path base) throws Exception {
        Files.createDirectories(base.resolve("src"));
        assertEquals(List.of("project:", "pack", "pack.jarType=FAT", "pack.detectMainClass=true"),
                AppBuilder.defaultBuildArgs(base, RuntimeMode.JVM));
    }

    @Test
    void defaultBuildArgs_native_compiles(@TempDir Path base) {
        assertEquals(List.of("native:", "compile"), AppBuilder.defaultBuildArgs(base, RuntimeMode.NATIVE));
    }

    @Test
    void defaultBuildArgs_bundle_packsBundle(@TempDir Path base) {
        List<String> args = AppBuilder.defaultBuildArgs(base, RuntimeMode.BUNDLE);
        assertEquals(List.of("jekasrc:", "pack", "bundle:", "pack"), args.subList(0, 4));
        assertEquals(SystemUtils.IS_WINDOWS, args.contains("jpackage.options.windows.--type=app-image"));
        assertTrue(args.size() <= 5);
    }

}
