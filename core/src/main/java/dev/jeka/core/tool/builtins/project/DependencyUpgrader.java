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

package dev.jeka.core.tool.builtins.project;

import dev.jeka.core.api.depmanagement.JkVersion;
import dev.jeka.core.api.depmanagement.JkVersionUpdateFinder.Level;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.tool.builtins.project.DependencyDeclarations.Declaration;
import dev.jeka.core.tool.builtins.project.DependencyDeclarations.Location;
import dev.jeka.core.tool.builtins.project.DependencyUpdates.Row;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/*
 * Writes newer versions in the files declaring them: jeka.project.deps, jeka.properties and @JkDep of jeka-src.
 * Each change replaces the version only, on its line: comments, order and formatting are kept.
 */
final class DependencyUpgrader {

    // A version written in a file
    record Change(Declaration declaration, JkVersion newVersion) {
    }

    // The changes made, and the updates left to the user because the version is set by code
    record Result(List<Change> applied, List<Change> notApplied) {
    }

    private final Path baseDir;

    DependencyUpgrader(Path baseDir) {
        this.baseDir = baseDir;
    }

    /*
     * Writes the latest version up to the level (and up to the max level of the rules, already applied by the
     * finder) for each outdated dependency.
     */
    Result upgrade(List<Row> rows, Level level) {
        List<Change> applied = new ArrayList<>();
        List<Change> notApplied = new ArrayList<>();
        Map<String, Change> changedLines = new LinkedHashMap<>();
        for (Row row : rows) {
            Optional<JkVersion> target = row.update().latest(level);
            if (target.isEmpty()) {
                continue;
            }
            Change change = new Change(row.declaration(), target.get());
            Location location = row.declaration().location();
            if (!location.isInFile()) {
                notApplied.add(change);
                continue;
            }

            // Several modules may share a version property: the line changes once
            String lineKey = location.file().toAbsolutePath().normalize() + ":" + location.line();
            Change previous = changedLines.get(lineKey);
            if (previous != null && location.property() != null) {
                if (!previous.newVersion().equals(change.newVersion())) {
                    JkLog.warn("%s and %s share the property %s: kept %s.", previous.declaration().moduleId(),
                            row.declaration().moduleId(), location.property(), previous.newVersion());
                }
                continue;
            }
            if (rewrite(change)) {
                changedLines.put(lineKey, change);
                applied.add(change);
            } else {
                notApplied.add(change);
            }
        }
        return new Result(applied, notApplied);
    }

    // Returns false if the line no longer holds the version where expected
    private boolean rewrite(Change change) {
        Location location = change.declaration().location();
        Path file = location.file();
        List<String> lines;
        try {
            lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        int index = location.line() - 1;
        String line = lines.get(index);
        String newLine = newLine(line, change);
        if (newLine.equals(line)) {
            return false;
        }
        lines.set(index, newLine);
        try {
            String content = String.join(lineSeparator(file), lines);
            if (endsWithNewline(file)) {
                content += lineSeparator(file);
            }
            Files.writeString(file, content, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return true;
    }

    // Visible for testing
    static String newLine(String line, Change change) {
        Location location = change.declaration().location();
        String oldVersion = location.versionText();
        String newVersion = change.newVersion().getValue();
        boolean propertyValue = location.property() != null && !"jeka.classpath".equals(location.property());
        if (propertyValue) {
            // 'key = value  # comment'
            Pattern pattern = Pattern.compile("^(\\s*" + Pattern.quote(location.property()) + "\\s*=\\s*)"
                    + Pattern.quote(oldVersion) + "(\\s*(#.*)?)$");
            Matcher matcher = pattern.matcher(line);
            return matcher.matches()
                    ? matcher.group(1) + newVersion + matcher.group(2)
                    : line;
        }
        // 'group:name[:classifier]:version' followed by '@type', a space, a quote, a comma, a comment or the end
        Pattern pattern = Pattern.compile("(" + Pattern.quote(change.declaration().moduleId().toString())
                + "(:[^:\\s\"@,#]+)*?:)" + Pattern.quote(oldVersion) + "(?=$|[@\\s\",#])");
        Matcher matcher = pattern.matcher(line);
        return matcher.find()
                ? line.substring(0, matcher.start()) + matcher.group(1) + newVersion + line.substring(matcher.end())
                : line;
    }

    // Summary in Markdown, as a merge request description
    String summary(Result result) {
        StringBuilder sb = new StringBuilder();
        if (!result.applied().isEmpty()) {
            sb.append("Upgraded dependencies:\n\n");
            sb.append("| Dependency | From | To | In |\n|---|---|---|---|\n");
            for (Change change : result.applied()) {
                sb.append(row(change));
            }
        }
        if (!result.notApplied().isEmpty()) {
            sb.append(sb.length() > 0 ? "\n" : "").append("To upgrade by hand (version set by code):\n\n");
            sb.append("| Dependency | From | To | In |\n|---|---|---|---|\n");
            for (Change change : result.notApplied()) {
                sb.append(row(change));
            }
        }
        return sb.toString();
    }

    private String row(Change change) {
        Declaration declaration = change.declaration();
        return "| " + declaration.moduleId() + " | " + declaration.version().getValue() + " | "
                + change.newVersion().getValue() + " | " + declaration.location().label(baseDir) + " |\n";
    }

    private static String lineSeparator(Path file) throws IOException {
        String content = Files.readString(file, StandardCharsets.UTF_8);
        return content.contains("\r\n") ? "\r\n" : "\n";
    }

    private static boolean endsWithNewline(Path file) throws IOException {
        String content = Files.readString(file, StandardCharsets.UTF_8);
        return content.endsWith("\n");
    }

}
