package dev.jeka.core.tool.builtins.project;

import dev.jeka.core.api.depmanagement.JkModuleId;
import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.tool.builtins.project.DependencyDeclarations.Declaration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DependencyDeclarationsTest {

    @TempDir
    Path baseDir;

    @Test
    void collect_depsFilePropertiesAndJekaSrc() throws IOException {
        write("jeka.project.deps", """
                [version]
                org.junit:junit-bom:5.12.1@pom
                org.postgresql:postgresql:42.5.0

                [compile]
                com.google.guava:guava:33.0.0-jre   # a comment
                org.postgresql:postgresql
                org.slf4j:slf4j-api:${slf4j.version}

                [test]
                org.junit.jupiter:junit-jupiter
                """);
        write("jeka.properties", """
                jeka.version=0.11.80
                jeka.classpath=dev.jeka:springboot-plugin, com.acme:acme-plugin:1.2.0
                slf4j.version=2.0.9
                """);
        write("jeka-src/Build.java", """
                @JkDep("org.apache.commons:commons-lang3:3.12.0")
                class Build {}
                """);
        Map<String, String> props = Map.of("jeka.version", "0.11.80",
                "jeka.classpath", "dev.jeka:springboot-plugin, com.acme:acme-plugin:1.2.0",
                "slf4j.version", "2.0.9");
        JkProject project = JkProject.of(path -> null, props).setBaseDir(baseDir);

        List<Declaration> declarations = DependencyDeclarations.of(baseDir, props::get).collect(project);

        assertEquals("jeka.project.deps:6", label(declarations, "com.google.guava:guava", "33.0.0-jre"));
        assertEquals("jeka.project.deps:3", label(declarations, "org.postgresql:postgresql", "42.5.0"));
        assertEquals("jeka.properties:3", label(declarations, "org.slf4j:slf4j-api", "2.0.9"));
        assertEquals("jeka.project.deps:2", label(declarations, "org.junit:junit-bom", "5.12.1"));
        assertEquals("jeka.properties:1", label(declarations, "dev.jeka:jeka-core", "0.11.80"));
        assertEquals("jeka.properties:2", label(declarations, "com.acme:acme-plugin", "1.2.0"));
        assertEquals("jeka-src/Build.java:1", label(declarations, "org.apache.commons:commons-lang3", "3.12.0"));
        assertFalse(declarations.stream().anyMatch(d -> d.moduleId().toString().equals("dev.jeka:springboot-plugin")),
                "Versionless plugins are not listed");
        assertFalse(declarations.stream().anyMatch(d -> d.moduleId().toString().equals("org.junit.jupiter:junit-jupiter")),
                "BOM-managed dependencies are not listed: their BOM is");
        Declaration slf4j = find(declarations, "org.slf4j:slf4j-api");
        assertEquals("slf4j.version", slf4j.location().property());
    }

    @Test
    void locate_noDepsFile_code() {
        DependencyDeclarations.Location location = DependencyDeclarations.of(baseDir, key -> null)
                .locate(JkModuleId.of("com.acme:lib"), "1.0");
        assertFalse(location.isInFile());
        assertEquals("code", location.label(baseDir));
    }

    @Test
    void locate_versionInCodeNotInFile_code() throws IOException {
        write("jeka.project.deps", "[compile]\ncom.acme:lib:1.0\n");
        assertTrue(DependencyDeclarations.of(baseDir, key -> null)
                .locate(JkModuleId.of("com.acme:lib"), "1.0").isInFile());
        assertFalse(DependencyDeclarations.of(baseDir, key -> null)
                .locate(JkModuleId.of("com.acme:lib"), "2.0").isInFile(), "Version overridden in code");
    }

    private String label(List<Declaration> declarations, String moduleId, String version) {
        Declaration declaration = find(declarations, moduleId);
        assertEquals(version, declaration.version().getValue(), moduleId);
        return declaration.location().label(baseDir);
    }

    private static Declaration find(List<Declaration> declarations, String moduleId) {
        return declarations.stream().filter(d -> d.moduleId().toString().equals(moduleId)).findFirst()
                .orElseThrow(() -> new AssertionError(moduleId + " not found in " + declarations));
    }

    private void write(String relPath, String content) throws IOException {
        Path file = baseDir.resolve(relPath);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }

}
