package dev.jeka.core.tool.builtins.app;

import dev.jeka.core.api.system.JkAnsi;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CatalogPrintTest {

    private boolean ansiWasEnabled;

    @BeforeEach
    void disableAnsi() {
        ansiWasEnabled = JkAnsi.isEnabled();
        JkAnsi.setEnabled(false);
    }

    @AfterEach
    void restoreAnsi() {
        JkAnsi.setEnabled(ansiWasEnabled);
    }

    @Test
    void listLines_oneAlignedLinePerApp_commandsOnce(@TempDir Path tempDir) throws Exception {
        Catalog catalog = catalog(tempDir,
                "app.cowsay.desc=Says things",
                "app.cowsay.repo=https://github.com/example/cowsay.git",
                "app.cowsay.type=CLI",
                "app.cowsay.native=true",
                "app.devtools.desc=Developer utilities",
                "app.devtools.repo=https://github.com/example/devtools.git",
                "app.devtools.type=JavaFX GUI",
                "app.devtools.bundle=true");

        List<String> lines = catalog.listLines("mycat", 100);

        assertEquals("Install: jeka app: install repo=<app>@mycat [runtime=NATIVE|BUNDLE]", lines.get(0));
        assertEquals("Details: jeka app: info repo=<app>@mycat", lines.get(1));
        assertEquals("", lines.get(2));
        assertEquals(5, lines.size(), String.join("\n", lines));
        String cowsay = lines.get(3);
        String devtools = lines.get(4);
        assertTrue(cowsay.startsWith("  cowsay    CLI         Says things"), cowsay);
        assertTrue(devtools.startsWith("  devtools  JavaFX GUI  Developer utilities"), devtools);
        assertTrue(cowsay.endsWith("native"), cowsay);
        assertTrue(devtools.endsWith("bundle"), devtools);
        assertEquals(cowsay.indexOf("native"), devtools.indexOf("bundle"), "runtimes column aligned");
        assertFalse(String.join("\n", lines).contains("github.com"), "no repo URL in the compact listing");
    }

    @Test
    void listLines_longDescription_isCutToTheWidth(@TempDir Path tempDir) throws Exception {
        Catalog catalog = catalog(tempDir,
                "app.kill8.desc=" + "word ".repeat(40),
                "app.kill8.repo=https://github.com/example/kill8",
                "app.kill8.type=CLI");

        String line = catalog.listLines("mycat", 60).get(3);

        assertEquals(60, line.length(), line);
        assertTrue(line.endsWith("…") || line.endsWith("..."), line);
    }

    @Test
    void listLines_missingTypeAndDescription_stillOneLine(@TempDir Path tempDir) throws Exception {
        Catalog catalog = catalog(tempDir, "app.bare.repo=https://github.com/example/bare");

        List<String> lines = catalog.listLines("mycat", 100);

        assertEquals(4, lines.size(), String.join("\n", lines));
        assertEquals("  bare", lines.get(3));
    }

    @Test
    void detailLines_showsRepoAndEveryInstallCommand(@TempDir Path tempDir) throws Exception {
        Catalog catalog = catalog(tempDir,
                "app.cowsay.desc=Says things",
                "app.cowsay.repo=https://github.com/example/cowsay.git",
                "app.cowsay.type=CLI",
                "app.cowsay.native=true",
                "app.cowsay.bundle=true");

        List<String> lines = Catalog.detailLines("mycat", "cowsay", catalog.getAppInfo("cowsay"));
        String printed = String.join("\n", lines);

        assertTrue(printed.contains("Repository:          https://github.com/example/cowsay.git"), printed);
        assertTrue(printed.contains("Run:                 jeka -r https://github.com/example/cowsay.git -p"), printed);
        assertTrue(printed.contains("Install:             jeka app: install repo=cowsay@mycat"), printed);
        assertTrue(printed.contains("Install native:      jeka app: install repo=cowsay@mycat runtime=NATIVE"), printed);
        assertTrue(printed.contains("Install desktop app: jeka app: install repo=cowsay@mycat runtime=BUNDLE"), printed);
        assertFalse(printed.contains(": :"), printed);
    }

    @Test
    void printApp_unknownApp_returnsFalse(@TempDir Path tempDir) throws Exception {
        Catalog catalog = catalog(tempDir, "app.cowsay.repo=https://github.com/example/cowsay.git");

        assertFalse(catalog.printApp("mycat", "nope"));
    }

    @Test
    void print_writesTheListingToStdout(@TempDir Path tempDir) throws Exception {
        Catalog catalog = catalog(tempDir,
                "app.cowsay.desc=Says things",
                "app.cowsay.repo=https://github.com/example/cowsay.git",
                "app.cowsay.type=CLI");

        String printed = captureStdout(() -> catalog.print("mycat"));

        assertTrue(printed.contains("Install: jeka app: install repo=<app>@mycat"), printed);
        assertTrue(printed.contains("cowsay  CLI  Says things"), printed);
    }

    @Test
    void printApp_alias_printsTheDetailsOfThatApp(@TempDir Path tempDir) throws Exception {
        Catalog catalog = catalog(tempDir,
                "app.cowsay.desc=Says things",
                "app.cowsay.repo=https://github.com/example/cowsay.git",
                "app.cowsay.type=CLI");

        String[] error = new String[1];
        String printed = captureStdout(() -> error[0] = Catalogs.printApp("cowsay@mycat",
                name -> "mycat".equals(name) ? catalog : null));

        assertEquals(null, error[0]);
        assertTrue(printed.contains("Repository:  https://github.com/example/cowsay.git"), printed);
    }

    @Test
    void printApp_badAliasUnknownCatalogOrApp_returnsAnError(@TempDir Path tempDir) throws Exception {
        Catalog catalog = catalog(tempDir, "app.cowsay.repo=https://github.com/example/cowsay.git");

        assertTrue(Catalogs.printApp(null, name -> catalog).contains("repo=<app>@<catalog>"));
        assertTrue(Catalogs.printApp("cowsay", name -> catalog).contains("repo=<app>@<catalog>"));
        assertTrue(Catalogs.printApp("https://github.com/x@y", name -> catalog).contains("repo=<app>@<catalog>"));
        assertTrue(Catalogs.printApp("cowsay@nope", name -> null).contains("Catalog not found"));
        assertTrue(Catalogs.printApp("other@mycat", name -> catalog).contains("No app other"));
    }

    private static String captureStdout(Runnable runnable) {
        PrintStream initialOut = System.out;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        System.setOut(new PrintStream(out, true, StandardCharsets.UTF_8));
        try {
            runnable.run();
        } finally {
            System.setOut(initialOut);
        }
        return out.toString(StandardCharsets.UTF_8);
    }

    private static Catalog catalog(Path tempDir, String... lines) throws Exception {
        Path catalogFile = tempDir.resolve("catalog.properties");
        Files.writeString(catalogFile, String.join("\n", lines));
        return Catalog.of(catalogFile.toUri().toString());
    }

}
