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

package dev.jeka.plugins.kotlin;

import dev.jeka.core.api.depmanagement.JkCoordinate;
import dev.jeka.core.api.depmanagement.JkDepSuggest;
import dev.jeka.core.api.kotlin.JkKotlinCompiler;
import dev.jeka.core.internal.utils.StringUtils;
import dev.jeka.core.tool.*;
import dev.jeka.core.tool.builtins.project.ProjectKBean;
import dev.jeka.core.tool.builtins.tooling.ide.IntellijKBean;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedList;
import java.util.List;
import java.util.Optional;

@JkDoc("Add Kotlin compilation capability to `project` KBean.")
@JkDocUrl("https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.kotlin")
public class KotlinKBean extends KBean {

    /**
     * Preconfigured settings of the Kotlin compiler.
     */
    public enum Preset {

        /** Adds the <i>all-open</i> compiler plugin with the <i>spring</i> preset. */
        SPRING
    }

    private static final String DEFAULT_VERSION = "2.5.0";

    @JkDoc("Overrides the Kotlin version for compiling and running defined in 'jeka.kotlin.version' property.")
    public String kotlinVersion;

    @JkDoc("Location of Kotlin sources")
    public String sourceDir = "src/main/kotlin";

    @JkDoc("Location of Kotlin sources for tests")
    public String testSourceDir = "src/test/kotlin";

    @JkDoc("If true, includes standard lib for compiling")
    public boolean includeStdlib = true;

    @JkDoc("The Kotlin api version. If null, this will be deduced from Kotlin version.")
    @JkSuggest({"1.8", "1.9", "2.0", "2.1"})
    public String kotlinApiVersion;

    @JkDoc("If true, the project KBean will be automatically configured to use Kotlin.")
    public boolean configureProject = true;

    @JkDoc("Suggest preconfigured settings.")
    public JkMultiValue<Preset> presets = JkMultiValue.of(Preset.class);

    @JkDoc("Kotlin compiler plugin setups")
    @JkSuggest({"0", "1", "2"})
    public final JkMultiValue<PluginOption> pluginOptions = JkMultiValue.of(PluginOption.class);

    @JkDoc("Compiler plugins. Can be a Maven coordinate or a JAR path. Version is optional if it's a coordinate.")
    @JkDepSuggest(hint = "org.jetbrains.kotlin:")
    @JkSuggest({"0", "1", "2"})
    public final JkMultiValue<String> plugins = JkMultiValue.of(String.class);

    private JkKotlinJvm kotlinJvmProject;

    @JkDoc("Displays info about Kotlin configuration")
    public void info() {
        System.out.println("Kotlin version        : " + getKotlinVersion());
        System.out.println("Kotlin source dir     : " + Optional.ofNullable(getKotlinJvm().kotlinSourceDir())
                .orElse(Paths.get(sourceDir)));
        System.out.println("Kotlin test source dir: " + Optional.ofNullable(getKotlinJvm().getKotlinTestSourceDir())
                .orElse(Paths.get(testSourceDir)));
    }

    @JkDoc("Compiles the Kotlin sources, main and test, with the compiler plugins and presets set in the fields, " +
            "and adds the Kotlin standard library to the dependencies.")
    @JkPostInit(required = true)
    private void postInit(ProjectKBean projectKBean) {
        if (configureProject) {
            getKotlinJvm().configureProject(projectKBean.project, getBaseDir().resolve(sourceDir),
                    getBaseDir().resolve(testSourceDir));
        }
        handlePresets();
        handlePlugins();
        handlePluginOptions();
    }

