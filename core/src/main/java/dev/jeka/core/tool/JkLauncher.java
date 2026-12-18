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

import dev.jeka.core.internal.utils.IterableUtils;

import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Entry points to run JeKa from a regular <code>main</code> method, for example to launch or debug a KBean
 * from the IDE.
 */
public final class JkLauncher {

    private JkLauncher() {
    }

    /**
     * Runs JeKa in the working directory and returns the resulting {@link JkRunbase}, from which KBeans can be
     * loaded programmatically.<p>
     *
     * This method is meant to be used inside a regular <code>main</code> method.
     *
     * @param skipCompile If <code>true</code>, the jeka-src code is not compiled (the <code>-sk</code> option).
     * @param args The JeKa command-line arguments.
     */
    public static JkRunbase runbase(boolean skipCompile, String ...args) {
        return runbase(Paths.get(""), skipCompile, args);
    }

    // Non-private for testing
    static JkRunbase runbase(Path baseDir, boolean skipCompile, String ...args) {
        String[] extraArg = skipCompile ? new String[] {"-sk"} : new String[0];
        String[] effectiveArgs = IterableUtils.concat(args, extraArg);
        return Main.run(baseDir, effectiveArgs);
    }

    /**
     * Runs JeKa in the working directory, without compiling jeka-src, and returns the KBean of the specified class.
     * This KBean is set as the default one. <p>
     *
     * This method is meant to be used inside a regular <code>main</code> method.
     */
    public static <T extends KBean> T kbean(Class<T> clazz, String... args) {
        String[] effectiveArgs = IterableUtils.concat(args, new String[] {"-kb=" + clazz.getName()});
        return runbase(true, effectiveArgs).load(clazz);
    }

    /**
     * Same as {@link #kbean(Class, String...)}, with extra arguments appended to the ones passed to the
     * <code>main</code> method.
     */
    public static <T extends KBean> T kbean(Class<T> clazz, String[] args, String... extraArgs) {
        String[] effectiveArgs = IterableUtils.concat(args, extraArgs);
        return kbean(clazz, effectiveArgs);
    }

    /**
     * Releases the build run last by this class in this JVM: its engine, runbases and KBeans, and the class loaders
     * of their jeka-src classes. A build is released anyway when the next one, on another base directory or with
     * other arguments, starts: call this method when the returned runbase is no longer used, e.g. in a JVM running
     * many builds. The runbase and the KBeans of the released build must not be used afterward. Does nothing if no
     * build is kept.
     *
     * @throws IllegalStateException if called while a build is running.
     */
    public static void release() {
        Engines.releaseAndCloseRun();
    }

}
