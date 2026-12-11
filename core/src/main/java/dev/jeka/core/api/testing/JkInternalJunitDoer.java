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
        String implClass = "dev.jeka.core.api.testing.embedded.junitplatform.JunitPlatformDoer";

        return JkInternalEmbeddedClassloader.ofMainEmbeddedLibs(extraPaths)
                .createCrossClassloaderProxy(JkInternalJunitDoer.class, implClass, "of");


    }

    /**
     * Launches the tests matching the specified selection and returns the result.
     */
    JkTestResult launch(JkTestProcessor.JkEngineBehavior engineBehavior, JkTestSelection testSelection);

    /**
     * Discovers the tests matching the specified selection, registers the units found (the children of the engines,
     * typically top-level test classes) on the dispatcher, then runs the units it hands out, one at a time, until
     * it has none left. Used when tests run in several JVMs in parallel: each one runs the units it takes from a
     * queue shared by all.
     */
    JkTestResult launchDispatched(JkTestProcessor.JkEngineBehavior engineBehavior, JkTestSelection testSelection,
                                  UnitDispatcher dispatcher);

    /**
     * Hands out the test units to the JVM running them. Not part of the public API.
     */
    interface UnitDispatcher {

        /**
         * Registers the units found by the discovery, by unique id, with their labels (e.g. class names).
         */
        void registerUnits(List<String> ids, List<String> labels);

        /**
         * Returns the unique id of the next unit to run, or <code>null</code> when none is left for this JVM.
         */
        String next();

        /**
         * Called just before the specified unit runs.
         */
        void unitStarted(String id);

        /**
         * Called once the specified unit has run.
         */
        void unitFinished(String id, long durationMillis, JkTestResult result);

    }

}
