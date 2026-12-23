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

package dev.jeka.core;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/*
 * Writes the guide for AI agents shipped in the distribution, printed by 'jeka --llms' (issue #677): the docs pages
 * of the mkdocs.yml nav, in nav order, readable offline. Links to other pages become 'jeka --llms <topic>', images
 * become their alt text, and the generated KBean reference points to 'jeka <kbean>: --doc', which describes the
 * installed version.
 *
 * The format, read by dev.jeka.core.tool.LlmsGuide: a summary, then each page after a line
 * '<!-- jeka-llms-page: <topic> | <section> > <title> -->'.
 */
final class LlmsGuideMaker {

    static final String PAGE_MARKER = "<!-- jeka-llms-page: ";

    private static final Pattern NAV_ITEM = Pattern.compile("^(\\s*)- (.+?):\\s*(\\S.*)?$");

    private static final Pattern LINK = Pattern.compile("(!?)\\[([^\\]]*)]\\(([^)\\s]+)(?:\\s+\"[^\"]*\")?\\)");

    private static final Pattern FRONT_MATTER = Pattern.compile("^---\\n(.*?)\\n---\\n", Pattern.DOTALL);

    private record Page(String topic, String trail, String title, String description, String body) {
    }

    private final Path repoDir;

    private final String version;

    LlmsGuideMaker(Path repoDir, String version) {
        this.repoDir = repoDir;
        this.version = version;
    }

