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

    @Test
    void updateProperty_multilineValues() {
        String content = "a=1 \\\n  2\nkey=old \\\n  value\nb=3\n";
        String result = PropFile.updateProperty(content, "key", "new");
        org.junit.jupiter.api.Assertions.assertTrue(result.contains("key=new"), result);
        org.junit.jupiter.api.Assertions.assertFalse(result.contains("old"), result);
        org.junit.jupiter.api.Assertions.assertTrue(result.contains("2"), result);
        org.junit.jupiter.api.Assertions.assertTrue(result.contains("b=3"), result);
    }

    // Duplicate declarations left by older versions are removed
    @Test
    void updateProperty_removesDuplicates() {
        String content = "a=1\nkey=old1\nb=2\nkey=old2 \\\n  more\nkey=old3\n";
        String result = PropFile.updateProperty(content, "key", "new");
        org.junit.jupiter.api.Assertions.assertEquals("a=1\nkey=new\nb=2\n", result);
    }

}
