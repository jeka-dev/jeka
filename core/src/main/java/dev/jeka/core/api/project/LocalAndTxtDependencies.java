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

package dev.jeka.core.api.project;

import dev.jeka.core.api.depmanagement.JkDependencySet;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.utils.JkUtilsIO;
import dev.jeka.core.api.utils.JkUtilsPath;
import dev.jeka.core.api.utils.JkUtilsString;

import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;


/**
 * Dependencies of a project read from local jar folders or from a dependency text file, by scope.
 */
class LocalAndTxtDependencies {

    private static final String SLASH_JAR_PATTERN = "/*.jar";
    private static final String JAR_PATTERN = "*.jar";

    private final JkDependencySet compile;

    // Equals to Maven 'runtime' scope
    private final JkDependencySet runtime;

    // Equals to Maven 'test' scope
    private final JkDependencySet test;

    private final JkDependencySet processor;

    private LocalAndTxtDependencies(JkDependencySet compile,
                                    JkDependencySet runtime,
                                    JkDependencySet test,
                                    JkDependencySet processor) {
        this.compile = compile;
        this.runtime = runtime;
        this.test = test;
        this.processor = processor;
    }

    static LocalAndTxtDependencies of() {
        return new LocalAndTxtDependencies(JkDependencySet.of(),
                JkDependencySet.of(), JkDependencySet.of(), JkDependencySet.of());
    }

    /**
     * Creates dependencies from the jars located under the specified folder, in one sub-folder per scope:
     * <code>compile</code>, <code>compile-only</code>, <code>runtime</code>, <code>test</code> and
     * <code>processor</code>. Returns empty dependencies if the folder does not exist.
     */
    public static LocalAndTxtDependencies ofLocal(Path baseDir) {
        return Parser.inspectFileStructure(baseDir);
    }

    /**
     * Same as {@link #ofTextDescription(URL, Path, Function, Map)}, but returns empty dependencies if the file
     * does not exist.
     */
    public static LocalAndTxtDependencies ofOptionalTextDescription(Path path, Path baseDir,
                                                                    Function<Path, JkProject> projectResolver,
                                                                    Map<String, String> properties) {
        if (Files.notExists(path)) {
            return LocalAndTxtDependencies.of();
        }
        return ofTextDescription(JkUtilsPath.toUrl(path), baseDir, projectResolver, properties);
    }

    /**
     * Creates dependencies from the specified dependency text file. Files in the current section format are
     * read as a {@link JkDependenciesTxt}; files in the legacy format are still accepted, with a warning.
     *
     * @param projectResolver Resolves the JeKa projects declared as dependencies by path.
     * @param properties Values used to interpolate <code>${...}</code> expressions of the file.
     */
    public static LocalAndTxtDependencies ofTextDescription(URL url, Path baseDir,
                                                            Function<Path, JkProject> projectResolver,
                                                            Map<String, String> properties) {
        String content = JkUtilsIO.read(url);
        if (isLegacyFormat(content)) {
            Path path = JkUtilsPath.fromUrl(url);
            JkLog.warn("%s has still legacy format.", path);
            return ofTextDescription(JkUtilsIO.read(url));
        } else {
            Path path = JkUtilsPath.fromUrl(url);
            JkDependenciesTxt dependenciesTxt = JkDependenciesTxt.parse(path, baseDir, projectResolver, properties);
            return new LocalAndTxtDependencies(
                    dependenciesTxt.computeCompileDeps(),
                    dependenciesTxt.computeRuntimeDeps(),
                    dependenciesTxt.computeTestDeps(),
                    dependenciesTxt.computeProcessorDeps());
        }
    }



    /**
     * Returns the compile dependencies.
     */
    public JkDependencySet getCompile() {
        return compile;
    }

    /**
     * Returns the runtime dependencies.
     */
    public JkDependencySet getRuntime() {
        return runtime;
    }

    /**
     * Returns the test dependencies.
     */
    public JkDependencySet getTest() {
        return test;
    }

    /**
     * Returns the annotation processor dependencies.
     */
    public JkDependencySet getProcessor() {
        return processor;
    }


    /**
     * Returns the dependencies of this object followed by those of the specified one, scope by scope.
     */
    public LocalAndTxtDependencies and(LocalAndTxtDependencies other) {
        return new LocalAndTxtDependencies(
                compile.and(other.compile),
                runtime.and(other.runtime),
                test.and(other.test),
                processor.and(other.processor)
        );
    }

    static boolean isLegacyFormat(String content) {
        List<String> lines = Arrays.stream(content.split("\n"))
                .map(String::trim)
                .filter(line -> !line.isEmpty() && !line.startsWith("#"))
                .collect(Collectors.toList());

        // Any section, as [processor] or [compile-only], means the current format. An empty file has no format.
        return !lines.isEmpty() && lines.stream().noneMatch(line -> line.startsWith("["));
    }

