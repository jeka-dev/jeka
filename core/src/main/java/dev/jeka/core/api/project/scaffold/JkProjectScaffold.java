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

package dev.jeka.core.api.project.scaffold;

import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.internal.java.JarPacker;
import dev.jeka.core.api.function.JkConsumers;
import dev.jeka.core.api.project.JkCompileLayout;
import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.api.scaffold.JkScaffold;
import dev.jeka.core.api.system.JkInfo;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.internal.utils.IOUtils;
import dev.jeka.core.internal.utils.PathUtils;
import dev.jeka.core.internal.utils.StringUtils;

import java.io.InputStream;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Scaffolds a {@link JkProject}: <i>jeka.properties</i>, <i>jeka.project.deps</i>, source folders, sample
 * classes and README, according to the chosen {@link Kind}.
 */
public final class JkProjectScaffold extends JkScaffold {

    /**
     * Path, relative to the project base folder, of the generated KBean class.
     */
    public static final String BUILD_CLASS_PATH = JkLocator.JEKA_SRC_DIR + "/Custom.java";

    /**
     * Property written in <i>jeka.properties</i> when the simple layout style is used.
     */
    public static final String SIMPLE_STYLE_PROP = "@project.layout.style=SIMPLE";

    /**
     * Property written in <i>jeka.properties</i> when sources and resources share the same folders.
     */
    public static final String MIX_SOURCES_RES = "@project.layout.mixSourcesAndResources=true";

    /**
     * The kind of project to scaffold. <code>EMPTY</code> generates no sample code, neither in the sources nor in
     * <i>jeka-src</i>.
     */
    public enum Kind {
        REGULAR, PLUGIN, EMPTY
    }

    private final JkProject project;

    private boolean useSimpleStyle;

    private boolean mixSourcesAndResources;

    /**
     * Dependencies to write in the <code>[compile]</code> section of <i>jeka.project.deps</i>.
     */
    public final List<String> compileDeps = new LinkedList<>();

    /**
     * Dependencies to write in the <code>[compile-only]</code> section of <i>jeka.project.deps</i>.
     */
    public final List<String> compileOnlyDeps = new LinkedList<>();

    /**
     * Dependencies to write in the <code>[runtime]</code> section of <i>jeka.project.deps</i>.
     */
    public final List<String> runtimeDeps = new LinkedList<>();

    /**
     * Dependencies to write in the <code>[test]</code> section of <i>jeka.project.deps</i>.
     * If empty, JUnit 5 dependencies are written.
     */
    public final List<String> testDeps = new LinkedList<>();

    /**
     * Coordinates to write in the <code>[version]</code> section of <i>jeka.project.deps</i>.
     */
    public final List<String> versionDeps = new LinkedList<>();

    private boolean generateLibsFolders;

    private String moduleId;

    private Kind kind = Kind.REGULAR;

    private final JkConsumers<JkProjectScaffold> customizers = JkConsumers.of();

    // Computed before the source folders are created
    private boolean hasExistingCode;

    // The repositories of the project come from the properties of its base, jeka.local.properties included
    private JkProjectScaffold(JkProject project) {
        super(project.getBaseDir(), project.dependencyResolver::getRepos);
        this.project = project;
    }

    /**
     * Creates a scaffold for the specified project, in its base folder.
     */
    public static JkProjectScaffold of(JkProject project) {
        return new JkProjectScaffold(project);
    }

    /**
     * Registers a customizer applied when {@link #run()} is executed. When at least one customizer is
     * registered, the default <i>jeka.properties</i> entries are not added.
     */
    public JkProjectScaffold addCustomizer(Consumer<JkProjectScaffold> customizer) {
        this.customizers.append(customizer);
        return this;
    }

    /**
     * Returns the kind of project to scaffold.
     */
    public Kind getTemplate() {
        return kind;
    }

    /**
     * Sets the kind of project to scaffold. Initial value is {@link Kind#REGULAR}.
     */
    public JkProjectScaffold setKind(Kind kind) {
        this.kind = kind;
        return this;
    }


    /**
     * Sets whether the project uses the simple layout style (<i>src</i>, <i>test</i>...) instead of the
     * Maven one.
     */
    public JkProjectScaffold setUseSimpleStyle(boolean useSimpleStyle) {
        this.useSimpleStyle = useSimpleStyle;
        return this;
    }

    /**
     * Sets whether sources and resources share the same folders.
     */
    public JkProjectScaffold setMixSourcesAndResources(boolean mixSourcesAndResources) {
        this.mixSourcesAndResources = mixSourcesAndResources;
        return this;
    }

