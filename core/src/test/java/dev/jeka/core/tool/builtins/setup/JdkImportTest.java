package dev.jeka.core.tool.builtins.setup;

import dev.jeka.core.tool.builtins.setup.JdkFinder.Jdk;
import dev.jeka.core.tool.builtins.setup.JdkFinder.Os;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.function.UnaryOperator;

import static org.junit.jupiter.api.Assertions.*;

class JdkImportTest {

    @TempDir
    Path dir;

    // ------------------------------- Finder

    @Test
    void finder_jdkTrees() throws Exception {
        Path home = Files.createDirectories(dir.resolve("home"));
        Path jdks = home.resolve(".jdks");
        Path temurin17 = fakeJdk(jdks.resolve("temurin-17"), "17.0.13", "Eclipse Adoptium");
        fakeJdk(jdks.resolve("bundle-21.jdk/Contents/Home"), "21.0.5", "Amazon.com Inc.");
        Path jre = fakeJdk(jdks.resolve("jre-11"), "11.0.2", "Eclipse Adoptium");
        Files.delete(jre.resolve("bin/javac"));
        Files.createDirectories(jdks.resolve("empty"));
        fakeJdk(dir.resolve("sys/usr/lib/jvm/java-11-openjdk"), "11.0.25", "Red Hat, Inc.");
        Path cached = fakeJdk(dir.resolve("cache/jdks/temurin-25"), "25", "Eclipse Adoptium");
        // Same JDK through a symlink and JAVA_HOME
        Path link = Files.createDirectories(dir.resolve("links")).resolve("current");
        try {
            Files.createSymbolicLink(link, temurin17);
        } catch (IOException | UnsupportedOperationException e) {
            // Windows without the privilege: tested through JAVA_HOME only
        }

        JdkFinder finder = new JdkFinder(Os.LINUX, home, Map.of("JAVA_HOME", temurin17.toString()),
                dir.resolve("cache/jdks"), dir.resolve("sys"));
        List<Jdk> found = finder.find(List.of(dir.resolve("links"), cached));

        assertEquals(3, found.size(), found.toString());
        assertTrue(found.stream().anyMatch(jdk -> jdk.description().equals("Red Hat, Inc. 11.0.25")));
        Jdk jdk17 = found.stream().filter(jdk -> jdk.major() == 17).findFirst().orElseThrow();
        assertEquals("Temurin 17.0.13", jdk17.description());
        assertEquals(temurin17.toRealPath(), jdk17.home());
        Jdk jdk21 = found.stream().filter(jdk -> jdk.major() == 21).findFirst().orElseThrow();
        assertEquals("Corretto 21.0.5", jdk21.description());
        assertTrue(jdk21.home().endsWith("Contents/Home"));
    }

    @Test
    void finder_intellijJdkTable_mostRecentVersions() throws Exception {
        Path home = Files.createDirectories(dir.resolve("home"));
        Path jdkA = fakeJdk(home.resolve("jdks/a"), "17.0.1", "");
        Path jdkB = fakeJdk(home.resolve("jdks/b"), "1.8.0_392", "Oracle Corporation");
        Path jdkC = fakeJdk(home.resolve("jdks/c"), "23", "");
        Path jetbrains = home.resolve(".config/JetBrains");
        writeJdkTable(jetbrains.resolve("IntelliJIdea2024.3"), "$USER_HOME$/jdks/c");
        writeJdkTable(jetbrains.resolve("IntelliJIdea2025.10"), "$USER_HOME$/jdks/a");
        writeJdkTable(jetbrains.resolve("IntelliJIdea2025.2"), "$USER_HOME$/jdks/c");
        writeJdkTable(jetbrains.resolve("IdeaIC2025.1"), jdkB.toString());

        JdkFinder finder = new JdkFinder(Os.LINUX, home, Map.of(), null, dir.resolve("sys"));
        assertEquals(List.of(jdkA, jdkB), finder.intellijJdkHomes());
        List<Jdk> found = finder.find(List.of());
        assertEquals(List.of(17, 8), found.stream().map(Jdk::major).toList());
        assertFalse(found.stream().anyMatch(jdk -> jdk.home().equals(jdkC)));
    }

    @Test
    void majorVersion() {
        assertEquals(8, JdkFinder.majorVersion("1.8.0_392"));
        assertEquals(17, JdkFinder.majorVersion("17.0.13"));
        assertEquals(21, JdkFinder.majorVersion("21-ea"));
        assertEquals(25, JdkFinder.majorVersion("25"));
        assertEquals(-1, JdkFinder.majorVersion(""));
    }

    // ------------------------------- Lines and selection

