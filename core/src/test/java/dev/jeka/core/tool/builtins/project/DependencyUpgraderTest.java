package dev.jeka.core.tool.builtins.project;

import dev.jeka.core.api.depmanagement.JkModuleId;
import dev.jeka.core.api.depmanagement.JkVersion;
import dev.jeka.core.api.depmanagement.JkVersionUpdateFinder;
import dev.jeka.core.api.depmanagement.JkVersionUpdateFinder.Level;
import dev.jeka.core.api.depmanagement.JkVersionUpdateFinder.Update;
import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.tool.builtins.project.DependencyDeclarations.Declaration;
import dev.jeka.core.tool.builtins.project.DependencyDeclarations.Location;
import dev.jeka.core.tool.builtins.project.DependencyUpdates.Row;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DependencyUpgraderTest {

    @TempDir
    Path baseDir;

    @Test
    void newLine_coordinateForms() {
        assertEquals("com.google.guava:guava:33.5.0-jre   # a comment",
                newLine("com.google.guava:guava:32.1.3-jre   # a comment", "com.google.guava:guava", "32.1.3-jre",
                        "33.5.0-jre", null));
        assertEquals("org.junit:junit-bom:5.14.5@pom",
                newLine("org.junit:junit-bom:5.10.0@pom", "org.junit:junit-bom", "5.10.0", "5.14.5", null));
        assertEquals("org.lwjgl:lwjgl:natives-linux:3.3.7 optional",
                newLine("org.lwjgl:lwjgl:natives-linux:3.3.6 optional", "org.lwjgl:lwjgl", "3.3.6", "3.3.7",
                        null));
        assertEquals("@JkDep(\"com.acme:lib:1.2.0\")",
                newLine("@JkDep(\"com.acme:lib:1.0.0\")", "com.acme:lib", "1.0.0", "1.2.0", null));
        assertEquals("jeka.classpath=dev.jeka:springboot-plugin, com.acme:plugin:2.1,com.acme:other:1.0",
                newLine("jeka.classpath=dev.jeka:springboot-plugin, com.acme:plugin:2.0,com.acme:other:1.0",
                        "com.acme:plugin", "2.0", "2.1", "jeka.classpath"));
    }

    @Test
    void newLine_propertyValue() {
        assertEquals("slf4j.version = 2.0.20  # comment",
                newLine("slf4j.version = 2.0.9  # comment", "org.slf4j:slf4j-api", "2.0.9", "2.0.20",
                        "slf4j.version"));
        assertEquals("jeka.version=0.12.0",
                newLine("jeka.version=0.11.80", "dev.jeka:jeka-core", "0.11.80", "0.12.0", "jeka.version"));
        assertEquals("other.version=2.0.9",
                newLine("other.version=2.0.9", "org.slf4j:slf4j-api", "2.0.9", "2.0.20", "slf4j.version"),
                "Another property is not changed");
    }

    @Test
    void upgrade_writesFilesAndListsCodeVersions() throws IOException {
        Path deps = write("jeka.project.deps", "[compile]\r\ncom.acme:lib:1.0.0\r\ncom.acme:util:2.0.0 # util\r\n");
        Path props = write("jeka.properties", "spring.version=6.1.0\n");
        List<Row> rows = new ArrayList<>();
        rows.add(row("com.acme:lib", "1.0.0", new Location(deps, 2, "1.0.0", null), null, "1.3.0", "2.0.0"));
        rows.add(row("com.acme:util", "2.0.0", new Location(deps, 3, "2.0.0", null), "2.0.1", null, null));
        rows.add(row("org.springframework:spring-core", "6.1.0",
                new Location(props, 1, "6.1.0", "spring.version"), "6.1.5", "6.2.0", null));
        rows.add(row("org.springframework:spring-web", "6.1.0",
                new Location(props, 1, "6.1.0", "spring.version"), "6.1.5", "6.2.0", null));
        rows.add(row("com.acme:in-code", "1.0", Location.CODE, "1.0.1", null, null));

        DependencyUpgrader upgrader = new DependencyUpgrader(baseDir);
        DependencyUpgrader.Result result = upgrader.upgrade(rows, Level.MINOR);

        assertEquals("[compile]\r\ncom.acme:lib:1.3.0\r\ncom.acme:util:2.0.1 # util\r\n", Files.readString(deps),
                "Line endings and comments kept");
        assertEquals("spring.version=6.2.0\n", Files.readString(props));
        assertEquals(3, result.applied().size(), "The shared property is written once");
        assertEquals(1, result.notApplied().size());
        assertEquals("com.acme:in-code", result.notApplied().get(0).declaration().moduleId().toString());
        String summary = upgrader.summary(result);
        assertTrue(summary.contains("| com.acme:lib | 1.0.0 | 1.3.0 | jeka.project.deps:2 |"), summary);
        assertTrue(summary.contains("To upgrade by hand"), summary);
    }

    @Test
    void upgrade_patchLevel_onlyPatches() throws IOException {
        Path deps = write("jeka.project.deps", "[compile]\ncom.acme:lib:1.0.0\n");
        List<Row> rows = List.of(row("com.acme:lib", "1.0.0", new Location(deps, 2, "1.0.0", null), "1.0.4",
                "1.3.0", "2.0.0"));
        new DependencyUpgrader(baseDir).upgrade(rows, Level.PATCH);
        assertEquals("[compile]\ncom.acme:lib:1.0.4\n", Files.readString(deps));
    }

    @Test
    void finderRules_ignoreMaxLevelExcludedVersions() {
        JkVersionUpdateFinder finder = JkVersionUpdateFinder.of(JkProject.of().dependencyResolver.getRepos())
                .addIgnoredModules("com.acme:*")
                .setMaxLevel("org.hibernate.orm:*", Level.PATCH)
                .setExcludedVersions(".*-jre8");
        assertTrue(finder.isIgnored(JkModuleId.of("com.acme:lib")));
        assertEquals(Level.PATCH, finder.maxLevelOf(JkModuleId.of("org.hibernate.orm:hibernate-core")));
        assertEquals(Level.MAJOR, finder.maxLevelOf(JkModuleId.of("org.other:lib")));
        assertTrue(finder.find(JkModuleId.of("com.acme:lib"), JkVersion.of("1.0")).isEmpty(),
                "Ignored modules are not even looked up");
    }

    private static String newLine(String line, String moduleId, String oldVersion, String newVersion,
                                  String property) {
        Declaration declaration = new Declaration(JkModuleId.of(moduleId), JkVersion.of(oldVersion), "compile",
                new Location(Path.of("x"), 1, oldVersion, property));
        return DependencyUpgrader.newLine(line, new DependencyUpgrader.Change(declaration, JkVersion.of(newVersion)));
    }

    private static Row row(String moduleId, String current, Location location, String patch, String minor,
                           String major) {
        JkModuleId id = JkModuleId.of(moduleId);
        Declaration declaration = new Declaration(id, JkVersion.of(current), "compile", location);
        return new Row(declaration, new Update(id, JkVersion.of(current), v(patch), v(minor), v(major)));
    }

    private static JkVersion v(String value) {
        return value == null ? null : JkVersion.of(value);
    }

    private Path write(String relPath, String content) throws IOException {
        Path file = baseDir.resolve(relPath);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
        return file;
    }

}
