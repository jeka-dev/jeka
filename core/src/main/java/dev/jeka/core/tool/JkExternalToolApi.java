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

import dev.jeka.core.api.tooling.intellij.JkIntellijImlGenerator;
import dev.jeka.core.internal.tooling.intellij.IntellijImlReader;
import dev.jeka.core.internal.tooling.intellij.IntellijMiscXml;
import dev.jeka.core.api.depmanagement.JkRepoProperties;
import dev.jeka.core.api.depmanagement.JkDependencySet;
import dev.jeka.core.api.depmanagement.JkRepoSet;
import dev.jeka.core.api.depmanagement.JkVersionProvider;
import dev.jeka.core.api.depmanagement.resolution.JkDependencyResolver;
import dev.jeka.core.api.file.JkPathFile;
import dev.jeka.core.api.file.JkPathSequence;
import dev.jeka.core.api.java.JkJavaVersion;
import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.api.system.JkProperties;
import dev.jeka.core.api.tooling.intellij.*;
import dev.jeka.core.api.java.JkJdkCache;
import dev.jeka.core.internal.utils.PathUtils;
import dev.jeka.core.internal.utils.StringUtils;
import dev.jeka.core.internal.utils.XmlUtils;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Methods exported for external tools, such as IDE plugins. Their signatures must stay stable.
 */
public final class JkExternalToolApi {

    // The following fields and methods are part of the API used by external tools
    // Please don't remove.

    /**
     * Prefix of the properties defining command shorthands, as <code>jeka.cmd.build=...</code>.
     */
    public static final String CMD_PREFIX_PROP = JkConstants.CMD_PREFIX_PROP;

    /**
     * Name, after {@link #CMD_PREFIX_PROP}, of the property whose arguments are appended to every command.
     */
    public static final String CMD_APPEND_SUFFIX_PROP =  JkConstants.CMD_APPEND_SUFFIX_PROP;

    /**
     * Symbol prefixing a command shorthand on the command line, as <code>jeka ::build</code>.
     */
    public static final String CMD_SUBSTITUTE_SYMBOL = JkConstants.CMD_SUBSTITUTE_SYMBOL;

    private JkExternalToolApi(){
    }

    /**
     * Converts the specified text, written with picocli markup (as <code>@|bold text|@</code>), into text
     * with ANSI escape sequences. Markup is removed when ANSI is not supported.
     */
    public static String ansiText(String templatedText) {
        return CommandLine.Help.Ansi.AUTO.string(templatedText);
    }

    /**
     * Returns the KBean name for the specified fully qualified class name (e.g. <code>project</code> for
     * <code>ProjectKBean</code>).
     */
    public static String getBeanName(String fullyQualifiedClassName) {
        return KBean.name(fullyQualifiedClassName);
    }

    /**
     * Returns the KBean class names cached for the specified base directory, or an empty list if there is no cache.
     */
    public static List<String> getCachedBeanClassNames(Path baseDir) {
        return new EngineClasspathCache(baseDir).readKbeanClasses();
    }

    /**
     * Returns the repositories to download dependencies from, as configured by the properties of the specified
     * base directory.
     */
    public static JkRepoSet getDownloadRepos(Path baseDir) {
        JkProperties properties = PropertiesHandler.constructRunbaseProperties(baseDir);
        return JkRepoProperties.of(properties).getDownloadRepos();
    }

    /**
     * Returns <code>true</code> if the specified path is the root directory of a JeKa project, i.e. if it contains
     * a <code>jeka-src</code> folder, a <code>jeka.properties</code> file, a <code>jeka.project.deps</code> file,
     * a <code>libs</code> folder, or a <code>jeka</code> or <code>jeka.ps1</code> script.
     */
    public static boolean isJekaProject(Path candidate) {
        Path jekaSrc = candidate.resolve(JkConstants.JEKA_SRC_DIR);
        if (Files.isDirectory(jekaSrc)) {
            return true;
        }
        if (Files.isRegularFile(candidate.resolve(JkConstants.PROPERTIES_FILE))) {
            return true;
        }
        if (Files.isRegularFile(candidate.resolve(JkProject.PROJECT_DEPENDENCIES_FILE))) {
            return true;
        }
        if (Files.isDirectory(candidate.resolve(JkProject.PROJECT_LIBS_DIR))) {
            return true;
        }
        if (Files.isRegularFile(candidate.resolve("jeka"))) {
            return true;
        }
        return Files.isRegularFile(candidate.resolve("jeka.ps1"));
    }

