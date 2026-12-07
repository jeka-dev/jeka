package dev.jeka.core.tool.builtins.setup;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;

class PropFileInsertTest {

    private final InputStream originalIn = System.in;

    @AfterEach
    void tearDown() {
        System.setIn(originalIn);
    }

    // An existing property is replaced only if the user answers 'y'
    @Test
    void insertProp_existingProperty_asksBeforeReplacing(@TempDir Path tempDir) throws Exception {
        Path file = tempDir.resolve("jeka.properties");
        Files.writeString(file, "a.b=old\n");

        System.setIn(new ByteArrayInputStream("n\n".getBytes()));
        new PropFile(file).insertProp("a.b", "new");
        assertTrue(Files.readString(file).contains("a.b=old"));

        System.setIn(new ByteArrayInputStream("Y\n".getBytes()));
        new PropFile(file).insertProp("a.b", "new");
        assertTrue(Files.readString(file).contains("a.b=new"));
    }

}
