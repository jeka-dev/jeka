/*
 * Copyright 2014-2025  the original author or authors.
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

import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.tooling.git.JkVersionFromGit;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Registry of the engines of the current build: the master engine and the engines of the base directories it
 * depends on.
 */
class Engines {

    private static List<Engine> all;

    // Number of builds (Main.run) in progress in this JVM: more than one when a build runs another one
    private static int runsInProgress;

    // The classloader that the last build has set as context classloader
    private static AppendableClassloader runClassLoader;

    // The context classloader that the last build has replaced with its own
    private static ClassLoader replacedContextClassLoader;

    // The arguments of the last build started when no other was running
    private static List<String> lastArgs;

    private Engines() {
    }

    /*
     * To call before a build creates its engine. It releases the build previously run in this JVM:
     * otherwise, each base directory built keeps its engine, runbase, KBeans and classloader forever.
     *
     * Nothing is closed: the runbase returned by Main.run (JkLauncher) stays usable by the caller holding it,
     * and its classes are unloaded by the GC once the caller drops it.
     *
     * The previous build is kept when the new one has the same base directory and the same arguments (the engine
     * and the runbase are reused, as JkLauncher callers may expect), and when it is still running (a build running
     * another one). Otherwise, the cached runbase would run the commands of the previous build.
     */
    static void startRun(Path masterBaseDir, String... args) {
        List<String> argList = Arrays.asList(args);
        if (runsInProgress == 0 && all != null && (!all.get(0).baseDir.equals(Engine.normalize(masterBaseDir))
                || !argList.equals(lastArgs))) {
            releaseRun();
        }
        if (runsInProgress == 0) {
            lastArgs = argList;

            // The repository may have changed since the previous build, by other means than JkGit.
            // Done for the same base directory too.
            JkVersionFromGit.clearSharedState();
        }
        runsInProgress++;
    }

    static void endRun() {
        runsInProgress--;
    }

    /*
     * Forgets all the engines, runbases and KBean classes registered in static fields, and restores the
     * context classloader of the current thread if the build has set it.
     */
    static void releaseRun() {
        all = null;
        Engine.forgetAll();
        RunbaseGraph.forgetAll();
        InitClassesResolver.forgetAll();
        JkBeanDescription.forgetAll();
        JkRunbase.setMaster(null);
        Thread thread = Thread.currentThread();
        if (runClassLoader != null && thread.getContextClassLoader() == runClassLoader) {
            thread.setContextClassLoader(replacedContextClassLoader);
        }
        runClassLoader = null;
        replacedContextClassLoader = null;
        lastArgs = null;
    }

    /*
     * Releases the last build, as releaseRun() does, and closes its classloader, so that its jar files are closed
     * (otherwise they stay locked on Windows until a GC). Its runbase and KBeans can't be used afterward.
     */
    static void releaseAndCloseRun() {
        if (runsInProgress > 0) {
            throw new IllegalStateException("Can't release a build while a build is running in this JVM.");
        }
        AppendableClassloader classloader = runClassLoader;
        releaseRun();
        if (classloader != null) {
            try {
                classloader.close();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }

    /*
     * Sets the classloader of the build as context classloader.
     */
    static void setContextClassLoader(AppendableClassloader classloader) {
        Thread thread = Thread.currentThread();
        if (runClassLoader == null || thread.getContextClassLoader() != runClassLoader) {
            replacedContextClassLoader = thread.getContextClassLoader();
        }
        runClassLoader = classloader;
        thread.setContextClassLoader(classloader);
    }

    static void registerMaster(Engine master) {
        List<Engine> engines = new ArrayList<>();
        engines.add(master);
        engines.addAll(findSubs(master));
        JkLog.debug("Registering master engines:");
        engines.forEach(engine -> JkLog.debug("  " + engine.baseDir.toString()));
        Engines.all = engines;
    }

    static Engine get(Path baseDir) {
        final Path enginePath = baseDir.toAbsolutePath();
        return Engines.all.stream()
                .filter(engine -> engine.baseDir.equals(enginePath))
                .findFirst()
                .orElseGet(() -> createSubEngine(baseDir));

    }

    private static Engine createSubEngine(Path baseDir) {
        Engine rootEngine = all.get(0);
        return rootEngine.withBaseDir(baseDir);
    }

    private static List<Engine> findSubs(Engine engine) {
        List<Engine> subEngines = engine.getClasspathSetupResult().subEngines;
        List<Engine> result = new ArrayList<>(subEngines);
        for (Engine subEngine : subEngines) {
            result.addAll(findSubs(subEngine));
        }
        return result.stream().distinct().collect(Collectors.toList());
    }

}
