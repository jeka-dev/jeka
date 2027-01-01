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

import dev.jeka.core.api.depmanagement.JkDepSuggest;
import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.api.system.JkException;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.tool.JkDoc;
import dev.jeka.core.tool.JkDocUrl;
import dev.jeka.core.tool.JkMultiValue;
import dev.jeka.core.tool.JkPostInit;
import dev.jeka.core.tool.KBean;
import dev.jeka.core.tool.builtins.project.ProjectKBean;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@JkDoc("Finds the known vulnerabilities (CVE) of the project dependencies with OWASP Dependency-Check, and writes " +
        "the reports in 'jeka-output/owasp'.\n" +
        "'owasp: check' fails when a vulnerability reaches 'failOnCvss'.\n" +
        "The vulnerability data is downloaded from the NVD into the JeKa cache, and updated when older than 4 " +
        "hours: set an NVD API key ('nvdApiKey' or the NVD_API_KEY environment variable) to make it much faster.\n" +
        "When initialized, the check also runs with 'project: checkQuality' and 'project: build'.")
@JkDocUrl("https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.owasp")
public class OwaspKBean extends KBean {

    @JkDoc("NVD API key. Empty uses the NVD_API_KEY environment variable. " +
            "Get one at https://nvd.nist.gov/developers/request-an-api-key")
    public String nvdApiKey;

    @JkDoc("Fails when a vulnerability has a CVSS score at least this high (0 to 10). 11 never fails. " +
            "An unscored vulnerability counts with its severity: 9 for CRITICAL, 7 for HIGH, 4 for MEDIUM.")
    public double failOnCvss = 11;

    @JkDoc("Report formats, comma-separated: HTML, XML, JSON, CSV, SARIF, JUNIT, JENKINS, GITLAB or ALL.")
    public String formats = "HTML";

    @JkDoc("Also analyzes the test dependencies.")
    public boolean includeTestDependencies;

    @JkDoc("Updates the vulnerability data before the analysis, when older than 4 hours.")
    public boolean autoUpdate = true;

    @JkDoc("Fails when an error occurs, as the failed update of the vulnerability data: the results may then " +
            "miss vulnerabilities. With false, errors are logged as warnings.")
    public boolean failOnError = true;

    @JkDoc("Suppression file, relative to the base directory: vulnerabilities to ignore (false positives, " +
            "accepted risks). See https://dependency-check.github.io/DependencyCheck/general/suppression.html")
    public String suppressionFile;

    @JkDoc("Directory of the vulnerability database. Empty uses '[JeKa cache]/owasp-dependency-check', shared " +
            "by all the projects.")
    public String dataDirectory;

    @JkDoc("User of Sonatype OSS Index, which completes the NVD data. OSS Index is not queried without credentials.")
    public String ossIndexUser;

    @JkDoc("Password or token of Sonatype OSS Index.")
    public String ossIndexPassword;

    @JkDoc("Other Dependency-Check settings, as '@owasp.settings.analyzer.central.enabled=false'.")
    public final JkMultiValue<String> settings = JkMultiValue.of(String.class);

    @JkDoc("Version of dependency-check-core to use.")
    @JkDepSuggest(versionOnly = true, hint = JkOwasp.CORE_MODULE)
    public String owaspVersion = JkOwasp.DEFAULT_VERSION;

    @JkDoc("Analyzes the dependencies, writes the reports, and fails when a vulnerability reaches 'failOnCvss'.")
    public void check() {
        JkProject project = load(ProjectKBean.class).project;
        Path reportDir = reportDir(project);
        List<JkOwasp.Vulnerability> vulnerabilities = owasp(project)
                .analyze(dependencies(project), applicationName(project), reportDir);
        vulnerabilities.forEach(vulnerability -> JkLog.warn("%s", vulnerability));
        JkLog.info("%s vulnerabilities found. Reports in %s", vulnerabilities.size(), relative(reportDir));
        List<JkOwasp.Vulnerability> failing = JkOwasp.atLeast(vulnerabilities, failOnCvss);
        if (!failing.isEmpty()) {
            throw new JkException("%s vulnerabilities have a CVSS score of %s or more: %s", failing.size(),
                    failOnCvss, failing);
        }
    }

    @JkDoc("Adds the check to the quality checks of the project.")
    @JkPostInit
    private void postInit(ProjectKBean projectKBean) {
        projectKBean.project.qualityCheck.add("owasp", this::check);
    }

    /**
     * Returns the {@link JkOwasp} configured with the properties of this KBean.
     */
    public JkOwasp owasp(JkProject project) {
        JkOwasp owasp = JkOwasp.of(project.dependencyResolver)
                .setVersion(owaspVersion)
                .setNvdApiKey(effectiveNvdApiKey())
                .setAutoUpdate(autoUpdate)
                .setFailOnError(failOnError)
                .setFormats(formatList())
                .setOssIndexCredentials(blankToNull(ossIndexUser), ossIndexPassword);
        if (!isBlank(suppressionFile)) {
            owasp.setSuppressionFile(getBaseDir().resolve(suppressionFile));
        }
        if (!isBlank(dataDirectory)) {
            owasp.setDataDirectory(getBaseDir().resolve(dataDirectory));
        }
        settings.getEntries().forEach(entry -> owasp.setSetting(entry.getKey(), entry.getValue()));
        return owasp;
    }

    private List<Path> dependencies(JkProject project) {
        Set<Path> result = new LinkedHashSet<>(project.pack.resolveRuntimeDependenciesAsFiles());
        if (includeTestDependencies) {
            result.addAll(project.test.compilation.resolveDependenciesAsFiles());
        }
        result.removeIf(path -> !path.getFileName().toString().endsWith(".jar"));
        return new ArrayList<>(result);
    }

    private List<JkOwasp.Format> formatList() {
        return Arrays.stream(formats.split(","))
                .map(String::trim)
                .filter(name -> !name.isEmpty())
                .map(name -> JkOwasp.Format.valueOf(name.toUpperCase(Locale.ROOT)))
                .toList();
    }

    private String effectiveNvdApiKey() {
        return isBlank(nvdApiKey) ? blankToNull(System.getenv("NVD_API_KEY")) : nvdApiKey;
    }

    private static String applicationName(JkProject project) {
        return project.getModuleId() != null ? project.getModuleId().toString()
                : project.getBaseDir().toAbsolutePath().normalize().getFileName().toString();
    }

    private static Path reportDir(JkProject project) {
        return project.getOutputDir().resolve("owasp");
    }

    private Path relative(Path path) {
        Path absolute = path.toAbsolutePath().normalize();
        Path baseDir = getBaseDir().toAbsolutePath().normalize();
        return absolute.startsWith(baseDir) ? baseDir.relativize(absolute) : absolute;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static String blankToNull(String value) {
        return isBlank(value) ? null : value;
    }

}
