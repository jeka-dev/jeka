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

package dev.jeka.core.api.tooling.intellij;

import dev.jeka.core.internal.marshalling.xml.DomDocument;
import dev.jeka.core.internal.marshalling.xml.DomElement;
import dev.jeka.core.internal.utils.AssertUtils;
import dev.jeka.core.internal.utils.PathUtils;
import dev.jeka.core.internal.utils.StringUtils;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Object model of an IntelliJ module (.iml) file.
 */
public final class JkIntellijIml {

    private static final String ORDER_ENTRY = "orderEntry";

    private Path moduleDir = Paths.get("");

    // when generating iml for a sub 'jeka-src' module, we need to relativize paths to $MODULE_DIR$/.. instead
    // of $MODULE_DIR$
    private boolean isForJekaSrc;

    /**
     * The <code>NewModuleRootManager</code> component, holding the folders and dependencies of the module.
     */
    public final Component component = new Component();

    final PathUrlResolver pathUrlResolver = new PathUrlResolver();

    private JkIntellijIml() {
    }

    /**
     * Creates an empty model, with the working dir as module dir.
     */
    public static JkIntellijIml of() {
        return new JkIntellijIml();
    }

    /**
     * Sets the module dir, from which relative paths are resolved and to which paths are made relative
     * (<code>$MODULE_DIR$</code>).
     */
    public JkIntellijIml setModuleDir(Path path) {
        this.moduleDir = path;
        return this;
    }

    /**
     * Sets whether this iml stands for the jeka-src module of a base dir, located in its <code>.idea</code> folder.
     * Folder paths are then written relative to <code>$MODULE_DIR$/..</code>.
     */
    public JkIntellijIml setForJekaSrc(boolean isForJekaSrc) {
        this.isForJekaSrc = isForJekaSrc;
        return this;
    }

    /**
     * Scope of a dependency in IntelliJ.
     */
    public enum Scope {
        COMPILE, RUNTIME, TEST, PROVIDED
    }


    /**
     * The <code>NewModuleRootManager</code> component of the module: output dirs, content, SDK and dependencies
     * (order entries).
     */
    public class Component {

        private String output =".idea/output/production";

        private String outputTest = ".idea/output/test";

        private boolean excludeOutput = true;

        private Content content = new Content();

        private JkIntellijJdk sdk;

        private List<OrderEntry> orderEntries = new LinkedList<>();

        /**
         * Returns the content of the module: source and excluded folders.
         */
        public Content getContent() {
            return content;
        }

        /**
         * Sets the output dir of the production classes, relative to the module dir.
         * Default is <code>.idea/output/production</code>.
         */
        public Component setOutput(String output) {
            this.output = output;
            return this;
        }

        /**
         * Sets the output dir of the test classes, relative to the module dir.
         * Default is <code>.idea/output/test</code>.
         */
        public Component setOutputTest(String outputTest) {
            this.outputTest = outputTest;
            return this;
        }

        /**
         * Sets whether the output dirs are excluded from the module. Default is <code>true</code>.
         */
        public Component setExcludeOutput(boolean excludeOutput) {
            this.excludeOutput = excludeOutput;
            return this;
        }

        /**
         * Replaces the content of the module.
         */
        public Component setContent(Content content) {
            this.content = content;
            return this;
        }

        /**
         * Sets the JDK of the module. If not set, the module inherits the project JDK.
         */
        public Component setSdk(JkIntellijJdk intellijJdk) {
            this.sdk = intellijJdk;
            return this;
        }

        /**
         * Returns the dependencies of the module, as a mutable list.
         */
        public List<OrderEntry> getOrderEntries() {
            return orderEntries;
        }

        /**
         * Adds an exported library dependency on the specified jar or folder.
         */
        public Component addModuleLibraryOrderEntry(Path path, Scope scope) {
            ModuleLibraryOrderEntry moduleLibraryOrderEntry = ModuleLibraryOrderEntry.of()
                    .setClasses(path).setExported(true).setScope(scope);
            orderEntries.add(moduleLibraryOrderEntry);
            return this;
        }

