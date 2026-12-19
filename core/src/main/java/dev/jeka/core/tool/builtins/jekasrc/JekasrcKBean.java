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
import dev.jeka.core.api.system.JkException;
import dev.jeka.core.api.java.JkClassLoader;
import dev.jeka.core.internal.java.JarPacker;
import dev.jeka.core.internal.java.JarShader;
import dev.jeka.core.api.depmanagement.*;
import dev.jeka.core.api.depmanagement.artifact.JkArtifactLocator;
import dev.jeka.core.api.depmanagement.resolution.JkDependencyResolver;
import dev.jeka.core.api.depmanagement.resolution.JkResolveResult;
import dev.jeka.core.api.file.JkPathFile;
import dev.jeka.core.api.file.JkPathMatcher;
import dev.jeka.core.api.file.JkPathSequence;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.function.JkConsumers;
import dev.jeka.core.api.function.JkRunnables;
import dev.jeka.core.api.java.*;
import dev.jeka.core.internal.marshalling.xml.DomDocument;
import dev.jeka.core.api.project.JkBuildable;
import dev.jeka.core.api.project.JkProjectPackaging;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.testing.JkTestProcessor;
import dev.jeka.core.api.testing.JkTestResult;
import dev.jeka.core.api.tooling.git.JkVersionFromGit;
import dev.jeka.core.internal.utils.PathUtils;
import dev.jeka.core.internal.utils.StringUtils;
import dev.jeka.core.internal.utils.XmlUtils;
import dev.jeka.core.tool.*;
import dev.jeka.core.tool.builtins.scaffold.ScaffoldOptions;
import dev.jeka.core.tool.builtins.tooling.git.GitVersioning;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;

@JkDoc("""
        Manages the build and execution of code located in 'jeka-src' directory.
        
        The code can stand for either an application or a library.
        For applications, code should contain a class including a main method to:
        
          - Run application
          - Create bootable jar
          - Create bootable fat jar, and create Docker images
        """
)
@JkDocUrl("https://jeka-dev.github.io/jeka/reference/kbeans-jekasrc/")
@JkFormerNames("base")
public final class JekasrcKBean extends KBean implements JkBuildable.Supplier {

    /**
     * Name of the action, registered in {@link #packActions}, that creates the main jar.
     */
    public static final String CREATE_JAR_ACTION = "create-jar";

    @JkDoc("Space separated list of options to pass to the JVM that will run the program.")
    public String jvmOptions = "";

    @JkDoc("Space separated list of program arguments to pass to the command line running the program.")
    public String programArgs = "";

    @JkDoc("Group and name for publication, formatted as 'groupId:nameId'.")
    public String moduleId;

    @JkDoc("Type of jar to produce for the main artifact.")
    public JkProjectPackaging.JarType jarType = JkProjectPackaging.JarType.FAT;

    @JkDoc("The output file for the xml dependency description.")
    public Path outputFile;

    /**
     * Options to infer the version from Git.
     */
    public GitVersioning gitVersioning = GitVersioning.of();

    @JkDoc
    final JekasrcScaffoldOptions scaffold = new JekasrcScaffoldOptions();

    /**
     * Actions to execute when {@link JekasrcKBean#pack()} is invoked.<p>
     * By default, it contains a single action, named {@link #CREATE_JAR_ACTION}, that creates the main jar.
     * Actions can be added or replaced, for example to create other artifacts or to build a Docker image.
     */
    public final JkRunnables packActions = JkRunnables.of();

    /**
     * Customizers applied to the manifest returned by {@link #getManifest()}.
     */
    public final JkConsumers<JkManifest> manifestCustomizers = JkConsumers.of();

    private Supplier<String> mainClassFinder = this::findMainClass;

    private JkModuleId module;

    private Supplier<JkVersion> versionSupplier = () -> JkVersion.UNSPECIFIED;

    private Consumer<Path> jarMaker = this::fatJar;

