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

import dev.jeka.core.api.depmanagement.JkDepSuggest;
import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.api.system.JkException;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.tool.JkDoc;
import dev.jeka.core.tool.JkDocUrl;
import dev.jeka.core.tool.JkPostInit;
import dev.jeka.core.tool.KBean;
import dev.jeka.core.tool.builtins.project.ProjectKBean;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

@JkDoc("Checks and fixes the formatting of the Java sources (main and test) with Spotless: formatter " +
        "(google-java-format or palantir-java-format), unused imports, import order, license header, trailing " +
        "whitespace and final newline.\n" +
        "'spotless: check' fails on unformatted files, 'spotless: apply' formats them.\n" +
        "When initialized, the check also runs with 'project: checkQuality' and 'project: build'.")
@JkDocUrl("https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.spotless")
public class SpotlessKBean extends KBean {

    @JkDoc("Code formatter.")
    public JkSpotless.Formatter formatter = JkSpotless.Formatter.GOOGLE;

    @JkDoc("Version of the formatter. Empty uses the version chosen by spotless-lib.")
    public String formatterVersion;

    @JkDoc("Style of the formatter: GOOGLE or AOSP for google-java-format; PALANTIR, GOOGLE or AOSP for " +
            "palantir-java-format. Empty uses the default style of the formatter.")
    public String formatterStyle;

    @JkDoc("Removes the unused imports.")
    public boolean removeUnusedImports = true;

    @JkDoc("Order of the import groups, as comma-separated package prefixes, e.g. 'java,javax,org,com,'. " +
            "A trailing comma (empty prefix) places the other imports. Empty leaves the order to the formatter.")
    public String importOrder;

    @JkDoc("License header each Java file must start with, as a comment. '$YEAR' is replaced with the current " +
            "year. See also 'licenseHeaderFile'.")
    public String licenseHeader;

    @JkDoc("File holding the license header, relative to the base directory. Used when 'licenseHeader' is empty.")
    public String licenseHeaderFile;

    @JkDoc("Removes trailing whitespace.")
    public boolean trimTrailingWhitespace = true;

    @JkDoc("Makes each file end with exactly one newline.")
    public boolean endWithNewline = true;

    @JkDoc("Line endings of the formatted files.")
    public JkSpotless.LineEnding lineEnding = JkSpotless.LineEnding.PRESERVE;

    @JkDoc("Version of spotless-lib to use.")
    @JkDepSuggest(versionOnly = true, hint = JkSpotless.SPOTLESS_LIB_MODULE)
    public String spotlessVersion = JkSpotless.DEFAULT_SPOTLESS_VERSION;

    @JkDoc("Fails if a Java source is not formatted, and lists the files to format.")
    public void check() {
        JkProject project = load(ProjectKBean.class).project;
        List<Path> dirtyFiles = spotless(project).check(JkSpotless.javaSources(project));
        if (!dirtyFiles.isEmpty()) {
            dirtyFiles.forEach(file -> JkLog.warn("Not formatted: %s", relative(file)));
            throw new JkException("%s Java file(s) not formatted. Run 'jeka spotless: apply' to format them.",
                    dirtyFiles.size());
        }
        JkLog.info("Java sources are formatted.");
    }

    @JkDoc("Formats the Java sources.")
    public void apply() {
        JkProject project = load(ProjectKBean.class).project;
        List<Path> changedFiles = spotless(project).apply(JkSpotless.javaSources(project));
        changedFiles.forEach(file -> JkLog.info("Formatted: %s", relative(file)));
        JkLog.info("%s Java file(s) formatted.", changedFiles.size());
    }

    @JkDoc("Adds the check to the quality checks of the project.")
    @JkPostInit
    private void postInit(ProjectKBean projectKBean) {
        projectKBean.project.qualityCheck.add("spotless", this::check);
    }

    /**
     * Returns the {@link JkSpotless} configured with the properties of this KBean.
     */
    public JkSpotless spotless(JkProject project) {
        return JkSpotless.of(project.dependencyResolver)
                .setSpotlessVersion(spotlessVersion)
                .setFormatter(formatter)
                .setFormatterVersion(blankToNull(formatterVersion))
                .setFormatterStyle(blankToNull(formatterStyle))
                .setRemoveUnusedImports(removeUnusedImports)
                .setImportOrder(importOrderList())
                .setLicenseHeader(licenseHeaderText())
                .setTrimTrailingWhitespace(trimTrailingWhitespace)
                .setEndWithNewline(endWithNewline)
                .setLineEnding(lineEnding)
                .setEncoding(project.getSourceEncoding());
    }

    private List<String> importOrderList() {
        if (importOrder == null) {
            return null;
        }
        return Arrays.asList(importOrder.split(",", -1));
    }

    private String licenseHeaderText() {
        if (licenseHeader != null && !licenseHeader.isBlank()) {
            return licenseHeader;
        }
        if (licenseHeaderFile == null || licenseHeaderFile.isBlank()) {
            return null;
        }
        Path file = getBaseDir().resolve(licenseHeaderFile);
        try {
            return Files.readString(file, Charset.forName(load(ProjectKBean.class).project.getSourceEncoding()));
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read the license header file " + file, e);
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private Path relative(Path file) {
        Path absolute = file.toAbsolutePath().normalize();
        Path baseDir = getBaseDir().toAbsolutePath().normalize();
        return absolute.startsWith(baseDir) ? baseDir.relativize(absolute) : absolute;
    }

}
