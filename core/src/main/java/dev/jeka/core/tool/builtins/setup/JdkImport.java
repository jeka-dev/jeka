/*
 * Copyright 2014-2025  the original author or authors.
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

package dev.jeka.core.tool.builtins.setup;

import dev.jeka.core.api.file.JkPathFile;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.internal.utils.PathUtils;
import dev.jeka.core.tool.builtins.setup.JdkFinder.Jdk;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.function.IntUnaryOperator;

/**
 * The JDKs found, one line per major version, and the <code>jeka.jdk.&lt;version&gt;</code> lines to write for a
 * selection.
 */
final class JdkImport {

    static final String PROP_PREFIX = "jeka.jdk.";

    /**
     * A major version, with the JDKs found for it, most recent first.
     *
     * @param configuredPath The path of <code>jeka.jdk.&lt;major&gt;</code> in global.properties, or <code>null</code>.
     * @param defaultIndex The JDK taken when the line is chosen without letter: the configured one if it was found,
     *                     otherwise the most recent.
     */
    record Line(int major, List<Jdk> jdks, String configuredPath, boolean configuredMissing, int defaultIndex) {

        boolean isConfigured() {
            return configuredPath != null;
        }
    }

    /**
     * A <code>jeka.jdk.&lt;major&gt;</code> line to write.
     *
     * @param oldPath The path it replaces, or <code>null</code> when it is added.
     */
    record Change(int major, Jdk jdk, String oldPath) {

        String key() {
            return PROP_PREFIX + major;
        }

        // Forward slashes: a backslash is an escape character in a properties file
        String value() {
            return jdk.home().toString().replace('\\', '/');
        }
    }

    private JdkImport() {
    }

    /**
     * Returns the <code>jeka.jdk.&lt;major&gt;</code> values of the specified properties, by major version.
     */
    static Map<Integer, String> configured(Properties properties) {
        Map<Integer, String> result = new TreeMap<>();
        for (String key : properties.stringPropertyNames()) {
            if (key.startsWith(PROP_PREFIX) && key.substring(PROP_PREFIX.length()).matches("\\d+")) {
                result.put(Integer.parseInt(key.substring(PROP_PREFIX.length())), properties.getProperty(key).trim());
            }
        }
        return result;
    }

    static List<Line> lines(List<Jdk> found, Map<Integer, String> configured) {
        Map<Integer, List<Jdk>> byMajor = new TreeMap<>();
        found.forEach(jdk -> byMajor.computeIfAbsent(jdk.major(), k -> new ArrayList<>()).add(jdk));
        List<Line> result = new ArrayList<>();
        byMajor.forEach((major, jdks) -> {
            jdks.sort(Comparator.comparing(Jdk::version, JdkFinder::compareVersions).reversed());
            String configuredPath = configured.get(major);
            boolean missing = false;
            int defaultIndex = 0;
            if (configuredPath != null) {
                Path configuredReal = realPathOrNull(configuredPath);
                missing = configuredReal == null;
                for (int i = 0; i < jdks.size(); i++) {
                    if (jdks.get(i).home().equals(configuredReal)) {
                        defaultIndex = i;
                    }
                }
            }
            result.add(new Line(major, List.copyOf(jdks), configuredPath, missing, defaultIndex));
        });
        return result;
    }

    static String render(List<Line> lines) {
        int descWidth = lines.stream().flatMap(line -> line.jdks().stream())
                .mapToInt(jdk -> jdk.description().length()).max().orElse(0) + " (default)".length();
        StringBuilder sb = new StringBuilder("JDKs found:\n");
        for (int i = 0; i < lines.size(); i++) {
            Line line = lines.get(i);
            String head = String.format("  %-2d [%s] %-4s ", i + 1, line.isConfigured() ? "x" : " ", line.major());
            String indent = " ".repeat(head.length());
            sb.append(head);
            if (line.isConfigured()) {
                sb.append("already configured: ").append(line.configuredPath())
                        .append(line.configuredMissing() ? " (missing on disk)" : "").append("\n");
                sb.append(indent);
            }
            for (int j = 0; j < line.jdks().size(); j++) {
                Jdk jdk = line.jdks().get(j);
                if (j > 0) {
                    sb.append(indent);
                }
                String label = jdk.description();
                if (line.jdks().size() > 1) {
                    label = (char) ('a' + j) + ") " + label + (j == line.defaultIndex() ? " (default)" : "");
                }
                sb.append(String.format("%-" + (descWidth + 3) + "s  ", label)).append(jdk.home()).append("\n");
            }
        }
        return sb.toString();
    }

