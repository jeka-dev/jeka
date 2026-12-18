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

import dev.jeka.core.api.depmanagement.JkDependencySet;
import dev.jeka.core.api.depmanagement.JkRepoSet;
import dev.jeka.core.api.depmanagement.resolution.JkDependencyResolver;
import dev.jeka.core.api.file.JkPathSequence;
import dev.jeka.core.internal.utils.PathUtils;
import dev.jeka.core.internal.utils.ReflectUtils;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Not part of the public API.<br/>
 * Creates shaded jars (fat jars whose embedded dependencies are relocated to other packages), based on ASM.
 * ASM is resolved from the specified repositories on first use.
 */
public interface JkInternalJarShader {

    /**
     * Creates the output jar, made of the main jar and the extra jars, with the packages of the extra jars
     * relocated.
     */
    void shade(Path mainJar, Set<Path> extraJars, Path outputJar);

    /**
     * Returns a shader whose ASM dependency is resolved from the specified repositories. Instances are cached.
     */
    static JkInternalJarShader of(JkRepoSet repoSet) {
        return JkInternalJarShader.Cache.get(repoSet);
    }

    /**
     * Holds the shader instances, keyed by resolved class path.
     */
    class Cache {

        private Cache() {
            // Not meant to be instantiated
        }

        // Same version as the jars of core/libs/compile-only
        static final String ASM_VERSION = "9.11.1";

        // Keyed by the resolved classpath: the repositories may differ from one call to another
        private static final Map<List<Path>, JkInternalJarShader> INSTANCES = new ConcurrentHashMap<>();

        private static final String IMPL_CLASS = "dev.jeka.core.api.java.embedded.shade.AsmJarShader";

        private static JkInternalJarShader get(JkRepoSet repos) {
            JkDependencyResolver dependencyResolver = JkDependencyResolver
                    .of(repos)
                    .setUseFileSystemCache(true);
            JkDependencySet dependencies = JkDependencySet.of()
                    .and("org.ow2.asm:asm-commons:" + ASM_VERSION);
            List<Path> classpath = dependencyResolver.resolveFiles("shading jar", dependencies);
            return INSTANCES.computeIfAbsent(classpath, Cache::load);
        }

        private static JkInternalJarShader load(List<Path> classpath) {
            ClassLoader classLoader = ShaderClassLoader.of(classpath);
            Class<?> clazz = JkClassLoader.of(classLoader).load(IMPL_CLASS);
            return ReflectUtils.invokeStaticMethod(clazz, "of");
        }
    }

    /**
     * Loads the shader and ASM child-first, and only the JDK and JeKa classes from the parent.
     * The parent may hold ASM in another version, as when JeKa runs from 'bootstrap.sh' or from a build class path:
     * the shader uses the one it was resolved with.
     */
    class ShaderClassLoader extends URLClassLoader {

        private static final String EMBEDDED_PACKAGE = "dev.jeka.core.api.java.embedded.";

        private ShaderClassLoader(URL[] urls, ClassLoader parent) {
            super(urls, parent);
        }

        static ShaderClassLoader of(List<Path> classpath) {
            // When JeKa is not packaged (bootstrap, tests), the shader class stands beside this one.
            // Otherwise, it is in the embedded jar.
            Path jekaClasses = PathUtils.get(JkInternalJarShader.class.getProtectionDomain().getCodeSource()
                    .getLocation());
            URL[] urls = JkPathSequence.of(classpath)
                    .and(Collections.singletonList(jekaClasses))
                    .and(JkInternalEmbeddedClassloader.embeddedLibs())
                    .toUrls();
            return new ShaderClassLoader(urls, JkInternalJarShader.class.getClassLoader());
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            synchronized (getClassLoadingLock(name)) {
                Class<?> result = findLoadedClass(name);
                if (result == null && isChildFirst(name)) {
                    try {
                        result = findClass(name);
                    } catch (ClassNotFoundException e) {
                        // Not in the shader classpath: try the parent
                    }
                }
                if (result == null) {
                    return super.loadClass(name, resolve);
                }
                if (resolve) {
                    resolveClass(result);
                }
                return result;
            }
        }

        private static boolean isChildFirst(String name) {
            if (name.startsWith("java.") || name.startsWith("javax.") || name.startsWith("jdk.")
                    || name.startsWith("sun.")) {
                return false;
            }
            return !name.startsWith("dev.jeka.") || name.startsWith(EMBEDDED_PACKAGE);
        }
    }

}
