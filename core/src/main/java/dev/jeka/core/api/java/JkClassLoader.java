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

import dev.jeka.core.api.file.JkPathSequence;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.internal.utils.AssertUtils;
import dev.jeka.core.internal.utils.PathUtils;
import dev.jeka.core.internal.utils.ReflectUtils;

import java.util.Optional;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Wrapper around a {@link ClassLoader}, providing convenient methods to load, instantiate and find classes.
 */
public class JkClassLoader {

    private final ClassLoader delegate;

    private JkClassLoader(ClassLoader delegate) {
        this.delegate = delegate;
    }

    /**
     * Returns a {@link JkClassLoader} wrapping the specified class loader.
     */
    public static JkClassLoader of(ClassLoader classLoader) {
        AssertUtils.argument(classLoader != null, "Wrapped classloader cannot be null.");
        return new JkClassLoader(classLoader);
    }

    /**
     * Returns a {@link JkClassLoader} wrapping a new {@link URLClassLoader} on the specified paths, with the system
     * class loader as parent.
     */
    public static JkClassLoader of(Iterable<Path> paths) {
        return of(new URLClassLoader(toUrls(paths)));
    }

    /**
     * Returns a {@link JkClassLoader} wrapping a new {@link URLClassLoader} on the specified paths, with the specified
     * parent.
     */
    public static JkClassLoader of(Iterable<Path> paths, ClassLoader parent) {
        return of(new URLClassLoader(toUrls(paths), parent));
    }

    /**
     * Returns a {@link JkClassLoader} wrapping the current thread context classloader.
     */
    public static JkClassLoader ofCurrent() {
        return of(Thread.currentThread().getContextClassLoader());
    }

    /**
     * Returns a {@link JkClassLoader} wrapping the class loader having loaded
     * the specified class, or the system class loader for classes loaded by the bootstrap class loader.
     */
    public static JkClassLoader ofLoaderOf(Class<?> clazz) {
        return of(clazz.getClassLoader() == null ? ClassLoader.getSystemClassLoader() : clazz.getClassLoader());
    }

    /**
     * Returns the {@link ClassLoader} wrapped by this object.
     */
    public ClassLoader get() {
        return delegate;
    }

    /**
     * Loads the class having the specified name, using {@link ClassLoader#loadClass(String)} of the
     * wrapped class loader.
     *
     * @throws IllegalArgumentException if the class can not be loaded.
     */
    @SuppressWarnings("unchecked")
    public <T> Class<T> load(String className) {
        try {
            return (Class<T>) delegate.loadClass(className);
        } catch (final ClassNotFoundException | NoClassDefFoundError e) {
            String detail = JkLog.isVerbose() ? " on " + this : "";
            throw new IllegalArgumentException("Fail at loading class " + className + detail, e);
        }
    }

    /**
     * Returns <code>true</code> if the specified class can be loaded by this class loader.
     */
    public boolean isDefined(String className) {
        try {
            delegate.loadClass(className);
            return true;
        } catch (final ClassNotFoundException e) { // NOSONAR
            return false;
        }
    }

    /**
     * Loads the class having the specified name, or returns an empty optional if this class loader can not
     * find it.
     */
    @SuppressWarnings("unchecked")
    public <T> Optional<Class<T>> findClass(String className) {
        try {
            return Optional.of((Class<T>) delegate.loadClass(className));
        } catch (final ClassNotFoundException e) { // NOSONAR
            return Optional.empty();
        }
    }

    /**
     * Loads the class having the specified name and creates an instance of it, using its no-arg constructor.
     */
    @SuppressWarnings("unchecked")
    public <T> T instantiate(String className) {
        final Class<?> clazz = this.load(className);
        return (T) ReflectUtils.newInstance(clazz);
    }

    @Override
    public String toString() {
        return toString(delegate, Integer.MAX_VALUE);
    }

    /**
     * Returns a description of this class loader and its parents, listing at most the specified number of
     * classpath entries per class loader.
     */
    public String toString(int maxEntryCount) {
        return toString(delegate, maxEntryCount);
    }

    /**
     * Returns the names of the classes declaring <code>public static void main(String[])</code>, sorted. Only the
     * class dirs of this class loader are searched: not its jars nor its parents. Public classes are returned if
     * some have such a method, otherwise non-public ones. Class files are read, not loaded.
     * <p>
     * If no class has such a method, returns the classes compiled for Java 25 or later declaring a main method that
     * the Java 25 launcher accepts (JEP 512): a non-private <code>void main(String[])</code> or
     * <code>void main()</code>, static or instance (the class then needs a non-private no-argument constructor), as
     * in compact source files.
     */
    public List<String> findClassesHavingMainMethod() {
        return ClassFiles.findClassesHavingMainMethod(this.delegate);
    }

    /**
     * Returns the names of the public classes whose annotation names match the specified predicate, sorted. The
     * class dirs and jars of this class loader are searched, not its parents. Class files are read, not loaded.
     *
     * @param annotationNamePredicate Predicate tested against the fully qualified names of the annotations
     *                                of each class: runtime-visible or not, plus the <code>@Inherited</code>
     *                                ones of its superclasses, when the superclass and the annotation type are
     *                                in the searched entries.
     */
    public List<String> findClassesMatchingAnnotations(Predicate<List<String>> annotationNamePredicate) {
        return ClassFiles.findClassesMatchingAnnotations(this.delegate, annotationNamePredicate);
    }

    /**
     * Returns the jars and class dirs of this class loader and of its parents, parents first, including the
     * <code>Class-Path</code> entries of jar manifests. The system class loader contributes the
     * <code>java.class.path</code> entries.
     */
    public JkPathSequence getClasspath() {
        return JkPathSequence.of(ClassFiles.classpath(this.delegate));
    }

    private static String ucltoString(URLClassLoader urlClassLoader, int maxEntryCount) {
        final StringBuilder builder = new StringBuilder();
        builder.append(urlClassLoader);
        int i = 0;
        for (final URL url : urlClassLoader.getURLs()) {
            if (i >= maxEntryCount) {
                builder.append("\n  ...");
                break;
            }
            builder.append("\n  ").append(url);
            i++;
        }
        return builder.toString();
    }

    private static String toString(ClassLoader classLoader, int maxEntryCount) {
        String result;
        if (classLoader instanceof URLClassLoader) {
            result = ucltoString((URLClassLoader) classLoader, maxEntryCount);
        } else {
            result = classLoader.toString();
        }
        if (classLoader.getParent() != null) {
            result = result + "\n" + toString(classLoader.getParent(), maxEntryCount);
        }
        return result;
    }

    private static URL[] toUrls(Iterable<Path> paths) {
        List<Path> pathList = PathUtils.disambiguate(paths);
        final List<URL> urls = new ArrayList<>();
        for (final Path file : pathList) {
            try {
                urls.add(file.toUri().toURL());
            } catch (final MalformedURLException e) {
                throw new IllegalArgumentException(file + " is not convertible to URL");
            }
        }
        return urls.toArray(new URL[0]);
    }

}
