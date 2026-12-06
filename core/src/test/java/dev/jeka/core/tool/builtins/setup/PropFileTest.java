package dev.jeka.core.tool.builtins.setup;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PropFileTest {

    @Test
    void replaceProp_shorterValue_noTrailingBytesLeft(@TempDir Path dir) throws Exception {
        Path file = Files.writeString(dir.resolve("global.properties"), "a=a-long-previous-value\n");

        new PropFile(file).replaceProp("a", "b");

        assertEquals("a=b\n", Files.readString(file));
    }
}
