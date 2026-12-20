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

import dev.jeka.core.api.depmanagement.JkDependencySet;
import dev.jeka.core.api.depmanagement.resolution.JkDependencyResolver;
import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.api.system.JkLog;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.MalformedURLException;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;

/**
 * Finds the known vulnerabilities (CVE) of jars with
 * <a href="https://owasp.org/www-project-dependency-check/">OWASP Dependency-Check</a>, as its Maven and Gradle plugins
 * do, and writes the reports.
 * <p>
 * Dependency-Check downloads the vulnerability data from the NVD into a local database, shared by all the projects,
 * and updates it when older than 4 hours. The first download takes long: get an
 * <a href="https://nvd.nist.gov/developers/request-an-api-key">NVD API key</a> to make it much faster.
 * <p>
 * dependency-check-core is resolved at first use and runs in an isolated class loader: it doesn't reach the build
 * classpath.
 */
public final class JkOwasp {

    /**
     * Version of dependency-check-core used by default.
     */
    public static final String DEFAULT_VERSION = "13.1.0";

    static final String CORE_MODULE = "org.owasp:dependency-check-core";

    // Dependency-Check logs with SLF4J: slf4j-simple shows the progress of the data update, and the warnings
    private static final String SLF4J_SIMPLE = "org.slf4j:slf4j-simple:2.0.17";

    /**
     * Report formats of Dependency-Check.
     */
    public enum Format {
        HTML, XML, JSON, CSV, SARIF, JUNIT, JENKINS, GITLAB, ALL
    }

    /**
     * A vulnerability found in a dependency.
     *
     * @param dependency The file name of the dependency.
     * @param name       The vulnerability id, as <code>CVE-2022-42889</code>.
     * @param score      The highest CVSS base score (v4, v3 or v2), or <code>null</code> if unscored.
     * @param severity   The severity, as <code>CRITICAL</code>, <code>HIGH</code>, <code>MEDIUM</code> or
     *                   <code>LOW</code>.
     */
    public record Vulnerability(String dependency, String name, Double score, String severity) {

        /**
         * Returns the score, or for an unscored vulnerability the lowest score of its severity: 9.0 for
         * <code>CRITICAL</code>, 7.0 for <code>HIGH</code>, 4.0 for <code>MEDIUM</code>, 0.1 for <code>LOW</code>,
         * 0 otherwise.
         */
        public double effectiveScore() {
            if (score != null) {
                return score;
            }
            return switch (severity == null ? "" : severity.toUpperCase(Locale.ROOT)) {
                case "CRITICAL" -> 9.0;
                case "HIGH" -> 7.0;
                case "MEDIUM", "MODERATE" -> 4.0;
                case "LOW" -> 0.1;
                default -> 0;
            };
        }

        @Override
        public String toString() {
            return dependency + ": " + name + " (" + (score == null ? severity : score) + ")";
        }
    }

    private final JkDependencyResolver resolver;

    private String version = DEFAULT_VERSION;

    private Path dataDirectory = JkLocator.getCacheDir().resolve("owasp-dependency-check");

    private String nvdApiKey;

    private boolean autoUpdate = true;

    private boolean failOnError = true;

    private Path suppressionFile;

    private String ossIndexUser;

    private String ossIndexPassword;

    private final Map<String, String> extraSettings = new TreeMap<>();

    private List<Format> formats = List.of(Format.HTML);

    private JkOwasp(JkDependencyResolver resolver) {
        this.resolver = resolver;
    }

    /**
     * Creates a {@link JkOwasp} resolving dependency-check-core with the specified resolver.
     */
    public static JkOwasp of(JkDependencyResolver resolver) {
        return new JkOwasp(resolver);
    }

    /**
     * Sets the version of <code>org.owasp:dependency-check-core</code> to use.
     */
    public JkOwasp setVersion(String version) {
        this.version = version;
        return this;
    }

    public String getVersion() {
        return version;
    }

    /**
     * Sets the directory of the vulnerability database. Default is
     * <code>[JeKa cache]/owasp-dependency-check</code>, shared by all the projects.
     */
    public JkOwasp setDataDirectory(Path dataDirectory) {
        this.dataDirectory = dataDirectory;
        return this;
    }

    public Path getDataDirectory() {
        return dataDirectory;
    }

