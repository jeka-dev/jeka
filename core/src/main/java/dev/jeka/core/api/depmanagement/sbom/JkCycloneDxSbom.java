/*
 * Copyright 2014-2024  the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *       https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 *  limitations under the License.
 */

package dev.jeka.core.api.depmanagement.sbom;

import dev.jeka.core.api.depmanagement.JkCoordinate;
import dev.jeka.core.api.depmanagement.JkModuleId;

import dev.jeka.core.api.depmanagement.artifact.JkArtifactId;
import dev.jeka.core.api.depmanagement.resolution.JkResolvedDependencyNode;
import dev.jeka.core.api.file.JkPathFile;
import dev.jeka.core.api.system.JkInfo;
import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.internal.marshalling.json.Json;
import dev.jeka.core.internal.marshalling.xml.DomDocument;
import dev.jeka.core.internal.marshalling.xml.DomElement;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Writes a <a href="https://cyclonedx.org/">CycloneDX</a> SBOM (Software Bill of Materials), specification 1.6, in
 * JSON, from a resolved dependency tree: the main component, one component per resolved module (with
 * <a href="https://github.com/package-url/purl-spec">purl</a>, SHA-256 and SHA-1 hashes of its file, and the licenses
 * read from its POM in the JeKa cache), and the dependency graph.
 * <p>
 * Mutable: a build-structure object, whose <code>set…</code> methods return this instance
 * (see {@linkplain dev.jeka.core.api the rule of the API}).
 */
public final class JkCycloneDxSbom {

    /**
     * The artifact id of the SBOM, as published next to the jar: classifier <code>cyclonedx</code>, extension
     * <code>json</code>, as the CycloneDX Maven plugin does.
     */
    public static final JkArtifactId ARTIFACT_ID = JkArtifactId.of("cyclonedx", "json");

    /**
     * Path of the SBOM embedded in a jar, relative to its root: the location that Spring Boot Actuator reads by
     * default, to serve it at <code>/actuator/sbom</code>.
     */
    public static final String EMBEDDED_PATH = "META-INF/sbom/application.cdx.json";

    /** The CycloneDX specification version written. */
    public static final String SPEC_VERSION = "1.6";

    // License names and URLs found in POMs, mapped to their SPDX id
    private static final Map<String, String> SPDX_IDS = new LinkedHashMap<>();

    static {
        spdx("Apache-2.0", "apache license, version 2.0", "the apache software license, version 2.0",
                "apache license 2.0", "apache 2.0", "apache-2.0", "apache 2", "apache license version 2.0",
                "apache software license - version 2.0", "www.apache.org/licenses/license-2.0",
                "opensource.org/licenses/apache-2.0");
        spdx("MIT", "mit license", "the mit license", "mit", "opensource.org/licenses/mit");
        spdx("BSD-3-Clause", "bsd-3-clause", "the bsd 3-clause license", "bsd 3-clause license",
                "new bsd license", "revised bsd license", "opensource.org/licenses/bsd-3-clause");
        spdx("BSD-2-Clause", "bsd-2-clause", "the bsd 2-clause license", "bsd 2-clause license",
                "simplified bsd license", "opensource.org/licenses/bsd-2-clause");
        spdx("EPL-1.0", "eclipse public license 1.0", "eclipse public license - v 1.0", "epl 1.0",
                "www.eclipse.org/legal/epl-v10.html");
        spdx("EPL-2.0", "eclipse public license 2.0", "eclipse public license - v 2.0", "epl 2.0", "epl-2.0",
                "www.eclipse.org/legal/epl-2.0", "www.eclipse.org/legal/epl-v20.html");
        spdx("LGPL-2.1-only", "gnu lesser general public license, version 2.1", "lgpl 2.1", "lgpl-2.1",
                "www.gnu.org/licenses/old-licenses/lgpl-2.1.html");
        spdx("MPL-2.0", "mozilla public license 2.0", "mozilla public license, version 2.0", "mpl 2.0",
                "www.mozilla.org/mpl/2.0/");
        spdx("GPL-2.0-with-classpath-exception", "gpl2 w/ cpe", "gnu general public license, version 2 with "
                + "the classpath exception", "www.gnu.org/software/classpath/license.html");
        spdx("CDDL-1.1", "cddl 1.1", "cddl+gpl license", "common development and distribution license 1.1");
        spdx("BSD-3-Clause", "eclipse distribution license - v 1.0", "edl 1.0",  // SPDX: EDL 1.0 is BSD-3-Clause
                "www.eclipse.org/org/documents/edl-v10.php");
    }

    private final JkCoordinate mainComponent;

    private String componentType = "library";

    private boolean reproducible;