        /**
         * Adds an exported dependency on the specified IntelliJ module.
         */
        public Component addModuleOrderEntry(String moduleName, Scope scope) {
            ModuleOrderEntry moduleOrderEntry = ModuleOrderEntry.of()
                    .setModuleName(moduleName).setExported(true).setScope(scope);
            orderEntries.add(moduleOrderEntry);
            return this;
        }

        /**
         * Replaces the libraries whose classes path ends with the specified path by a dependency on the specified
         * module, keeping their scope and exported flag. The end of the path is compared by whole name elements
         * (see {@link Path#endsWith(String)}): for example, 'core-foo.jar' or 'mylibs/core-foo.jar' matches
         * 'mylibs/core-foo.jar', but '-foo.jar' does not.
         */
        public Component replaceLibByModule(String libPathEndsWithFilter, String moduleName) {
            List<OrderEntry> result = orderEntries.stream()
                    .map(orderEntry -> {
                        if (orderEntry instanceof ModuleLibraryOrderEntry) {
                            ModuleLibraryOrderEntry entry = (ModuleLibraryOrderEntry) orderEntry;
                            if (entry.classes.endsWith(libPathEndsWithFilter)) {
                                return new ModuleOrderEntry()
                                        .setModuleName(moduleName)
                                        .setExported(entry.exported)
                                        .setScope(entry.scope);
                            }
                        }
                        return orderEntry;
                    })
                    .collect(Collectors.toList());
            this.orderEntries = result;
            return this;
        }

        /**
         * Sets the <i>scope</i> and <i>exported</i> attributes of the dependencies on the specified module.
         *
         * @param moduleName The module to set attributes on.
         * @param scope If <code>null</code>, the scope remains unchanged.
         * @param exported If <code>null</code>, the exported flag remains unchanged.
         */
        public Component setModuleAttributes(String moduleName, Scope scope, Boolean exported) {
            orderEntries.forEach(orderEntry -> {
                        if (orderEntry instanceof ModuleOrderEntry) {
                            ModuleOrderEntry entry = (ModuleOrderEntry) orderEntry;
                            if (entry.moduleName.equals(moduleName)) {
                                if (scope != null) {
                                    entry.scope = scope;
                                }
                                if (exported != null) {
                                    entry.exported = exported;
                                }
                            }
                        }

                    });
            return this;
        }

        void append(DomElement parent, PathUrlResolver pathUrlResolver) {
            parent.add("component")
                .attr("name", "NewModuleRootManager")
                .attr("inherit-compileRunner-output", "false")
                    .applyIf(output != null, el -> el.add("output")
                            .attr("url", pathUrlResolver.ideaPath(false, moduleDir.resolve(output))))
                    .applyIf(outputTest != null, el -> el.add("output-test")
                            .attr("url", pathUrlResolver.ideaPath(false, moduleDir.resolve(outputTest))))
                    .applyIf(excludeOutput, el -> el.add("exclude-output"))
                    .apply(el -> content.append(el, pathUrlResolver))
                    .apply(this::addSdkEntry)
                    .add(ORDER_ENTRY)
                        .attr("forTests", "false")
                        .attr("type", "sourceFolder").__
                    .apply(el -> orderEntries.stream()
                            .distinct().forEach(orderEntry -> orderEntry.append(el, pathUrlResolver)));
        }

        private void addSdkEntry(DomElement parentEl) {
            JkIntellijJdk intellijJdk = Optional.ofNullable(sdk).orElse(JkIntellijJdk.ofInherited());
            DomElement el = parentEl.add(ORDER_ENTRY);
            if (intellijJdk.isInherited()) {
                el.attr("type", "inheritedJdk");
            } else {
                el.attr("type", "jdk").attr("jdkType", "JavaSDK").attr("jdkName", intellijJdk.getJdkName());
            }
        }
    }

