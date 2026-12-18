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

package dev.jeka.core.tool.builtins.tooling.ide;

import dev.jeka.core.api.tooling.intellij.JkIntellijImlGenerator;
import dev.jeka.core.internal.tooling.intellij.IntellijCompilerXml;
import dev.jeka.core.internal.tooling.intellij.IntellijImlReader;
import dev.jeka.core.internal.tooling.intellij.IntellijMiscXml;
import dev.jeka.core.internal.tooling.intellij.IntellijModulesXml;
import dev.jeka.core.api.file.JkPathFile;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.function.JkConsumers;
import dev.jeka.core.api.java.JkJavaVersion;
import dev.jeka.core.api.project.JkIdeSupport;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.tooling.intellij.*;
import dev.jeka.core.api.java.JkJdkCache;
import dev.jeka.core.internal.utils.PathUtils;
import dev.jeka.core.internal.utils.StringUtils;
import dev.jeka.core.tool.*;
import dev.jeka.core.tool.builtins.project.ProjectKBean;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

@JkDoc("Manages Intellij metadata files.")
@JkDocUrl("https://jeka-dev.github.io/jeka/reference/kbeans-intellij/")
public final class IntellijKBean extends KBean {

    private static final String JEKA_JDK_PROP_PREFIX = "jeka.jdk.";
    private static final String IDEA_DIR = ".idea";
    private static final String IML_GENERATED_AT = "Iml file generated at ";

    /**
     * Determines which IntelliJ <code>.iml</code> file is synced when <code>jeka-src</code> has its own module,
     * so that two <code>.iml</code> files are present:
     *
     * <ul>
     *   <li>One for <code>jeka-src</code></li>
     *   <li>One for the project</li>
     * </ul>
     *
     * When no focus is set, both files are synced.
     */
    public enum SyncFocus {
        JEKA_SRC, PROJECT
    }

    /**
     * Name of the property that, when <code>true</code>, skips the creation of <code>modules.xml</code>.
     * Used for testing.
     */
    public static final String IML_SKIP_MODULE_XML_PROP = "jeka.intellij.iml.skip.moduleXml";

    @JkDoc("If true, paths in the JeKa cache are written relative to the $JEKA_CACHE_DIR$ IntelliJ path variable, instead of absolute paths.")
    private boolean useVarPath = true;

    @JkDoc("If true, the iml generation fails when a dependency can not be resolved. If false, it will be ignored " +
            "(only a warning will be notified).")
    private boolean failOnDepsResolutionError = !getRunbase().isForceMode();

    @JkDoc(hide = true, value = "The path where iml file must be generated. If null, Jeka will decide for a proper place. Mostly used by external tools.")
    public Path imlFile;

    @JkDoc("Experimental: If true, 'jeka-src' will have its own IntelliJ module.")
    private boolean splitModule;

    @JkDoc("Experimental: If 'jeka-src' is in its own module, the 'sync' action can target it specifically.")
    private SyncFocus focus = null;

    @JkDoc(hide = true, value = "If mentioned, misc.xml will be updated with the specified jdk name.")
    private String jdkName;

    @JkDoc("If true, sources will be downloaded while resolving dependencies.")
    private boolean downloadSources = false;

    @JkDoc
    private final CompilerOptions compilerOptions = new CompilerOptions();

    @JkDoc(hide = true, value="Specifies the IntelliJ project dir (may be different from the module root dir).")
    private Path projectRootDir;

    // Note: this field is declared for doc purpose only, and is not directly used in the code.
    @JkDoc("If false, Jeka IDE won't try update SDK root defined in misc.xml.")
    private boolean manageRootSdk = true;

    private final JkConsumers<JkIntellijIml> imlCustomizers = JkConsumers.of();

    private boolean excludeJekaLib;

