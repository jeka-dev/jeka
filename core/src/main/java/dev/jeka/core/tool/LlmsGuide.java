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

import dev.jeka.core.api.system.JkLocator;

import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/*
 * The guide for AI agents shipped in the distribution, at 'doc/llms-full.txt' (issue #677): 'jeka --llms' prints its
 * summary, 'jeka --llms <topic>' one page, 'jeka --llms-full' all of it. It is read from the installation, without
 * network: it works offline and matches the installed version.
 *
 * The file is written at build time by dev.jeka.core.LlmsGuideMaker: a summary, then each page after a line
 * '<!-- jeka-llms-page: <topic> | <location> -->'.
 */
final class LlmsGuide {

    static final String RELATIVE_PATH = "doc/llms-full.txt";

    private static final String PAGE_MARKER = "<!-- jeka-llms-page: ";

    private final String summary;

    private final Map<String, String> pages;  // topic -> page, with its marker

    private final String full;

    private LlmsGuide(String content) {
        this.full = content;
        this.pages = new LinkedHashMap<>();
        int first = content.indexOf(PAGE_MARKER);
        this.summary = (first < 0 ? content : content.substring(0, first)).strip();
        int index = first;
        while (index >= 0) {
            int next = content.indexOf(PAGE_MARKER, index + PAGE_MARKER.length());
            String page = next < 0 ? content.substring(index) : content.substring(index, next);
            String marker = page.substring(PAGE_MARKER.length(), page.indexOf('\n'));
            String topic = marker.substring(0, marker.indexOf(" |")).trim();
            pages.put(topic, page.strip());
            index = next;
        }
    }

    static LlmsGuide of(String content) {
        return new LlmsGuide(content);
    }

    // The guide of the running installation
    static Path installedFile() {
        return installedFile(JkLocator.getJekaHomeDir());
    }

    /*
     * The distribution holds the jar in 'bin/' and the guide in 'doc/'. The 'jeka-update' of JeKa 0.12.1 and before
     * puts it next to the jar: this one is used first, as the one in 'doc/' may then be of a former version.
     */
    static Path installedFile(Path home) {
        Path parent = home.getParent();
        Path file = (parent == null ? home : parent).resolve(RELATIVE_PATH);
        Path nextToJar = home.resolve(file.getFileName());
        return Files.isRegularFile(nextToJar) ? nextToJar : file;
    }

    String summary() {
        return summary;
    }

    String full() {
        return full;
    }

    List<String> topics() {
        return List.copyOf(pages.keySet());
    }

    /*
     * Returns the page of the topic: the exact topic, or the only one whose last part, file name or title matches,
     * ignoring case. Returns null if none or several match.
     */
    String page(String topic) {
        String wanted = topic.trim().replaceFirst("\\.md$", "").toLowerCase(Locale.ROOT);
        for (String key : pages.keySet()) {
            if (key.toLowerCase(Locale.ROOT).equals(wanted)) {
                return pages.get(key);
            }
        }
        List<String> matches = pages.entrySet().stream()
                .filter(entry -> {
                    String key = entry.getKey().toLowerCase(Locale.ROOT);
                    String marker = entry.getValue().substring(0, entry.getValue().indexOf('\n'))
                            .replace("-->", "").toLowerCase(Locale.ROOT);
                    String location = marker.substring(marker.indexOf('|') + 1);
                    String title = location.substring(location.lastIndexOf('>') + 1).trim();
                    return key.endsWith("/" + wanted) || title.equals(wanted);
                })
                .map(Map.Entry::getValue)
                .toList();
        return matches.size() == 1 ? matches.get(0) : null;
    }

    /*
     * Prints the summary, a page or the whole guide, and returns the exit code: 1 if the guide is not installed or
     * the topic is unknown.
     */
    static int print(String topic, boolean full, PrintStream out, PrintStream err) {
        Path file = installedFile();
        if (!Files.isRegularFile(file)) {
            err.println("The guide for AI agents is not in this installation (" + file + "). It comes with the JeKa "
                    + "distribution. Online: https://jeka-dev.github.io/jeka/llms-full.txt");
            return 1;
        }
        LlmsGuide guide;
        try {
            guide = of(Files.readString(file, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (full) {
            out.println(guide.full().strip());
            return 0;
        }
        if (topic == null || topic.isBlank()) {
            out.println(guide.summary());
            return 0;
        }
        String page = guide.page(topic);
        if (page == null) {
            err.println("Unknown topic: " + topic + ". Topics:");
            guide.topics().forEach(name -> err.println("  " + name));
            return 1;
        }
        out.println(page);
        return 0;
    }

}
