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
import dev.jeka.core.api.depmanagement.JkVersionUpdateFinder;
import dev.jeka.core.api.depmanagement.JkVersionUpdateFinder.Level;
import dev.jeka.core.api.depmanagement.JkVersionUpdateFinder.Update;
import dev.jeka.core.api.file.JkPathFile;
import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.api.system.JkException;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.internal.marshalling.json.Json;
import dev.jeka.core.tool.builtins.project.DependencyDeclarations.Declaration;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/*
 * The 'depOutdated' command of the project KBean: the dependencies having a newer version.
 */
final class DependencyUpdates {

    static final String REPORT_FILE = "outdated-dependencies.json";

    static final String UPGRADE_REPORT_FILE = "dependency-upgrades.md";

    // An outdated dependency, and where its version is declared
    record Row(Declaration declaration, Update update) {
    }

    private final JkProject project;

    private final DependencyDeclarations declarations;

    private final JkVersionUpdateFinder finder;

    private DependencyUpdates(JkProject project, Function<String, String> properties,
                              JkVersionUpdateFinder finder) {
        this.project = project;
        this.declarations = DependencyDeclarations.of(project.getBaseDir(), properties);
        this.finder = finder;
    }

    static DependencyUpdates of(JkProject project, Function<String, String> properties,
                                JkVersionUpdateFinder finder) {
        return new DependencyUpdates(project, properties, finder);
    }

    // The declared dependencies having a newer version
    List<Row> find() {
        List<Row> result = new ArrayList<>();
        List<Declaration> all = declarations.collect(project);
        JkLog.info("Look for newer versions of %s dependencies.", all.size());
        for (Declaration declaration : all) {
            Update update = finder.find(declaration.moduleId(), declaration.version());
            if (!update.isEmpty()) {
                result.add(new Row(declaration, update));
            }
        }
        return result;
    }

    // Displays the outdated dependencies, writes the JSON report, and fails if an update reaches 'failOn'
    void outdated(Level failOn) {
        List<Row> rows = find();
        Path report = project.getOutputDir().resolve(REPORT_FILE);
        JkPathFile.of(report).createIfNotExists().write(Json.of().toJson(toJsonList(rows)));
        if (rows.isEmpty()) {
            JkLog.info("All dependencies are up to date.");
            return;
        }
        JkLog.info(table(rows));
        JkLog.info("Report written in %s.", project.getBaseDir().relativize(report));
        if (failOn != null) {
            long failing = rows.stream()
                    .filter(row -> row.update().highestLevel().orElseThrow().compareTo(failOn) >= 0)
                    .count();
            if (failing > 0) {
                throw new JkException("%s dependencies have a %s update or higher.", failing,
                        failOn.name().toLowerCase());
            }
        }
    }

    // Writes the newer versions up to the level in the files, and lists the changes
    void upgrade(Level level) {
        List<Row> rows = find();
        DependencyUpgrader upgrader = new DependencyUpgrader(project.getBaseDir());
        DependencyUpgrader.Result result = upgrader.upgrade(rows, level);
        Path report = project.getOutputDir().resolve(UPGRADE_REPORT_FILE);
        String summary = upgrader.summary(result);
        JkPathFile.of(report).createIfNotExists().write(summary);
        if (result.applied().isEmpty() && result.notApplied().isEmpty()) {
            JkLog.info("No %s update to apply.", level.name().toLowerCase());
            return;
        }
        result.applied().forEach(change -> JkLog.info("%s %s -> %s (%s)", change.declaration().moduleId(),
                change.declaration().version().getValue(), change.newVersion().getValue(),
                change.declaration().location().label(project.getBaseDir())));
        result.notApplied().forEach(change -> JkLog.warn("%s %s -> %s: version set by code, upgrade it by hand.",
                change.declaration().moduleId(), change.declaration().version().getValue(),
                change.newVersion().getValue()));
        JkLog.info("%s dependencies upgraded. Changes written in %s.", result.applied().size(),
                project.getBaseDir().relativize(report));
    }

    String table(List<Row> rows) {
        List<String[]> lines = new ArrayList<>();
        lines.add(new String[] {"Dependency", "Current", "Patch", "Minor", "Major", "Declared in"});
        for (Row row : rows) {
            Update update = row.update();
            lines.add(new String[] {
                    row.declaration().moduleId().toString(),
                    update.current().getValue(),
                    text(update.latestPatch()),
                    text(update.latestMinor()),
                    text(update.latestMajor()),
                    row.declaration().location().label(project.getBaseDir())
                            + ("build".equals(row.declaration().scope()) || "bom".equals(row.declaration().scope())
                            ? " (" + row.declaration().scope() + ")" : "")
            });
        }
        int[] widths = new int[lines.get(0).length];
        for (String[] line : lines) {
            for (int i = 0; i < line.length; i++) {
                widths[i] = Math.max(widths[i], line[i].length());
            }
        }
        StringBuilder sb = new StringBuilder();
        for (String[] line : lines) {
            for (int i = 0; i < line.length; i++) {
                sb.append(i == line.length - 1 ? line[i] : String.format("%-" + (widths[i] + 2) + "s", line[i]));
            }
            sb.append('\n');
        }
        return sb.toString().stripTrailing();
    }

    private List<Map<String, Object>> toJsonList(List<Row> rows) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (Row row : rows) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("module", row.declaration().moduleId().toString());
            entry.put("scope", row.declaration().scope());
            entry.put("current", row.update().current().getValue());
            entry.put("latestPatch", textOrNull(row.update().latestPatch()));
            entry.put("latestMinor", textOrNull(row.update().latestMinor()));
            entry.put("latestMajor", textOrNull(row.update().latestMajor()));
            entry.put("declaredIn", row.declaration().location().label(project.getBaseDir()));
            result.add(entry);
        }
        return result;
    }

    private static String text(JkVersion version) {
        return version == null ? "-" : version.getValue();
    }

    private static String textOrNull(JkVersion version) {
        return version == null ? null : version.getValue();
    }

}