    @JkDoc("Generates IntelliJ [my-module].iml file.")
    public void sync() {
        JkLog.startTask("generate-iml");
        FocusResult result = getFocusResult();
        Path regularImlPath = getImlFile();
        Path separatedJekasrcImlPath = getJekaSrcImlFile();
        IntellijModulesXml modulesXml = getModulesXml();
        if (!shouldSkipModulesXml()) {   // only for not creating modules.xml during tests
            modulesXml.createIfAbsentOrInvalid();
        }
        SdkResolver sdkResolver = sdkResolver();
        if (result.shouldGenerateMergedIml()) {
            JkLog.debug("Intellij sync mode 1");
            generateSingleIml(regularImlPath, sdkResolver);
            if (!shouldSkipModulesXml()) {
                modulesXml.addImlIfNeeded(regularImlPath);
            }
            modulesXml.removeIfNeeded(separatedJekasrcImlPath);
            PathUtils.deleteQuietly(separatedJekasrcImlPath, true);

            syncCompilerXml();
        } else {
            if (result.specificJekaSrcIml) {
                if (result.specificProjectIml) {
                    JkLog.debug("Intellij sync mode 2");
                    generateJekaSrcOnlyIml(separatedJekasrcImlPath, sdkResolver, false);
                    generateProjectOnlyIml(regularImlPath, sdkResolver);
                    modulesXml.addImlIfNeeded(regularImlPath);
                    modulesXml.addImlIfNeeded(separatedJekasrcImlPath);
                } else  {
                    JkLog.debug("Intellij sync mode 3");
                    generateJekaSrcOnlyIml(separatedJekasrcImlPath, sdkResolver, true);
                    modulesXml.addImlIfNeeded(separatedJekasrcImlPath);

                    // Don't remove the regular .iml because it will turn in a single xxx-jeka project in intellij.
                    // For using with Maven, the user may remove it manually, from the 'project settings' menu
                    modulesXml.removeIfNeeded(regularImlPath);
                    PathUtils.deleteQuietly(regularImlPath, true);
                }
            } else  {
                JkLog.debug("Intellij sync mode 4");
                generateProjectOnlyIml(regularImlPath, sdkResolver);
                modulesXml.addImlIfNeeded(regularImlPath);
                modulesXml.removeIfNeeded(separatedJekasrcImlPath);
                PathUtils.deleteQuietly(separatedJekasrcImlPath, true);
            }
        }
        JkLog.endTask();
    }

    private void syncCompilerXml() {
        var compiler = IntellijCompilerXml.ofProjectDir(this.getBaseDir())
                .handleOptions(compilerOptions.syncJavacOptions)
                .handleProcessors(compilerOptions.syncProcessorPaths)
                .setUseVarPath(useVarPath);
        JkIdeSupport ideSupport = IdeSupport.getProjectIde(getRunbase());
        if (ideSupport != null) {
            compiler.setProcessorPath(ideSupport.getProcessorPath())
                    .putJavacOptions(this.getBaseDir().getFileName().toString(), ideSupport.getCompilerOptions());
        }
        if (compiler.needsUpdate() && compilerOptions.sync) {
            JkLog.info("update %s", compiler.getFilePath().getFileName());
            compiler.updateFile();
        }
    }

    /**
     * Regenerates the <code>.idea/modules.xml</code> file of the IntelliJ project.
     */
    @JkDoc("Generates .idea/modules.xml file by grabbing all .iml files present " +
            "in root or sub-directory of the project.")
    public void modulesXml() {
        IntelliJProject intelliJProject = IntelliJProject.of(projectRootDir(getBaseDir()));
        intelliJProject.regenerateModulesXml();
    }

    @JkDoc("Generates iml files on this folder and its descendant recursively.")
    public void syncAll() {
        JkPathTree.of(getBaseDir()).andMatching("**.iml").stream()
                .map(path -> {
                    if (path.getParent().getFileName().toString().equals(IDEA_DIR)) {
                        return path.getParent().getParent();
                    } else {
                        return path.getParent();
                    }
                })
                .distinct()
                .filter(moduleDir -> IdeSyncedFolders.markSynced("intellij", moduleDir))
                .forEach(this::generateImlExec);
    }