    private JkJekasrcScaffold baseScaffold;

    @Override
    protected void init() {
        baseScaffold = JkJekasrcScaffold.of(this);
        packActions.append(CREATE_JAR_ACTION, this::buildJar);
        if (!StringUtils.isBlank(moduleId)) {
            setModuleId(this.moduleId);
        }
        if (gitVersioning.enable) {
            JkVersionFromGit.ofShared(asBuildable().getBaseDir(), gitVersioning.tagPrefix).handleVersioning(this);
        }
        setMainArtifactJarType(jarType);
    }

    // We can not just run Application#main cause Spring-Boot seems
    // requiring that the Java process is launched using Spring-Boot application class
    @JkDoc("Launches application")
    public void runMain() {
        Path tempDirClass = PathUtils.createTempDirectory("jk-");
        getAppClasses().copyTo(tempDirClass);
        JkJavaProcess.ofJava(getMainClass())
                .setClasspath(JkPathSequence.of(tempDirClass).and(getAppClasspath()))
                .setInheritIO(true)
                //.setInheritSystemProperties(true)
                .setDestroyAtJvmShutdown(true)
                .addJavaOptions(StringUtils.parseCommandline(jvmOptions))
                .addParams(StringUtils.parseCommandline(programArgs))
                .exec();
        JkPathTree.of(tempDirClass).deleteRoot();
    }


    @JkDoc("Launches test suite")
    public void test() {
        if ("true".equals(getRunbase().getProperties().get(JkConstants.TEST_SKIP_PROP))) {
            JkLog.info("Tests are skipped.");
            return;
        }

        Path jekaSrc = getBaseDir().resolve(JkLocator.JEKA_SRC_DIR);
        if (!Files.isDirectory(jekaSrc)) {
            JkLog.info("No '%s' folder found. No test to run.", JkLocator.JEKA_SRC_DIR);
            return;
        }
        boolean hasDev = PathUtils.listDirectChildren(jekaSrc).stream()
                .filter(Files::isDirectory)
                .anyMatch(path -> path.getFileName().toString().startsWith("_"));
        if (!hasDev) {
            JkLog.info("No '_dev' folder found. No test to run.");
            return;
        }
        if (!JkClassLoader.ofCurrent().isDefined("org.junit.platform.engine.TestEngine")) {
            throw new JkException("No test engine class found in current classloader. " +
                    "You should add @JkDep(\"org.junit.jupiter:junit-jupiter\") dependencies " +
                    "to the classpath for testing.");
        }

        Supplier<JkPathSequence> classpathSupplier = this.getRunbase()::getClasspath;
        Supplier<Iterable<Path>> rootClassSupplier = () -> this.getBaseDir().resolve(JkLocator.JEKA_SRC_CLASSES_DIR);
        JkTestResult testResult = JkTestProcessor.of(classpathSupplier, rootClassSupplier)
                .setFork(true)
                .run();
        if (!testResult.getFailures().isEmpty()) {
            System.exit(1);
        }
    }

    @JkDoc("Creates runnable fat jar and optional artifacts. Does not run tests: use 'build' for that.")
    public void pack() {
        packActions.run();
    }

    @JkDoc("Runs tests then 'pack'.")
    public void build() {
        test();
        pack();
    }

    @JkDoc("Runs fat jar.")
    public void runJar() {
        this.prepareRunJar().exec();
    }

    @JkDoc("Displays info about this jekasrc KBean.")
    public void info() {
        StringBuilder sb = new StringBuilder();
        sb.append("Module Id    : " + this.module).append("\n");
        sb.append("Version      : " + this.getVersion()).append("\n");
        sb.append("Jar Type     : " + this.jarType).append("\n");
        sb.append("Main Class   : " + this.getMainClass()).append("\n");
        sb.append("JVM Options  : " + jvmOptions).append("\n");
        sb.append("Program Args : " + programArgs).append("\n");
        sb.append("Class Files  : ").append("\n");
        JkPathTree appClasses = this.getAppClasses();
        appClasses.getFiles().forEach(path -> sb.append("  " + appClasses.getRoot().relativize(path) + "\n"));
        sb.append("Classpath    : ").append("\n");
        this.getAppClasspath().forEach(path -> sb.append("  " + path + "\n"));
        sb.append("Manifest     : ").append("\n");
        Arrays.stream(getManifest().asString().split("\n"))
                .forEach(line -> sb.append("  " + line + "\n"));
        JkLog.info(sb.toString());
    }

