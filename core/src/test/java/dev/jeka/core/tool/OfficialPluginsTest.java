package dev.jeka.core.tool;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class OfficialPluginsTest {

    // Tests run from the 'core' dir, or from the repo root in CI
    private static final Path PLUGINS_DIR = Files.isDirectory(Paths.get("plugins"))
            ? Paths.get("plugins") : Paths.get("../plugins");

    // Its 'Official Plugins' section lists the plugins in tables, as "| [`jacoco`](url) | `dev.jeka:jacoco-plugin` | ..."
    private static final Path KBEANS_DOC = PLUGINS_DIR.resolveSibling("docs/reference/kbeans.md");

    private static final Pattern DOC_TABLE_ROW =
            Pattern.compile("^\\| \\[`([^`]+)`]\\(([^)]+)\\) \\| `(dev\\.jeka:[^`]+)` \\|", Pattern.MULTILINE);

    @Test
    void load_everyPluginDirOfTheRepo_hasAnEntry() throws IOException {
        assertTrue(Files.isDirectory(PLUGINS_DIR), PLUGINS_DIR.toAbsolutePath() + " not found");
        Map<String, OfficialPlugins.Plugin> pluginsByCoordinate = OfficialPlugins.load().stream()
                .collect(Collectors.toMap(OfficialPlugins.Plugin::coordinate, Function.identity()));
        List<Path> pluginDirs;
        try (Stream<Path> paths = Files.list(PLUGINS_DIR)) {
            pluginDirs = paths.filter(Files::isDirectory)
                    .filter(path -> path.getFileName().toString().startsWith("plugins."))
                    .toList();
        }
        assertFalse(pluginDirs.isEmpty());
        for (Path pluginDir : pluginDirs) {
            String name = pluginDir.getFileName().toString().substring("plugins.".length());
            String coordinate = "dev.jeka:" + name + "-plugin";
            OfficialPlugins.Plugin plugin = pluginsByCoordinate.get(coordinate);
            assertNotNull(plugin, "No entry with coordinate " + coordinate + " in "
                    + OfficialPlugins.RESOURCE_NAME + " for " + pluginDir);
            assertTrue(plugin.bundledRelease(), plugin.toString());
            assertTrue(Files.exists(pluginDir.resolve("README.md")), pluginDir + " has no README.md");
            assertEquals("https://github.com/jeka-dev/jeka/tree/master/plugins/" + pluginDir.getFileName(),
                    plugin.url());
            String kbeanFileName = Character.toUpperCase(plugin.kbeanName().charAt(0))
                    + plugin.kbeanName().substring(1) + "KBean.java";
            try (Stream<Path> files = Files.walk(pluginDir.resolve("src"))) {
                assertTrue(files.anyMatch(file -> file.getFileName().toString().equals(kbeanFileName)),
                        "KBean name '" + plugin.kbeanName() + "' doesn't match a " + kbeanFileName + " in " + pluginDir);
            }
        }
    }

    @Test
    void kbeansDoc_listsTheSamePlugins() throws IOException {
        assertTrue(Files.exists(KBEANS_DOC), KBEANS_DOC.toAbsolutePath() + " not found");
        Map<String, OfficialPlugins.Plugin> expected = OfficialPlugins.load().stream()
                .collect(Collectors.toMap(OfficialPlugins.Plugin::coordinate, Function.identity()));
        Map<String, String[]> documented = new java.util.HashMap<>();
        Matcher matcher = DOC_TABLE_ROW.matcher(Files.readString(KBEANS_DOC));
        while (matcher.find()) {
            documented.put(matcher.group(3), new String[] {matcher.group(1), matcher.group(2)});
        }

        assertEquals(expected.keySet(), documented.keySet(), "The 'Official Plugins' tables of " + KBEANS_DOC
                + " must list the coordinates of " + OfficialPlugins.RESOURCE_NAME);
        expected.forEach((coordinate, plugin) -> {
            String[] row = documented.get(coordinate);
            assertEquals(plugin.kbeanName(), row[0], "KBean name of " + coordinate + " in " + KBEANS_DOC);
            assertEquals(plugin.url(), row[1], "Link of " + coordinate + " in " + KBEANS_DOC);
        });
    }

    @Test
    void load_everyEntry_isComplete() {
        List<OfficialPlugins.Plugin> plugins = OfficialPlugins.load();
        for (OfficialPlugins.Plugin plugin : plugins) {
            assertTrue(plugin.coordinate().matches("dev\\.jeka:[a-z]+-plugin"), plugin.toString());
            assertNotNull(plugin.description(), plugin.toString());
            assertTrue(plugin.url().startsWith("https://"), plugin.toString());
        }
        assertTrue(plugins.stream().anyMatch(plugin -> !plugin.bundledRelease()));
    }

    @Test
    void parse_keepsFileOrder() throws IOException {
        String content = """
                # comment
                zeta.coordinate=dev.jeka:zeta-plugin
                zeta.description=Last letter = first entry.
                zeta.bundledRelease=true

                alpha.coordinate=dev.jeka:alpha-plugin
                alpha.url=https://example.com/alpha
                """;
        List<OfficialPlugins.Plugin> plugins = OfficialPlugins.parse(
                new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8)));

        assertEquals(List.of("zeta", "alpha"), plugins.stream().map(OfficialPlugins.Plugin::kbeanName).toList());
        assertEquals("Last letter = first entry.", plugins.get(0).description());
        assertTrue(plugins.get(0).bundledRelease());
        assertFalse(plugins.get(1).bundledRelease());
        assertEquals("https://example.com/alpha", plugins.get(1).url());
    }

    @Test
    void docText_groupsPluginsAndMarksThoseOnClasspath() {
        List<OfficialPlugins.Plugin> plugins = List.of(
                new OfficialPlugins.Plugin("nodeJs", "dev.jeka:nodejs-plugin", "Node.", "https://a", true),
                new OfficialPlugins.Plugin("jacoco", "dev.jeka:jacoco-plugin", "Coverage.", "https://b", true),
                new OfficialPlugins.Plugin("openapi", "dev.jeka:openapi-plugin", "OpenAPI.", "https://c", false));

        String text = OfficialPlugins.docText(plugins, List.of("dev.jeka.plugins.nodejs.NodeJsKBean"));

        assertTrue(text.contains("jeka -cp=dev.jeka:jacoco-plugin jacoco: --doc"), text);
        assertTrue(text.contains("@|yellow nodeJs:|@         dev.jeka:nodejs-plugin  (on classpath)\n"), text);
        assertTrue(text.contains("@|yellow jacoco:|@         dev.jeka:jacoco-plugin\n"), text);
        assertTrue(text.contains("                  Coverage.\n"), text);
        int released = text.indexOf("Released with JeKa");
        int separately = text.indexOf("Maintained separately (");
        assertTrue(released > 0 && separately > released, text);
        assertTrue(text.indexOf("openapi:") > separately, text);
    }

    @Test
    void docText_noExternalPlugin_omitsItsGroup() {
        List<OfficialPlugins.Plugin> plugins = List.of(
                new OfficialPlugins.Plugin("jacoco", "dev.jeka:jacoco-plugin", "Coverage.", "https://b", true));

        assertFalse(OfficialPlugins.docText(plugins, List.of()).contains("Maintained separately ("));
    }

    @Test
    void printPluginsHelp_rendersMarkup() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        PicocliHelp.printPluginsHelp(List.of(), new PrintStream(out, true));

        String text = out.toString().replaceAll("\u001B\\[[;\\d]*m", "");
        assertFalse(text.contains("@|"), text);
        assertTrue(text.startsWith("Official Plugins"), text);
        assertTrue(text.contains("jacoco:         dev.jeka:jacoco-plugin"), text);
        assertTrue(text.contains("https://github.com/jeka-dev/javafx-plugin"), text);
    }

}
