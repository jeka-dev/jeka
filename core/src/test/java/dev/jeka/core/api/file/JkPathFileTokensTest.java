package dev.jeka.core.api.file;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JkPathFileTokensTest {

    @Test
    void copyReplacingTokens_shorterContent_replacesWholeFile(@TempDir Path dir) throws Exception {
        Path source = Files.writeString(dir.resolve("source.txt"), "short");
        Path target = Files.writeString(dir.resolve("target.txt"), "a much longer previous content");

        JkPathFile.of(source).copyReplacingTokens(target, Map.of("${x}", "y"), StandardCharsets.UTF_8);

        assertEquals("short", Files.readString(target).strip());
    }
}
