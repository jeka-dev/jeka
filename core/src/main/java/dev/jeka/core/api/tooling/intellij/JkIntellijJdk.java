/*
 * Copyright 2014-2025  the original author or authors.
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

package dev.jeka.core.api.tooling.intellij;

import dev.jeka.core.api.java.JkJavaVersion;
import dev.jeka.core.internal.tooling.intellij.IntellijUtils;

/**
 * A JDK as referenced in IntelliJ module and project files, identified by its name.
 */
public class JkIntellijJdk {

    private static final String JEKA_PREFIX = "jeka-";

    private static final String INHERITED = "$INHERITED$";

    private final String jdkName;

    JkIntellijJdk(String jdkName) {
        this.jdkName = jdkName;
    }

    /**
     * Creates a JDK standing for the project JDK, inherited by the module.
     */
    public static JkIntellijJdk ofInherited() {
        return new JkIntellijJdk(INHERITED);
    }

    /**
     * Creates a JDK with the specified name. Same as {@link #of(String)}.
     */
    public static JkIntellijJdk ofName(String jdkName) {
        return new JkIntellijJdk(jdkName);
    }

    /**
     * Creates a {@link JkIntellijJdk} instance that represents a Jeka-managed JDK
     * with the specified distribution and Java version.
     *
     * @param distrib the distribution identifier to include in the JDK name.
     *                If null, only the Java version will be used.
     * @param jdkVersion the Java version for the JDK.
     * @return a {@link JkIntellijJdk} instance with a name in the format "jeka-{distrib}-{jdkVersion}"
     *         if `distrib` is provided, otherwise "jeka-{jdkVersion}".
     */
    public static JkIntellijJdk ofJekaJdk(String distrib, JkJavaVersion jdkVersion) {
        if (distrib == null) {
            return of(JEKA_PREFIX + jdkVersion);
        }
        return of(JEKA_PREFIX + distrib + "-" + jdkVersion);
    }

    /**
     * Creates a JDK with the specified name.
     */
    public static JkIntellijJdk of(String jdkName) {
        return new JkIntellijJdk(jdkName);
    }

    /**
     * Returns the name of this JDK.
     */
    public String getJdkName() {
        return jdkName;
    }

    /**
     * Returns <code>true</code> if this JDK stands for the inherited project JDK.
     */
    public boolean isInherited() {
        return INHERITED.equals(getJdkName());
    }

    /**
     * Returns <code>true</code> if this JDK is managed by JeKa, meaning its name starts with "jeka-".
     */
    public boolean isJekaManaged() {
        return jdkName.startsWith(JEKA_PREFIX);
    }

    /**
     * Returns the Java version guessed from the JDK name, or <code>null</code> if this JDK is inherited or the
     * version cannot be guessed.
     */
    public JkJavaVersion getJdkVersion() {
        if (isInherited()) {
            return null;
        }
        return IntellijUtils.guessFromJProjectJdkName(jdkName);
    }

    @Override
    public String toString() {
        return jdkName;
    }

    /**
     * Returns <code>true</code> if the JDK name contains exactly one '-', as names created by
     * {@link #ofJekaJdk(String, JkJavaVersion)} without a distribution (e.g. "jeka-21").
     */
    public boolean isCustom() {
        return jdkName.chars().filter(ch -> ch == '-').count() == 1;
    }
}
