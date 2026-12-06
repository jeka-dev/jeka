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

package dev.jeka.core.api.depmanagement.embedded.ivy;

import java.util.*;
import java.util.stream.Collectors;

/**
 * An Ivy mapping from configurations to configurations, declared along with a dependency. <p>
 * The left part tells for which purpose the dependency is needed (compile, runtime, test). <br/>
 * The right part tells which transitive dependencies are retrieved along with the dependency. <p>
 * For example, component 'A' depends on component 'B' for compiling. 'A' needs jar 'B' itself, but
 * also the transitive dependencies that 'B' declares for 'compile' and 'runtime' purposes. Then, the 'A' to 'B'
 * dependency should be declared with the configuration mapping 'compile -&gt; compile, runtime'. <p>
 * This concept matches the <i>configuration</i> concept of Ivy: <a href="http://wrongnotes.blogspot.be/2014/02/simplest-explanation-of-ivy.html">see here</a>.
 */
final class IvyConfigurationMapping {

    private static final String ARROW = "->";

    /**
     * Target configuration standing for the main archive of a module, as documented in Ivy.
     */
    public static final String ARCHIVE_MASTER = "archives(master)";

    /** The <i>compile</i> configuration. */
    public static final String COMPILE = "compile";

    /** The <i>runtime</i> configuration. */
    public static final String RUNTIME = "runtime";

    /** The <i>test</i> configuration. */
    public static final String TEST = "test";

    private final Set<String> left;

    private final Set<String> right;

    private static final IvyConfigurationMapping EMPTY =
            new IvyConfigurationMapping(Collections.emptySet(), Collections.emptySet());

    private IvyConfigurationMapping(Set<String> left, Set<String> right) {
        this.left = left;
        this.right = right;
    }

    /**
     * Creates a mapping from the specified left configurations to the specified right ones.
     */
    public static IvyConfigurationMapping of(Set<String> left, Set<String> right) {
        return new IvyConfigurationMapping(left, right);
    }

    /**
     * Creates a mapping from the specified left configuration to the specified right ones.
     */
    public static IvyConfigurationMapping of(String left, String ... rights) {
        return new IvyConfigurationMapping(Collections.singleton(left), Collections.unmodifiableSet(
                new HashSet<>(Arrays.asList(rights))));
    }

    /**
     * Parses an Ivy expression made of mappings separated with ';', as <i>compile -&gt; default; test -&gt; test</i>.
     * A <code>null</code> expression gives a single empty mapping.
     */
    public static List<IvyConfigurationMapping> ofMultiple(String ivyExpression) {
        if (ivyExpression == null) {
            return Collections.singletonList(EMPTY);
        }
        String[] items = ivyExpression.split(";");
        return Arrays.stream(items)
                .map(IvyConfigurationMapping::of)
                .collect(Collectors.toList());

    }

    /**
     * Parses a single Ivy mapping expression, as <i>compile, runtime -&gt; default</i>. A <code>null</code> expression
     * gives an empty mapping.
     *
     * @throws IllegalArgumentException if the expression contains more than one '-&gt;'.
     */
    public static IvyConfigurationMapping of(String ivyItemExpression) {
        if (ivyItemExpression == null) {
            return EMPTY;
        }
        String[] items = ivyItemExpression.split(ARROW);
        if (items.length > 2) {
            throw new IllegalArgumentException("More than one '->' detected in ivy expression " + ivyItemExpression);
        }
        final Set<String> right;
        if (items.length == 1) {
            right = Collections.emptySet();
        } else {
            right = ofPart(items[1]);
        }
        return new IvyConfigurationMapping(ofPart(items[0]), right);
    }

    /**
     * Returns the configurations on the left side of the mapping.
     */
    public Set<String> getLeft() {
        return left;
    }

    /**
     * Returns the configurations on the right side of the mapping.
     */
    public Set<String> getRight() {
        return right;
    }

    private static Set<String> ofPart(String comaSeparated) {
        return Arrays.stream(comaSeparated.split(",")).map(String::trim).collect(Collectors.toSet());
    }

}