    /**
     * Returns the path of the IntelliJ iml file for the specified module directory.
     */
    public static Path getImlFile(Path moduleDir) {
        return JkIntellijImlGenerator.getImlFilePath(moduleDir);
    }


    /**
     * Returns the command shorthands defined in the <code>jeka.properties</code> files of the specified base
     * directory and its ancestors, keyed by name (without the {@link #CMD_PREFIX_PROP} prefix).
     * The <code>_append</code> entries are excluded.
     */
    public static Map<String, String> getCmdShorthandsProperties(Path baseDir) {
        Map<String, String> result = PropertiesHandler.readJekaPropertiesRecursively(baseDir)
                .getAllStartingWith(JkConstants.CMD_PREFIX_PROP, false);
        List<String> keys = new LinkedList<>(result.keySet());
        keys.stream().filter(key -> key.startsWith(JkConstants.CMD_APPEND_SUFFIX_PROP))
                        .forEach(result::remove);
        return new TreeMap<>(result);
    }

    /**
     * Returns the properties as seen from the specified base directory: system properties, environment variables,
     * <code>jeka.properties</code> files of the directory and its ancestors, then global properties.
     */
    public static JkProperties getProperties(Path baseDir) {
        return PropertiesHandler.constructRunbaseProperties(baseDir);
    }

    /**
     * Returns the properties that don't depend on a base directory: system properties, environment variables,
     * then global properties.
     */
    public static JkProperties getGlobalProperties() {
        return JkProperties.ofStandardProperties();
    }

    /**
     * Returns the jeka-src classpath cached for the specified project directory, as resolved by the last
     * JeKa run.
     */
    public static List<Path> getDefDependenciesClasspath(Path projectDir) {
        return new EngineClasspathCache(projectDir).readCachedResolvedClasspath(EngineClasspathCache.Scope.ALL)
                .toList();
    }

    /**
     * Returns <code>true</code> if the specified name designates the specified KBean class. The name can be the
     * fully qualified class name, the simple class name, or the KBean name (as <code>project</code>).
     *
     * @param className The fully qualified class name of the KBean.
     * @param candidate The name to check.
     */
    public static boolean kbeanNameMatches(String className, String candidate) {
        return KBean.nameMatches(className, candidate);
    }

    /**
     * Returns the path of the file caching the KBean class names of the specified base directory.
     */
    public static Path getKBeanClassnameCacheFile(Path baseDir) {
        return baseDir.resolve(JkConstants.JEKA_WORK_PATH).resolve(JkConstants.KBEAN_CLASS_NAMES_CACHE_FILE);
    }

    /**
     * Returns the path of the file caching the KBean classpath of the specified base directory.
     */
    public static Path getKBeanClasspathCacheFile(Path baseDir) {
        return baseDir.resolve(JkConstants.JEKA_WORK_PATH).resolve(JkConstants.KBEAN_CLASSPATH_CACHE_FILE);
    }

    /**
     * Returns the options accepted by the <code>jeka</code> command line.
     * Each option is an array holding, in order: its longest name, its description, the name of its type and
     * its parameter label.
     */
    public static List<String[]> availableOptions() {
        List<CommandLine.Model.OptionSpec> options =CommandLine.Model.CommandSpec
                .forAnnotatedObject(new PicocliMainCommand())
                .options();
        return options.stream()
                .map(optionSpec -> {
                    String name = optionSpec.longestName();
                    String desc = String.join(" ", optionSpec.description());
                    String typeName = optionSpec.type().getTypeName();
                    String paramLabel = optionSpec.paramLabel();
                    return new String[] {name, desc, typeName, paramLabel};
                })
                .collect(Collectors.toList());
    }