    @JkDoc("Displays exported dependency tree on console.")
    public void depTree() {
        JkDependencySet deps = getRunbase().getExportedDependencies()
                .andVersionProvider(JkConstants.JEKA_VERSION_PROVIDER);
        String output = getRunbase().getDependencyResolver().resolve("base", deps)
                .getDependencyTree().toStringTree();
        JkLog.info(output);
    }

    @JkDoc("""
            Displays resolved dependency trees as xml, on console or in 'outputFile'.
            Purposes are 'exported' (dependencies of the application) and 'full' (classpath of jeka-src,
            including private dependencies declared in packages starting with '_').""")
    public void depTreeAsXml() {
        Document document = XmlUtils.createDocument();
        Element root = document.createElement("dependencies");
        document.appendChild(root);
        root.appendChild(xmlDeps(document, "exported", getRunbase().getExportedDependencies()));
        root.appendChild(xmlDeps(document, "full", getRunbase().getFullDependencies()));
        String xml = DomDocument.of(document).toXml();
        if (outputFile == null) {
            JkLog.info(xml);
        } else {
            JkPathFile.of(outputFile).createIfNotExists().write(xml);
        }
    }

    private Element xmlDeps(Document document, String purpose, JkDependencySet deps) {
        JkDependencySet versionedDeps = deps.andVersionProvider(JkConstants.JEKA_VERSION_PROVIDER);
        Element element = getRunbase().getDependencyResolver().resolve(purpose, versionedDeps)
                .getDependencyTree().toDomElement(document, true);
        element.setAttribute("purpose", purpose);
        return element;
    }

    @JkDoc("Creates a skeleton in the current working directory.")
    public void scaffold() {
        baseScaffold.run();
    }

    /**
     * Creates the main jar at {@link #getJarPath()}, using the jar maker in place
     * (see {@link #setJarMaker(Consumer)} and {@link #setMainArtifactJarType(JkProjectPackaging.JarType)}).
     */
    public JekasrcKBean buildJar() {
        jarMaker.accept(getJarPath());
        return this;
    }

    /**
     * Returns the path of the jar file created by {@link #buildJar()}.
     */
    public Path getJarPath() {
        return Paths.get(getJarPathBaseName() + ".jar");
    }

    /**
     * Returns the path of the jar file created by {@link #buildJar()}, without the <code>.jar</code> extension.
     */
    public String getJarPathBaseName() {
        return getBaseDir().resolve(JkLocator.OUTPUT_PATH).resolve(getBaseDirName()).toString();
    }

    /**
     * Sets the function that creates the main jar at the path it receives. By default, it creates a fat jar.
     */
    public JekasrcKBean setJarMaker(Consumer<Path> jarMaker) {
        this.jarMaker = jarMaker;
        return this;
    }

    /**
     * Sets the supplier of the version of the application or library.
     */
    public JekasrcKBean setVersionSupplier(Supplier<JkVersion> versionSupplier) {
        this.versionSupplier = versionSupplier;
        return this;
    }

    /**
     * Sets the version of the application or library.
     */
    public JekasrcKBean setVersion(String version) {
        this.versionSupplier = ()  -> JkVersion.of(version);
        return this;
    }

    /**
     * Returns the version of the application or library. The version may be used in the manifest file,
     * the Docker image name or the Maven publication.
     */
    public JkVersion getVersion() {
        return versionSupplier.get();
    }