    @JkDoc("Re-init the project by deleting workspace.xml and regenerating .idea/modules.xml")
    public void initProject() {
        sync();
        IntelliJProject.of(projectRootDir(getBaseDir())).deleteWorkspaceXml();
        modulesXml();
    }

    /**
     * Adds a customizer applied to the iml files generated by {@link #sync()}.
     */
    public IntellijKBean customizeIml(Consumer<JkIntellijIml> imlCustomizer) {
        imlCustomizers.append(imlCustomizer);
        return this;
    }

    /**
     * In a multi-module project, a module that this one depends on might already include the JeKa dependency.
     * This method is meant to prevent adding the JeKa dependency directly to this module.
     */
    public IntellijKBean excludeJekaLib() {
        this.excludeJekaLib = true;
        return this;
    }

    /**
     * Replaces the specified library with the specified module, in the generated iml files.
     * The library is specified by the last elements of its path, as for {@link Path#endsWith(String)}.
     * For example, 'core-foo.jar' or 'mylibs/core-foo.jar' replaces 'mylibs/core-foo.jar' by the specified
     * module. All matching libraries are replaced.
     *
     * @see JkIntellijIml.Component#replaceLibByModule(String, String)
     */
    public IntellijKBean replaceLibByModule(String libName, String moduleName) {
        return customizeIml(iml -> iml.component.replaceLibByModule(libName, moduleName));
    }

    /**
     * Adds a module dependency, with the specified scope, to the generated iml files.
     *
     * @param moduleName The name of the module to be added as a dependency.
     * @param scope      The scope of the module dependency, defined by {@link JkIntellijIml.Scope}.
     * @return The current instance of {@link IntellijKBean} for method chaining.
     */
    public IntellijKBean addModule(String moduleName, JkIntellijIml.Scope scope) {
        return customizeIml(iml -> iml.component.addModuleOrderEntry(moduleName, scope));
    }

    /**
     * Sets the <i>scope</i> and <i>exported</i> attributes of the specified module dependency, in the generated
     * iml files.
     *
     * @see JkIntellijIml.Component#setModuleAttributes(String, JkIntellijIml.Scope, Boolean)
     */
    public IntellijKBean setModuleAttributes(String moduleName, JkIntellijIml.Scope scope, Boolean exported) {
        return customizeIml(iml -> iml.component.setModuleAttributes(moduleName, scope, exported));
    }

    private JkIntellijImlGenerator imlGenerator() {
        JkIntellijImlGenerator imlGenerator = JkIntellijImlGenerator.of();
        imlGenerator
                .setBaseDir(this.getBaseDir())
                .setJekaSrcClasspath(this.getRunbase().getClasspath())
                .setIdeSupport(() -> IdeSupport.getProjectIde(getRunbase()))
                .setFailOnDepsResolutionError(this.failOnDepsResolutionError)
                .setDownloadSources(this.downloadSources)
                .setRunbaseDependencies(this.getRunbase().getFullDependencies())
                .setUseVarPath(useVarPath)
                .setExcludeJekaLib(excludeJekaLib);
        return imlGenerator;

    }

    private void generateImlExec(Path moduleDir) {
        JkLog.startTask("Generate iml file on '%s'", moduleDir);
        JekaExec.exec(moduleDir, "intellij:", "sync");
        JkLog.endTask();
    }

    private Path getImlFile() {
        return Optional.ofNullable(imlFile).orElse(findRegularImlFilePath());
    }

    private boolean hasProjectWithDistinctJavaVersion() {
        Optional<ProjectKBean> optionalProjectKBean = find(ProjectKBean.class);
        if (!optionalProjectKBean.isPresent()) {
            return false;
        }
        ProjectKBean projectKBean = optionalProjectKBean.get();
        JkJavaVersion projectJavaVersion = projectKBean.project.getJvmTargetVersion();
        if (projectJavaVersion == null) {
            return false;
        }
        return !JkJavaVersion.ofCurrent().equals(projectJavaVersion);
    }