    /**
     * Creates a {@link LocalAndTxtDependencies} from a flat file formatted as :
     * <pre>
     * == COMPILE ==
     * org.springframework.boot:spring-boot-starter-thymeleaf
     * org.springframework.boot:spring-boot-starter-data-jpa
     * org.projectlombok:lombok:1.16.16
     *
     * == RUNTIME ==
     * com.h2database:h2
     * org.liquibase:liquibase-core
     * com.oracle:ojdbc6:12.1.0
     * - org.projectlombok:lombok
     *
     * == TEST ==
     * org.springframework.boot:spring-boot-starter-test
     * org.seleniumhq.selenium:selenium-chrome-driver:3.4.0
     * org.fluentlenium:fluentlenium-assertj:3.2.0
     * org.fluentlenium:fluentlenium-junit:3.2.0
     * </pre>
     */
    private static LocalAndTxtDependencies ofTextDescription(String description) {
        return Parser.parseLegacyTxt(description);
    }

    private static class Parser {

        private static final String COMPILE = "compile";

        private static final String RUNTIME = "runtime";

        private static final String TEST = "test";

        private static final String PROCESSOR = "processor";

        private static final String MINUS_SYMBOL = "-";


        private static final String LOCAL_EXCLUDE_SYMBOL = "@";

        private static final String GLOBAL_EXCLUDE_SYMBOL = "@@";


        private static final List<String> KNOWN_QUALIFIER = List.of(COMPILE, RUNTIME, TEST);

        private static LocalAndTxtDependencies inspectFileStructure(Path baseDir) {
            final JkPathTree libDir = JkPathTree.of(baseDir);
            if (!libDir.exists()) {
                return LocalAndTxtDependencies.of();
            }
            JkDependencySet compile = JkDependencySet.of()
                    .andFiles(libDir.andMatching(true, COMPILE + SLASH_JAR_PATTERN).getFiles());
            JkDependencySet compileOnly = JkDependencySet.of()
                    .andFiles(libDir.andMatching(true, "compile-only" + SLASH_JAR_PATTERN).getFiles());
            JkDependencySet runtimeOnly = JkDependencySet.of()
                    .andFiles(libDir.andMatching(true, JAR_PATTERN, RUNTIME + SLASH_JAR_PATTERN).getFiles());
            JkDependencySet test = JkDependencySet.of()
                    .andFiles(libDir.andMatching(true, JAR_PATTERN, TEST + SLASH_JAR_PATTERN).getFiles());
            JkDependencySet processor = JkDependencySet.of()
                    .andFiles(libDir.andMatching(true, JAR_PATTERN, PROCESSOR + SLASH_JAR_PATTERN).getFiles());

            return new LocalAndTxtDependencies(
                    compile.and(compileOnly),
                    compile.and(runtimeOnly),
                    test.and(compile).and(compileOnly).and(runtimeOnly),
                    processor);
        }

        static LocalAndTxtDependencies parseLegacyTxt(String description) {
            final String[] lines = description.split(System.lineSeparator());
            List<String> compileEntries = new LinkedList<>();
            List<String> runtimeEntries = new LinkedList<>();
            List<String> testEntries = new LinkedList<>();

            String currentQualifier = COMPILE;
            for (final String line : lines) {
                if (line.trim().startsWith("#")) {
                    continue;
                }
                if (line.trim().isEmpty()) {
                    continue;
                }
                if (line.startsWith("==")) {
                    currentQualifier = readQualifier(line);
                    continue;
                }
                String effectiveLine = line.trim();
                if (line.contains("#")) {
                    effectiveLine = JkUtilsString.substringBeforeFirst(line, "#").trim();
                }
                //final JkCoordinateDependency dependency = JkCoordinateDependency.of(effectiveLine.trim());
                if (COMPILE.equals(currentQualifier)) {
                    compileEntries.add(effectiveLine);
                } else if (RUNTIME.equals(currentQualifier)) {
                    runtimeEntries.add(effectiveLine);
                } else if (TEST.equals(currentQualifier)) {
                    testEntries.add(effectiveLine);
                }
            }
            JkDependencySet compile = JkDependencySet.of();
            for (String line : compileEntries) {
                compile = apply(line, compile);
            }
            JkDependencySet runtime = compile;
            for (String line : runtimeEntries) {
                runtime = apply(line, runtime);
            }
            JkDependencySet test = runtime.merge(compile).getResult();
            for (String line : testEntries) {
                test = apply(line, test);
            }


            return new LocalAndTxtDependencies(compile, runtime, test, JkDependencySet.of());
        }

        private static JkDependencySet apply(String line, JkDependencySet current) {
            if (line.startsWith(MINUS_SYMBOL)) {
                String coordinate = line.substring(MINUS_SYMBOL.length()).trim();
                return current.minus(coordinate);
            }
            if (line.startsWith(GLOBAL_EXCLUDE_SYMBOL)) {
                String coordinate = line.substring(GLOBAL_EXCLUDE_SYMBOL.length()).trim();
                return current.withGlobalExclusions(coordinate);
            }
            if (line.startsWith(LOCAL_EXCLUDE_SYMBOL)) {
                String coordinate = line.substring(LOCAL_EXCLUDE_SYMBOL.length()).trim();
                return current.withLocalExclusions(coordinate);
            }
            return current.and(line);

        }

        private static String readQualifier(String line) {
            String payload = JkUtilsString.substringAfterFirst(line, "== ").trim();
            if (payload.contains("=")) {
                payload = JkUtilsString.substringBeforeFirst(payload, "=").toLowerCase().trim();
            }
            if (KNOWN_QUALIFIER.contains(payload)) {
                return payload;
            }
            return COMPILE;
        }

    }

}