    /**
     * Sets whether the <i>libs</i> folders, holding local dependency jars by scope, are generated.
     */
    public JkProjectScaffold setGenerateLibsFolders(boolean generateLibsFolders) {
        this.generateLibsFolders = generateLibsFolders;
        return this;
    }

    /**
     * Sets the module id, written as <code>@project.moduleId</code> in <i>jeka.properties</i>. If blank, it is not
     * written.
     */
    public JkProjectScaffold setModuleId(String moduleId) {
        this.moduleId = moduleId;
        return this;
    }

    /**
     * Returns the path of the first production source folder, relative to the base folder.
     */
    public String getSrcRelPath() {
        return project.compilation.layout.getSources().getRootDirsOrZipFiles().get(0).toString();
    }

    /**
     * Returns the path of the first production resource folder, relative to the base folder.
     */
    public String getResRelPath() {
        return project.compilation.layout.getResources().getRootDirsOrZipFiles().get(0).toString();
    }

    /**
     * Returns the path of the first test source folder, relative to the base folder.
     */
    public String getTestRelPath() {
        return project.test.compilation.layout.getSources().getRootDirsOrZipFiles().get(0).toString();
    }

    /**
     * Returns the path of the first test resource folder, relative to the base folder.
     */
    public String getTestResPath() {
        return project.test.compilation.layout.getResources().getRootDirsOrZipFiles().get(0).toString();
    }

    @Override
    public void run() {
        JkLog.startTask("scaffold-project");
        hasExistingCode = hasExistingCode();
        if (customizers.isEmpty()) {
            configureDefault();
        }
        customizers.accept(this);
        postConfigureScaffold();
        super.run();
        generateProjectStructure();
        generateProjectDeps();
        if (generateLibsFolders) {
            generateLibsFolders();
        }
        generateReadme();
        logCreatedFiles();
        logContentIfCreated(project.getBaseDir().resolve(JkLocator.PROPERTIES_FILE));
        logContentIfCreated(project.getBaseDir().resolve(JkProject.PROJECT_DEPENDENCIES_FILE));
        JkLog.info("Next: change the code, then run 'jeka project: build' to test it and create the jar.");
        JkLog.endTask("Project generated.");
    }

    /**
     * Adds the generation of the sample <i>Custom</i> KBean class at {@link #BUILD_CLASS_PATH}.
     */
    public void addCustomKbeanFileEntry() {
        String code = readResource(JkProjectScaffold.class, "custom-class.snippet");
        addFileEntry(BUILD_CLASS_PATH, code);
    }

    private void configureDefault() {
        addJekaPropValue("jeka.kbean.default=project");  // the default KBean of the build
        if (kind != Kind.EMPTY) {  // no Custom class to activate
            addJekaPropsContent("@custom=on\n");
        }
    }

    /*
     * Configures scaffold to create project structure, including build class, according
     * the specified template.
     */
    private void postConfigureScaffold() {
        if (!StringUtils.isBlank(moduleId)) {
            addRequestedJekaPropValue("@project.moduleId=" + moduleId);
        }
        if (useSimpleStyle) {
            project.flatFacade.setLayoutStyle(JkCompileLayout.Style.SIMPLE);
            addJekaPropValue(SIMPLE_STYLE_PROP);
        }
        if (mixSourcesAndResources) {
            project.flatFacade.setMixResourcesAndSources();
            addJekaPropValue(MIX_SOURCES_RES);
        }
        if (kind == Kind.REGULAR) {
            if (!hasExistingCode) {   // Existing code may be a library: don't assume an application
                addJekaPropsContent("\n@project.pack.jarType=FAT\n" +
                        "@project.pack.detectMainClass=true\n");
            }
            addCustomKbeanFileEntry();

        } else if (kind == Kind.PLUGIN) {
            String code = readResource(JkProjectScaffold.class, "custom-class-plugin.snippet");
            if (!UNSPECIFIED_JEKA_VERSION.equals(getJekaVersion())) {
                code = code.replace("${jekaVersion}", JkInfo.getJekaVersion());
            }
            addFileEntry(BUILD_CLASS_PATH, code);
        }
    }