    /**
     * Returns the default KBean class name and the class names of the KBeans initialized by the last JeKa
     * run in the specified base directory.
     */
    public static InitKBeans getDefaultAndInitKBeans(Path baseDir) {
        KBeanInitStore store = KBeanInitStore.read(baseDir);
        return InitKBeans.of(store);
    }

    /**
     * Returns the JDK that JeKa uses for the specified base directory: its version, distribution and
     * home directory, as configured by the <code>jeka.java.version</code>, <code>jeka.java.distrib</code> and
     * <code>jeka.jdk.[version]</code> properties.
     */
    public static JdkInfo getJdkInfo(Path baseDir) {
        return JdkInfo.of(baseDir);
    }

    /**
     * Sets the project SDK and language level in the IntelliJ <code>misc.xml</code> file of the specified
     * project. Does nothing if the file is not found.
     *
     * @param projectBaseDir The root directory of the project.
     * @param sdkName The name of the SDK to set.
     * @param languageLevel The language level to set.
     */
    public static void setMiscXmlWithSdk(Path projectBaseDir, String sdkName, String languageLevel) {
        IntellijMiscXml miscXml = IntellijMiscXml.find(projectBaseDir);
        if (miscXml != null) {
            miscXml.setJdk(sdkName, languageLevel);
        }
    }

    /**
     * Returns <code>true</code> unless the <code>@intellij.manageRootSdk</code> property is set to
     * <code>false</code> for the specified project.
     */
    public static boolean isJekaManagingIntelliJRootSdk(Path projectBaseDir) {
        return !"false".equals(getProperties(projectBaseDir).getTrimmedNonBlank("@intellij.manageRootSdk"));
    }

    /**
     * Returns the JeKa-managed JDKs referenced in the iml files of the specified directory and of its
     * <code>.idea</code> folder, so that the IDE plugin can add them to its SDK table.
     */
    public static List<SdkInfo> readJdkInfoFromIml(Path baseDir) {
        List<Path> imlFiles = PathUtils.listDirectChildren(baseDir).stream()
                .filter(path -> path.toString().endsWith(".iml"))
                .collect(Collectors.toCollection(LinkedList::new));
        PathUtils.listDirectChildren(baseDir.resolve(".idea")).stream()
                .filter(path -> path.toString().endsWith(".iml"))
                .forEach(imlFiles::add);
        return imlFiles.stream()
                .map(IntellijImlReader::getJdkName)
                .filter(Objects::nonNull)
                .map(name -> IntellijImlReader.INHERITED_JDK.equals(name)
                        ? JkIntellijJdk.ofInherited() : JkIntellijJdk.ofName(name))
                .filter(JkIntellijJdk::isJekaManaged)
                .map(intellijJdk -> new SdkInfo(
                        intellijJdk.getJdkName(),
                        intellijJdk.getJdkVersion().toString(),
                        getJavaHome(baseDir, intellijJdk)
                ))
                .collect(Collectors.toList());
    }

    /**
     * Downloads the specified JDK into the JeKa cache, if it is not already there.
     */
    public static void installJdk(String version, String distrib) {
        JkJdkCache.getJdk(distrib, version);
    }

    private static Path getJavaHome(Path baseDir, JkIntellijJdk intellijJdk) {
        if (intellijJdk.isCustom()) {
            JkProperties properties = getProperties(baseDir);
            String propName = "jeka.jdk." + intellijJdk.getJdkVersion();
            return Paths.get(properties.getTrimmedNonBlank(propName));
        }
        String distAndVersion = StringUtils.substringAfterFirst(intellijJdk.getJdkName(), "jeka-");
        return JkLocator.getCacheDir().resolve("jdks").resolve(distAndVersion);
    }

    /**
     * Returns the child base directories declared with the <code>_jeka.child-bases</code> property of the
     * specified base directory.
     */
    public static List<Path> getChildPaths(Path baseDir) {
        JkProperties props = getProperties(baseDir);
        return RunbaseGraph.getChildBaseProps(baseDir, props);
    }

