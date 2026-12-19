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

import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.api.file.JkPathMatcher;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.file.JkPathTreeSet;

import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Folder layout of a compilation: source and resource folders, relative to a base folder, and generated
 * source, generated resource and class folders, relative to an output folder.
 * <p>
 * Paths follow one convention in the project API: a <code>String</code> is a path relative to the base or output
 * folder, as each method says; a {@link Path} may be absolute, and a relative one is resolved against the
 * working directory. The <code>resolve…</code> methods return the folders resolved against their base.
 */
public class JkCompileLayout {

    /**
     * Whether the layout is for production or test code.
     */
    public enum Concern {
        PROD, TEST
    }

    /**
     * Source layout style: <i>simple</i> (<i>src</i>, <i>res</i>, <i>test</i>, <i>test-res</i>) or Maven
     * (<i>src/main/java</i>...).
     */
    public enum Style {SIMPLE, MAVEN}

    static final String GENERATED_SOURCE_PATH = "generated-sources/java";

    private static final String GENERATED_RESOURCE_PATH = "generated-resources";

    private static final String GENERATED_TEST_SOURCE_PATH = "generated-test-sources/java";

    private static final String GENERATED_TEST_RESOURCE_PATH = "generated-test-resources";

    /**
     * Filter accepting everything but Java sources and javadoc files, to find resources in a source folder.
     */
    public static final PathMatcher JAVA_RESOURCE_MATCHER = JkPathMatcher.of(false,
            "**/*.java", "*.java", "**/package.html", "package.html", "**/doc-files", "doc-files");

    private Supplier<Path> baseDirSupplier;

    private Supplier<Path> outputDirSupplier;

    /*
     * Returns the location of production source code to compile.
     */
    private JkPathTreeSet sources;

    /**
     *  Returns the location of production resources to process.
     */
    private JkPathTreeSet resources;

    // Relative path from output dir
    private String generatedSourceDir;

    // Relative path from output dir
    private String generatedResourceDir;

    // Relative path from output dir
    private String classDir;

    private JkCompileLayout() {
        baseDirSupplier = () -> Paths.get("");
        outputDirSupplier = () -> baseDirSupplier.get().resolve(JkLocator.OUTPUT_PATH);
        setSourceMavenStyle(Concern.PROD);
        setStandardOutputDirs(Concern.PROD);
    }

    /**
     * Creates a production layout following the Maven standard: sources in <i>[baseDir]/src/main/java</i> and
     * resources in <i>[baseDir]/src/main/resources</i>. The base folder is the working directory, and the output
     * folder is <i>[baseDir]/jeka-output</i>.
     */
    public static JkCompileLayout of() {
        return new JkCompileLayout();
    }

    /**
     * Sets the source and resource folders following the Maven standard:
     * <ul>
     *     <li>For production : sources in <i>[baseDir]/src/main/java</i> and resources in  <i>[baseDir]/src/main/resources</i></li>
     *     <li>For test : sources in <i>[baseDir]/src/test/java</i> and resources in  <i>[baseDir]/src/test/resources</i></li>
     * </ul>
     */
    public JkCompileLayout setSourceMavenStyle(Concern concern) {
        if (concern == Concern.PROD) {
            sources = JkPathTreeSet.ofRoots(Paths.get("src/main/java"));
            resources = JkPathTreeSet.ofRoots(Paths.get("src/main/resources"));
        } else {
            sources = JkPathTreeSet.ofRoots(Paths.get("src/test/java"));
            resources = JkPathTreeSet.ofRoots(Paths.get("src/test/resources"));
        }
        return this;
    }

    /**
     * Sets the source and resource folders following the <i>simple</i> style:
     * <ul>
     *     <li>For production : sources in <i>[baseDir]/src</i> and resources in <i>[baseDir]/res</i></li>
     *     <li>For test : sources in <i>[baseDir]/test</i> and resources in <i>[baseDir]/test-res</i></li>
     * </ul>
     */
    public JkCompileLayout setSourceSimpleStyle(Concern concern) {
        if (concern == Concern.PROD) {
            sources = JkPathTreeSet.ofRoots(Paths.get("src"));
            resources = JkPathTreeSet.ofRoots(Paths.get("res"));
        } else {
            this.sources = JkPathTreeSet.ofRoots(Paths.get("test"));
            this.resources = JkPathTreeSet.ofRoots(Paths.get("test-res"));
        }
        return this;
    }

