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


package dev.jeka.plugins.owasp;

import org.owasp.dependencycheck.Engine;
import org.owasp.dependencycheck.dependency.Dependency;
import org.owasp.dependencycheck.dependency.Vulnerability;
import org.owasp.dependencycheck.exception.ExceptionCollection;
import org.owasp.dependencycheck.utils.Settings;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/*
 * Runs OWASP Dependency-Check. Loaded in a class loader holding dependency-check-core, isolated from JeKa and the
 * build classpath: it must only use JDK and Dependency-Check types, and is called by reflection (see JkOwasp).
 */
final class DependencyCheckRunner {

    private DependencyCheckRunner() {
    }

    /**
     * Updates the vulnerability data if needed, analyzes the files, writes the reports, and returns the
     * vulnerabilities found, as maps with keys <code>dependency</code>, <code>name</code>, <code>score</code>
     * (empty when unscored) and <code>severity</code>.
     *
     * @param settings    Dependency-Check settings, keyed as in <code>Settings.KEYS</code>.
     * @param errors      Receives the non-fatal errors of the analysis, as the failed update of a data source.
     */
    static List<Map<String, String>> run(List<Path> files, Map<String, String> settings, String applicationName,
                                         Path reportDir, List<String> formats, Consumer<String> errors)
            throws Exception {
        Settings dcSettings = new Settings();
        settings.forEach(dcSettings::setString);
        List<Map<String, String>> result = new ArrayList<>();
        try (Engine engine = new Engine(DependencyCheckRunner.class.getClassLoader(), dcSettings)) {
            List<File> fileList = files.stream().map(Path::toFile).toList();
            engine.scan(fileList);
            ExceptionCollection exceptions = null;
            try {
                engine.analyzeDependencies();
            } catch (ExceptionCollection e) {
                if (e.isFatal()) {
                    throw e;
                }
                exceptions = e;
                e.getExceptions().forEach(cause -> errors.accept(String.valueOf(cause.getMessage())));
            }
            for (String format : formats) {
                engine.writeReports(applicationName, reportDir.toFile(), format, exceptions);
            }
            for (Dependency dependency : engine.getDependencies()) {
                for (Vulnerability vulnerability : dependency.getVulnerabilities()) {
                    Map<String, String> entry = new LinkedHashMap<>();
                    entry.put("dependency", dependency.getDisplayFileName());
                    entry.put("name", vulnerability.getName());
                    Double score = score(vulnerability);
                    entry.put("score", score == null ? "" : score.toString());
                    entry.put("severity", severity(vulnerability));
                    result.add(entry);
                }
            }
        } finally {
            dcSettings.cleanup();
        }
        return result;
    }

    // The highest base score among CVSS v4, v3 and v2, or null if the vulnerability has none
    private static Double score(Vulnerability vulnerability) {
        Double result = null;
        if (vulnerability.getCvssV4() != null && vulnerability.getCvssV4().getCvssData() != null) {
            result = max(result, vulnerability.getCvssV4().getCvssData().getBaseScore());
        }
        if (vulnerability.getCvssV3() != null && vulnerability.getCvssV3().getCvssData() != null) {
            result = max(result, vulnerability.getCvssV3().getCvssData().getBaseScore());
        }
        if (vulnerability.getCvssV2() != null && vulnerability.getCvssV2().getCvssData() != null) {
            result = max(result, vulnerability.getCvssV2().getCvssData().getBaseScore());
        }
        return result;
    }

    private static String severity(Vulnerability vulnerability) {
        if (vulnerability.getCvssV3() != null && vulnerability.getCvssV3().getCvssData() != null
                && vulnerability.getCvssV3().getCvssData().getBaseSeverity() != null) {
            return vulnerability.getCvssV3().getCvssData().getBaseSeverity().toString();
        }
        return vulnerability.getUnscoredSeverity() == null ? "" : vulnerability.getUnscoredSeverity();
    }

    private static Double max(Double current, Double candidate) {
        if (candidate == null) {
            return current;
        }
        return current == null ? candidate : Math.max(current, candidate);
    }

}