    /**
     * Returns the lines to write for the selection: <code>all</code> takes the default of each version not configured
     * yet. Choosing the JDK already configured changes nothing.
     */
    static List<Change> changes(List<Line> lines, Selection selection) {
        List<Change> result = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            Line line = lines.get(i);
            int choice;
            if (selection.all) {
                if (line.isConfigured()) {
                    continue;
                }
                choice = Selection.DEFAULT_CHOICE;
            } else if (selection.items.containsKey(i + 1)) {
                choice = selection.items.get(i + 1);
            } else {
                continue;
            }
            Jdk jdk = line.jdks().get(choice == Selection.DEFAULT_CHOICE ? line.defaultIndex() : choice);
            if (line.isConfigured() && jdk.home().equals(realPathOrNull(line.configuredPath()))) {
                continue;
            }
            result.add(new Change(line.major(), jdk, line.configuredPath()));
        }
        return result;
    }

    /**
     * Runs the import: lists the JDKs found, asks which ones to import (or takes <code>select</code>), asks before
     * replacing a configured version, and writes the chosen lines in the properties file.
     *
     * @param select The selection given as option, or <code>null</code>.
     * @param prompt Asks a question and returns the answer, or <code>null</code> without interactive terminal.
     * @return The changes written.
     */
    static List<Change> run(JdkFinder finder, Path propFile, List<Path> extraDirs, String select,
                            Function<String, String> prompt) {
        List<Jdk> found = finder.find(extraDirs);
        if (found.isEmpty()) {
            JkLog.info("No JDK found.");
            return List.of();
        }
        Properties properties = Files.exists(propFile) ? PathUtils.readPropertyFile(propFile) : new Properties();
        List<Line> lines = lines(found, configured(properties));
        JkLog.info(render(lines));
        Selection selection = select(lines, select, prompt);
        if (selection == null) {
            return List.of();
        }
        List<Change> changes = new ArrayList<>();
        for (Change change : changes(lines, selection)) {
            if (change.oldPath() != null) {
                JkLog.warn("%s is already configured.%n  old: %s%n  new: %s", change.key(), change.oldPath(),
                        change.value());
                String answer = prompt == null ? null : prompt.apply("Replace? (y/N) ");
                if (!"y".equalsIgnoreCase(answer == null ? "" : answer.trim())) {
                    JkLog.info("%s kept%s.", change.key(), prompt == null ? " (no interactive terminal to confirm)" : "");
                    continue;
                }
            }
            changes.add(change);
        }
        if (changes.isEmpty()) {
            JkLog.info("Nothing changed in %s.", propFile);
            return changes;
        }
        JkPathFile.of(propFile).createIfNotExists();
        PropFile file = new PropFile(propFile);
        StringBuilder summary = new StringBuilder("Written in " + propFile + ":\n");
        for (Change change : changes) {
            file.replaceProp(change.key(), change.value());
            summary.append("  ").append(change.oldPath() == null ? "added    " : "replaced ")
                    .append(change.key()).append("=").append(change.value()).append("\n");
        }
        JkLog.info(summary.toString().stripTrailing());
        return changes;
    }

    // Returns null when nothing must be imported
    static Selection select(List<Line> lines, String select, Function<String, String> prompt) {
        IntUnaryOperator choiceCount = lineNumber -> choiceCount(lines, lineNumber);
        if (select != null && !select.isBlank()) {
            Selection selection = Selection.parse(select, lines.size(), choiceCount);
            return selection.isNone() ? null : selection;
        }
        if (prompt == null) {
            JkLog.info("No interactive terminal: nothing written. Pass select=all or select=1,2b to import.");
            return null;
        }
        while (true) {
            String answer = prompt.apply("Import which JDKs? (all, none, or numbers such as 1,2b): ");
            if (answer == null) {  // end of input
                return null;
            }
            try {
                Selection selection = Selection.parse(answer, lines.size(), choiceCount);
                return selection.isNone() ? null : selection;
            } catch (IllegalArgumentException e) {
                JkLog.warn(e.getMessage());
            }
        }
    }

    static int choiceCount(List<Line> lines, int lineNumber) {
        return lines.get(lineNumber - 1).jdks().size();
    }

    // A macOS bundle path stands for its Contents/Home folder
    private static Path realPathOrNull(String path) {
        try {
            Path result = Paths.get(path);
            if (Files.isDirectory(result.resolve("Contents/Home/bin"))) {
                result = result.resolve("Contents/Home");
            }
            return Files.exists(result) ? result.toRealPath() : null;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

}