    void write(Path file) {
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, content(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    String content() {
        List<Page> pages = pages();
        if (pages.isEmpty()) {
            throw new IllegalStateException("No page found in the nav of mkdocs.yml: the guide would be empty.");
        }
        StringBuilder sb = new StringBuilder();
        sb.append(intro()).append("\n\n");
        sb.append("""
                ## How to read this guide

                This guide is the JeKa %s documentation, shipped with this installation: it works offline and matches
                the installed version.

                - `jeka --llms`: this summary.
                - `jeka --llms topics`: what each page is about.
                - `jeka --llms <topic>`: one page, e.g. `jeka --llms reference/kbeans-project` (the last part of the
                  topic is enough when unique: `jeka --llms kbeans-project`).
                - `jeka --llms-full`: all the pages, in the order below.
                - `jeka <kbean>: --doc`: the fields and methods of a KBean, as `jeka project: --doc`.
                - `jeka --doc-plugins`: the official plugins.

                Links to other pages are written `(jeka --llms <topic>)`.
                """.formatted(version));
        sb.append("\n## Topics\n\n").append(topicNames(pages));
        sb.append('\n').append(PAGE_MARKER).append("topics | Topics -->\n\n# Topics\n").append(topicDescriptions(pages));
        for (Page page : pages) {
            String location = page.trail().isEmpty() ? page.title() : page.trail() + " > " + page.title();
            sb.append('\n').append(PAGE_MARKER).append(page.topic()).append(" | ").append(location)
                    .append(" -->\n\n").append(page.body().strip()).append('\n');
        }
        return sb.toString();
    }

    // For the summary, which agents read first: names only, to keep it short. One line per section.
    private static String topicNames(List<Page> pages) {
        Map<String, List<String>> topicsBySection = new LinkedHashMap<>();
        for (Page page : pages) {
            topicsBySection.computeIfAbsent(section(page), key -> new ArrayList<>()).add("`" + page.topic() + "`");
        }
        StringBuilder sb = new StringBuilder();
        topicsBySection.forEach((section, topics) ->
                sb.append("- ").append(section).append(": ").append(String.join(", ", topics)).append('\n'));
        return sb.toString();
    }

    // The page printed by 'jeka --llms topics'
    private static String topicDescriptions(List<Page> pages) {
        StringBuilder sb = new StringBuilder();
        String currentSection = null;
        for (Page page : pages) {
            if (!section(page).equals(currentSection)) {
                currentSection = section(page);
                sb.append("\n## ").append(currentSection).append("\n\n");
            }
            sb.append("- `").append(page.topic()).append("` (").append(page.title()).append("): ")
                    .append(page.description()).append('\n');
        }
        return sb.toString();
    }

    private static String section(Page page) {
        return page.trail().isEmpty() ? "Home" : page.trail();
    }

    // The first paragraphs of the llms.txt template: what JeKa is, and the key facts
    private String intro() {
        String template = read(repoDir.resolve(".github/llms/template.txt"));
        int end = template.indexOf("\nThe documentation site is");
        String intro = (end < 0 ? template : template.substring(0, end)).strip();
        checkStartsWithScaffold(intro);
        return intro;
    }

    // An agent must find how to create a project before anything else: otherwise it reads the docs first, which costs
    // tokens (benchmark of issue #676). Fails the build rather than shipping a guide that lost it.
    static void checkStartsWithScaffold(String intro) {
        Matcher firstSection = Pattern.compile("^## (.+)\\n([\\s\\S]*?)(?=^## |\\z)", Pattern.MULTILINE).matcher(intro);
        if (!firstSection.find() || !firstSection.group(1).equals("Start here")
                || !firstSection.group(2).contains("\njeka project: scaffold")
                || !firstSection.group(2).contains("\njeka -cp=dev.jeka:springboot-plugin springboot: project: scaffold")) {
            throw new IllegalStateException("The first section of .github/llms/template.txt must be '## Start here', "
                    + "with the commands creating a Java project and a Spring Boot one.");
        }
    }

    private List<Page> pages() {
        List<Page> result = new ArrayList<>();
        Map<Integer, String> sectionsByIndent = new LinkedHashMap<>();
        boolean inNav = false;
        for (String line : read(repoDir.resolve("mkdocs.yml")).split("\n")) {
            if (line.startsWith("nav:")) {
                inNav = true;
                continue;
            }
            if (inNav && !line.isBlank() && !Character.isWhitespace(line.charAt(0))) {
                break;
            }
            Matcher matcher = NAV_ITEM.matcher(line);
            if (!inNav || !matcher.matches()) {
                continue;
            }
            int indent = matcher.group(1).length();
            String title = matcher.group(2).trim();
            String target = matcher.group(3);
            sectionsByIndent.keySet().removeIf(level -> level >= indent);
            if (target == null) {
                sectionsByIndent.put(indent, title);
                continue;
            }
            target = target.trim();
            if (target.startsWith("http")) {
                continue;
            }
            String trail = String.join(" > ", sectionsByIndent.values());
            result.add(page(target, trail, title));
        }
        return result;
    }

    private Page page(String target, String trail, String title) {
        String text = read(repoDir.resolve("docs").resolve(target));
        String description = "";
        Matcher frontMatter = FRONT_MATTER.matcher(text);
        if (frontMatter.find()) {
            for (String line : frontMatter.group(1).split("\n")) {
                if (line.startsWith("description:")) {
                    description = line.substring("description:".length()).trim().replaceAll("^\"|\"$", "");
                }
            }
            text = text.substring(frontMatter.end());
        }
        String topic = target.replaceFirst("\\.md$", "");
        String kbean = topic.startsWith("reference/kbeans-") ? topic.substring("reference/kbeans-".length()) : null;
        String body = text
                .replace("<!-- header-autogen-doc -->", "")
                .replace("<!-- body-autogen-doc -->", kbean == null ? "" :
                        "Run `jeka " + kbean + ": --doc` for the fields and methods of the `" + kbean
                                + "` KBean in the installed version.");
        return new Page(topic, trail, title, description, links(body, target));
    }

    // Links to pages become 'jeka --llms <topic>', images their alt text; web links are kept
    static String links(String body, String pagePath) {
        Matcher matcher = LINK.matcher(body);
        StringBuilder sb = new StringBuilder();
        while (matcher.find()) {
            String image = matcher.group(1);
            String text = matcher.group(2);
            String target = matcher.group(3);
            String replacement;
            if (!image.isEmpty()) {
                replacement = text.isBlank() ? "" : "[image: " + text + "]";
            } else if (target.contains("://") || target.startsWith("mailto:")) {
                replacement = matcher.group();
            } else if (target.startsWith("#")) {
                replacement = text;
            } else {
                String path = target.contains("#") ? target.substring(0, target.indexOf('#')) : target;
                if (path.endsWith(".md")) {
                    String topic = Path.of(pagePath).resolveSibling(path).normalize().toString()
                            .replace('\\', '/').replaceFirst("\\.md$", "");
                    replacement = "[" + text + "](jeka --llms " + topic + ")";
                } else {
                    replacement = text;  // a file of the site, not shipped
                }
            }
            matcher.appendReplacement(sb, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    // With '\n' line endings: a Windows checkout has '\r\n'
    private static String read(Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8).replace("\r\n", "\n");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

}