    private boolean isIdeSupportPresent() {
        return IdeSupport.getProjectIde(getRunbase()) != null;
    }

    private Path getJekaSrcImlFile() {
        String baseName = getBaseDir().toAbsolutePath().getFileName().toString();
        String name =  baseName + "-jeka.iml";
        return getBaseDir().resolve(IDEA_DIR).resolve(name);
    }

    // IML containing both jeka-src and project (or IdeSupport)
    private void generateSingleIml(Path imlPath, SdkResolver resolver) {
        JkIntellijIml iml = imlGenerator().computeIml(true, true);
        iml.component.setSdk(resolver.computeImlJdk(imlPath, false));  // reads the SDK of the existing iml
        imlCustomizers.accept(iml);
        JkPathFile.of(imlPath)
                .deleteIfExists()
                .createIfNotExists()
                .write(iml.toXml().getBytes(StandardCharsets.UTF_8));
        JkLog.info(IML_GENERATED_AT + PathUtils.relativizeFromWorkingDir(imlPath.toAbsolutePath()).normalize());
    }

    private void generateJekaSrcOnlyIml(Path imlFile, SdkResolver resolver, boolean applyCustomizers) {
        JkIntellijImlGenerator imlGenerator = imlGenerator()
                .setIdeSupport((JkIdeSupport) null);
        JkIntellijIml iml = imlGenerator.computeIml(true, false);
        iml.setIsModuleBaseJekaSrc(true);
        iml.component.setSdk(resolver.computeImlJdk(imlFile, false));

        // If we use $MODULE_DIR$ instead, jeka methods cannot be run in the ide
        iml.component.getContent().url = "file://$PROJECT_DIR$/jeka-src";
        iml.setIsModuleBaseJekaSrc(false);
        if (applyCustomizers) {
            imlCustomizers.accept(iml);
        }
        JkPathFile.of(imlFile)
                .deleteIfExists()
                .createIfNotExists()
                .write(iml.toXml().getBytes(StandardCharsets.UTF_8));
        JkLog.info(IML_GENERATED_AT + PathUtils.relativizeFromWorkingDir(imlFile).normalize());
    }

    private void generateProjectOnlyIml(Path imlFile, SdkResolver sdkResolver) {
        JkIntellijImlGenerator imlGenerator = JkIntellijImlGenerator.of();
        imlGenerator
                .setBaseDir(this.getBaseDir())
                .setIdeSupport(() -> IdeSupport.getProjectIde(getRunbase()))
                .setFailOnDepsResolutionError(this.failOnDepsResolutionError)
                .setDownloadSources(this.downloadSources)
                .setUseVarPath(useVarPath);


        JkIntellijIml iml = imlGenerator.computeIml(false, true);
        iml.component.setSdk(sdkResolver.computeImlJdk(imlFile, true));
        iml.setIsModuleBaseJekaSrc(false);
        imlCustomizers.accept(iml);

        JkPathFile.of(imlFile)
                .deleteIfExists()
                .createIfNotExists()
                .write(iml.toXml().getBytes(StandardCharsets.UTF_8));
        JkLog.info(IML_GENERATED_AT + PathUtils.relativizeFromWorkingDir(imlFile).normalize());
    }

    private FocusResult getFocusResult() {
        if (splitModule) {
            if (isIdeSupportPresent()) {
                return FocusResult.get(focus);
            }
            return new FocusResult(true, false);
        }
        if (hasProjectWithDistinctJavaVersion()) {
            JkLog.debug("Distinct java version = true");
            return FocusResult.get(focus);
        }
        return new FocusResult(false, false);
    }

    private static class FocusResult {

        final boolean specificJekaSrcIml;

        final boolean specificProjectIml;

