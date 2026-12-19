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

package dev.jeka.core.api.testing;

import dev.jeka.core.api.file.JkPathSequence;
import dev.jeka.core.api.file.JkPathTreeSet;
import dev.jeka.core.api.function.JkUnaryOperator;
import dev.jeka.core.internal.utils.IterableUtils;
import dev.jeka.core.internal.utils.PathUtils;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;

import java.io.Serializable;
import java.nio.file.Path;
import java.util.*;

/**
 * Mutable object specifying the tests to run, by class name patterns and tags.<p>
 *
 * When no include/exclude pattern or tag is specified, all the test classes found in the test class root
 * folders are selected.
 */
public final class JkTestSelection implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * The class name pattern selecting tests as Maven Surefire does by default: classes whose simple name
     * starts with <i>Test</i>, or ends with <i>Test</i> or <i>Tests</i>.
     */
    public static final String MAVEN_INCLUDE_PATTERN = "^(Test.*|.+[.$]Test.*|.*Tests?)$";

    /**
     * The class name pattern selecting integration test classes: those whose name ends with <i>IT</i>.<p>
     * Integration tests run within the regular test phase, but are slower than unit tests.
     */
    public static final String IT_PATTERN = ".*IT";

    /**
     * The class name pattern selecting end-to-end test classes: those of the <i>e2e</i> package and its
     * sub-packages.<p>
     * End-to-end tests run in <i>e2eTest</i>, after the application or library has been packaged.
     */
    public static final String E2E_PATTERN = "^e2e\\..*";

    private JkPathSequence testClassRoots = JkPathSequence.of();

    private Set<String> includePatterns = new LinkedHashSet<>();

    private Set<String> excludePatterns = new LinkedHashSet<>();

    private Set<String> includeTags = new LinkedHashSet<>();

    private Set<String> excludeTags = new LinkedHashSet<>();

    private JkUnaryOperator<LauncherDiscoveryRequestBuilder> discoveryConfigurer;

    private Set<String> uniqueIds = new LinkedHashSet<>();

    private JkTestSelection() {
    }

    private JkTestSelection(JkTestSelection other) {
        this.discoveryConfigurer = other.discoveryConfigurer;
        this.excludePatterns = new HashSet<>(other.excludePatterns);
        this.excludeTags = new HashSet<>(other.excludeTags);
        this.testClassRoots = other.testClassRoots;
        this.includePatterns = new HashSet<>(other.includePatterns);
        this.includeTags = new HashSet<>(other.includeTags);
        this.uniqueIds = new LinkedHashSet<>(other.uniqueIds);
    }

    /**
     * Creates an empty selection: no pattern, no tag and no test class root folder. The test class root
     * folders are set by the {@link JkTestProcessor} running the selection.
     */
    public static JkTestSelection of() {
        return new JkTestSelection();
    }

    /**
     * Returns the folders where the test classes are discovered.
     */
    public JkPathSequence getTestClassRoots() {
        return testClassRoots;
    }

    /**
     * Returns an unmodifiable set of the include class name patterns (e.g. ".*IT").
     */
    public Set<String> getIncludePatterns() {
        return Collections.unmodifiableSet(includePatterns);
    }

    /**
     * Adds the specified include patterns. Include patterns are regular expressions on the fully qualified
     * class name: a class is selected if it matches at least one of them.
     */
    public JkTestSelection addIncludePatterns(Iterable<String> patterns) {
        IterableUtils.addAllWithoutDuplicate(this.includePatterns, patterns);
        return this;
    }

    /**
     * Adds {@link #MAVEN_INCLUDE_PATTERN} to the include patterns.
     */
    public JkTestSelection addIncludeMavenPatterns() {
        return addIncludePatterns(MAVEN_INCLUDE_PATTERN);
    }

    /**
     * @see #addIncludePatterns(Iterable)
     */
    public JkTestSelection addIncludePatterns(String ...patterns) {
        return addIncludePatterns(Arrays.asList(patterns));
    }

    /**
     * Adds the specified include patterns if the condition is <code>true</code>.
     *
     * @see #addIncludePatterns(Iterable)
     */
    public JkTestSelection addIncludePatternsIf(boolean condition, String ...patterns) {
        if (!condition) {
            return this;
        }
        return addIncludePatterns(Arrays.asList(patterns));
    }

    /**
     * Returns an unmodifiable set of the exclude class name patterns.
     */
    public Set<String> getExcludePatterns() {
        return Collections.unmodifiableSet(excludePatterns);
    }

    /**
     * Adds the specified exclude patterns. Exclude patterns are regular expressions on the fully qualified
     * class name: a class matching one of them is not selected.
     */
    public JkTestSelection addExcludePatterns(Iterable<String> patterns) {
        IterableUtils.addAllWithoutDuplicate(this.excludePatterns, patterns);
        return this;
    }

    /**
     * @see #addExcludePatterns(Iterable)
     */
    public JkTestSelection addExcludePatterns(String ...patterns) {
        return addExcludePatterns(Arrays.asList(patterns));
    }

    /**
     * Adds the specified exclude patterns if the condition is <code>true</code>.
     *
     * @see #addExcludePatterns(Iterable)
     */
    public JkTestSelection addExcludePatternsIf(boolean condition, String ...patterns) {
        if (condition) {
            addExcludePatterns(patterns);
        }
        return this;
    }

    /**
     * Returns an unmodifiable set of the include tags.
     */
    public Set<String> getIncludeTags() {
        return Collections.unmodifiableSet(includeTags);
    }

    /**
     * Adds the specified include tags or tag expressions: only the tests having one of them are selected.
     */
    public JkTestSelection addIncludeTags(Iterable<String> tags) {
        IterableUtils.addAllWithoutDuplicate(this.includeTags, tags);
        return this;
    }

    /**
     * @see #addIncludeTags(Iterable)
     */
    public JkTestSelection addIncludeTags(String ...tags) {
        return addIncludeTags(Arrays.asList(tags));
    }

    /**
     * Returns the exclude tags.
     */
    public Set<String> getExcludeTags() {
        return excludeTags;
    }

    /**
     * Adds the specified exclude tags or tag expressions: the tests having one of them are not selected.
     */
    public JkTestSelection addExcludeTags(Iterable<String> tags) {
        IterableUtils.addAllWithoutDuplicate(this.excludeTags, tags);
        return this;
    }

    /**
     * @see #addExcludeTags(Iterable)
     */
    public JkTestSelection addExcludeTags(String ...tags) {
        return addExcludeTags(Arrays.asList(tags));
    }

    /**
     * Returns the JUnit Platform discovery configurer, or <code>null</code> if none is set.
     *
     * @see #setDiscoveryConfigurer(JkUnaryOperator)
     */
    public JkUnaryOperator<LauncherDiscoveryRequestBuilder> getDiscoveryConfigurer() {
        return discoveryConfigurer;
    }

    /**
     * Replaces the include patterns with the specified ones.
     *
     * @see #addIncludePatterns(Iterable)
     */
    public JkTestSelection setIncludePatterns(Collection<String> includePatterns) {
        this.includePatterns = new LinkedHashSet<>(includePatterns);
        return this;
    }

    /**
     * Replaces the exclude patterns with the specified ones.
     *
     * @see #addExcludePatterns(Iterable)
     */
    public JkTestSelection setExcludePatterns(Collection<String> excludePatterns) {
        this.excludePatterns = new LinkedHashSet<>(excludePatterns);
        return this;
    }

    /**
     * Sets a native JUnit Platform configurer to build the {@link org.junit.platform.launcher.LauncherDiscoveryRequest}
     * passed to JUnit Platform. It exposes the JUnit Platform API on purpose: it is the escape hatch for advanced test
     * discovery, not covered by the patterns and tags of this selection. The configurer applies to a builder already set up with the patterns, tags and
     * test class root folders of this selection.
     * <pre>
     *     <code>
     *         setDiscoveryConfigurer(builder -> builder
     *                 .filters(
     *                         ClassNameFilter.includeClassNamePatterns(ClassNameFilter.STANDARD_INCLUDE_PATTERN)
     *                 )
     *                 .selectors(DiscoverySelectors.selectMethod("mytest.MyTest#toto"))
     *                 .configurationParameter("run.it", "false")
     *         );
     *     </code>
     * </pre>
     */
    public JkTestSelection setDiscoveryConfigurer(JkUnaryOperator<LauncherDiscoveryRequestBuilder> discoveryConfigurer) {
        this.discoveryConfigurer = discoveryConfigurer;
        return this;
    }

    /**
     * Returns a copy of this selection.
     */
    public JkTestSelection copy() {
        return new JkTestSelection(this);
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder();
        if (testClassRoots != null) {
            sb.append("Test Class Roots: ").append(testClassRoots.relativizeFromWorkingDir());
        } else {
            sb.append("Test Class Roots: not set.");
        }
        if (!includePatterns.isEmpty()) {
            sb.append(", Include Patterns: ").append(includePatterns);
        }
        if (!excludePatterns.isEmpty()) {
            sb.append(", Exclude Patterns: ").append(excludePatterns);
        }
        if (!includeTags.isEmpty()) {
            sb.append(", Include Tags: ").append(includeTags);
        }
        if (!excludeTags.isEmpty()) {
            sb.append(", Exclude Tags: ").append(excludeTags);
        }
        if (!uniqueIds.isEmpty()) {
            sb.append(", Unique Ids: ").append(uniqueIds);
        }
        return sb.toString();
    }

    /**
     * Returns a copy of this selection with the specified test class root folders. The argument can be a
     * collection of paths or a single path (as <code>Path</code> implements <code>Iterable&lt;Path&gt;</code>).
     */
    JkTestSelection withTestClassRoots(Iterable<Path> paths) {
        List<Path> pathList = PathUtils.disambiguate(paths);
        JkTestSelection result = copy();
        result.testClassRoots = JkPathSequence.of(pathList);
        return result;
    }

    /**
     * Returns the unique ids of the tests to run, as JUnit Platform identifies them. Set when failed tests are
     * retried. Empty, the default, means the tests found in the test class root folders.
     */
    public Set<String> getUniqueIds() {
        return Collections.unmodifiableSet(uniqueIds);
    }

    /*
     * Returns a copy of this selection running only the tests having the specified unique ids.
     */
    JkTestSelection withUniqueIds(Collection<String> ids) {
        JkTestSelection result = copy();
        result.uniqueIds = new LinkedHashSet<>(ids);
        return result;
    }

    boolean hasTestClasses() {
        return JkPathTreeSet.ofRoots(this.testClassRoots.toList()).containFiles();
    }
}
