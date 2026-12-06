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

package dev.jeka.core.api.depmanagement;

import dev.jeka.core.api.utils.JkUtilsIterable;

import java.util.List;

/**
 * Tells which transitive dependencies of a dependency are fetched.<p>
 * In Maven repositories, modules are published with a pom.xml declaring their
 * transitive dependencies. These can be published with only 2 scopes: either 'compile' or 'runtime'.
 */
public class  JkTransitivity {

    private final String value;

    private JkTransitivity(String value) {
        this.value = value;
    }

    /**
     * The dependency is fetched without any transitive dependencies.
     */
    public static final JkTransitivity NONE = new JkTransitivity("NONE");

    /**
     * The dependency is fetched along with its transitive dependencies declared as 'compile'.
     */
    public static final JkTransitivity COMPILE = new JkTransitivity("COMPILE");

    /**
     * The dependency is fetched along with its transitive dependencies declared as 'runtime'
     * or 'compile'.
     */
    public static final JkTransitivity RUNTIME = new JkTransitivity("RUNTIME");

    private static final List<JkTransitivity> ORDER = List.of(NONE, COMPILE, RUNTIME);

    /**
     * Returns the transitivity bringing the most dependencies among the two specified ones
     * (NONE &lt; COMPILE &lt; RUNTIME). A <code>null</code> argument is ignored.
     */
    public static JkTransitivity ofDeepest(JkTransitivity left, JkTransitivity right) {
        if (left == null) {
            return right;
        }
        if (right == null) {
            return left;
        }
        return ORDER.indexOf(left) > ORDER.indexOf(right)? left : right;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        JkTransitivity that = (JkTransitivity) o;
        return value.equals(that.value);
    }

    @Override
    public int hashCode() {
        return value.hashCode();
    }

    @Override
    public String toString() {
        return value;
    }
}