    /**
     * The content of a module: its source, resource and excluded folders.
     */
    public class Content {

        private final List<SourceFolder> sourceFolders = new LinkedList<>();

        private final List<ExcludeFolder> excludeFolders = new LinkedList<>();

        /**
         * Returns the source folders, as a mutable list.
         */
        public List<SourceFolder> getSourceFolders() {
            return sourceFolders;
        }

        /**
         * Returns the excluded folders, as a mutable list.
         */
        public List<ExcludeFolder> getExcludeFolders() {
            return excludeFolders;
        }

        // Pattern of the file names to exclude from the module, e.g. ".idea". Can be null.
        private String excludePattern;

        // URL of the content root. Default is the module dir.
        private String url = "file://$MODULE_DIR$";

        /**
         * Sets the pattern of the file names to exclude from the module, e.g. ".idea". Can be <code>null</code>.
         */
        public Content setExcludePattern(String excludePattern) {
            this.excludePattern = excludePattern;
            return this;
        }

        /**
         * Returns the pattern of the file names to exclude from the module, or <code>null</code> if none.
         */
        public String getExcludePattern() {
            return excludePattern;
        }

        /**
         * Sets the URL of the content root, e.g. <code>file://$PROJECT_DIR$/jeka-src</code>. Default is the module dir.
         */
        public Content setUrl(String url) {
            this.url = url;
            return this;
        }

        /**
         * Returns the URL of the content root.
         */
        public String getUrl() {
            return url;
        }

        /**
         * Same as {@link #addSourceFolder(Path, boolean, String)}, with a path relative to the module dir.
         */
        public Content addSourceFolder(String path, boolean test, String type) {
            return addSourceFolder(moduleDir.resolve(path), test, type);
        }

        /**
         * Adds a source folder, replacing the one having the same path, if any.
         *
         * @param test Whether the folder holds test sources.
         * @param type The IntelliJ folder type, as "java-resource" or "java-test-resource", or <code>null</code>
         *             for a source folder.
         */
        public Content addSourceFolder(Path path, boolean test, String type) {
            for (ListIterator<SourceFolder> it = sourceFolders.listIterator(); it.hasNext();) {
                SourceFolder sourceFolder = it.next();
                if (sourceFolder.getPath().equals(path)) {
                    it.remove();
                    it.add(SourceFolder.of(path, test, type));
                    return this;
                }
            }
            sourceFolders.add(SourceFolder.of(path, test, type));
            return this;
        }

        /**
         * Adds an excluded folder, relative to the module dir.
         */
        public Content addExcludeFolder(String path) {
            excludeFolders.add(ExcludeFolder.of(moduleDir.resolve(path)));
            return this;
        }

        /**
         * Adds the standard JeKa folders: <i>jeka-src</i> as test source folder, and <i>jeka-output</i>,
         * <i>.jeka-work</i> and <i>.idea/output</i> as excluded folders.
         */
        public Content addJekaStandards() {
            return this
                    .addSourceFolder("jeka-src", true, null)
                    .addExcludeFolder("jeka-output")
                    .addExcludeFolder(".jeka-work")
                    .addExcludeFolder(".idea/output");
        }

        void append(DomElement parent, PathUrlResolver pathUrlResolver) {
            DomElement el = parent.add("content").attr("url", url);
            sourceFolders.forEach(sourceFolder -> sourceFolder.append(el, pathUrlResolver));
            excludeFolders.forEach(excludeFolder -> excludeFolder.append(el, pathUrlResolver));
            if (!StringUtils.isBlank(excludePattern)) {
                parent.add("excludePattern").attr("pattern", excludePattern);
            }
        }
    }

    /**
     * A source folder of a module.
     */
    public static class SourceFolder {

        private final Path path;

        private final boolean isTest;

