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

import dev.jeka.core.api.depmanagement.JkVersionProvider;
import dev.jeka.core.api.file.JkPathMatcher;
import dev.jeka.core.api.system.JkInfo;

/**
 * Constants about JeKa file layout and standard property names.
 */
public final class JkConstants {

    private JkConstants() {
        // Not meant to be instantiated
    }



    // ------------ Standard file names and locations --------------------------

    /**
     * Path of the folder where output files are generated, relative to the base directory.
     */
    public static final String OUTPUT_PATH = "jeka-output";

    /**
     * Path of the folder where JeKa work files are generated, relative to the base directory.
     */
    public static final String JEKA_WORK_PATH = ".jeka-work";

    /**
     * Path of the folder whose jars are automatically prepended to the JeKa classpath, relative to the base directory.
     */
    static final String JEKA_BOOT_DIR = "jeka-boot";

    /**
     * Path of the folder where the jeka-src classes are compiled, relative to the base directory.
     */
    public static final String JEKA_SRC_CLASSES_DIR = JEKA_WORK_PATH + "/jeka-src-classes";

    /**
     * Path of the jeka-src folder, relative to the base directory.
     */
    public static final String JEKA_SRC_DIR = "jeka-src";

    /**
     * Path of the JeKa properties file, relative to the base directory.
     */
    public static final String PROPERTIES_FILE = "jeka.properties";

    /**
     * Name of the file holding the local, uncommitted values of a build. It is read only at the root of the build,
     * next to the topmost <code>jeka.properties</code> file.
     */
    public static final String LOCAL_PROPERTIES_FILE = "jeka.local.properties";

    // ------------ Jeka standard properties --------------------------

    /**
     * Property giving the Java version to run JeKa and compile with.
     */
    public static final String JEKA_JAVA_VERSION_PROP = "jeka.java.version";

    /**
     * Property giving the JDK distribution to download when the Java version is not available locally.
     */
    public static final String JEKA_JAVA_DISTRIB_PROP = "jeka.java.distrib";

    static final String CMD_PREFIX_PROP = "jeka.cmd.";

    static final String CMD_APPEND_SUFFIX_PROP =  "_append";

    /**
     * Property listing the dependencies to add to the jeka-src classpath, such as plugins.
     */
    public static final String CLASSPATH_PROP = "jeka.classpath";

    /**
     * Property to skip tests when set to <code>true</code>.
     */
    public static final String TEST_SKIP_PROP = "jeka.test.skip";

    /**
     * Property listing the child base directories of a multi-module build, separated with commas.
     */
    public static final String JEKA_CHILD_BASES_PROP = "jeka.child-bases";

    /**
     * Property running the child bases of a multi-module build in parallel: <code>true</code> uses one thread per
     * available processor, a number sets the number of threads, <code>false</code> (the default) runs them in
     * sequence. The <code>--parallel</code> option has the same effect as <code>true</code>, or uses the number set
     * by this property.
     */
    public static final String JEKA_PARALLEL_PROP = "jeka.parallel";

    /**
     * Property telling IDE plugins not to synchronize the project. Used by external tools.
     */
    public static final String JEKA_IDE_SKIP_SYNC_PROP = "jeka.ide.skip-sync";

    /**
     * Property naming the default KBean.
     */
    public static final String KBEAN_DEFAULT_PROP = "jeka.kbean.default";

    static final String CMD_APPEND_PROP = CMD_PREFIX_PROP + CMD_APPEND_SUFFIX_PROP;

    static final String CMD_SUBSTITUTE_SYMBOL = "::";

    // --------------------  Misc ----------------------------------------------

    /**
     * The JDK distribution used when none is specified.
     */
    public static final String DEFAULT_JAVA_DISTRIB = "temurin";

    /**
     * Matches the private files of jeka-src, i.e. those under a top-level folder whose name starts with '_'.
     */
    public static final JkPathMatcher PRIVATE_IN_DEF_MATCHER = JkPathMatcher.of("_*", "_*/**");

    /**
     * Provides the running JeKa version to the dependencies of the 'dev.jeka' group that don't specify one.
     */
    public static final JkVersionProvider JEKA_VERSION_PROVIDER = JkVersionProvider.of("dev.jeka:*",
            JkInfo.getJekaVersion());

    static final String KBEAN_CMD_SUFFIX = ":";

    static final String KBEAN_CLASS_NAMES_CACHE_FILE = "jeka-kbean-classes.txt";

    static final String KBEAN_CLASSPATH_CACHE_FILE =  "jeka-kbean-classpath.txt";

    /**
     * System property set by JeKa to the OS of the running machine: <i>linux</i>, <i>windows</i> or <i>mac</i>.
     */
    public static final String JEKA_PLATFORM_OS = "jeka.platform.os";

    /**
     * System property set by JeKa to the processor architecture of the running machine.
     */
    public static final String JEKA_PLATFORM_ARCH = "jeka.platform.arch";
}
