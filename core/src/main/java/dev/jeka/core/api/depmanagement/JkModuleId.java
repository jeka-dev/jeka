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

import java.io.Serializable;
import dev.jeka.core.internal.utils.AssertUtils;
import dev.jeka.core.internal.utils.StringUtils;

import java.util.Comparator;

/**
 * Identifies a module (such as <a href="https://mvnrepository.com/artifact/com.google.guava/guava">Google Guava</a>)
 * in a binary repository (such as a Maven repository).<p>
 * A module is identified by a group and a name, both mandatory.<p>
 * A module generally has many versions, and each version may contain many artifacts (identified
 * with {@link JkCoordinate}).
 * <p>
 * Immutable: a value object, whose <code>with…</code> and <code>and…</code> methods return a new instance
 * (see {@linkplain dev.jeka.core.api the rule of the API}).
 */
public final class JkModuleId implements Comparator<JkModuleId>, Serializable {

    private static final long serialVersionUID = 1L;


    private final String group;

    private final String name;

    /**
     * Creates a module id from the specified group and name.
     *
     * @throws IllegalArgumentException if the group or the name is blank.
     */
    public static JkModuleId of(String group, String name) {
        AssertUtils.argument(!StringUtils.isBlank(group), "Group can't be empty");
        AssertUtils.argument(!StringUtils.isBlank(name), "Name can't be empty");
        return new JkModuleId(group, name);
    }

    /**
     * Creates a module id from a string formatted as <code>group:name</code> or <code>group.name</code>.
     * In the latter form, the last '.' separates the group from the name. <br/>
     * If there is neither ':' nor '.', the whole string serves as both group and name.
     */
    public static JkModuleId of(@JkDepSuggest String moduleId) {
        if (moduleId.contains(":")) {
            String[] items = moduleId.split(":");
            final String group = items[0].trim();
            final String name = items[1].trim();
            return JkModuleId.of(group, name);
        }
        if (moduleId.contains(".")) {
            final String group = StringUtils.substringBeforeLast(moduleId, ".").trim();
            final String name = StringUtils.substringAfterLast(moduleId, ".").trim();
            return JkModuleId.of(group, name);
        }
        return JkModuleId.of(moduleId, moduleId);
    }

    private JkModuleId(String group, String name) {
        super();
        this.group = group;
        this.name = name;
    }

    /**
     * Returns the group of this module.
     */
    public String getGroup() {
        return group;
    }

    /**
     * Returns the name of this module.
     */
    public String getName() {
        return name;
    }

    /**
     * Returns the group and name of this module as '[group].[name]', or only the name if both are equal.
     */
    public String toDotNotation() {
        if (group.equals(name)) {
            return name;
        }
        return group + "." + name;
    }

    /**
     * Returns the group and name of this module as '[group]:[name]'.
     */
    public String toColonNotation() {
        return group + ":" + name;
    }

    /**
     * Creates a {@link JkCoordinate} from this moduleId with the specified version.
     */
    public JkCoordinate toCoordinate(@JkDepSuggest String version) {
        return toCoordinate(JkVersion.of(version));
    }

    /**
     * Creates a {@link JkCoordinate} from this moduleId with the specified version.
     */
    public JkCoordinate toCoordinate(JkVersion version) {
        return JkCoordinate.of(this, version);
    }

    /**
     * Creates a {@link JkCoordinate} from this moduleId with unspecified version.
     */
    public JkCoordinate toCoordinate() {
        return toCoordinate(JkVersion.UNSPECIFIED);
    }

    @Override
    public String toString() {
        return toColonNotation();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;

        JkModuleId that = (JkModuleId) o;

        if (!group.equals(that.group)) return false;
        return name.equals(that.name);
    }

    @Override
    public int hashCode() {
        int result = group.hashCode();
        result = 31 * result + name.hashCode();
        return result;
    }

    @Override
    /**
     * Compares module ids by group, then by name.
     */
    public int compare(JkModuleId o1, JkModuleId o2) {
        if (o1.group.equals(o2.group)) {
            return o1.name.compareTo(o2.name);
        }
        return o1.group.compareTo(o2.group);
    }
}