    @Test
    void lines_groupByMajor_defaultIsConfiguredOrMostRecent() throws Exception {
        Jdk old25 = jdk("z25", 25, "25.0.0");
        Jdk new25 = jdk("t25", 25, "25.0.10");
        Jdk c21 = jdk("c21", 21, "21.0.5");
        Jdk t17 = jdk("t17", 17, "17.0.1");
        List<JdkImport.Line> lines = JdkImport.lines(List.of(old25, c21, new25, t17),
                Map.of(21, "/not/existing/jdk-21", 17, t17.home().toString()));

        assertEquals(List.of(17, 21, 25), lines.stream().map(JdkImport.Line::major).toList());
        JdkImport.Line line25 = lines.get(2);
        assertEquals(List.of(new25, old25), line25.jdks());
        assertEquals(0, line25.defaultIndex());
        assertTrue(lines.get(1).configuredMissing());
        assertFalse(lines.get(0).configuredMissing());

        String rendered = JdkImport.render(lines);
        assertTrue(rendered.contains("a) 25.0.10 (default)"), rendered);
        assertTrue(rendered.contains("b) 25.0.0"), rendered);
        assertTrue(rendered.contains("already configured: /not/existing/jdk-21 (missing on disk)"), rendered);

        // 'all' skips configured versions
        List<JdkImport.Change> all = JdkImport.changes(lines, parse("all", lines));
        assertEquals(List.of(25), all.stream().map(JdkImport.Change::major).toList());
        assertEquals(new25, all.get(0).jdk());

        // Choosing the configured JDK changes nothing; choosing another replaces
        List<JdkImport.Change> changes = JdkImport.changes(lines, parse("1,2,3b", lines));
        assertEquals(List.of(21, 25), changes.stream().map(JdkImport.Change::major).toList());
        assertEquals("/not/existing/jdk-21", changes.get(0).oldPath());
        assertEquals(old25, changes.get(1).jdk());
        assertNull(changes.get(1).oldPath());
    }

    // ------------------------------- Run

    @Test
    void run_writesChosenLines_keepsOtherLines_asksBeforeReplacing() throws Exception {
        Path home = Files.createDirectories(dir.resolve("home"));
        Path t17 = fakeJdk(home.resolve(".jdks/t17"), "17.0.1", "Eclipse Adoptium");
        Path t21 = fakeJdk(home.resolve(".jdks/t21"), "21.0.1", "Eclipse Adoptium");
        Path t25 = fakeJdk(home.resolve(".jdks/t25"), "25.0.1", "Eclipse Adoptium");
        Path propFile = dir.resolve("global.properties");
        Files.writeString(propFile, "# My comment\njeka.jdk.21=/old/jdk-21\nother=value\n");
        JdkFinder finder = new JdkFinder(Os.LINUX, home, Map.of(), null, dir.resolve("sys"));

        // Interactive: invalid answer asked again, then replacement refused
        Deque<String> answers = new ArrayDeque<>(List.of("2a,2b", "1,2", "n"));
        List<JdkImport.Change> changes = JdkImport.run(finder, propFile, List.of(), null, prompt(answers));
        assertTrue(answers.isEmpty());
        assertEquals(1, changes.size());
        String content = Files.readString(propFile);
        assertTrue(content.startsWith("# My comment\njeka.jdk.21=/old/jdk-21\nother=value\n"), content);
        assertTrue(content.contains("jeka.jdk.17=" + t17.toRealPath().toString().replace('\\', '/')), content);

        // Replacement accepted
        JdkImport.run(finder, propFile, List.of(), null, prompt(new ArrayDeque<>(List.of("2", "y"))));
        Properties props = new Properties();
        props.load(Files.newBufferedReader(propFile));
        assertEquals(t21.toRealPath().toString().replace('\\', '/'), props.getProperty("jeka.jdk.21"));
        assertEquals("value", props.getProperty("other"));

        // Not interactive, no selection: nothing written
        String before = Files.readString(propFile);
        assertTrue(JdkImport.run(finder, propFile, List.of(), null, null).isEmpty());
        assertEquals(before, Files.readString(propFile));

        // Not interactive, with selection
        JdkImport.run(finder, propFile, List.of(), "all", null);
        props.load(Files.newBufferedReader(propFile));
        assertEquals(t25.toRealPath().toString().replace('\\', '/'), props.getProperty("jeka.jdk.25"));
    }

    // ------------------------------- Helpers

    private static UnaryOperator<String> prompt(Deque<String> answers) {
        return question -> answers.poll();
    }

    private static Selection parse(String answer, List<JdkImport.Line> lines) {
        return Selection.parse(answer, lines.size(), line -> JdkImport.choiceCount(lines, line));
    }

    private Jdk jdk(String name, int major, String version) throws IOException {
        Path home = fakeJdk(dir.resolve("jdks").resolve(name), version, "");
        return new Jdk(home.toRealPath(), major, version, "");
    }

    private static Path fakeJdk(Path home, String version, String implementor) throws IOException {
        Path bin = Files.createDirectories(home.resolve("bin"));
        Files.writeString(bin.resolve("java"), "");
        Files.writeString(bin.resolve("javac"), "");
        String release = "JAVA_VERSION=\"" + version + "\"\n";
        if (!implementor.isEmpty()) {
            release += "IMPLEMENTOR=\"" + implementor + "\"\n";
        }
        Files.writeString(home.resolve("release"), release);
        return home;
    }

    private static void writeJdkTable(Path ideaConfigDir, String homePath) throws IOException {
        Path file = Files.createDirectories(ideaConfigDir.resolve("options")).resolve("jdk.table.xml");
        Files.writeString(file, """
                <application>
                  <component name="ProjectJdkTable">
                    <jdk version="2">
                      <name value="my jdk" />
                      <type value="JavaSDK" />
                      <homePath value="%s" />
                    </jdk>
                    <jdk version="2">
                      <name value="Python" />
                      <type value="Python SDK" />
                      <homePath value="/usr/bin/python3" />
                    </jdk>
                  </component>
                </application>
                """.formatted(homePath));
    }

}
