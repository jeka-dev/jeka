package dev.jeka.core.tool;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LlmsGuideTest {

    private static final String CONTENT = """
            # JeKa

            ## Topics

            - `index` (Home): what JeKa is.

            <!-- jeka-llms-page: index | Home -->

            Home page.

            <!-- jeka-llms-page: reference/kbeans-project | Reference > Bundled KBeans > Build > project -->

            The project KBean.

            <!-- jeka-llms-page: how-to/tests | How-to Guides > Tests -->

            Tests page.

            <!-- jeka-llms-page: tutorials/tests | Tutorials > Testing -->

            Another tests page.
            """;

    @Test
    void summary_beforeFirstPage() {
        LlmsGuide guide = LlmsGuide.of(CONTENT);
        assertTrue(guide.summary().endsWith("what JeKa is."), guide.summary());
        assertEquals(4, guide.topics().size());
    }

    @Test
    void page_byTopicLastPartOrTitle() {
        LlmsGuide guide = LlmsGuide.of(CONTENT);
        assertTrue(guide.page("reference/kbeans-project").endsWith("The project KBean."));
        assertTrue(guide.page("kbeans-project.md").endsWith("The project KBean."), "Last part, with .md");
        assertTrue(guide.page("PROJECT").endsWith("The project KBean."), "Title, ignoring case");
        assertTrue(guide.page("index").endsWith("Home page."));
        assertTrue(guide.page("how-to/tests").endsWith("Tests page."), "Exact topic wins");
        assertNull(guide.page("tests"), "Ambiguous");
        assertNull(guide.page("nothing"));
    }

    @Test
    void installedFile_nextToJar_usedFirst(@TempDir Path dir) throws IOException {
        Path home = Files.createDirectories(dir.resolve("bin"));
        Path inDoc = Files.createDirectories(dir.resolve("doc")).resolve("llms-full.txt");
        assertEquals(inDoc, LlmsGuide.installedFile(home), "Expected place, when missing");
        Files.writeString(inDoc, "former version");
        assertEquals(inDoc, LlmsGuide.installedFile(home));

        // As the 'jeka-update' of JeKa 0.12.1 leaves it
        Path nextToJar = Files.writeString(home.resolve("llms-full.txt"), "new version");
        assertEquals(nextToJar, LlmsGuide.installedFile(home));
    }

    @Test
    void installedFile_homeWithoutParent_readInHome() {
        assertEquals(Path.of("no-such-home", "doc", "llms-full.txt"), LlmsGuide.installedFile(Path.of("no-such-home")));
    }

}