    /**
     * Sets the standard class, generated source and generated resource folders: <i>classes</i>,
     * <i>generated-sources/java</i>, <i>generated-resources</i> for production, and their <i>test</i>
     * counterparts for test.
     */
    public JkCompileLayout setStandardOutputDirs(Concern concern) {
        if (concern == Concern.PROD) {
            this.classDir = "classes";
            this.generatedSourceDir = GENERATED_SOURCE_PATH;
            this.generatedResourceDir = GENERATED_RESOURCE_PATH;
        } else {
            this.classDir = "test-classes";
            this.generatedSourceDir = GENERATED_TEST_SOURCE_PATH;
            this.generatedResourceDir = GENERATED_TEST_RESOURCE_PATH;
        }
        return this;
    }

    /**
     * Sets the source folders, relative to the base folder.
     */
    public JkCompileLayout setSources(JkPathTreeSet sources) {
        this.sources = sources;
        return this;
    }

    /**
     * Sets a single source folder, relative to the base folder.
     */
    public JkCompileLayout setSources(JkPathTree sources) {
        return setSources(sources.toSet());
    }

    /**
     * Replaces the source folders with the result of the specified function applied to the current ones.
     */
    public JkCompileLayout setSources(Function<JkPathTreeSet, JkPathTreeSet> sourceTransformer) {
        this.sources = sourceTransformer.apply(this.sources);
        return this;
    }

    /**
     * Adds a source folder.
     */
    public JkCompileLayout addSources(JkPathTree source) {
        return setSources(sources.and(source));
    }

    /**
     * Adds source folders.
     */
    public JkCompileLayout addSources(JkPathTreeSet source) {
        return setSources(sources.and(source));
    }

    /**
     * Sets the source folders, relative to the base folder.
     */
    public JkCompileLayout setSources(String ...dir) {
        List<Path> paths = Arrays.stream(dir).map(Paths::get).collect(Collectors.toList());
        JkPathTreeSet treeSet = JkPathTreeSet.ofRoots(paths);
        return setSources(treeSet);
    }

    /**
     * Adds a source folder.
     */
    public JkCompileLayout addSources(Path dir) {
        return addSources(JkPathTree.of(dir));
    }

    /**
     * Adds a source folder, relative to the base folder.
     */
    public JkCompileLayout addSources(String path) {
        return addSources(Paths.get(path));
    }

    /**
     * Removes all source folders.
     */
    public JkCompileLayout clearSources() {
        return setSources(JkPathTreeSet.of());
    }

    /**
     * Sets the resource folders, relative to the base folder.
     */
    public JkCompileLayout setResources(JkPathTreeSet resources) {
        this.resources = resources;
        return this;
    }

    /**
     * Adds a resource folder.
     */
    public JkCompileLayout addResources(JkPathTree resource) {
        return setResources(resources.and(resource));
    }

    /**
     * Adds a resource folder, ignoring the Java source and javadoc files it may contain.
     */
    public JkCompileLayout addResources(Path path) {
        return addResources(JkPathTree.of(path).andMatcher(JAVA_RESOURCE_MATCHER));
    }

    /**
     * Adds a resource folder, relative to the base folder, ignoring the Java source and javadoc files it may
     * contain.
     */
    public JkCompileLayout addResources(String relativeDir) {
        return addResources(Paths.get(relativeDir));
    }

    /**
     * Removes all resource folders.
     */
    public JkCompileLayout clearResources() {
        return setResources(JkPathTreeSet.of());
    }

    /**
     * Excludes the source files matching the specified glob patterns.
     */
    public JkCompileLayout addSourceExclusionPatterns(String ...patterns) {
        JkPathMatcher pathMatcher = JkPathMatcher.of(false, patterns);
        this.sources = this.sources.andMatcher(pathMatcher);
        return this;
    }

