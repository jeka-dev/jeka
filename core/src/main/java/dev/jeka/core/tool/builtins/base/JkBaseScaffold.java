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

package dev.jeka.core.tool.builtins.base;

import dev.jeka.core.api.function.JkConsumers;
import dev.jeka.core.api.scaffold.JkScaffold;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.utils.JkUtilsIO;
import dev.jeka.core.api.utils.JkUtilsIterable;
import dev.jeka.core.tool.JkConstants;
import dev.jeka.core.tool.JkDep;

import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedList;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Collectors;

public final class JkBaseScaffold extends JkScaffold {

    public static final String BUILD_CLASS_PATH = JkConstants.JEKA_SRC_DIR + "/_dev/Custom.java";

    public static final String TEST_CLASS_PATH = JkConstants.JEKA_SRC_DIR + "/_dev/test/MyTest.java";

    public static final String APP_CLASS_PATH = JkConstants.JEKA_SRC_DIR + "/app/App.java";

    public static final String SCRIPT_CLASS_PATH = JkConstants.JEKA_SRC_DIR + "/Script.java";

    public enum Kind {
        JEKA_SCRIPT, APP, PLUGIN
    }

    public static final List<String> devDeps = new LinkedList<>();

    public static final List<String> deps = new LinkedList<>();

    private boolean includeJunit = true;

    public final BaseKBean.BaseScaffoldOptions baseScaffoldOption;

    private final JkConsumers<JkBaseScaffold> customizers = JkConsumers.of();

    private JkBaseScaffold(Path baseDir, BaseKBean.BaseScaffoldOptions scaffoldOptions) {
        super(baseDir);
        this.baseScaffoldOption = scaffoldOptions;
        scaffoldOptions.applyTo(this);
    }

    /**
     * Adds a customizer to this instance, that will be executed at {@link #run()} execution.
     */
    public JkBaseScaffold addCustomizer(Consumer<JkBaseScaffold> customizer) {
        this.customizers.append(customizer);
        return this;
    }

    /**
     * Creates an instance initialized with the base directory and scaffold options..
     */
    public static JkBaseScaffold of(Path baseDir, BaseKBean.BaseScaffoldOptions scaffoldOptions) {
        return new JkBaseScaffold(baseDir, scaffoldOptions);
    }

    /**
     * Creates an instance of JkBaseScaffold initialized with the given BaseKBean.
     */
    public static JkBaseScaffold of(BaseKBean baseKBean) {
        return of(baseKBean.getBaseDir(), baseKBean.scaffold);
    }

    /**
     * Sets the flag to include Junit dependencies in the scaffold.
     * Initial value is <code>true</code>.
     */
    public JkBaseScaffold setIncludeJunit(boolean includeJunit) {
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
        JkLog.endTask("Base generated.");
    }

    /**
     * Converts a list of dependencies into a string representation of {@link JkDep} annotations.
     *
     * @param deps The list of dependencies to convert.
     * @return The string representation of JkInject annotations.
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
        String baseCode = readResource(JkBaseScaffold.class, snippetName);
        List<String> allDeps = JkUtilsIterable.concatLists(deps);
        String injectCode = toJkInject(allDeps);
        return baseCode.replace("${inject}", injectCode);
    }

    private void configureScaffold() {
        if (baseScaffoldOption.kind != Kind.JEKA_SCRIPT) {
            this.addJekaPropValue(JkConstants.KBEAN_DEFAULT_PROP + "=base");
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
            addFileEntry(JkConstants.JEKA_SRC_DIR + "/org/example/MyPlugin.java", code("PluginKBean.snippet"));
            List<String> testDeps = new LinkedList<>(junitDeps());
            testDeps.add("org.junit:junit-bom:" + JUNIT_VERSION + "@pom");
            addFileEntry(BUILD_CLASS_PATH, code("BuildPlugin.snippet", testDeps));
            addFileEntry(JkConstants.JEKA_SRC_DIR + "/_dev/samples/Sample1.java", code("SamplePlugin.snippet"));

        } else {
            throw new IllegalStateException("Not implemented");
        }

    }

    private void generateReadme() {
        if (this.baseScaffoldOption.kind == Kind.APP) {
            String content = interpolateReadme(JkUtilsIO.read(JkBaseScaffold.class.getResource("README.md")));
            writeIfAbsent(baseDir.resolve("README.md"), content);
        }  else if (this.baseScaffoldOption.kind == Kind.PLUGIN) {
            String content = JkUtilsIO.read(JkBaseScaffold.class.getResource("README_PLUGIN.md"));
            writeIfAbsent(baseDir.resolve("README.md"), content);
        }
    }

}