        private final String type;

        private SourceFolder(Path path, boolean isTest, String type) {
            this.path = path;
            this.isTest = isTest;
            this.type = type;
        }

        /**
         * Creates a source folder.
         *
         * @param type The IntelliJ folder type, as "java-resource", or <code>null</code> for a source folder.
         */
        public static SourceFolder of(Path path, boolean isTest, String type) {
            return new SourceFolder(path, isTest, type);
        }

        /**
         * Creates a source folder without type.
         */
        public static SourceFolder of(Path path, boolean isTest) {
            return of(path, isTest, null);
        }

        /**
         * Returns the path of this folder.
         */
        public Path getPath() {
            return path;
        }

        /**
         * Returns <code>true</code> if this folder holds test sources.
         */
        public boolean isTest() {
            return isTest;
        }

        /**
         * Returns the IntelliJ type of this folder, or <code>null</code> for a source folder.
         */
        public String getType() {
            return type;
        }

        void append(DomElement parent, PathUrlResolver pathUrlResolver) {
            DomElement el = parent.add("sourceFolder")
                    .attr("url", pathUrlResolver.ideaPath(true, path))
                    .attr("type", type);
            if (isTest) {
                el.attr("isTestSource", "true");
            }
        }
    }

    /**
     * A folder excluded from a module.
     */
    public static class ExcludeFolder {

        private final Path path;

        private ExcludeFolder(Path path) {
            this.path = path;
        }

        /**
         * Creates an excluded folder.
         */
        public static ExcludeFolder of(Path path) {
            return new ExcludeFolder(path);
        }

        /**
         * Returns the path of this folder.
         */
        public Path getPath() {
            return path;
        }

        void append(DomElement parent, PathUrlResolver pathUrlResolver) {
            parent.add("excludeFolder").attr("url", pathUrlResolver.ideaPath(true, path));
        }
    }

    abstract static class OrderEntry {

        void enrichAttribute(DomElement el, Scope scope, boolean exported) {
            if (scope != null) {
                el.attr("scope", scope.name());
            }
            if (exported) {
                el.attr("exported", "");
            }
        }

        abstract void append(DomElement parent, PathUrlResolver pathUrlResolver);
    }

    /**
     * A dependency on a library (jar or folder) private to the module.
     */
    public static class ModuleLibraryOrderEntry extends OrderEntry {

        private Path classes;

        private Path sources;

        private Path javadoc;

        private Scope scope;

        private boolean exported;

        private ModuleLibraryOrderEntry() {
        }

        /**
         * Creates an empty entry. Its classes must be set before writing it.
         */
        public static ModuleLibraryOrderEntry of() {
            return new ModuleLibraryOrderEntry();
        }

        ModuleLibraryOrderEntry copy() {
            ModuleLibraryOrderEntry copy = new ModuleLibraryOrderEntry();
            copy.classes = classes;
            copy.sources = sources;
            copy.javadoc = javadoc;
            copy.scope = scope;
            copy.exported = exported;
            return copy;
        }

        /**
         * Returns the jar or folder holding the classes of the library.
         */
        public Path getClasses() {
            return classes;
        }

        /**
         * Sets the jar or folder holding the classes of the library.
         */
        public ModuleLibraryOrderEntry setClasses(Path classes) {
            this.classes = classes;
            return this;
        }

        /**
         * Returns the sources of the library, or <code>null</code>.
         */
        public Path getSources() {
            return sources;
        }

        /**
         * Sets the sources (jar, zip or folder) of the library. Can be <code>null</code>.
         */
        public ModuleLibraryOrderEntry setSources(Path sources) {
            this.sources = sources;
            return this;
        }

        /**
         * Returns the javadoc of the library, or <code>null</code>.
         */
        public Path getJavadoc() {
            return javadoc;
        }

