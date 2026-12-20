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


package dev.jeka.plugins.spotless;

import com.diffplug.spotless.DirtyState;
import com.diffplug.spotless.Formatter;
import com.diffplug.spotless.FormatterStep;
import com.diffplug.spotless.LineEnding;
import com.diffplug.spotless.Provisioner;
import com.diffplug.spotless.generic.EndWithNewlineStep;
import com.diffplug.spotless.generic.LicenseHeaderStep;
import com.diffplug.spotless.generic.TrimTrailingWhitespaceStep;
import com.diffplug.spotless.java.GoogleJavaFormatStep;
import com.diffplug.spotless.java.ImportOrderStep;
import com.diffplug.spotless.java.PalantirJavaFormatStep;
import com.diffplug.spotless.java.RemoveUnusedImportsStep;

import java.io.File;
import java.nio.charset.Charset;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;

/*
 * Runs Spotless. Loaded in a class loader holding spotless-lib, isolated from JeKa and the build classpath: it must
 * only use JDK and Spotless types, and is called by reflection (see JkSpotless).
 */
final class SpotlessRunner {

    static final String DIRTY = "dirty";

    static final String NOT_CONVERGING = "not-converging";

    private SpotlessRunner() {
    }

    /**
     * Checks the files, and formats them if <code>apply</code> is true. Returns the files that were not formatted,
     * mapped to {@link #DIRTY} or to {@link #NOT_CONVERGING} when the steps don't settle on a result.
     *
     * @param config      The settings, as JkSpotless.toConfig() writes them.
     * @param provisioner Resolves Maven coordinates to files: (withTransitives, coordinates) -> files.
     */
    static Map<String, String> run(List<Path> files, Map<String, String> config,
                                   BiFunction<Boolean, Collection<String>, Set<File>> provisioner,
                                   boolean apply) throws Exception {
        Provisioner spotlessProvisioner = provisioner::apply;
        Map<String, String> result = new LinkedHashMap<>();
        try (Formatter formatter = Formatter.builder()
                .lineEndingsPolicy(LineEnding.valueOf(config.get("lineEnding")).createPolicy())
                .encoding(Charset.forName(config.get("encoding")))
                .steps(steps(config, spotlessProvisioner))
                .build()) {
            for (Path path : files) {
                File file = path.toFile();
                DirtyState state = DirtyState.of(formatter, file);
                if (state.isClean()) {
                    continue;
                }
                if (state.didNotConverge()) {
                    result.put(path.toString(), NOT_CONVERGING);
                    continue;
                }
                if (apply) {
                    state.writeCanonicalTo(file);
                }
                result.put(path.toString(), DIRTY);
            }
        }
        return result;
    }

    private static List<FormatterStep> steps(Map<String, String> config, Provisioner provisioner) {
        List<FormatterStep> steps = new ArrayList<>();
        if (Boolean.parseBoolean(config.get("removeUnusedImports"))) {
            steps.add(RemoveUnusedImportsStep.create(provisioner));
        }
        String importOrder = config.get("importOrder");
        if (importOrder != null) {
            String[] groups = importOrder.isBlank() ? new String[0] : Arrays.stream(importOrder.split(","))
                    .map(String::trim).toArray(String[]::new);
            steps.add(ImportOrderStep.forJava().createFrom(groups));
        }
        String version = config.get("formatterVersion");
        String style = config.get("formatterStyle");
        switch (config.get("formatter")) {
            case "GOOGLE" -> steps.add(GoogleJavaFormatStep.create(GoogleJavaFormatStep.defaultGroupArtifact(),
                    version != null ? version : GoogleJavaFormatStep.defaultVersion(),
                    style != null ? style : GoogleJavaFormatStep.defaultStyle(), provisioner,
                    GoogleJavaFormatStep.defaultReflowLongStrings()));
            case "PALANTIR" -> steps.add(PalantirJavaFormatStep.create(
                    version != null ? version : PalantirJavaFormatStep.defaultVersion(),
                    style != null ? style : PalantirJavaFormatStep.defaultStyle(), provisioner));
            case "NONE" -> { }
            default -> throw new IllegalArgumentException("Unknown formatter " + config.get("formatter"));
        }
        String licenseHeader = config.get("licenseHeader");
        if (licenseHeader != null) {
            steps.add(LicenseHeaderStep.headerDelimiter(licenseHeader,
                    LicenseHeaderStep.DEFAULT_JAVA_HEADER_DELIMITER).build());
        }
        if (Boolean.parseBoolean(config.get("trimTrailingWhitespace"))) {
            steps.add(TrimTrailingWhitespaceStep.create());
        }
        if (Boolean.parseBoolean(config.get("endWithNewline"))) {
            steps.add(EndWithNewlineStep.create());
        }
        return steps;
    }

}
