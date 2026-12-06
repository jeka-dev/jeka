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

import java.util.Objects;

/**
 * A dependency associated with a qualifier. Tools such as Maven, Ivy, Gradle or IntelliJ qualify dependencies
 * according to their purpose and how they are used for resolution or publication: Maven and IntelliJ use
 * <i>scopes</i>, while Gradle and Ivy use <i>configurations</i>. This class helps integrating with those tools.
 */
public class JkQualifiedDependency {

    // String representation of a 'scope' or 'configuration'
    // Can be null
    private final String qualifier;

    private final JkDependency dependency;

    private JkQualifiedDependency(String qualifier, JkDependency dependency) {
        this.qualifier = qualifier;
        this.dependency = dependency;
    }

    /**
     * Creates a qualified dependency.
     *
     * @param qualifier A scope or a configuration. Can be <code>null</code>.
     */
    public static JkQualifiedDependency of(String qualifier, JkDependency dependency) {
        return new JkQualifiedDependency(qualifier, dependency);
    }

    /**
     * Returns the qualifier (a scope or a configuration), possibly <code>null</code>.
     */
    public String getQualifier() {
        return qualifier;
    }

    /**
     * Returns the qualified dependency.
     */
    public JkDependency getDependency() {
        return dependency;
    }

    /**
     * Returns the qualified dependency cast to {@link JkCoordinateDependency}.
     *
     * @throws ClassCastException if the dependency is not a {@link JkCoordinateDependency}.
     */
    public JkCoordinateDependency getCoordinateDependency() {
        return (JkCoordinateDependency) dependency;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        JkQualifiedDependency dependency = (JkQualifiedDependency) o;
        if (!Objects.equals(qualifier, dependency.qualifier)) return false;

        return this.dependency.equals(dependency.dependency);
    }

    @Override
    public int hashCode() {
        int result = qualifier != null ? qualifier.hashCode() : 0;
        result = 31 * result + dependency.hashCode();
        return result;
    }


    @Override
    public String toString() {
        String qualifierName = qualifier == null ? "" :  "[" + qualifier + "] ";
        return qualifierName + dependency;
    }

    /**
     * Returns a copy of this object with the specified qualifier.
     */
    public JkQualifiedDependency withQualifier(String qualifier) {
        return of(qualifier, this.dependency);
    }
}