        /**
         * Sets the javadoc (jar, zip or folder) of the library. Can be <code>null</code>.
         */
        public ModuleLibraryOrderEntry setJavadoc(Path javadoc) {
            this.javadoc = javadoc;
            return this;
        }

        /**
         * Returns the scope of this dependency.
         */
        public Scope getScope() {
            return scope;
        }

        /**
         * Sets the scope of this dependency. If <code>null</code>, IntelliJ uses the compile scope.
         */
        public ModuleLibraryOrderEntry setScope(Scope scope) {
            this.scope = scope;
            return this;
        }

        /**
         * Returns <code>true</code> if this dependency is exported to the modules depending on this one.
         */
        public boolean isExported() {
            return exported;
        }

        /**
         * Sets whether this dependency is exported to the modules depending on this one.
         */
        public ModuleLibraryOrderEntry setExported(boolean exported) {
            this.exported = exported;
            return this;
        }

        /**
         * Throws an {@link IllegalStateException} if the classes of this entry are not set.
         */
        public void assertValid() {
            AssertUtils.state(classes !=  null, "classesUrl must not be null");
        }

        /**
         * Adds the XML element of this entry to the specified parent.
         */
        @Override
        void append(DomElement parent, PathUrlResolver pathUrlResolver) {
            assertValid();
            DomElement el = parent.add(ORDER_ENTRY);
            enrichAttribute(el, scope, exported);
            el.attr("type", "module-library");
            el.add("library")
                    .add("CLASSES")
                        .add("root").attr("url", pathUrlResolver.ideaPath(true, classes)).__.__
                    .add("JAVADOC")
                        .applyIf(javadoc != null, docEl -> docEl.add("root")
                                .attr("url", pathUrlResolver.ideaPath(true, javadoc)))
                    .__
                    .add("SOURCES")
                        .applyIf(sources != null, srcEl -> srcEl.add("root")
                                .attr("url", pathUrlResolver.ideaPath(true, sources)));
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;

            ModuleLibraryOrderEntry that = (ModuleLibraryOrderEntry) o;

            return classes.equals(that.classes);
        }

        @Override
        public int hashCode() {
            return classes.hashCode();
        }
    }

    /**
     * A dependency on another IntelliJ module.
     */
    public static class ModuleOrderEntry extends OrderEntry {

        private String moduleName;

        private Scope scope;

        private boolean exported;

        private ModuleOrderEntry() {
        }

        /**
         * Creates an empty entry. Its module name must be set before writing it.
         */
        public static ModuleOrderEntry of() {
            return new ModuleOrderEntry();
        }

        /**
         * Returns the name of the module depended on.
         */
        public String getModuleName() {
            return moduleName;
        }

        /**
         * Sets the name of the module depended on.
         */
        public ModuleOrderEntry setModuleName(String moduleName) {
            this.moduleName = moduleName;
            return this;
        }

        /**
         * Returns the scope of this dependency.
         */
        public Scope getScope() {
            return scope;
        }

        /**
         * Sets the scope of this dependency. If <code>null</code>, IntelliJ uses the compile scope.
         */
        public ModuleOrderEntry setScope(Scope scope) {
            this.scope = scope;
            return this;
        }

        /**
         * Returns <code>true</code> if this dependency is exported to the modules depending on this one.
         */
        public boolean isExported() {
            return exported;
        }

        /**
         * Sets whether this dependency is exported to the modules depending on this one.
         */
        public ModuleOrderEntry setExported(boolean exported) {
            this.exported = exported;
            return this;
        }

        /**
         * Adds the XML element of this entry to the specified parent.
         */
        @Override
        void append(DomElement parent, PathUrlResolver pathUrlResolver) {
            DomElement el = parent.add(ORDER_ENTRY)
                    .attr("type", "module")
                    .attr("module-name", moduleName);
            enrichAttribute(el, scope, exported);
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;

            ModuleOrderEntry that = (ModuleOrderEntry) o;

            return moduleName.equals(that.moduleName);
        }