    /**
     * Generates the JeKa-agnostic project skeleton (source folders and sample classes).
     */
    private void generateProjectStructure() {
        JkCompileLayout prodLayout = project.compilation.layout;
        prodLayout.resolveSources().toList().forEach(JkPathTree::createIfNotExists);
        prodLayout.resolveResources().toList().forEach(JkPathTree::createIfNotExists);
        JkCompileLayout testLayout = project.test.compilation.layout;
        testLayout.resolveSources().toList().forEach(JkPathTree::createIfNotExists);
        testLayout.resolveResources().toList().forEach(JkPathTree::createIfNotExists);

        Path sourceDir =
                project.compilation.layout.resolveSources().toList().get(0).getRoot();
        Path testSourceDir =
                project.test.compilation.layout.resolveSources().toList().get(0).getRoot();

        // This is special scaffolding for plugin projects
        if (kind == Kind.PLUGIN) {
            Path breakingChangeFile = project.getBaseDir().resolve("breaking_versions.txt");
            String text = "## Next line means plugin 2.4.0.RC11 is not compatible with Jeka 0.9.0.RELEASE and above\n" +
                    "## 2.4.0.RC11 : 0.9.0.RELEASE   (remove this comment and leading '##' to be effective)";
            generate(breakingChangeFile, text);

            String pluginCode = IOUtils.read(JkProjectScaffold.class.getResource("plugin-class.snippet"));
            generate(sourceDir.resolve("your/basepackage/XxxxxKBean.java"), pluginCode);

            // JeKa doesn't scan the jars of its classpath: they declare their KBeans
            Path resourceDir = project.compilation.layout.resolveResources().toList().get(0).getRoot();
            generate(resourceDir.resolve(JarPacker.KBEAN_DECLARATION_ENTRY),
                    "# KBeans provided by this plugin: one fully qualified class name per line\n" +
                    "your.basepackage.XxxxxKBean\n");

        } else if (kind == Kind.REGULAR && hasExistingCode) {
            JkLog.info("Existing code found: no sample classes generated.");

        } else if (kind == Kind.REGULAR) {
            String mainClass = IOUtils.read(JkProjectScaffold.class.getResource("main-class.snippet"));
            generate(sourceDir.resolve("app/Main.java"), mainClass);

            String testClass = IOUtils.read(JkProjectScaffold.class.getResource("test-class.snippet"));
            generate(testSourceDir.resolve("app/MainTest.java"), testClass);
        }
    }

    /**
     * Creates a folder structure, local to the project, to store dependency library files.
     */
    private JkProjectScaffold generateLibsFolders() {
        Path libs = project.getBaseDir().resolve(JkProject.PROJECT_LIBS_DIR);
        generate(libs.resolve("readme.txt"),
                IOUtils.read(JkProjectScaffold.class.getResource("libs-readme.txt")));
        PathUtils.createDirectories(libs.resolve("compile"));
        PathUtils.createDirectories(libs.resolve("compile-only"));
        PathUtils.createDirectories(libs.resolve("runtime"));
        PathUtils.createDirectories(libs.resolve("test"));
        PathUtils.createDirectories(libs.resolve("sources"));
        return this;
    }

    private void generateProjectDeps() {
        InputStream inputStream = JkProjectScaffold.class.getResourceAsStream(JkProject.PROJECT_DEPENDENCIES_FILE);
        List<String> lines = inputStream == null ? Collections.emptyList() : IOUtils.readAsLines(inputStream);
        StringBuilder sb = new StringBuilder();
        if (testDeps.isEmpty()) {
            testDeps.addAll(getJUnitDeps());
            versionDeps.add("org.junit:junit-bom:" + JUNIT_VERSION + "@pom");
        }
        Map<String, List<String>> extraDepsBySection = new LinkedHashMap<>();
        extraDepsBySection.put("[compile]", compileDeps);
        extraDepsBySection.put("[compile-only]", compileOnlyDeps);
        extraDepsBySection.put("[runtime]", runtimeDeps);
        extraDepsBySection.put("[test]", testDeps);
        extraDepsBySection.put("[version]", versionDeps);
        for (String line : lines) {
            sb.append(line).append("\n");
            extraDepsBySection.forEach((section, extraDeps) -> {
                if (line.startsWith(section)) {
                    extraDeps.forEach(extraDep -> sb.append(extraDep.trim()).append("\n"));
                }
            });
        }
        String content = sb.toString();
        Path depsFile = project.getBaseDir().resolve(JkProject.PROJECT_DEPENDENCIES_FILE);
        if (!generate(depsFile, content)) {
            List<String> existingLines = PathUtils.readAllLines(depsFile).stream().map(String::trim).toList();
            warnMissingLines(depsFile, content.lines()
                    .filter(line -> !line.isBlank() && !line.startsWith("#") && !line.startsWith("["))
                    .filter(line -> !existingLines.contains(line))
                    .toList());
        }
    }

    // An existing Maven or Gradle project, or existing source files
    private boolean hasExistingCode() {
        return !mavenOrGradleFiles().isEmpty()
                || project.compilation.layout.resolveSources().containFiles()
                || project.test.compilation.layout.resolveSources().containFiles();
    }

    private void generateReadme() {
        writeAgentsAndReadme(readResource(JkProjectScaffold.class, "AGENTS.md"));
    }

}
