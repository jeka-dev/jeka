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

package dev.jeka.core.api.testing;

import dev.jeka.core.api.java.JkInternalEmbeddedClassloader;

import java.nio.file.Path;
import java.util.List;

/**
 * Runs JUnit Platform tests in a class loader holding the embedded JUnit libraries. Not part of the public API.
 */
public interface JkInternalJunitDoer {

    /**
     * Returns an instance loaded in a class loader made of the embedded libraries plus the specified extra paths.
     */
    static JkInternalJunitDoer instance(List<Path> extraPaths) {
        String IMPL_CLASS = "dev.jeka.core.api.testing.embedded.junitplatform.JunitPlatformDoer";
        /*
        ClassLoader classLoader = JkInternalChildFirstClassLoader.of(extraPaths, JkInternalGpgDoer.class.getClassLoader());
        Class<?> clazz = JkClassLoader.of(classLoader).load(IMPL_CLASS);
        return JkUtilsReflect.invokeStaticMethod(clazz, "of");

         */

        return JkInternalEmbeddedClassloader.ofMainEmbeddedLibs(extraPaths)
                .createCrossClassloaderProxy(JkInternalJunitDoer.class, IMPL_CLASS, "of");


    }

    /**
     * Launches the tests matching the specified selection and returns the result.
     */
    JkTestResult launch(JkTestProcessor.JkEngineBehavior engineBehavior, JkTestSelection testSelection);

}