    /**
     * Returns the module id of the application or library, or <code>null</code> if none is set.
     * The module id is used for naming the Docker image and in the Maven publication.
     */
    public JkModuleId getModuleId() {
        return module;
    }

    /**
     * Sets the module id of the application or library. The module id may be used for naming the Docker image
     * and in the Maven publication.
     *
     * @param moduleId The module id formatted as <i>group:name</i>.
     */
    public JekasrcKBean setModuleId(String moduleId) {
        this.module = JkModuleId.of(moduleId);
        return this;
    }

    /**
     * Returns the main class used for launching the application or the executable jar.
     * By default, it is the first class having a main method found in the compiled <code>jeka-src</code> classes,
     * as {@link JkClassLoader#findClassesHavingMainMethod()} finds them
     * (classes in packages starting with '_' excepted), or <code>dev.jeka.core.tool.Main</code> if none is found.
     */
    public String getMainClass() {
        return mainClassFinder.get();
    }

    /**
     * Returns the scaffold used by {@link #scaffold()}. It can be configured, for example to add file entries.
     */
    public JkJekasrcScaffold getJekasrcScaffold() {
        return baseScaffold;
    }

    /**
     * Sets the supplier of the main class name, used for running the application, creating the manifest
     * or building Docker images.
     */
    public JekasrcKBean setMainClassFinder(Supplier<String> mainClassFinder) {
        this.mainClassFinder = mainClassFinder;
        return this;
    }

    /**
     * Returns the application classpath: the class dir followed by the exported libraries.
     */
    public List<Path> getAppClasspath() {
        return getRunbase().getExportedClasspath().toList();
    }

    /**
     * Returns the libraries used by the application: the application classpath minus the class dir.
     */
    public List<Path> getAppLibs() {
        return getAppClasspath().stream()
                .filter(entry -> !entry.toAbsolutePath().normalize()
                        .equals(getAppClasses().getRoot().toAbsolutePath().normalize()))
                .collect(Collectors.toList());
    }

    /**
     * Returns the compiled classes of the application, located in the <code>jeka-src</code> class dir.
     * Files and folders whose name starts with '_' or '.' are excluded.
     */
    public JkPathTree getAppClasses() {
        return JkPathTree.of(getBaseDir().resolve(JkLocator.JEKA_SRC_CLASSES_DIR))
                .andMatching(false, "_*", "_*/**", ".*", "**/.*");
    }

    /**
     * Returns the {@link JkManifest} of the application.
     * It includes the implementation info (module id and version), the main class and the build info,
     * then is customized by {@link #manifestCustomizers}.
     */
    public JkManifest getManifest() {
        JkManifest manifest = JkManifest.of()
                .addImplementationInfo(getModuleId(), getVersion())
                .addMainClass(getMainClass())
                .addBuildInfo();
        manifestCustomizers.accept(manifest);
        return manifest;
    }

    /**
     * Creates the main jar at the specified target path, using the jar maker in place.
     */
    public void createMainJar(Path target) {
        jarMaker.accept(target);
    }

    /**
     * Creates a javadoc jar of the application sources at the specified target path.
     */
    public void createJavadocJar(Path target) {
        PathUtils.deleteIfExists(target);
        Path tempFolder = PathUtils.createTempDirectory("jk-self-sources");
        JkJavadocProcessor.of()
                .setFailOnError(true)  // A Javadoc jar must not be built from a failed run
                .make(javadocClasspath(), getAppSources().toSet(), tempFolder);
        JkPathTree.of(tempFolder).zipTo(target);
        JkPathTree.of(tempFolder).deleteRoot();
    }

    /**
     * Creates a source jar of the application sources at the specified target path.
     */
    public void createSourceJar(Path target) {
        PathUtils.deleteIfExists(target);
        getAppSources().zipTo(target);
    }

