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

import dev.jeka.core.api.depmanagement.JkCoordinateDependency;
import dev.jeka.core.api.depmanagement.JkDependencySet;
import dev.jeka.core.api.depmanagement.JkTransitivity;
import dev.jeka.core.api.depmanagement.resolution.JkDependencyResolver;
import dev.jeka.core.api.file.JkPathMatcher;
import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.api.system.JkLog;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.MalformedURLException;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BiFunction;

/**
 * Checks and fixes the formatting of Java sources with <a href="https://github.com/diffplug/spotless">Spotless</a>,
 * as the Spotless Maven and Gradle plugins do: a formatter (google-java-format or palantir-java-format), unused
 * imports, import order, license header, trailing whitespace and final newline.
 * <p>
 * spotless-lib and the formatters are resolved at first use and run in an isolated class loader: they don't reach
 * the build classpath.
 */
public final class JkSpotless {

    /**
     * Version of spotless-lib used by default.
     */
    public static final String DEFAULT_SPOTLESS_VERSION = "4.12.0";

    static final String SPOTLESS_LIB_MODULE = "com.diffplug.spotless:spotless-lib";

    // spotless-lib logs with SLF4J without declaring it: its Gradle and Maven plugins provide it.
    // slf4j-nop keeps its messages out of the build output.
    private static final String SLF4J_API = "org.slf4j:slf4j-api:2.0.17";

    private static final String SLF4J_NOP = "org.slf4j:slf4j-nop:2.0.17";

    /**
     * Code formatter applied to the Java sources.
     */
    public enum Formatter {

        /** <a href="https://github.com/google/google-java-format">google-java-format</a>. */
        GOOGLE,

        /** <a href="https://github.com/palantir/palantir-java-format">palantir-java-format</a>. */
        PALANTIR,

        /** No formatter: only the other steps apply. */
        NONE
    }

    /**
     * Line endings of the formatted files.
     */
    public enum LineEnding {

        /** Keeps the line endings of each file. */
        PRESERVE,

        /** <code>\n</code>. */
        UNIX,

        /** <code>\r\n</code>. */
        WINDOWS,

        /** The line endings of the running platform. */
        PLATFORM_NATIVE
    }

    private final JkDependencyResolver resolver;

    private String spotlessVersion = DEFAULT_SPOTLESS_VERSION;

    private Formatter formatter = Formatter.GOOGLE;

    private String formatterVersion;

    private String formatterStyle;

    private boolean removeUnusedImports = true;

    private List<String> importOrder;

    private String licenseHeader;

    private boolean trimTrailingWhitespace = true;

    private boolean endWithNewline = true;

    private LineEnding lineEnding = LineEnding.PRESERVE;

    private String encoding = "UTF-8";

    private JkSpotless(JkDependencyResolver resolver) {
        this.resolver = resolver;
    }

    /**
     * Creates a {@link JkSpotless} resolving spotless-lib and the formatters with the specified resolver.
     */
    public static JkSpotless of(JkDependencyResolver resolver) {
        return new JkSpotless(resolver);
    }

    /**
     * Sets the version of spotless-lib (<code>com.diffplug.spotless:spotless-lib</code>) to use.
     */
    public JkSpotless setSpotlessVersion(String spotlessVersion) {
        this.spotlessVersion = spotlessVersion;
        return this;
    }

    public String getSpotlessVersion() {
        return spotlessVersion;
    }

    /**
     * Sets the code formatter. Default is {@link Formatter#GOOGLE}.
     */
    public JkSpotless setFormatter(Formatter formatter) {
        this.formatter = formatter;
        return this;
    }

    public Formatter getFormatter() {
        return formatter;
    }

    /**
     * Sets the version of the formatter. <code>null</code> (default) uses the version chosen by spotless-lib.
     */
    public JkSpotless setFormatterVersion(String formatterVersion) {
        this.formatterVersion = formatterVersion;
        return this;
    }