    /**
     * Resolves the dependencies declared for jeka-src of the specified base directory, as <code>base: depTreeAsXml</code>
     * does, without compiling nor running anything: dependencies are read from <code>@JkDep</code> annotations
     * and <code>jeka.classpath</code> property.
     * <p>
     * The document root is <code>dependencies</code>, containing a <code>rootDependency</code> element for each
     * purpose: <code>exported</code> (dependencies of the application hosted in jeka-src) and <code>full</code>
     * (classpath of jeka-src, including private dependencies declared in packages starting with '_').
     */
    public static Document depsAsXml(Path baseDir) {
        return depsAsXml(baseDir, null);
    }

    /**
     * Same as {@link #depsAsXml(Path)}, but versionless dependencies of 'dev.jeka' group (as plugins)
     * are resolved with the specified JeKa version, instead of the one running this code.
     *
     * @param jekaVersion the JeKa version of the base, as mentioned in 'jeka.version' property.
     *                    If null, the running JeKa version is used.
     */
    public static Document depsAsXml(Path baseDir, String jekaVersion) {
        ParsedSourceInfo parsedSourceInfo = SourceParser.of(baseDir).parse();
        JkProperties properties = PropertiesHandler.constructRunbaseProperties(baseDir);
        JkDependencyResolver resolver = JkDependencyResolver.of(JkRepoProperties.of(properties).getDownloadRepos());
        Document document = XmlUtils.createDocument();
        Element root = document.createElement("dependencies");
        document.appendChild(root);
        JkVersionProvider jekaVersionProvider = StringUtils.isBlank(jekaVersion)
                ? JkVersionProvider.of()
                : JkVersionProvider.of("dev.jeka:*", jekaVersion.trim());
        root.appendChild(dependenciesElement(document, resolver, "exported",
                Engine.exportedDependencies(parsedSourceInfo).andVersionProvider(jekaVersionProvider)));
        root.appendChild(dependenciesElement(document, resolver, "full",
                Engine.fullDependencies(baseDir, properties, parsedSourceInfo).andVersionProvider(jekaVersionProvider)));
        return document;
    }

    private static Element dependenciesElement(Document document, JkDependencyResolver resolver, String purpose,
                                               JkDependencySet dependencies) {
        Element element = resolver.resolve(purpose, dependencies).getDependencyTree().toDomElement(document, true);
        element.setAttribute("purpose", purpose);
        return element;
    }

    /**
     * Returns the KBeans activated in the properties of the specified base directory, i.e. those declared
     * with an <code>@kbeanName=</code> property whose value is not <code>off</code>.
     */
    public static List<String> getKbeansDeclaredInJekaProperties(Path baseDir) {
        JkProperties properties = getProperties(baseDir);
        return properties.getAllStartingWith(JkRunbase.PROP_KBEAN_PREFIX, false).keySet().stream()
                .filter(key -> !key.contains("."))
                .filter(key -> {
                    String propName = JkRunbase.PROP_KBEAN_PREFIX + key;
                    String value = Objects.requireNonNullElse(properties.get(propName), "").trim();
                    return !JkRunbase.PROP_KBEAN_OFF.equals(value);
                })
                .collect(Collectors.toList());
    }

    /**
     * Same as {@link #kbeanNameMatches(String, String)}. Kept for compatibility with external tools.
     */
    public static boolean KbeanNameMatches(String className, String candidate) {
        return KBean.nameMatches(className, candidate);
    }

    /**
     * The KBeans initialized by a JeKa run.
     */
    public static class InitKBeans {

        /**
         * The class name of the default KBean.
         */
        public final String defaultClassName;

        /**
         * The class names of the KBeans initialized by the run.
         */
        public final List<String> involvedClassNames;

        InitKBeans(String defaultClassName, List<String> involvedClassNames) {
            this.defaultClassName = defaultClassName;
            this.involvedClassNames = involvedClassNames;
        }

        static InitKBeans of(KBeanInitStore store) {
            return new InitKBeans(store.defaultKBeanClassName,
                    store.involvedKBeanClassNames);
        }
    }

    /**
     * A JeKa-managed JDK referenced in an iml file.
     */
    public static class SdkInfo {