    /**
     * Sets the NVD API key. Without one, the NVD limits the download rate and the first update takes hours.
     */
    public JkOwasp setNvdApiKey(String nvdApiKey) {
        this.nvdApiKey = nvdApiKey;
        return this;
    }

    /**
     * Sets whether the vulnerability data is updated before the analysis, when older than 4 hours. Default is
     * <code>true</code>.
     */
    public JkOwasp setAutoUpdate(boolean autoUpdate) {
        this.autoUpdate = autoUpdate;
        return this;
    }

    public boolean isAutoUpdate() {
        return autoUpdate;
    }

    /**
     * Sets whether {@link #analyze} fails when an error occurs, as the failed update of the vulnerability data: the
     * results may then miss vulnerabilities. With <code>false</code>, errors are logged as warnings. Default is
     * <code>true</code>.
     */
    public JkOwasp setFailOnError(boolean failOnError) {
        this.failOnError = failOnError;
        return this;
    }

    public boolean isFailOnError() {
        return failOnError;
    }

    /**
     * Sets the suppression file, listing the vulnerabilities to ignore (false positives, accepted risks). See
     * <a href="https://dependency-check.github.io/DependencyCheck/general/suppression.html">suppression</a>.
     */
    public JkOwasp setSuppressionFile(Path suppressionFile) {
        this.suppressionFile = suppressionFile;
        return this;
    }

    public Path getSuppressionFile() {
        return suppressionFile;
    }

    /**
     * Sets the credentials of Sonatype OSS Index, which completes the NVD data. OSS Index is not queried without
     * them.
     */
    public JkOwasp setOssIndexCredentials(String user, String password) {
        this.ossIndexUser = user;
        this.ossIndexPassword = password;
        return this;
    }

    /**
     * Sets a Dependency-Check setting, keyed as in <code>org.owasp.dependencycheck.utils.Settings.KEYS</code>, e.g.
     * <code>analyzer.central.enabled=false</code>. It overrides the settings computed by this class.
     */
    public JkOwasp setSetting(String key, String value) {
        this.extraSettings.put(key, value);
        return this;
    }

    /**
     * Sets the formats of the reports. Default is {@link Format#HTML}.
     */
    public JkOwasp setFormats(List<Format> formats) {
        this.formats = List.copyOf(formats);
        return this;
    }

    public List<Format> getFormats() {
        return formats;
    }