    public String getFormatterVersion() {
        return formatterVersion;
    }

    /**
     * Sets the style of the formatter: <code>GOOGLE</code> or <code>AOSP</code> for google-java-format,
     * <code>PALANTIR</code>, <code>GOOGLE</code> or <code>AOSP</code> for palantir-java-format.
     * <code>null</code> (default) uses the default style of the formatter.
     */
    public JkSpotless setFormatterStyle(String formatterStyle) {
        this.formatterStyle = formatterStyle;
        return this;
    }

    public String getFormatterStyle() {
        return formatterStyle;
    }

    /**
     * Sets whether unused imports are removed. Default is <code>true</code>.
     */
    public JkSpotless setRemoveUnusedImports(boolean removeUnusedImports) {
        this.removeUnusedImports = removeUnusedImports;
        return this;
    }

    public boolean isRemoveUnusedImports() {
        return removeUnusedImports;
    }

    /**
     * Sets the order of the import groups, as package prefixes: e.g. <code>java</code>, <code>javax</code>,
     * <code>org</code>, <code>com</code>, and <code>""</code> for the other imports. An empty list sorts the imports
     * alphabetically, static ones first. <code>null</code> (default) leaves the order to the formatter.
     */
    public JkSpotless setImportOrder(List<String> importOrder) {
        this.importOrder = importOrder == null ? null : List.copyOf(importOrder);
        return this;
    }

    public List<String> getImportOrder() {
        return importOrder;
    }

    /**
     * Sets the license header that each Java file must start with, as a comment: it replaces what comes before the
     * <code>package</code> declaration. <code>$YEAR</code> is replaced with the current year.
     * <code>null</code> (default) leaves the header unchecked.
     */
    public JkSpotless setLicenseHeader(String licenseHeader) {
        this.licenseHeader = licenseHeader;
        return this;
    }

    public String getLicenseHeader() {
        return licenseHeader;
    }

    /**
     * Sets whether trailing whitespace is removed. Default is <code>true</code>.
     */
    public JkSpotless setTrimTrailingWhitespace(boolean trimTrailingWhitespace) {
        this.trimTrailingWhitespace = trimTrailingWhitespace;
        return this;
    }

    public boolean isTrimTrailingWhitespace() {
        return trimTrailingWhitespace;
    }

    /**
     * Sets whether files end with exactly one newline. Default is <code>true</code>.
     */
    public JkSpotless setEndWithNewline(boolean endWithNewline) {
        this.endWithNewline = endWithNewline;
        return this;
    }

    public boolean isEndWithNewline() {
        return endWithNewline;
    }

    /**
     * Sets the line endings of the formatted files. Default is {@link LineEnding#PRESERVE}.
     */
    public JkSpotless setLineEnding(LineEnding lineEnding) {
        this.lineEnding = lineEnding;
        return this;
    }

    public LineEnding getLineEnding() {
        return lineEnding;
    }

    /**
     * Sets the encoding of the source files. Default is <code>UTF-8</code>.
     */
    public JkSpotless setEncoding(String encoding) {
        this.encoding = encoding;
        return this;
    }

    public String getEncoding() {
        return encoding;
    }

    /**
     * Returns the Java files of the main and test sources of the specified project.
     */
    public static List<Path> javaSources(JkProject project) {
        Set<Path> result = new LinkedHashSet<>();
        JkPathMatcher javaFiles = JkPathMatcher.of("**/*.java");
        result.addAll(project.compilation.layout.resolveSources().andMatcher(javaFiles).getFiles());
        result.addAll(project.test.compilation.layout.resolveSources().andMatcher(javaFiles).getFiles());
        return new ArrayList<>(result);
    }

    /**
     * Returns the files that are not formatted, without changing them.
     *
     * @throws IllegalStateException if the formatting of a file doesn't converge.
     */
    public List<Path> check(List<Path> files) {
        return run(files, false);
    }