    private Path mavenCacheDir = JkLocator.getJekaRepositoryCacheDir();

    private JkCycloneDxSbom(JkCoordinate mainComponent) {
        this.mainComponent = mainComponent;
    }

    /**
     * Creates a SBOM describing the specified main component, as <code>com.acme:app:1.0.0</code>.
     */
    public static JkCycloneDxSbom of(JkCoordinate mainComponent) {
        return new JkCycloneDxSbom(mainComponent);
    }

    /**
     * Sets the CycloneDX type of the main component: <code>library</code> (default) or <code>application</code>.
     */
    public JkCycloneDxSbom setComponentType(String componentType) {
        this.componentType = componentType;
        return this;
    }

    /**
     * Sets whether the SBOM is reproducible: no timestamp, and a serial number computed from the content instead of
     * a random one. Default is <code>false</code>.
     */
    public JkCycloneDxSbom setReproducible(boolean reproducible) {
        this.reproducible = reproducible;
        return this;
    }

    /**
     * Sets the Maven repository cache where the POMs, holding the licenses, are looked for. Default is the JeKa
     * cache.
     */
    public JkCycloneDxSbom setMavenCacheDir(Path mavenCacheDir) {
        this.mavenCacheDir = mavenCacheDir;
        return this;
    }

    /**
     * Writes the SBOM of the specified resolved dependency tree in the file.
     */
    public void write(JkResolvedDependencyNode tree, Path file) {
        JkPathFile.of(file).createIfNotExists().write(toJson(tree));
    }

    /**
     * Returns the SBOM of the specified resolved dependency tree, as JSON.
     */
    public String toJson(JkResolvedDependencyNode tree) {
        String mainRef = purl(mainComponent.getModuleId(), mainComponent.getVersion().getValue(), null);
        Map<String, Map<String, Object>> components = new LinkedHashMap<>();
        Map<String, Set<String>> dependencies = new LinkedHashMap<>();
        dependencies.put(mainRef, new LinkedHashSet<>());
        for (JkResolvedDependencyNode child : tree.getChildren()) {
            visit(child, mainRef, components, dependencies);
        }

        Map<String, Object> bom = new LinkedHashMap<>();
        bom.put("bomFormat", "CycloneDX");
        bom.put("specVersion", SPEC_VERSION);
        bom.put("serialNumber", "");  // set below, from the content when reproducible
        bom.put("version", 1);
        Map<String, Object> metadata = new LinkedHashMap<>();
        if (!reproducible) {
            metadata.put("timestamp", Instant.now().truncatedTo(ChronoUnit.SECONDS).toString());
        }
        Map<String, Object> tool = new LinkedHashMap<>();
        tool.put("type", "application");
        tool.put("group", "dev.jeka");
        tool.put("name", "jeka");
        tool.put("version", String.valueOf(JkInfo.getJekaVersion()));
        metadata.put("tools", Map.of("components", List.of(tool)));
        Map<String, Object> main = new LinkedHashMap<>();
        main.put("type", componentType);
        main.put("bom-ref", mainRef);
        main.put("group", mainComponent.getModuleId().getGroup());
        main.put("name", mainComponent.getModuleId().getName());
        main.put("version", mainComponent.getVersion().getValue());
        main.put("purl", mainRef);
        metadata.put("component", main);
        bom.put("metadata", metadata);
        bom.put("components", new ArrayList<>(components.values()));
        List<Map<String, Object>> dependencyList = new ArrayList<>();
        dependencies.forEach((ref, dependsOn) -> {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("ref", ref);
            entry.put("dependsOn", new ArrayList<>(dependsOn));
            dependencyList.add(entry);
        });
        bom.put("dependencies", dependencyList);

        String serialNumber = reproducible
                ? "urn:uuid:" + UUID.nameUUIDFromBytes(Json.of().toJson(bom).getBytes(StandardCharsets.UTF_8))
                : "urn:uuid:" + UUID.randomUUID();
        bom.put("serialNumber", serialNumber);
        return Json.of().toJson(bom);
    }

