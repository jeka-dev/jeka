/*
 * Copyright 2014-2026  the original author or authors.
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

package dev.jeka.core.tool;

import dev.jeka.core.api.utils.JkUtilsString;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Official plugins listed by <code>jeka --doc-plugins</code>, read from the <i>official-plugins.properties</i> resource.
 */
final class OfficialPlugins {

    static final String RESOURCE_NAME = "official-plugins.properties";

    private static final String PADDING = "                ";

    record Plugin(String kbeanName, String coordinate, String description, String url, boolean bundledRelease) {
    }

    private OfficialPlugins() {
    }

    static List<Plugin> load() {
        try (InputStream inputStream = OfficialPlugins.class.getResourceAsStream(RESOURCE_NAME)) {
            if (inputStream == null) {
                throw new IllegalStateException("Resource " + RESOURCE_NAME + " not found in classpath.");
            }
            return parse(inputStream);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // Keeps the order of the file, which java.util.Properties would lose
    static List<Plugin> parse(InputStream inputStream) throws IOException {
        Map<String, Map<String, String>> attributesByName = new LinkedHashMap<>();
        BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream, StandardCharsets.UTF_8));
        String line;
        while ((line = reader.readLine()) != null) {
            line = line.trim();
            if (line.isEmpty() || line.startsWith("#") || !line.contains("=")) {
                continue;
            }
            String key = JkUtilsString.substringBeforeFirst(line, "=").trim();
            String value = JkUtilsString.substringAfterFirst(line, "=").trim();
            String name = JkUtilsString.substringBeforeFirst(key, ".");
            String attribute = JkUtilsString.substringAfterFirst(key, ".");
            attributesByName.computeIfAbsent(name, k -> new HashMap<>()).put(attribute, value);
        }
        List<Plugin> result = new ArrayList<>();
        attributesByName.forEach((name, attributes) -> result.add(new Plugin(
                name,
                attributes.get("coordinate"),
                attributes.get("description"),
                attributes.get("url"),
                Boolean.parseBoolean(attributes.get("bundledRelease")))));
        return result;
    }

    /**
     * Returns the text displayed by <code>jeka --doc-plugins</code>, with picocli markup.
     * @param kbeanClassNames the KBeans of the classpath: the plugins they belong to are marked.
     */
    static String docText(List<Plugin> plugins, Collection<String> kbeanClassNames) {
        StringBuilder sb = new StringBuilder();
        sb.append("@|magenta Official Plugins|@\n\n");
        sb.append("Add a plugin to the classpath, either:\n");
        sb.append("  - in jeka.properties:   jeka.classpath=dev.jeka:jacoco-plugin\n");
        sb.append("                          @jacoco=on\n");
        sb.append("  - on the command line:  jeka -cp=dev.jeka:jacoco-plugin jacoco: --doc\n");
        sb.append("Plugins maintained separately need a version: dev.jeka:openapi-plugin:<version>\n");
        appendGroup(sb, "Released with JeKa (no version needed)",
                plugins.stream().filter(Plugin::bundledRelease).toList(), kbeanClassNames);
        appendGroup(sb, "Maintained separately (version required: group:name:version)",
                plugins.stream().filter(plugin -> !plugin.bundledRelease()).toList(), kbeanClassNames);
        return sb.toString();
    }

    private static void appendGroup(StringBuilder sb, String heading, List<Plugin> plugins,
                                    Collection<String> kbeanClassNames) {
        if (plugins.isEmpty()) {
            return;
        }
        sb.append("\n@|magenta ").append(heading).append("|@\n");
        for (Plugin plugin : plugins) {
            String name = plugin.kbeanName() + ":";
            boolean onClasspath = kbeanClassNames.stream()
                    .anyMatch(className -> KBean.nameMatches(className, plugin.kbeanName()));
            sb.append("  @|yellow ").append(name).append("|@")
                    .append(JkUtilsString.repeat(" ", Math.max(1, PADDING.length() - name.length())))
                    .append(plugin.coordinate())
                    .append(onClasspath ? "  (on classpath)" : "")
                    .append("\n");
            sb.append("  ").append(PADDING).append(plugin.description()).append("\n");
            sb.append("  ").append(PADDING).append(plugin.url()).append("\n");
        }
    }

}
