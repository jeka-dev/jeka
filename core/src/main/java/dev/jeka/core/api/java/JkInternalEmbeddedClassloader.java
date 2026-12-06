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

import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.api.utils.*;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Not part of the public API.<br/>
 * A class loader holding the libraries embedded in the JeKa jar (such as Ivy), which are extracted to the JeKa
 * cache on first use.
 */
public class JkInternalEmbeddedClassloader {

    private final ClassLoader classLoader;

    private JkInternalEmbeddedClassloader(ClassLoader classLoader) {
        this.classLoader = classLoader;
    }

    /**
     * Directory where the embedded libraries are extracted.
     */
    public static final Path URL_CACHE_DIR = JkLocator.getCacheDir().resolve("url-content");

    static {
        JkUtilsPath.createDirectories(URL_CACHE_DIR);
    }

    private static JkInternalEmbeddedClassloader of(ClassLoader classLoader) {
        return new JkInternalEmbeddedClassloader(classLoader);
    }

    /**
     * Creates a class loader on the embedded libraries plus the specified entries.
     */
    public static JkInternalEmbeddedClassloader ofMainEmbeddedLibs(Path ... extraEntries) {
        return ofMainEmbeddedLibs(Arrays.asList(extraEntries));
    }

    /**
     * Creates a class loader on the embedded libraries plus the specified entries.
     */
    public static JkInternalEmbeddedClassloader ofMainEmbeddedLibs(List<Path> extraEntries) {
        List<Path> pathList = embeddedLibs();
        pathList.addAll(extraEntries);
        List<URL> urlList = pathList.stream()
                .map(JkUtilsPath::toUrl)
                .collect(Collectors.toList());
        URL[] urls = urlList.toArray(new URL[0]);
        ClassLoader classLoader = new URLClassLoader(urls,  targetClassloader());
        return of(classLoader);
    }

    /**
     * Returns the embedded library jar, extracted to the cache, or an empty list if JeKa runs without it
     * (e.g. from its own class dir).
     */
    public static List<Path> embeddedLibs() {
        JkUtilsSystem.disableUnsafeWarning();  // Avoiding unsafe warning due to Ivy.
        List<Path> pathList = new LinkedList<>();
        URL embeddedNameUrl =  JkInternalEmbeddedClassloader.class.getClassLoader()
                .getResource("META-INF/jeka-embedded-name");
        if (embeddedNameUrl != null) {
            String jarName = JkUtilsIO.read(embeddedNameUrl);
            Path file = getEmbeddedLibAsPath("META-INF/" + jarName);
            pathList.add(file);
        }
        return pathList;
    }

    /**
     * Extracts the specified class path resource to the cache dir, if not already done, and returns its path.
     */
    public static Path getEmbeddedLibAsPath(String resourcePath) {
        URL url =  JkInternalEmbeddedClassloader.class.getClassLoader().getResource(resourcePath);
        final String name = resourcePath.contains("/") ? JkUtilsString.substringBeforeLast(resourcePath, "/")
                : resourcePath;
        Path result = URL_CACHE_DIR.resolve(name);
        if (Files.exists(result)) {
            return result;
        }
        return JkUtilsIO.copyUrlContentToCacheFile(url, null, URL_CACHE_DIR);
    }

    /**
     * Returns the underlying class loader.
     */
    public JkClassLoader get() {
        return JkClassLoader.of(classLoader);
    }

    /**
     * Creates an instance of the specified class in this class loader, by calling the specified static factory
     * method, and returns a proxy implementing the specified interface, callable from the current class loader.
     * Calls are delegated to the method having the same name and argument types on the target object.
     */
    @SuppressWarnings("unchecked")
    public <T> T createCrossClassloaderProxy(Class<T> interfaze, String className,
                                             String staticMethodFactory, Object... args) {
        final Object target = invokeStaticMethod(className, staticMethodFactory, args);
        return ((T) Proxy.newProxyInstance(
                classLoader,
                new Class[]{interfaze},
                new CrossClassloaderInvocationHandler(target, classLoader)));
    }

    private class CrossClassloaderInvocationHandler implements InvocationHandler {

        CrossClassloaderInvocationHandler(Object target, ClassLoader fromClassLoader) {
            this.targetObject = target;
            this.fromClassLoader = fromClassLoader;
        }

        private final Object targetObject;

        private final ClassLoader fromClassLoader;

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) {
            final Method targetMethod = JkUtilsReflect.methodWithSameNameAndArgType(method,
                    targetObject.getClass());
            return invokeInstanceMethod(fromClassLoader, targetObject, targetMethod, args);
        }

    }


    @SuppressWarnings("unchecked")
    private <T> T invokeInstanceMethod(ClassLoader from, Object object, Method method, Object... args) {
        ClassLoader preciousClassLoader = Thread.currentThread().getContextClassLoader();
        Thread.currentThread().setContextClassLoader(classLoader);
        try {
            final Object returned = JkUtilsReflect.invoke(object, method, args);
            return (T) returned;
        } catch (final IllegalArgumentException e) {
            throw new RuntimeException(e);
        } finally {
            Thread.currentThread().setContextClassLoader(preciousClassLoader);
        }
    }

    @SuppressWarnings("unchecked")
    private <T> T invokeStaticMethod(String className, String methodName,
                                    Object... args) {
        ClassLoader preciousClassLoader = Thread.currentThread().getContextClassLoader();
        Thread.currentThread().setContextClassLoader(classLoader);
        try {
            final Class<?> clazz = get().load(className);
            return (T) JkUtilsReflect.invokeStaticMethod(clazz, methodName, args);
        } finally {
            Thread.currentThread().setContextClassLoader(preciousClassLoader);
        }
    }

    private static ClassLoader targetClassloader() {
        if (JkClassLoader.ofCurrent().isDefined(JkInternalEmbeddedClassloader.class.getName())) {
            return JkClassLoader.ofCurrent().get();
        }
        return JkInternalEmbeddedClassloader.class.getClassLoader();
    }

}
