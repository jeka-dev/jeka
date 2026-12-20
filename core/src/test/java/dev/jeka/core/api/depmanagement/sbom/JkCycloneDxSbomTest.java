package dev.jeka.core.api.depmanagement.sbom;

import dev.jeka.core.api.depmanagement.JkCoordinate;
import dev.jeka.core.api.depmanagement.JkModuleId;
import dev.jeka.core.api.depmanagement.JkVersion;

import dev.jeka.core.api.depmanagement.resolution.JkResolvedDependencyNode;
import dev.jeka.core.api.depmanagement.resolution.JkResolvedDependencyNode.JkModuleNodeInfo;
import dev.jeka.core.internal.marshalling.json.Json;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JkCycloneDxSbomTest {

    @TempDir
    Path cacheDir;

    @Test
    @SuppressWarnings("unchecked")
    void toJson_componentsHashesLicensesAndGraph() throws IOException {
        Path textJar = jar("org.apache.commons", "commons-text", "1.15.0", null);
        Path langJar = jar("org.apache.commons", "commons-lang3", "3.20.0", null);
        Path nativeJar = jar("org.lwjgl", "lwjgl", "3.3.6", "natives-linux");
        pom("org.apache.commons", "commons-text", "1.15.0",
                "<parent><groupId>org.apache.commons</groupId><artifactId>commons-parent</artifactId>"
                        + "<version>91</version></parent>");
        pom("org.apache.commons", "commons-parent", "91",
                "<licenses><license><name>Apache-2.0</name>"
                        + "<url>https://www.apache.org/licenses/LICENSE-2.0.txt</url></license></licenses>");
        pom("org.lwjgl", "lwjgl", "3.3.6",
                "<licenses><license><name>LWJGL License</name><url>https://www.lwjgl.org/license</url>"
                        + "</license></licenses>");
        JkResolvedDependencyNode lang = node("org.apache.commons:commons-lang3", "3.20.0", langJar);
        JkResolvedDependencyNode text = node("org.apache.commons:commons-text", "1.15.0", textJar, lang);
        JkResolvedDependencyNode lwjgl = node("org.lwjgl:lwjgl", "3.3.6", nativeJar);
        JkResolvedDependencyNode tree = JkResolvedDependencyNode.ofRoot(List.of(text, lwjgl, lang));

        String json = sbom().toJson(tree);
        Map<String, Object> bom = Json.of().parse(json, Map.class);

        assertEquals("CycloneDX", bom.get("bomFormat"));
        assertEquals("1.6", bom.get("specVersion"));
        assertTrue(((String) bom.get("serialNumber")).startsWith("urn:uuid:"));
        Map<String, Object> metadata = (Map<String, Object>) bom.get("metadata");
        assertTrue(metadata.containsKey("timestamp"));
        assertEquals("pkg:maven/com.acme/app@1.0.0", ((Map<String, Object>) metadata.get("component")).get("purl"));

        List<Map<String, Object>> components = (List<Map<String, Object>>) bom.get("components");
        assertEquals(3, components.size(), "commons-lang3 listed once");
        Map<String, Object> textComponent = component(components, "pkg:maven/org.apache.commons/commons-text@1.15.0");
        List<Map<String, Object>> hashes = (List<Map<String, Object>>) textComponent.get("hashes");
        assertEquals("SHA-256", hashes.get(0).get("alg"));
        assertEquals(64, ((String) hashes.get(0).get("content")).length());
        Map<String, Object> textLicense = (Map<String, Object>)
                ((List<Map<String, Object>>) textComponent.get("licenses")).get(0).get("license");
        assertEquals("Apache-2.0", textLicense.get("id"), "Read from the parent POM");
        Map<String, Object> lwjglComponent = component(components,
                "pkg:maven/org.lwjgl/lwjgl@3.3.6?classifier=natives-linux");
        Map<String, Object> lwjglLicense = (Map<String, Object>)
                ((List<Map<String, Object>>) lwjglComponent.get("licenses")).get(0).get("license");
        assertEquals("LWJGL License", lwjglLicense.get("name"));
        assertFalse(component(components, "pkg:maven/org.apache.commons/commons-lang3@3.20.0")
                .containsKey("licenses"), "No POM in the cache: no license");

        List<Map<String, Object>> dependencies = (List<Map<String, Object>>) bom.get("dependencies");
        assertEquals(List.of("pkg:maven/org.apache.commons/commons-text@1.15.0",
                        "pkg:maven/org.lwjgl/lwjgl@3.3.6?classifier=natives-linux",
                        "pkg:maven/org.apache.commons/commons-lang3@3.20.0"),
                dependsOn(dependencies, "pkg:maven/com.acme/app@1.0.0"));
        assertEquals(List.of("pkg:maven/org.apache.commons/commons-lang3@3.20.0"),
                dependsOn(dependencies, "pkg:maven/org.apache.commons/commons-text@1.15.0"));
    }

    @Test
    void toJson_reproducible_sameOutput() throws IOException {
        Path jar = jar("com.acme", "lib", "1.0", null);
        JkResolvedDependencyNode tree = JkResolvedDependencyNode.ofRoot(List.of(node("com.acme:lib", "1.0", jar)));
        String first = sbom().setReproducible(true).toJson(tree);
        String second = sbom().setReproducible(true).toJson(tree);
        assertEquals(first, second);
        assertFalse(first.contains("timestamp"));
    }

    @Test
    void license_spdxIdFromNameOrUrl() {
        assertEquals("Apache-2.0", JkCycloneDxSbom.license("The Apache Software License, Version 2.0", null)
                .get("id"));
        assertEquals("MIT", JkCycloneDxSbom.license("Whatever", "https://opensource.org/licenses/MIT").get("id"));
        assertEquals("EPL-2.0", JkCycloneDxSbom.license("Eclipse Public License - v 2.0", null).get("id"));
        assertEquals("Custom", JkCycloneDxSbom.license("Custom", "https://acme.com/l").get("name"));
    }

    private JkCycloneDxSbom sbom() {
        return JkCycloneDxSbom.of(JkCoordinate.of("com.acme:app:1.0.0")).setMavenCacheDir(cacheDir);
    }

    @SuppressWarnings("unchecked")
    private static List<String> dependsOn(List<Map<String, Object>> dependencies, String ref) {
        return dependencies.stream().filter(entry -> ref.equals(entry.get("ref"))).findFirst()
                .map(entry -> (List<String>) entry.get("dependsOn")).orElseThrow();
    }

    private static Map<String, Object> component(List<Map<String, Object>> components, String purl) {
        return components.stream().filter(c -> purl.equals(c.get("purl"))).findFirst()
                .orElseThrow(() -> new AssertionError(purl + " not in " + components));
    }

    private static JkResolvedDependencyNode node(String moduleId, String version, Path jar,
                                                 JkResolvedDependencyNode... children) {
        JkModuleNodeInfo info = JkModuleNodeInfo.of(JkModuleId.of(moduleId), JkVersion.of(version),
                Set.of("compile"), Set.of("compile"), JkVersion.of(version), List.of(jar));
        return JkResolvedDependencyNode.ofModuleDep(info, List.of(children));
    }

    private Path jar(String group, String name, String version, String classifier) throws IOException {
        Path dir = cacheDir.resolve(group.replace('.', '/')).resolve(name).resolve(version);
        Files.createDirectories(dir);
        Path jar = dir.resolve(name + "-" + version + (classifier == null ? "" : "-" + classifier) + ".jar");
        Files.writeString(jar, "content of " + name);
        return jar;
    }

    private void pom(String group, String name, String version, String body) throws IOException {
        Path dir = cacheDir.resolve(group.replace('.', '/')).resolve(name).resolve(version);
        Files.createDirectories(dir);
        Files.writeString(dir.resolve(name + "-" + version + ".pom"), "<?xml version=\"1.0\"?>"
                + "<project xmlns=\"http://maven.apache.org/POM/4.0.0\"><modelVersion>4.0.0</modelVersion>"
                + "<groupId>" + group + "</groupId><artifactId>" + name + "</artifactId><version>" + version
                + "</version>" + body + "</project>");
    }

}
