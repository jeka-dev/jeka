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

package dev.jeka.core.internal.java.embedded.shade;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Renames the classes, resources and class-name-like strings belonging to the shaded packages, by prefixing them
 * with a relocation package, as <code>com/google/gson/Gson</code> into <code>app/_shaded/com/google/gson/Gson</code>.
 * <p>
 * This class does not depend on ASM, so it can be tested alone.
 */
final class Relocation {

    private static final Pattern MULTI_RELEASE_PREFIX = Pattern.compile("^META-INF/versions/\\d+/");

    // Type descriptor, as 'Lcom/foo/Bar;' or '[[Lcom/foo/Bar;'
    private static final Pattern DESCRIPTOR = Pattern.compile("(\\[*)L(.+);");

    private final String prefix;

    private final ShadedPackages shadedPackages;

    /**
     * @param prefix Path of the relocation package, ending with '/', as <code>app/_shaded/</code>
     */
    Relocation(String prefix, ShadedPackages shadedPackages) {
        this.prefix = prefix;
        this.shadedPackages = shadedPackages;
    }

    /**
     * Relocates a jar entry name, a resource path or an internal class name, as <code>com/foo/Bar</code>.
     * Entries of multi-release jars, as <code>META-INF/versions/11/com/foo/Bar.class</code>, keep their version prefix.
     * Returns the argument itself if it is not relocated.
     */
    String relocatePath(String path) {
        Matcher matcher = MULTI_RELEASE_PREFIX.matcher(path);
        String versionPrefix = matcher.find() ? path.substring(0, matcher.end()) : "";
        String leadingSlash = path.startsWith("/", versionPrefix.length()) ? "/" : "";
        String name = path.substring(versionPrefix.length() + leadingSlash.length());
        if (name.indexOf('/') <= 0 || !shadedPackages.contains(name)) {
            return path;
        }
        return versionPrefix + leadingSlash + prefix + name;
    }

    /**
     * Relocates a class or package name, as <code>com.foo.Bar</code>.
     * Returns the argument itself if it is not relocated.
     */
    String relocateClassName(String className) {
        if (className.indexOf('/') >= 0 || className.indexOf('.') <= 0) {
            return className;
        }
        String path = className.replace('.', '/');
        String relocated = relocatePath(path);
        return relocated.equals(path) ? className : relocated.replace('/', '.');
    }

    /**
     * Relocates a string constant if it looks like a class name, a type descriptor or a path to relocate.
     * Returns the argument itself if it is not relocated.
     */
    String relocateString(String value) {
        String name = value;
        String before = "";
        String after = "";
        Matcher matcher = DESCRIPTOR.matcher(value);
        if (matcher.matches()) {
            before = matcher.group(1) + "L";
            after = ";";
            name = matcher.group(2);
        }
        String relocated = relocateClassName(name);
        if (relocated.equals(name)) {
            relocated = relocatePath(name);
        }
        return relocated.equals(name) ? value : before + relocated + after;
    }

}