    /**
     * Makes the resources the non-Java files of the source folders, so they are copied in the class folder.
     * This replaces the current resource folders.
     */
    public JkCompileLayout setMixResourcesAndSources() {
        return setResources(sources.withMatcher(JAVA_RESOURCE_MATCHER));
    }

    /**
     * Sets the supplier of the base folder, against which source and resource folders are resolved.
     */
    public JkCompileLayout setBaseDirSupplier(Supplier<Path> supplier) {
        this.baseDirSupplier = supplier;
        return this;
    }

    /**
     * Sets the base folder, against which source and resource folders are resolved.
     */
    public JkCompileLayout setBaseDir(Path path) {
        return setBaseDirSupplier(() -> path);
    }

    /**
     * Sets the supplier of the output folder, against which generated and class folders are resolved.
     */
    public JkCompileLayout setOutputDirSupplier(Supplier<Path> supplier) {
        this.outputDirSupplier = supplier;
        return this;
    }

    /**
     * Sets the output folder, against which generated and class folders are resolved.
     */
    public JkCompileLayout setOutputDir(Path path) {
        return setOutputDirSupplier(() -> path);
    }

    /**
     * Sets the generated source folder, relative to the output folder.
     */
    public JkCompileLayout setGeneratedSourceDir(String path) {
        this.generatedSourceDir = path;
        return this;
    }

    /**
     * Sets the generated resource folder, relative to the output folder.
     */
    public JkCompileLayout setGeneratedResourceDir(String path) {
        this.generatedResourceDir = path;
        return this;
    }

    /**
     * Sets the class folder, relative to the output folder.
     */
    public JkCompileLayout setClassDir(String path) {
        this.classDir = path;
        return this;
    }

    /**
     * Deletes the content of the class, generated source and generated resource folders, but not the output
     * folder itself.
     */
    public void deleteOutputDirs() {
        JkPathTree.of(resolveClassDir()).deleteContent();
        JkPathTree.of(resolveGeneratedSourceDir()).deleteContent();
        JkPathTree.of(resolveGeneratedResourceDir()).deleteContent();
    }

    // --------------------------- Views ---------------------------------

    /**
     * Returns the base folder.
     */
    public Path getBaseDir() {
        return baseDirSupplier.get();
    }

    /**
     * Returns the output folder.
     */
    public Path getOutputDir() {
        return outputDirSupplier.get();
    }

    /**
     * Returns the source folders, relative to the base folder.
     */
    public JkPathTreeSet getSources() {
        return sources;
    }

    /**
     * Returns the resource folders, relative to the base folder.
     */
    public JkPathTreeSet getResources() {
        return resources;
    }

    /**
     * Returns the generated source folder, relative to the output folder.
     */
    public String getGeneratedSourceDir() {
        return generatedSourceDir;
    }

    /**
     * Returns the generated resource folder, relative to the output folder.
     */
    public String getGeneratedResourceDir() {
        return generatedResourceDir;
    }

    /**
     * Returns the class folder, relative to the output folder.
     */
    public String getClassDir() {
        return classDir;
    }

    /**
     * Returns the class folder, resolved against the output folder.
     */
    public Path resolveClassDir() {
        return outputDirSupplier.get().resolve(classDir);
    }

    /**
     * Returns the generated source folder, resolved against the output folder.
     */
    public Path resolveGeneratedSourceDir() {
        return outputDirSupplier.get().resolve(generatedSourceDir);
    }

    /**
     * Returns the generated resource folder, resolved against the output folder.
     */
    public Path resolveGeneratedResourceDir() {
        return outputDirSupplier.get().resolve(generatedResourceDir);
    }

    /**
     * Returns the source folders, resolved against the base folder.
     */
    public JkPathTreeSet resolveSources() {
        return sources.resolvedTo(baseDirSupplier.get());
    }

    /**
     * Returns the resource folders, resolved against the base folder.
     */
    public JkPathTreeSet resolveResources() {
        return resources.resolvedTo(baseDirSupplier.get());
    }

    /**
     * Returns a short description of the source and resource folders.
     */
    public String getInfo() {
        return "Sources =" + this.sources + ", Resources = " + this.resources;
    }
}