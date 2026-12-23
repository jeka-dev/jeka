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

package dev.jeka.core.tool.builtins.jekasrc;

import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.api.depmanagement.JkRepoProperties;
import dev.jeka.core.api.depmanagement.JkRepoSet;
import dev.jeka.core.api.function.JkConsumers;
import dev.jeka.core.internal.java.JarPacker;
import dev.jeka.core.api.scaffold.JkScaffold;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.internal.utils.IterableUtils;
import dev.jeka.core.tool.JkConstants;
import dev.jeka.core.tool.JkDep;

import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Scaffolds a JeKa base: a script, an application or a plugin, whose code lives in <code>jeka-src</code>.
 * The kind of base to generate comes from {@link JekasrcKBean.JekasrcScaffoldOptions#kind}.
 */
public final class JkJekasrcScaffold extends JkScaffold {

    /** Path, relative to the base dir, of the build class generated for apps and plugins. */
    public static final String BUILD_CLASS_PATH = JkLocator.JEKA_SRC_DIR + "/_dev/Custom.java";

    /** Path, relative to the base dir, of the test class generated for apps. */
    public static final String TEST_CLASS_PATH = JkLocator.JEKA_SRC_DIR + "/_dev/test/MyTest.java";

    /** Path, relative to the base dir, of the application class generated for apps. */
    public static final String APP_CLASS_PATH = JkLocator.JEKA_SRC_DIR + "/app/App.java";

    /** Path, relative to the base dir, of the script class generated for scripts. */
    public static final String SCRIPT_CLASS_PATH = JkLocator.JEKA_SRC_DIR + "/Script.java";

    /**
     * Kinds of base that can be scaffolded.
     */
    public enum Kind {
        JEKA_SCRIPT, APP, PLUGIN
    }

    /**
     * Dependencies declared, as <code>@JkDep</code> annotations, in the generated build class (apps)
     * or script class (scripts).
     */
    public static final List<String> devDeps = new LinkedList<>();

    /**
     * Dependencies declared, as <code>@JkDep</code> annotations, in the generated application class (apps)
     * or script class (scripts).
     */
    public static final List<String> deps = new LinkedList<>();

    private boolean includeJunit = true;

    /**
     * The options this scaffold has been created with.
     */
    public final JekasrcKBean.JekasrcScaffoldOptions baseScaffoldOption;

    private final JkConsumers<JkJekasrcScaffold> customizers = JkConsumers.of();

    private JkJekasrcScaffold(Path baseDir, JekasrcKBean.JekasrcScaffoldOptions scaffoldOptions) {
        super(baseDir);
        this.baseScaffoldOption = scaffoldOptions;
        scaffoldOptions.applyTo(this);
    }

    private JkJekasrcScaffold(Path baseDir, JekasrcKBean.JekasrcScaffoldOptions scaffoldOptions,
                           Supplier<JkRepoSet> downloadRepos) {
        super(baseDir, downloadRepos);
        this.baseScaffoldOption = scaffoldOptions;
        scaffoldOptions.applyTo(this);
    }

    /**
     * Adds a customizer to this instance. Customizers run at the start of {@link #run()}, before files are written.
     */
    public JkJekasrcScaffold addCustomizer(Consumer<JkJekasrcScaffold> customizer) {
        this.customizers.append(customizer);
        return this;
    }

    /**
     * Creates an instance initialized with the base directory and scaffold options.
     */
    public static JkJekasrcScaffold of(Path baseDir, JekasrcKBean.JekasrcScaffoldOptions scaffoldOptions) {
        return new JkJekasrcScaffold(baseDir, scaffoldOptions);
    }

    /**
     * Creates an instance initialized with the base directory and scaffold options of the given {@link JekasrcKBean}.
     */
    public static JkJekasrcScaffold of(JekasrcKBean jekasrcKBean) {
        // The repositories of the base come from its properties, jeka.local.properties included
        return new JkJekasrcScaffold(jekasrcKBean.getBaseDir(), jekasrcKBean.scaffold,
                () -> JkRepoProperties.of(jekasrcKBean.getRunbase().getProperties()).getDownloadRepos());
    }

    /**
     * Sets whether JUnit dependencies are included in the generated build class (apps and plugins).
     * Initial value is <code>true</code>.
     */
    public JkJekasrcScaffold setIncludeJunit(boolean includeJunit) {
        this.includeJunit = includeJunit;
        return this;
    }

    @Override
    public void run() {
        JkLog.startTask("scaffold-base");
        configureScaffold();
        customizers.accept(this);
        super.run();
        generateReadme();
        logCreatedFiles();
        JkLog.endTask("Base generated.");
    }

    /**
     * Converts a list of dependencies into {@link JkDep} annotations, one per line.
     *
     * @param deps The dependencies to convert, e.g. <code>com.google.guava:guava:33.0.0-jre</code>.
     * @return The annotations as source code.
     */
    public static String toJkInject(List<String> deps) {
        List<String> injects = deps.stream()
                .map(dep -> "@" + JkDep.class.getSimpleName() + "(\"" + dep + "\")")
                .collect(Collectors.toList());
        return String.join("\n", injects);
    }

    private List<String> junitDeps() {
        if (!includeJunit) {
            return Collections.emptyList();
        }
        return getJUnitDeps();
    }

    @SafeVarargs
    private final String code(String snippetName, List<String>... deps) {
        String baseCode = readResource(JkJekasrcScaffold.class, snippetName);
        List<String> allDeps = IterableUtils.concatLists(deps);
        String injectCode = toJkInject(allDeps);
        return baseCode.replace("${inject}", injectCode);
    }

    private void configureScaffold() {
        if (baseScaffoldOption.kind != Kind.JEKA_SCRIPT) {
            this.addJekaPropValue(JkConstants.KBEAN_DEFAULT_PROP + "=jekasrc");
        }

        if (baseScaffoldOption.kind == Kind.APP) {
            List<String> testDeps = new LinkedList<>(junitDeps());
            testDeps.add("org.junit:junit-bom:" + JUNIT_VERSION + "@pom");
            addFileEntry(BUILD_CLASS_PATH, code("Build.snippet", testDeps, devDeps));
            addFileEntry(TEST_CLASS_PATH, code("MyTest.snippet"));
            addFileEntry(APP_CLASS_PATH, code("App.snippet", deps));

        } else if (baseScaffoldOption.kind == Kind.JEKA_SCRIPT) {
            addFileEntry(SCRIPT_CLASS_PATH, code("Script.snippet", deps, devDeps));

        } else if (baseScaffoldOption.kind == Kind.PLUGIN) {
            addJekaPropValue("@custom=on");  // Custom sets the module id, version and compatibility range
            addFileEntry(JkLocator.JEKA_SRC_DIR + "/org/example/MyPlugin.java", code("PluginKBean.snippet"));

            // JeKa doesn't scan the jars of its classpath: they declare their KBeans
            addFileEntry(JkLocator.JEKA_SRC_DIR + "/" + JarPacker.KBEAN_DECLARATION_ENTRY,
                    "# KBeans provided by this plugin: one fully qualified class name per line\n" +
                    "org.example.MyPlugin\n");
            List<String> testDeps = new LinkedList<>(junitDeps());
            testDeps.add("org.junit:junit-bom:" + JUNIT_VERSION + "@pom");
            addFileEntry(BUILD_CLASS_PATH, code("BuildPlugin.snippet", testDeps));
            addFileEntry(JkLocator.JEKA_SRC_DIR + "/_dev/samples/Sample1.java", code("SamplePlugin.snippet"));

        } else {
            throw new IllegalStateException("Not implemented");
        }

    }

    private void generateReadme() {
        if (this.baseScaffoldOption.kind == Kind.APP) {
            writeAgentsAndReadme(readResource(JkJekasrcScaffold.class, "AGENTS.md"));
        }  else if (this.baseScaffoldOption.kind == Kind.PLUGIN) {
            writeAgentsAndReadme(readResource(JkJekasrcScaffold.class, "AGENTS_PLUGIN.md"));
        }
    }

}