    private void visit(JkResolvedDependencyNode node, String parentRef,
                       Map<String, Map<String, Object>> components, Map<String, Set<String>> dependencies) {
        if (!node.isModuleNode()) {
            return;
        }
        JkResolvedDependencyNode.JkModuleNodeInfo info = node.getModuleInfo();
        if (info.isEvicted()) {
            return;
        }
        JkModuleId moduleId = info.getModuleId();
        String version = info.getResolvedVersion().getValue();
        List<Path> files = info.getFiles();
        Path file = files.isEmpty() ? null : files.get(0);
        String classifier = classifierOf(file, moduleId, version);
        String ref = purl(moduleId, version, classifier);
        dependencies.get(parentRef).add(ref);
        if (components.containsKey(ref)) {
            return;
        }
        Map<String, Object> component = new LinkedHashMap<>();
        component.put("type", "library");
        component.put("bom-ref", ref);
        component.put("group", moduleId.getGroup());
        component.put("name", moduleId.getName());
        component.put("version", version);
        component.put("scope", "required");
        if (file != null && Files.isRegularFile(file)) {
            JkPathFile pathFile = JkPathFile.of(file);
            component.put("hashes", List.of(
                    hash("SHA-256", pathFile.checksum("SHA-256")),
                    hash("SHA-1", pathFile.checksum("SHA-1"))));
        }
        List<Map<String, Object>> licenses = licenses(moduleId, version);
        if (!licenses.isEmpty()) {
            component.put("licenses", licenses);
        }
        component.put("purl", ref);
        components.put(ref, component);
        dependencies.put(ref, new LinkedHashSet<>());
        for (JkResolvedDependencyNode child : node.getChildren()) {
            visit(child, ref, components, dependencies);
        }
    }

    private static Map<String, Object> hash(String algorithm, String content) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("alg", algorithm);
        result.put("content", content);
        return result;
    }

    /**
     * Returns the purl of a Maven module, as <code>pkg:maven/com.acme/lib@1.0?classifier=linux</code>.
     */
    public static String purl(JkModuleId moduleId, String version, String classifier) {
        String result = "pkg:maven/" + moduleId.getGroup() + "/" + moduleId.getName() + "@" + version;
        return classifier == null || classifier.isEmpty() ? result : result + "?classifier=" + classifier;
    }

    // 'lwjgl-3.3.6-natives-linux.jar' -> 'natives-linux'
    private static String classifierOf(Path file, JkModuleId moduleId, String version) {
        if (file == null) {
            return null;
        }
        String fileName = file.getFileName().toString();
        String prefix = moduleId.getName() + "-" + version + "-";
        if (fileName.startsWith(prefix) && fileName.endsWith(".jar")) {
            return fileName.substring(prefix.length(), fileName.length() - ".jar".length());
        }
        return null;
    }

    // The licenses of the POM of the module, or of its nearest parent declaring some, as found in the cache
    List<Map<String, Object>> licenses(JkModuleId moduleId, String version) {
        String group = moduleId.getGroup();
        String name = moduleId.getName();
        String currentVersion = version;
        for (int depth = 0; depth < 6; depth++) {
            Path pom = mavenCacheDir.resolve(group.replace('.', '/')).resolve(name).resolve(currentVersion)
                    .resolve(name + "-" + currentVersion + ".pom");
            if (!Files.isRegularFile(pom)) {
                return List.of();
            }
            DomElement root;
            try {
                root = DomDocument.parse(pom).root();
            } catch (RuntimeException e) {
                return List.of();
            }
            List<DomElement> licenseElements = root.get("licenses").children("license");
            if (!licenseElements.isEmpty()) {
                List<Map<String, Object>> result = new ArrayList<>();
                for (DomElement licenseElement : licenseElements) {
                    result.add(Map.of("license", license(licenseElement.get("name").text(),
                            licenseElement.get("url").text())));
                }
                return result;
            }
            DomElement parent = root.get("parent");
            if (!parent.exist() || parent.get("artifactId").text() == null) {
                return List.of();
            }
            group = parent.get("groupId").text().trim();
            name = parent.get("artifactId").text().trim();
            currentVersion = parent.get("version").text().trim();
        }
        return List.of();
    }

    // A license as an SPDX id when known, as a name and URL otherwise
    static Map<String, Object> license(String name, String url) {
        String id = spdxId(name);
        if (id == null) {
            id = spdxId(url);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        if (id != null) {
            result.put("id", id);
        } else {
            result.put("name", name == null || name.isBlank() ? String.valueOf(url) : name.trim());
        }
        if (url != null && !url.isBlank()) {
            result.put("url", url.trim());
        }
        return result;
    }

    private static String spdxId(String text) {
        if (text == null) {
            return null;
        }
        String normalized = text.trim().toLowerCase(Locale.ROOT)
                .replaceFirst("^https?://", "")
                .replaceFirst("\\.(txt|html|php)$", "")
                .replaceFirst("/$", "");
        return SPDX_IDS.get(normalized);
    }

    private static void spdx(String id, String... namesOrUrls) {
        for (String nameOrUrl : namesOrUrls) {
            SPDX_IDS.put(nameOrUrl.toLowerCase(Locale.ROOT).replaceFirst("\\.(txt|html|php)$", "")
                    .replaceFirst("/$", ""), id);
        }
    }

}