    /**
     * Returns the application sources: the <code>jeka-src</code> content, minus the private files
     * (those in packages starting with '_').
     */
    public JkPathTree getAppSources() {
        return JkPathTree.of(getBaseDir().resolve(JkLocator.JEKA_SRC_DIR)).withMatcher(
                JkConstants.PRIVATE_IN_DEF_MATCHER.negate());
    }

    /**
     * Prepares a {@link JkJavaProcess} that runs the main jar, with the configured JVM options and program
     * arguments. The jar is built first if it does not exist.
     */
    public JkJavaProcess prepareRunJar() {
        Path jarPath = getJarPath();
        if (!Files.exists(jarPath)) {
            buildJar();
        }
        return JkJavaProcess.ofJavaJar(getJarPath())
                .setLogCommand(true)
                .setInheritIO(true)
                .setDestroyAtJvmShutdown(true)
                .addJavaOptions(StringUtils.parseCommandline(jvmOptions))
                .addParams(StringUtils.parseCommandline(programArgs));
    }

    /**
     * Sets the type of jar created as the main artifact (regular, fat or shade).
     *
     * @throws IllegalArgumentException if the jar type is not handled.
     */
    public JekasrcKBean setMainArtifactJarType(JkProjectPackaging.JarType jarType) {
        if (jarType == JkProjectPackaging.JarType.REGULAR) {
            jarMaker = this::regularJar;
        } else if (jarType == JkProjectPackaging.JarType.FAT) {
           jarMaker = this::fatJar;
        } else if (jarType == JkProjectPackaging.JarType.SHADE) {
            jarMaker = this::shadeJar;
        } else {
            throw new IllegalArgumentException("Jar type " + jarType + " is not handled.");
        }
        return this;
    }

    // The classpath jeka-src is compiled against, minus the class dir. Unlike getAppLibs(), it contains the
    // JeKa jar and the private dependencies, which jeka-src code may use while they are not exported.
    private List<Path> javadocClasspath() {
        Path classDir = getAppClasses().getRoot().toAbsolutePath().normalize();
        return getRunbase().getClasspath().withoutDuplicates().toList().stream()
                .filter(entry -> !entry.toAbsolutePath().normalize().equals(classDir))
                .collect(Collectors.toList());
    }

    private String findMainClass() {
        JkClassLoader classLoader = JkClassLoader.of(getBaseDir().resolve(JkLocator.JEKA_SRC_CLASSES_DIR));
        return classLoader.findClassesHavingMainMethod().stream()
                .filter(candidate -> !candidate.startsWith("_"))
                .findFirst()
                .orElse("dev.jeka.core.tool.Main");
    }

    private void fatJar(Path jarPath) {
        JkLog.startTask("create-fat-jar");
        JarPacker.of(getAppClasses())
                .withManifest(getManifest())
                .makeFatJar(jarPath, getAppLibs(), JkPathMatcher.of());
        JkLog.info("Jar created at : " + jarPath);
        JkLog.endTask();

    }

    private void regularJar(Path jarPath) {
        JkLog.startTask("create-bin-jar");
        JarPacker.of(getAppClasses())
                .withManifest(getManifest())
                .makeJar(jarPath);
        JkLog.info("Jar created at : " + jarPath);
        JkLog.endTask();
    }

    private void shadeJar(Path jarPath) {
        JkLog.startTask("create-shade-jar");
        Path mainJar = PathUtils.createTempFile("jk_original-shade-", ".jar");
        PathUtils.deleteIfExists(mainJar);
        regularJar(mainJar);
        Iterable<Path> classpath = getAppClasspath();
        JkRepoSet repos = getRunbase().getDependencyResolver().getRepos();
        JarShader.of(repos).makeShadeJar(mainJar, classpath, jarPath);
        PathUtils.deleteIfExists(mainJar);
        JkLog.info("Shade jar created at: " + jarPath);
        JkLog.endTask();
    }

    /**
     * Options for scaffolding a base, on top of the common scaffold options.
     */
    public static class JekasrcScaffoldOptions extends ScaffoldOptions {