        @Override
        public int hashCode() {
            return moduleName.hashCode();
        }
    }

    /**
     * Returns the XML content of this iml.
     */
    public String toXml() {
        return toDoc().toXml();
    }

    DomDocument toDoc() {
        DomDocument doc = DomDocument.of("module");
        doc.root().attr("type", "JAVA_MODULE").attr("version", "4")
                .apply(el -> component.append(el, this.pathUrlResolver));
        return doc;
    }

    /**
     * Converts paths into IntelliJ URLs, using the <code>$MODULE_DIR$</code>, <code>$JEKA_CACHE_DIR$</code> and
     * <code>$USER_HOME$</code> path variables when possible, as IntelliJ does: the file is then the same on every machine.
     */
    public class PathUrlResolver {

        private final Map<String, Path> substitutes = new LinkedHashMap<>();

        void setPathSubstitute(Path jekaCacheDir) {
            substitutes.put("MODULE_DIR", JkIntellijIml.this.moduleDir);
            substitutes.put("JEKA_CACHE_DIR", jekaCacheDir);
        }

        String ideaPath(boolean takeJekaSrcInAccount, Path file) {
            boolean jarFile = file.getFileName().toString().toLowerCase().endsWith(".jar");
            String type = jarFile ? "jar" : "file";
            String result = type + "://" + substitutedVarPath(takeJekaSrcInAccount, file).toString()
                    .replace('\\', '/');
            if (jarFile) {
                result = result + "!/";
            }
            return result;
        }

        private Path substitutedVarPath(boolean takeJekaSrcInAccount, Path original) {
            if (!original.isAbsolute()) {
                Path moduleDirRelativePath = PathUtils.relativizeIfPossible(moduleDir.toAbsolutePath().normalize(),
                        original.toAbsolutePath().normalize());
                String rootDirString = (isForJekaSrc && takeJekaSrcInAccount) ? "$MODULE_DIR$/.." : "$MODULE_DIR$";
                return Paths.get(rootDirString).resolve(moduleDirRelativePath);
            }
            Path normalized  = original.normalize();
            return substitutes.entrySet().stream()
                    .filter(pathStringEntry -> pathStringEntry.getValue() != null)
                    .filter(pathStringEntry -> normalized.startsWith(pathStringEntry.getValue().toAbsolutePath()))
                    .findFirst()
                    .map(entry -> {
                        String entryKey = "$" + entry.getKey() + "$";
                        if (isForJekaSrc && takeJekaSrcInAccount && "MODULE_DIR".equals(entry.getKey())) {
                            entryKey = entryKey + "/..";
                        }
                        return Paths.get(entryKey)
                                .resolve(entry.getValue().toAbsolutePath().relativize(normalized));
                    })
                    .orElseGet(() -> substitutes.isEmpty() ? normalized : outOfModulePath(takeJekaSrcInAccount, normalized));
        }

        // A file neither in the module nor in the JeKa cache, as the jar built by another module of the project
        private Path outOfModulePath(boolean takeJekaSrcInAccount, Path file) {
            Path absoluteModuleDir = moduleDir.toAbsolutePath().normalize();
            Path userHome = Paths.get(System.getProperty("user.home")).toAbsolutePath().normalize();
            Path commonDir = absoluteModuleDir;
            while (commonDir != null && !file.startsWith(commonDir)) {
                commonDir = commonDir.getParent();
            }
            boolean sameTree = commonDir != null && commonDir.getNameCount() > 0 && !userHome.startsWith(commonDir);
            if (sameTree) {
                String root = (isForJekaSrc && takeJekaSrcInAccount) ? "$MODULE_DIR$/.." : "$MODULE_DIR$";
                return Paths.get(root).resolve(absoluteModuleDir.relativize(file));
            }
            return file.startsWith(userHome) ? Paths.get("$USER_HOME$").resolve(userHome.relativize(file)) : file;
        }
    }

}