        private FocusResult(boolean specificJekaSrcIml, boolean specificProjectIml) {
            this.specificJekaSrcIml = specificJekaSrcIml;
            this.specificProjectIml = specificProjectIml;
        }

        static FocusResult get(SyncFocus focus) {
            if (focus == null) {
                return new FocusResult(true , true);
            } else if (focus == SyncFocus.JEKA_SRC) {
                return new FocusResult(true , false);
            }
            return new FocusResult(false, true);
        }

        boolean shouldGenerateMergedIml() {
            return !specificJekaSrcIml && !specificProjectIml;
        }

    }

    /**
     * Returns the root dir of the IntelliJ project: the explicitly set one, or else the closest directory,
     * from the base dir upward, containing <code>.idea/misc.xml</code> or <code>.idea/workspace.xml</code>.
     * Falls back to the working directory.
     */
    public Path getProjectRootDir() {
        return projectRootDir(getBaseDir());
    }

    /**
     * Returns the path of the iml file of this module (not the <code>-jeka.iml</code> one). It is the first
     * existing iml file found in <code>.idea</code>, then in the base dir; otherwise
     * <code>.idea/[base-dir-name].iml</code>.
     */
    public Path findRegularImlFilePath() {
        Path baseDir = getBaseDir();

        // Find existing iml file
        Path file = null;
        Path ideaDir = baseDir.resolve(IDEA_DIR);
        if (Files.exists(ideaDir)) {
            file = findRegularImlFilePath(ideaDir);
        }
        if (file == null) {
            file = findRegularImlFilePath(baseDir);
        }
        if (file == null) {
            String fileName = baseDir.toAbsolutePath().getFileName().toString() + ".iml";
            if (Files.exists(baseDir.resolve(fileName))) {
                return baseDir.resolve(fileName);
            }
            file = baseDir.resolve(".idea/" + fileName);
        }
        return file;
    }

    private static Path findRegularImlFilePath(Path baseDir) {
        for (Path file : PathUtils.listDirectChildren(baseDir)) {
            if (file.toString().endsWith(".iml") && !file.toString().endsWith("-jeka.iml")) {
                return file;
            }
        }
        return null;
    }

    // Returns the jeka version mentioned in misc.xml file (project root SDK)
    private JkJavaVersion miscXmlJavaVersion() {
        IntellijMiscXml miscXml = IntellijMiscXml.find(getBaseDir());
        if (miscXml == null) {
            return null;
        }
        return miscXml.guessProjectJavaVersion();
    }

    private boolean shouldSkipModulesXml() {
        String skipMProp = getRunbase().getProperties().getTrimmedNonBlank(IntellijKBean.IML_SKIP_MODULE_XML_PROP);
        return "true".equals(skipMProp);
    }

    private SdkResolver sdkResolver() {
        return new SdkResolver(miscXmlJavaVersion());
    }

    private IntellijModulesXml getModulesXml() {
        return IntellijModulesXml.of(projectRootDir(getBaseDir()));
    }

    private Path projectRootDir(Path fromDir) {
        if (projectRootDir != null) {
            return projectRootDir;
        }
        if (Files.exists(fromDir.resolve(".idea/misc.xml"))
                || Files.exists(fromDir.resolve(".idea/workspace.xml"))) {
            return fromDir;
        }
        if (fromDir.getParent().getParent() == null) {
            // nothing found, use the current dir
            return Paths.get(".").toAbsolutePath();
        }
        return projectRootDir(fromDir.getParent());
    }

    private class SdkResolver {

        private final JkJavaVersion rootJavaVersion;

        SdkResolver(JkJavaVersion rootJavaVersion) {
            this.rootJavaVersion = rootJavaVersion;
        }