    /**
     * Formats the files, and returns those that changed.
     *
     * @throws IllegalStateException if the formatting of a file doesn't converge: the file is left unchanged.
     */
    public List<Path> apply(List<Path> files) {
        return run(files, true);
    }

    Map<String, String> toConfig() {
        Map<String, String> config = new TreeMap<>();
        config.put("formatter", formatter.name());
        if (formatterVersion != null) {
            config.put("formatterVersion", formatterVersion);
        }
        if (formatterStyle != null) {
            config.put("formatterStyle", formatterStyle);
        }
        config.put("removeUnusedImports", Boolean.toString(removeUnusedImports));
        if (importOrder != null) {
            config.put("importOrder", String.join(",", importOrder));
        }
        if (licenseHeader != null) {
            config.put("licenseHeader", licenseHeader);
        }
        config.put("trimTrailingWhitespace", Boolean.toString(trimTrailingWhitespace));
        config.put("endWithNewline", Boolean.toString(endWithNewline));
        config.put("lineEnding", lineEnding.name());
        config.put("encoding", encoding);
        return config;
    }

    private List<Path> run(List<Path> files, boolean apply) {
        if (files.isEmpty()) {
            return Collections.emptyList();
        }
        JkLog.verbose("Run Spotless %s on %s files.", spotlessVersion, files.size());
        List<URL> urls = new ArrayList<>();
        resolver.resolveFiles(JkDependencySet.of()
                .and(SPOTLESS_LIB_MODULE + ":" + spotlessVersion)
                .and(SLF4J_API)
                .and(SLF4J_NOP)).forEach(path -> urls.add(toUrl(path)));
        urls.add(ownCodeLocation());
        BiFunction<Boolean, Collection<String>, Set<File>> provisioner = this::provision;

        // The parent is the platform class loader: Spotless and its formatters don't clash with the build classpath
        Map<String, String> result;
        try (URLClassLoader classLoader = new URLClassLoader(urls.toArray(new URL[0]),
                ClassLoader.getPlatformClassLoader())) {
            Class<?> runnerClass = classLoader.loadClass(SpotlessRunner.class.getName());
            Method method = runnerClass.getDeclaredMethod("run", List.class, Map.class, BiFunction.class,
                    boolean.class);
            method.setAccessible(true);
            @SuppressWarnings("unchecked")
            Map<String, String> runResult = (Map<String, String>) method.invoke(null, files, toConfig(),
                    provisioner, apply);
            result = runResult;
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new IllegalStateException("Spotless failed: " + cause, cause);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        List<String> notConverging = result.entrySet().stream()
                .filter(entry -> SpotlessRunner.NOT_CONVERGING.equals(entry.getValue()))
                .map(Map.Entry::getKey)
                .toList();
        if (!notConverging.isEmpty()) {
            throw new IllegalStateException("The formatting steps don't converge on " + notConverging
                    + ": each run gives another result. Change the steps, or exclude these files.");
        }
        return result.keySet().stream().map(Path::of).toList();
    }

    // Called by Spotless, from the isolated class loader, to get the jars of a formatter
    private Set<File> provision(Boolean withTransitives, Collection<String> coordinates) {
        JkDependencySet dependencies = JkDependencySet.of();
        for (String coordinate : coordinates) {
            JkCoordinateDependency dependency = JkCoordinateDependency.of(coordinate);
            if (!withTransitives) {
                dependency = dependency.withTransitivity(JkTransitivity.NONE);
            }
            dependencies = dependencies.and(dependency);
        }
        Set<File> result = new LinkedHashSet<>();
        resolver.resolveFiles(dependencies).forEach(path -> result.add(path.toFile()));
        return result;
    }

    // The jar or class dir holding SpotlessRunner, loaded again in the isolated class loader
    private static URL ownCodeLocation() {
        try {
            return SpotlessRunner.class.getProtectionDomain().getCodeSource().getLocation().toURI().toURL();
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