        /**
         * The name of the SDK, as written in the iml file.
         */
        public final String sdkName;

        /**
         * The Java version of the SDK.
         */
        public final String sdkVersion;

        /**
         * The home directory of the JDK.
         */
        public final Path javaHome;

        SdkInfo(String sdkName, String sdkVersion, Path javaHome) {
            this.sdkName = sdkName;
            this.sdkVersion = sdkVersion;
            this.javaHome = javaHome;
        }
    }

    /**
     * The JDK that JeKa uses for a base directory.
     */
    public static class JdkInfo {

        /**
         * The distribution name used when the JDK path is set explicitly with a <code>jeka.jdk.[version]</code>
         * property.
         */
        public static final String LOCAL = "local";

        /**
         * The Java version of the JDK.
         */
        public final String version;

        /**
         * The distribution of the JDK, as <code>temurin</code>, or {@link #LOCAL} when the path is set with a
         * <code>jeka.jdk.[version]</code> property.
         */
        public final String distribName;

        /**
         * The home directory of the JDK: the <code>java</code> executable lies in its <code>bin</code> folder.
         */
        public final Path jdkHome;

        /**
         * Creates a JDK description.
         */
        public JdkInfo(String version, String distribName, Path jdkHome) {
            this.version = version;
            this.distribName = distribName;
            this.jdkHome = jdkHome;
        }

        static JdkInfo of(Path moduleDir) {
            JkProperties props = JkExternalToolApi.getProperties(moduleDir);
            String version = props.getTrimmedNonBlank(JkConstants.JEKA_JAVA_VERSION_PROP);
            if (StringUtils.isBlank(version)) {
                version = JkJavaVersion.LAST_LTS.toString();
            }
            String specificJdkPathProp = "jeka.jdk." + version.trim();
            String specificLocation = props.getTrimmedNonBlank(specificJdkPathProp);
            String specifiedDistrib = props.getTrimmedNonBlank(JkConstants.JEKA_JAVA_DISTRIB_PROP);

            final String effectiveDistrib;
            if (specifiedDistrib != null) {
                effectiveDistrib = specifiedDistrib;
            } else if (specificLocation != null) {
                effectiveDistrib = LOCAL;
            } else {
                effectiveDistrib = "temurin";
            }

            final Path distribPath;
            if (LOCAL.equals(effectiveDistrib)) {
                distribPath = Paths.get(specificLocation);
            } else {
                distribPath = JkLocator.getCacheDir().resolve("jdks").resolve(effectiveDistrib + "-" + version);
            }
            return new JdkInfo(version, effectiveDistrib, distribPath);
        }

        /**
         * Returns the SDK name of this JDK, as <code>jeka-temurin-21</code>.
         */
        public String getSdkName() {
            return "jeka-" + distribName + "-" + version;
        }
    }

    private static class EngineClasspathCache {

        private static final String RESOLVED_CLASSPATH_FILE = "resolved-classpath.txt";

        private static final String KBEAN_CLASSES_CACHE_FILE_NAME = "jeka-kbean-classes.txt";

        private final Path baseDir;

        enum Scope {
            ALL, EXPORTED;
            String prefix() {
                return this == ALL ?  "" : "exported-";
            }
        }

        EngineClasspathCache(Path baseDir) {
            this.baseDir = baseDir;
        }

        JkPathSequence readCachedResolvedClasspath(Scope scope) {
            return JkPathSequence.ofPathString(JkPathFile.of(resolvedClasspathCache(scope)).readAsString());
        }

        List<String> readKbeanClasses() {
            Path store = baseDir.resolve(JkConstants.JEKA_WORK_PATH).resolve(KBEAN_CLASSES_CACHE_FILE_NAME);
            if (!Files.exists(store)) {
                return Collections.emptyList();
            }
            return PathUtils.readAllLines(store);
        }

        private Path resolvedClasspathCache(Scope scope) {
            return baseDir.resolve(JkConstants.JEKA_WORK_PATH).resolve(scope.prefix() + RESOLVED_CLASSPATH_FILE);
        }

    }
}
