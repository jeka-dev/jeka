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

package dev.jeka.core.api.java;

import dev.jeka.core.api.depmanagement.JkCoordinateFileProxy;
import dev.jeka.core.api.file.JkPathSequence;
import dev.jeka.core.api.system.JkProperties;
import dev.jeka.core.api.utils.JkUtilsReflect;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Not part of the public API.<br/>
 * Scans class paths to find classes, based on ClassGraph. ClassGraph is downloaded on first use and
 * loaded in a dedicated child-first class loader.
 */
public interface JkInternalClasspathScanner {

    /**
     * Returns the cached scanner instance.
     */
    static JkInternalClasspathScanner of() {
        return Cache.get(JkProperties.ofStandardProperties());
    }

    /**
     * Returns the names of the classes having a <code>main</code> method, among the classes visible from
     * the specified class loader.
     */
    List<String> findClassesWithMainMethod(ClassLoader extraClassLoader);

    /**
     * Returns the names of the classes whose annotation names match the specified predicate.
     */
    List<String> findClassesMatchingAnnotations(
            ClassLoader classloader,
            Predicate<List<String>> annotationPredicate);

    /**
     * Returns the names of the classes extending the specified base class.
     *
     * @param ignoreParentClassloaders If <code>true</code>, only the entries of the specified class loader are scanned.
     * @param scanJars If <code>true</code>, the jar entries are scanned.
     * @param scanFolder If <code>true</code>, the folder entries are scanned.
     */
    List<String> findClassesExtending(
            ClassLoader classLoader,
            Class<?> baseClass,
            boolean ignoreParentClassloaders,
            boolean scanJars,
            boolean scanFolder);

    /**
     * Returns the names of the classes of the specified class dir extending the specified base class.
     */
    List<String> findClassesExtending(
            ClassLoader classLoader,
            Class<?> baseClass,
            Path classDir);

    /**
     * Returns the names of the classes inheriting from the specified base class, or annotated with one of the
     * specified annotations.
     *
     * @param scanElementFilter Filter on the class path entries to scan.
     * @param returnElementFilter Filter on the class path entries whose classes are returned.
     * @param ignoreVisibility If <code>true</code>, non-public classes are returned too.
     * @param ignoreParentClassloaders If <code>true</code>, only the entries of the specified class loader are scanned.
     */
    List<String> findClassesInheritingOrAnnotatesWith(
            ClassLoader classLoader,
            Class<?> baseClass,
            Predicate<String> scanElementFilter,
            Predicate<Path> returnElementFilter,
            boolean ignoreVisibility,
            boolean ignoreParentClassloaders,
            Class<?> ... annotations);

    /**
     * Loads the classes, visible from the current class loader, whose simple name matches the specified predicate.
     */
    Set<Class<?>> loadClassesHavingSimpleNameMatching(Predicate<String> predicate);

    /**
     * Loads the first class found whose fully qualified or simple name is the specified name, and that is a
     * subtype of the specified class. Returns <code>null</code> if none is found.
     */
    <T> Class<T> loadFirstFoundClassHavingNameOrSimpleName(String name, Class<T> superClass);

    /**
     * Loads the classes, visible from the current class loader, having the specified simple name.
     */
    default Set<Class<?>> loadClassesHavingSimpleName(String simpleName) {
        return loadClassesHavingSimpleNameMatching( name -> name.equals(simpleName));
    }

    /**
     * Returns the classpath of the specified class loader, excluding the entries of the platform/system class loader.
     */
    JkPathSequence getClasspath(ClassLoader classLoader);

    /**
     * Holds the cached scanner instance.
     */
    class Cache {

        private static JkInternalClasspathScanner CACHED_INSTANCE;

        private Cache() {
        }

        private static JkInternalClasspathScanner get(JkProperties properties) {
            if (CACHED_INSTANCE != null) {
                return CACHED_INSTANCE;
            }
            String IMPL_CLASS = "dev.jeka.core.api.java.embedded.classgraph.ClassGraphClasspathScanner";

            // Another version of classGraph may be present on the classpath
            // Some libraries as org.webjars:webjars-locator-core use it.
            // For this library version we need to create a dedicated classloader
            // with child-first strategy.
            JkCoordinateFileProxy classgraphJar = JkCoordinateFileProxy.ofStandardRepos(properties,
                    "io.github.classgraph:classgraph:4.8.180");
            ClassLoader parentClassloader = JkInternalClasspathScanner.class.getClassLoader();
            JkInternalChildFirstClassLoader childFirstClassLoader = JkInternalChildFirstClassLoader.of(classgraphJar.get(),
                    parentClassloader);
            Class clazz = JkClassLoader.of(childFirstClassLoader).load(IMPL_CLASS);
            CACHED_INSTANCE = JkUtilsReflect.invokeStaticMethod(clazz, "of");

            return CACHED_INSTANCE;
        }

    }

}
