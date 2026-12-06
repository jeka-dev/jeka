package dev.jeka.core.tool.builtins.app;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;

class CatalogPrintTest {

    @Test
    void print_appSupportingNativeAndBundle_showsTheInstallCommands(@TempDir Path tempDir) throws Exception {
        Path catalogFile = tempDir.resolve("catalog.properties");
        Files.writeString(catalogFile, String.join("\n",
                "app.cowsay.desc=Says things",
                "app.cowsay.repo=https://github.com/example/cowsay.git",
                "app.cowsay.type=CLI",
                "app.cowsay.native=true",
                "app.cowsay.bundle=true"));
        Catalog catalog = Catalog.of(catalogFile.toUri().toString());

        PrintStream initialOut = System.out;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        System.setOut(new PrintStream(out, true));
        try {
            catalog.print("mycatalog");
        } finally {
            System.setOut(initialOut);
        }
        String printed = out.toString();
        assertTrue(printed.contains("cowsay@mycatalog"), printed);
        assertTrue(printed.contains("runtime=NATIVE"), printed);
        assertTrue(printed.contains("runtime=BUNDLE"), printed);
    }

}
