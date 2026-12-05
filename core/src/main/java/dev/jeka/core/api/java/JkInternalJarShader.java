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
import dev.jeka.core.api.utils.JkUtilsPath;
import dev.jeka.core.api.utils.JkUtilsReflect;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Set;

public interface JkInternalJarShader {

    void shade(Path mainJar, Set<Path> extraJars, Path outputJar);

    static JkInternalJarShader of(JkRepoSet repoSet) {
        return JkInternalJarShader.Cache.get(repoSet);
    }

    class Cache {

        private static JkInternalJarShader CACHED_INSTANCE;

        private final static String IMPL_CLASS = "dev.jeka.core.api.java.embedded.shade.MavenJarShader";

        private static JkInternalJarShader get(JkRepoSet repos) {
            if (CACHED_INSTANCE != null) {
                return CACHED_INSTANCE;
            }

            JkDependencyResolver dependencyResolver = JkDependencyResolver
                    .of(repos)
                    .setUseFileSystemCache(true);
            JkDependencySet dependencies = JkDependencySet.of()
                    .and("org.slf4j:slf4j-simple:2.0.13")
                    .and("org.apache.maven.plugins:maven-shade-plugin:3.6.2")
                        .withLocalExclusions("org.slf4j:slf4j-simple")
                    .and("org.apache.maven:maven-plugin-api:3.9.8");
            List<Path> classpath = dependencyResolver.resolveFiles("shading jar", dependencies);

            ClassLoader classLoader = ShaderClassLoader.of(classpath);
            Class<?> clazz = JkClassLoader.of(classLoader).load(IMPL_CLASS);
            CACHED_INSTANCE = JkUtilsReflect.invokeStaticMethod(clazz, "of");
            return CACHED_INSTANCE;
        }
    }

    /*
     * Loads the shader and its dependencies child-first, and only the JDK and JeKa classes from the parent.
     * The parent may hold maven-shade-plugin without its dependencies, as when JeKa runs from 'bootstrap.sh': loaded
     * there, the shader could not reach them.
     */
    class ShaderClassLoader extends URLClassLoader {

        private static final String EMBEDDED_PACKAGE = "dev.jeka.core.api.java.embedded.";

        private ShaderClassLoader(URL[] urls, ClassLoader parent) {
            super(urls, parent);
        }

        static ShaderClassLoader of(List<Path> classpath) {
            // When JeKa is not packaged (bootstrap, tests), the shader class stands beside this one.
            // Otherwise, it is in the embedded jar.
            Path jekaClasses = JkUtilsPath.get(JkInternalJarShader.class.getProtectionDomain().getCodeSource()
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
