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

package dev.jeka.core.tool;

import dev.jeka.core.api.java.JkClassLoader;
import dev.jeka.core.api.system.JkLog;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.*;

/**
 * Resolves KBean names given by the user, accepting the former names declared with {@link JkFormerNames}.
 * <p>
 * Current names are tried first, from class names only. The classes are loaded to read their former names only when
 * no current name matches, so a build using current names loads nothing more.
 */
final class KBeanFormerNames {

    // A warning per former name and JeKa run is enough, even if the name is used in several places.
    private static final Set<String> WARNED_NAMES = Collections.synchronizedSet(new HashSet<>());

    private KBeanFormerNames() {
    }

    /**
     * Returns the class, among the specified KBean class names, whose name or former name is the specified name.
     * Logs a warning if it matches a former name.
     */
    static Optional<String> findClassName(List<String> kbeanClassNames, String name, ClassLoader classLoader) {
        if (name == null || name.isBlank()) {
            return Optional.empty();
        }
        Optional<String> current = kbeanClassNames.stream()
                .filter(className -> KBean.nameMatches(className, name))
                .findFirst();
        if (current.isPresent()) {
            return current;
        }
        for (String className : kbeanClassNames) {
            if (of(className, classLoader).contains(name)) {
                warn(name, className);
                return Optional.of(className);
            }
        }
        return Optional.empty();
    }

    /**
     * Same as {@link #findClassName(List, String, ClassLoader)}, for when no class loader holds the KBean classes yet:
     * they are loaded from the specified classpath, in a class loader closed afterward, and only if no current name
     * matches.
     */
    static Optional<String> findClassName(List<String> kbeanClassNames, String name, Iterable<Path> classpath) {
        Optional<String> current = kbeanClassNames.stream()
                .filter(className -> KBean.nameMatches(className, name))
                .findFirst();
        if (current.isPresent() || name == null || name.isBlank()) {
            return current;
        }
        // The parent holds JeKa core, so that the annotation read is the one of this class loader
        try (URLClassLoader classLoader = (URLClassLoader) JkClassLoader.of(classpath,
                KBeanFormerNames.class.getClassLoader()).get()) {
            return findClassName(kbeanClassNames, name, classLoader);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Returns the former names declared on the specified KBean class, or an empty list.
     */
    static List<String> of(Class<?> kbeanClass) {
        JkFormerNames formerNames = kbeanClass.getAnnotation(JkFormerNames.class);
        return formerNames == null ? Collections.emptyList() : List.of(formerNames.value());
    }

    /**
     * Returns true if the specified name is a former name of the specified KBean class, and logs a warning then.
     */
    static boolean isFormerName(Class<?> kbeanClass, String name) {
        if (of(kbeanClass).contains(name)) {
            warn(name, kbeanClass.getName());
            return true;
        }
        return false;
    }

    static void warn(String formerName, String className) {
        if (WARNED_NAMES.add(formerName)) {
            JkLog.warn("KBean name '%s' is deprecated: use '%s' instead.", formerName, KBean.name(className));
        }
    }

    private static List<String> of(String className, ClassLoader classLoader) {
        try {
            return of(Class.forName(className, false, classLoader));
        } catch (ClassNotFoundException | LinkageError e) {
            return Collections.emptyList();
        }
    }

}