    @JkDoc("Generates .idea/kotlinc.xml, with the Kotlin version and compiler options, on 'intellij: sync'.")
    @JkPostInit
    private void postInit(IntellijKBean intellijKBean) {
        String kotlinVersion = getKotlinVersion();
        IntelliJKotlincXml intelliJKotlincXml = new IntelliJKotlincXml();
        intelliJKotlincXml.kotlinVersion = kotlinVersion;
        JkKotlinJvm kotlinJvm = getKotlinJvm();
        intelliJKotlincXml.jvmVersion = kotlinJvm.getJvmVersion();
        String apiVersion = Optional.ofNullable(this.kotlinApiVersion)
                .orElseGet(() -> StringUtils.substringBeforeLast(kotlinVersion, "."));
        intelliJKotlincXml.apiVersion = apiVersion;
        List<String> options = new LinkedList<>(kotlinJvm.getKotlinCompiler().getOptions());
        options.addAll(kotlinJvm.getKotlinCompiler().getPlugins());
        String args = String.join(" ", options).trim();
        intelliJKotlincXml.additionalArguments = args;

        Path projectRootDir = intellijKBean.getProjectRootDir();
        Path kotlincPath = projectRootDir.resolve(".idea/kotlinc.xml");

        intellijKBean.customizeIml(iml -> intelliJKotlincXml.save(kotlincPath));
    }

    /**
     * Returns the {@link JkKotlinJvm} configured by this KBean. It is created on the first call, with a Kotlin
     * compiler of the version given by {@link #kotlinVersion}, the <code>jeka.kotlin.version</code> property, or
     * the default version, fetched from the repositories of the runbase.
     */
    public JkKotlinJvm getKotlinJvm() {
        if (kotlinJvmProject != null) {
            return kotlinJvmProject;
        }
        JkKotlinCompiler kotlinCompiler = JkKotlinCompiler.ofJvm(getRunbase().getDependencyResolver().getRepos(),
                getKotlinVersion());
        kotlinJvmProject = JkKotlinJvm.of(kotlinCompiler).setAddStdlib(this.includeStdlib);
        return kotlinJvmProject;
    }

    private String getKotlinVersion() {
        String result = kotlinVersion;
        if (result == null) {
            result = Optional.ofNullable(getRunbase().getProperties()
                    .getTrimmedNonBlank(JkKotlinCompiler.KOTLIN_VERSION_OPTION)).orElse(DEFAULT_VERSION);
        }
        return result;
    }

    private void handlePresets() {
        if (presets.getValues().contains(Preset.SPRING)) {
            getKotlinJvm().getKotlinCompiler()
                    .addPlugin(JkKotlinCompiler.ALLOPEN_PLUGIN_COORDINATES)
                    .addPluginOption(JkKotlinCompiler.ALLOPEN_PLUGIN_ID, "preset", "spring");
        }
    }

    private void handlePlugins() {
        for (String plugin : plugins.getValues()) {
            if (JkCoordinate.isCoordinateDescription(plugin)) {
                getKotlinJvm().getKotlinCompiler().addPlugin(plugin.trim());
            } else {
                Path path = Paths.get(plugin.trim());
                if (path.isAbsolute()) {
                    getKotlinJvm().getKotlinCompiler().addPlugin(path);
                } else  {
                    getKotlinJvm().getKotlinCompiler().addPlugin(getBaseDir().resolve(path));
                }
            }
        }
    }

    private void handlePluginOptions() {
        for (PluginOption pluginOption : pluginOptions.getValues()) {
            getKotlinJvm().getKotlinCompiler().addPluginOption(pluginOption.pluginId,
                    pluginOption.key, pluginOption.value);
        }
    }

    /**
     * An option passed to a Kotlin compiler plugin.
     */
    public static class PluginOption {

        @JkSuggest({
                JkKotlinCompiler.ALLOPEN_PLUGIN_ID,
                JkKotlinCompiler.NOARG_PLUGIN_ID,
                JkKotlinCompiler.SERIALIZATION_PLUGIN_ID})
        @JkDoc("The compiler plugin id we want to setup")
        public String pluginId;

        @JkDoc("Property key to setup")
        public String key;

        @JkDoc("Property value to setup")
        public String value;
    }

}