        JkIntellijJdk computeImlJdk(Path imlPath, boolean isForProject) {
            String currentJdkName = IntellijImlReader.getJdkName(imlPath);
            JkIntellijJdk currentImlJkd = currentJdkName == null ? null
                    : IntellijImlReader.INHERITED_JDK.equals(currentJdkName) ? JkIntellijJdk.ofInherited()
                    : JkIntellijJdk.of(currentJdkName);
            JkLog.debug("Current iml jdk=" + currentImlJkd);
            final JkJavaVersion declaredJavaVersion = jekaModuleJavaVersion(isForProject);
            String javaDistrib = getRunbase().getProperties().getTrimmedNonBlank(JkConstants.JEKA_JAVA_DISTRIB_PROP);
            boolean localJdk = getRunbase().getProperties().getTrimmedNonBlank(JEKA_JDK_PROP_PREFIX + declaredJavaVersion)
                    != null;
            if (localJdk) {
                javaDistrib = null;
            } else if (javaDistrib == null) {
                javaDistrib = JkConstants.DEFAULT_JAVA_DISTRIB;
            }
            if (currentImlJkd == null) {
                if (declaredJavaVersion.equals(rootJavaVersion)) {
                    return JkIntellijJdk.ofInherited();
                }
                downloadJkdIfNeeded(javaDistrib, declaredJavaVersion);
                return JkIntellijJdk.ofJekaJdk(javaDistrib, declaredJavaVersion);
            }

            // currentIml is present
            if (currentImlJkd.isJekaManaged() || currentImlJkd.isInherited()) {
                JkLog.debug("Root java version = " + rootJavaVersion);
                if (Objects.equals(rootJavaVersion, declaredJavaVersion)) {
                    return JkIntellijJdk.ofInherited();
                } else {
                    downloadJkdIfNeeded(javaDistrib, declaredJavaVersion);
                    return JkIntellijJdk.ofJekaJdk(javaDistrib, declaredJavaVersion);
                }
            }
            return currentImlJkd;
        }

        private void downloadJkdIfNeeded(String distrib, JkJavaVersion javaVersion) {
            if (distrib == null) {
                return;
            }
            String definedJdk = getRunbase().getProperties().get(JEKA_JDK_PROP_PREFIX + javaVersion);
            if (!StringUtils.isBlank(definedJdk)) {
                return;
            }
            try {
                JkJdkCache.getJdk(distrib, javaVersion.toString());
            } catch (RuntimeException e) {
                // The iml can still be generated: it refers to the SDK by name
                JkLog.warn("Downloading JDK %s %s failed: %s%nDefine the SDK '%s' in IntelliJ, or set '%s' "
                        + "to the path of an installed JDK %s.", distrib, javaVersion, e.getMessage(),
                        JkIntellijJdk.ofJekaJdk(distrib, javaVersion).getJdkName(), JEKA_JDK_PROP_PREFIX + javaVersion,
                        javaVersion);
            }
        }

        private JkJavaVersion jekaModuleJavaVersion(boolean isForJkProject) {

            if (isForJkProject) {
                JkIdeSupport ideSupport = IdeSupport.getProjectIde(getRunbase());
                JkJavaVersion javaVersion = ideSupport.getSourceVersion();
                if (javaVersion != null) {
                    return javaVersion;
                }
            }
            String javaVersion = getRunbase().getProperties().get(JkConstants.JEKA_JAVA_VERSION_PROP);
            if (StringUtils.isBlank(javaVersion)) {
                return JkJavaVersion.ofCurrent();
            }
            return JkJavaVersion.of(javaVersion);
        }

    }

    /**
     * Options for syncing the IntelliJ <code>compiler.xml</code> file.
     */
    public static class CompilerOptions {

        @JkDoc("If true, the compiler.xml file will be generated according settings declared in Jeka.")
        public boolean sync = true;

        @JkDoc("If true, and sync=true, the generated compiler.xml will include annotation processors declared in Jeka")
        public boolean syncProcessorPaths = true;

        @JkDoc("If true, and sync=true, the generated compiler.xml will include javac options declared in Jeka")
        public boolean syncJavacOptions = true;
    }

}