        @JkDoc("Kind of Jeka base to generate.")
        public JkJekasrcScaffold.Kind kind = JkJekasrcScaffold.Kind.JEKA_SCRIPT;

    }

    /**
     * Returns a {@link JkBuildable} view of this KBean, so that other KBeans (Maven, Docker, native...) can
     * build and publish the base.
     */
    public JkBuildable asBuildable() {

        return new JkBuildable() {

            @Override
            public JkArtifactLocator getArtifactLocator() {
                return JkArtifactLocator.of(JekasrcKBean.this.getBaseDir(),
                        JekasrcKBean.this.getJarPathBaseName());
            }

            @Override
            public Path getClassDir() {
                Path tempDirClass = PathUtils.createTempDirectory("jk-");
                JkPathTree appClasses = JekasrcKBean.this.getAppClasses();
                if (appClasses.exists()) {  // no class dir when the base has no jeka-src
                    appClasses.copyTo(tempDirClass);
                }
                return tempDirClass;
            }

            @Override
            public JkResolveResult resolveRuntimeDependencies() {
                JkDependencySet deps = getRunbase().getExportedDependencies()
                        .andVersionProvider(JkConstants.JEKA_VERSION_PROVIDER);
                return getRunbase().getDependencyResolver().resolve("base runtime", deps);
            }

            @Override
            public List<Path> getRuntimeDependenciesAsFiles() {
                return JekasrcKBean.this.getAppClasspath();
            }

            @Override
            public JkVersion getVersion() {
                return JekasrcKBean.this.getVersion();
            }

            @Override
            public JkModuleId getModuleId() {
                return JekasrcKBean.this.getModuleId();
            }

            @Override
            public Path getOutputDir() {
                return JekasrcKBean.this.getOutputDir();
            }

            @Override
            public Path getBaseDir() {
                return JekasrcKBean.this.getBaseDir();
            }

            @Override
            public String getMainClass() {
                return JekasrcKBean.this.getMainClass();
            }

            @Override
            public void compileIfNeeded() {
                // base source are always compiled when running
            }

            @Override
            public JkDependencyResolver getDependencyResolver() {
                return getRunbase().getDependencyResolver();
            }

            @Override
            public Path getMainJarPath() {
                return JekasrcKBean.this.getJarPath();
            }

            @Override
            public Adapted getAdapted() {
                return Adapted.BASE;
            }

            @Override
            public boolean compile(JkJavaCompileSpec compileSpec) {
                return JkJavaCompilerToolChain.of().compile(compileSpec) != JkJavaCompilerToolChain.Status.FAILED;
            }

            @Override
            public JkDependencySet getCompiledDependencies() {
                return JekasrcKBean.this.getRunbase().getExportedDependencies();
            }

            @Override
            public JkDependencySet getRuntimesDependencies() {
                return JekasrcKBean.this.getRunbase().getExportedDependencies();
            }

            @Override
            public JkCoordinate.ConflictStrategy getDependencyConflictStrategy() {
                return JkCoordinate.ConflictStrategy.TAKE_FIRST;
            }

            @Override
            public void createSourceJar(Path targetFile) {
                JekasrcKBean.this.createSourceJar(targetFile);
            }

            @Override
            public void createJavadocJar(Path targetFile) {
                JekasrcKBean.this.createJavadocJar(targetFile);
            }

            @Override
            public void setVersionSupplier(java.util.function.Supplier<JkVersion> versionSupplier) {
                JekasrcKBean.this.setVersionSupplier(versionSupplier);
            }

            @Override
            public JkConsumers<JkManifest> getManifestCustomizers() {
                return JekasrcKBean.this.manifestCustomizers;
            }

            @Override
            public JkJavaProcess prepareRunJar() {
                return JekasrcKBean.this.prepareRunJar();
            }

            public String toString() {
                return JekasrcKBean.this.toString();
            }
        };
    }



}