    /**
     * Analyzes the specified jars, writes the reports in <code>reportDir</code>, and returns the vulnerabilities
     * found.
     *
     * @param applicationName The name shown in the reports.
     */
    public List<Vulnerability> analyze(List<Path> jars, String applicationName, Path reportDir) {
        if (jars.isEmpty()) {
            JkLog.info("No dependency to analyze.");
            return Collections.emptyList();
        }
        try {
            Files.createDirectories(reportDir);
            Files.createDirectories(dataDirectory);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (autoUpdate && nvdApiKey == null) {
            JkLog.warn("No NVD API key: the update of the vulnerability data may take long. " +
                    "Get a key at https://nvd.nist.gov/developers/request-an-api-key");
        }
        JkLog.info("Analyze %s dependencies with OWASP Dependency-Check %s.", jars.size(), version);
        configureLogging();
        List<URL> urls = new ArrayList<>();
        resolver.resolveFiles(JkDependencySet.of()
                .and(CORE_MODULE + ":" + version)
                .and(SLF4J_SIMPLE)).forEach(path -> urls.add(toUrl(path)));
        urls.add(ownCodeLocation());
        List<String> errors = new ArrayList<>();
        Consumer<String> errorCollector = errors::add;
        List<String> formatNames = formats.stream().map(Enum::name).toList();

        // The parent is the platform class loader: Dependency-Check doesn't clash with the build classpath
        List<Map<String, String>> result;
        try (URLClassLoader classLoader = new URLClassLoader(urls.toArray(new URL[0]),
                ClassLoader.getPlatformClassLoader())) {
            Class<?> runnerClass = classLoader.loadClass(DependencyCheckRunner.class.getName());
            Method method = runnerClass.getDeclaredMethod("run", List.class, Map.class, String.class, Path.class,
                    List.class, Consumer.class);
            method.setAccessible(true);
            Thread thread = Thread.currentThread();
            ClassLoader previous = thread.getContextClassLoader();
            thread.setContextClassLoader(classLoader);
            try {
                @SuppressWarnings("unchecked")
                List<Map<String, String>> runResult = (List<Map<String, String>>) method.invoke(null, jars,
                        settings(), applicationName, reportDir, formatNames, errorCollector);
                result = runResult;
            } finally {
                thread.setContextClassLoader(previous);
            }
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new IllegalStateException("Dependency-Check failed: " + cause, cause);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        errors.forEach(error -> JkLog.warn("Dependency-Check: %s", error));
        if (!errors.isEmpty() && failOnError) {
            throw new IllegalStateException(errors.size() + " Dependency-Check error(s): the results may miss " +
                    "vulnerabilities. See the warnings above. Reports written in " + reportDir);
        }
        return result.stream()
                .map(entry -> new Vulnerability(entry.get("dependency"), entry.get("name"),
                        entry.get("score").isEmpty() ? null : Double.valueOf(entry.get("score")),
                        entry.get("severity")))
                .toList();
    }

    /**
     * Returns the vulnerabilities whose score, or severity when unscored, reaches the threshold.
     *
     * @see Vulnerability#effectiveScore()
     */
    public static List<Vulnerability> atLeast(List<Vulnerability> vulnerabilities, double cvssThreshold) {
        return vulnerabilities.stream().filter(vulnerability -> vulnerability.effectiveScore() >= cvssThreshold)
                .toList();
    }

    Map<String, String> settings() {
        Map<String, String> result = new TreeMap<>();
        result.put("data.directory", dataDirectory.toAbsolutePath().toString());
        result.put("odc.autoupdate", Boolean.toString(autoUpdate));
        if (nvdApiKey != null && !nvdApiKey.isBlank()) {
            result.put("nvd.api.key", nvdApiKey);
        }
        if (suppressionFile != null) {
            result.put("suppression.file", suppressionFile.toAbsolutePath().toString());
        }
        boolean ossIndex = ossIndexUser != null && !ossIndexUser.isBlank() && ossIndexPassword != null;
        result.put("analyzer.ossindex.enabled", Boolean.toString(ossIndex));
        if (ossIndex) {
            result.put("analyzer.ossindex.user", ossIndexUser);
            result.put("analyzer.ossindex.password", ossIndexPassword);
        }
        // Analyzers needing tools a Java build doesn't have (dotnet, npm, yarn, pnpm)
        result.put("analyzer.assembly.enabled", "false");
        result.put("analyzer.node.audit.enabled", "false");
        result.put("analyzer.yarn.audit.enabled", "false");
        result.put("analyzer.pnpm.audit.enabled", "false");
        result.putAll(extraSettings);
        return result;
    }

    // slf4j-simple reads its configuration from system properties: show the progress of the data update and the
    // warnings, with short lines. A property set by the user is kept.
    private static void configureLogging() {
        setIfAbsent("org.slf4j.simpleLogger.defaultLogLevel", JkLog.isVerbose() ? "info" : "warn");
        setIfAbsent("org.slf4j.simpleLogger.log.org.owasp.dependencycheck.data.update", "info");
        setIfAbsent("org.slf4j.simpleLogger.log.org.owasp.dependencycheck.data.nvd.ecosystem", "warn");
        // Warnings that users can't act on: report templates, Lucene startup
        setIfAbsent("org.slf4j.simpleLogger.log.org.apache.velocity", "error");
        setIfAbsent("org.slf4j.simpleLogger.log.org.apache.lucene", "error");
        setIfAbsent("org.slf4j.simpleLogger.showThreadName", "false");
        setIfAbsent("org.slf4j.simpleLogger.showLogName", "false");
        setIfAbsent("org.slf4j.simpleLogger.showShortLogName", "false");
        setIfAbsent("org.slf4j.simpleLogger.levelInBrackets", "true");
    }

    private static void setIfAbsent(String key, String value) {
        if (System.getProperty(key) == null) {
            System.setProperty(key, value);
        }
    }

    // The jar or class dir holding DependencyCheckRunner, loaded again in the isolated class loader
    private static URL ownCodeLocation() {
        try {
            return DependencyCheckRunner.class.getProtectionDomain().getCodeSource().getLocation().toURI().toURL();
        } catch (URISyntaxException | MalformedURLException e) {
            throw new IllegalStateException(e);
        }
    }

    private static URL toUrl(Path path) {
        try {
            return path.toUri().toURL();
        } catch (MalformedURLException e) {
            throw new IllegalStateException(e);
        }
    }

}
