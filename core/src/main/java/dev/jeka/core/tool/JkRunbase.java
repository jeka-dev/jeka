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

import dev.jeka.core.api.system.JkException;
import dev.jeka.core.api.depmanagement.JkDependencySet;
import dev.jeka.core.api.depmanagement.resolution.JkDependencyResolver;
import dev.jeka.core.api.file.JkPathSequence;
import dev.jeka.core.api.function.JkRunnables;
import dev.jeka.core.api.java.JkClassLoader;
import dev.jeka.core.api.project.JkBuildable;
import dev.jeka.core.api.system.JkAnsi;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.system.JkLogBuffer;
import dev.jeka.core.api.system.JkProgressLine;
import dev.jeka.core.api.system.JkProperties;
import dev.jeka.core.internal.text.TwoColumnsText;
import dev.jeka.core.internal.utils.*;
import dev.jeka.core.tool.builtins.jekasrc.JekasrcKBean;
import dev.jeka.core.tool.builtins.project.ProjectKBean;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

/**
 * Execution context associated with a base directory.
 * <p>
 * Each <i>runbase</i> has:
 * <ul>
 *     <li>A base directory from which JeKa resolves file paths. This base directory may contain a <i>jeka-src</i>
 *     subdirectory and/or a <i>jeka.properties</i> file at its root.</li>
 *     <li>A KBean registry holding the KBeans involved in the run.
 *     There can be only one KBean instance per class within a runbase.</li>
 *     <li>A set of properties, read mainly from the <i>[baseDir]/jeka.properties</i> file.</li>
 *     <li>The runbases it injects with <code>@JkInject("path")</code>, and its child runbases if it is the
 *     parent one.</li>
 * </ul>
 * Typically, there is one runbase per project to build, sharing the same base dir.
 */
public final class JkRunbase {

    private static final String LOAD_CHILDREN_ON_PARENT_ONLY = "loadChildren() can only be called on the parent runbase.";

    // Trick for passing the runbase to the KBean default constructor
    static final ThreadLocal<JkRunbase> CURRENT = new ThreadLocal<>();

    static final String PROP_KBEAN_PREFIX = "@";

    static final String PROP_KBEAN_OFF = "off";

    private static JkRunbase MASTER;

    // The actions of the command line, as given to the master runbase
    private KBeanAction.Container masterCmdLineActions;

    private final Path baseDir; // Relative Path

    private KBeanResolution kbeanResolution;

    private JkDependencyResolver dependencyResolver;

    private JkPathSequence classpath;

    private JkPathSequence exportedClasspath;

    private JkDependencySet exportedDependencies;

    private JkDependencySet fullDependencies;

    // Contains the runbase children. Created on first use, by the parent runbase only: see runbaseGraph()
    private RunbaseGraph runbaseGraph;

    // Default KBean class used to create the runbase graph of the parent runbase. Set at init time.
    private Class<? extends KBean> graphDefaultKBeanClass;

    private boolean graphOwner;

    private boolean creatingGraph;

    // Note: An empty container has to be present at instantiation time for sub-runBases, as
    // they are not initialized with any KbeanActions.
    private KBeanAction.Container cmdLineActions = new KBeanAction.Container();

    // KBeans activated in properties (@xxx=on). With the command-line ones, they are known before any KBean is
    // loaded: getBuildableKBeanClass() relies on them while @JkRequire methods run, and find() loads them early.
    private List<Class<? extends KBean>> kbeansActivatedInProps = new LinkedList<>();

    // Actions effectively run during initialization (for logging purpose)
    private final KBeanAction.Container effectiveActions = new KBeanAction.Container();

    private final JkProperties properties;

    private final JkRunnables cleanActions = JkRunnables.of().setLogTasks(JkLog.isDebug());

    // We use class name as a key because using `Class` objects as a key may lead
    // in duplicate initialization in some circumstances where several classloader
    // are present (this has happened when using "jeka aKbean: --doc").
    private final Map<String, KBean> beans = new LinkedHashMap<>();

    private PreInitializer preInitializer = PreInitializer.of(Collections.emptyList());

    private final PostInitializer postInitializer = PostInitializer.of();

    private boolean initialized;

    private boolean cleanActionsExecuted;

    // The runbases injected with @JkInject in the KBeans of this one: the parallel run waits for them
    private final Set<JkRunbase> runbasesInjectedByAnnotation = new LinkedHashSet<>();

    JkRunbase(Path baseDir) {
        this.baseDir = baseDir;
        this.properties = PropertiesHandler.constructProperties(baseDir, BehaviorSettings.INSTANCE.adminMode);
    }

    /**
     * Returns the dependency resolver used to fetch the third-party dependencies of jeka-src.
     */
    public JkDependencyResolver getDependencyResolver() {
        return dependencyResolver;
    }

    /**
     * Returns the classpath used to compile jeka-src.
     */
    public JkPathSequence getClasspath() {
        return classpath;
    }

    /**
     * Returns the exported classpath of this runbase, i.e. the jeka-src classpath minus the private dependencies.
     * <p>
     * Private dependencies are those declared with <code>@JkDep</code> in a source file located under a
     * top-level folder of jeka-src whose name starts with <code>_</code>.
     */
    public JkPathSequence getExportedClasspath() {
        return this.exportedClasspath;
    }

    /**
     * Returns the exported dependencies of this runbase, i.e. the jeka-src dependencies minus the private ones.
     * <p>
     * Private dependencies are those declared with <code>@JkDep</code> in a source file located under a
     * top-level folder of jeka-src whose name starts with <code>_</code>.
     */
    public JkDependencySet getExportedDependencies() {
        return this.exportedDependencies;
    }

    /**
     * Returns all the jeka-src dependencies of this runbase: the exported plus the private ones.
     */
    public JkDependencySet getFullDependencies() {
        return this.fullDependencies;
    }

    /**
     * Returns the KBean of the exact specified class, if it is present in this runbase. A KBean involved in
     * the command line or activated in properties is loaded if it is not yet.
     * <p>
     * While the runbase is initializing (e.g. from a KBean <code>init()</code> method), only the KBeans already
     * loaded are returned: configure other KBeans from {@link JkPostInit} methods instead.
     */
    public <T extends KBean> Optional<T> find(Class<T> beanClass) {
        T loaded = (T) beans.get(beanClass.getName());
        if (!initialized) {
            if (loaded == null && isInvolved(beanClass)) {
                JkLog.warn("KBean %s is not loaded yet in runbase %s: find() returns only the KBeans already "
                        + "loaded while the runbase is initializing.", beanClass.getName(), baseDir);
                JkLog.warn("Please, update your code to use @JkPostInit methods for KBean configuration.");
            }
            return Optional.ofNullable(loaded);
        }
        // Once initialized, the KBeans of the command line and those activated in properties are all loaded
        if (loaded == null && isInvolved(beanClass)) {
            return Optional.of(load(beanClass));
        }
        return Optional.ofNullable(loaded);
    }

    private boolean isInvolved(Class<? extends KBean> beanClass) {
        return cmdLineActions.findInvolvedKBeanClasses().contains(beanClass) ||
                this.kbeansActivatedInProps.contains(beanClass);
    }

    /**
     * Returns the KBean of the specified class from this runbase, instantiating and initializing it if it is not
     * already present. <p>
     * Since KBeans are singletons within a runbase, successive calls return the same instance.
     * Calling this method while the runbase is initializing is deprecated: use {@link JkPostInit} methods instead.
     *
     * @param beanClass The class of the KBean to load.
     * @return The KBean instance.
     */
    public <T extends KBean> T load(Class<T> beanClass) {
        if (!initialized) {
            JkLog.warn("Loading bean %s from Runbase %s during initialization.", beanClass.getName(), baseDir);
            JkLog.warn("This action will be disallowed in future releases.");
            JkLog.warn("Please, update your code to use @JkPostInit methods for KBean configuration.");
            JkLog.warn("Kbeans under initialization was: "
                    + beans.keySet().stream().map(KBean::name).collect(Collectors.joining(", ")));
            JkLog.warn("Run with --debug option to see stacktrace at the moment of initialization.");
            if (JkLog.isDebug()) {
                ThrowableUtils.printStackTrace(JkLog.getOutPrintStream(),
                        Thread.currentThread().getStackTrace(), 100);
            }
        }
        T result = (T) beans.get(beanClass.getName());
        if (result != null) {
            return result;
        }
        result = loadInternal(beanClass);
        this.postInitializer.addPostInitializerCandidate(result); // the postInit methods won't apply to already initialized beans
        this.postInitializer.apply(result);
        return result;
    }

    /**
     * Returns the KBeans registered in this runbase. A KBean is registered when it is initialized with the
     * runbase (default KBean, KBeans of the command line or activated in properties, and the KBeans they require)
     * or when {@link #load(Class)} is invoked.
     */
    public List<KBean> getBeans() {
        return new LinkedList<>(beans.values());
    }

    /**
     * Returns the runbase located at the specified path, relative to this runbase, among the runbases of the
     * master runbase graph.
     *
     * @param name The path of the runbase to find, relative to this runbase.
     * @return The runbase found, or an empty optional if there is none.
     */
    public Optional<JkRunbase> findRunbase(String name) {
        Path masterRelativePath = this.relBaseDir().resolve(name).normalize();
        return MASTER.runbaseGraph().findRunbase(masterRelativePath.toString());
    }

    /**
     * Returns the runbases that this runbase injects, i.e. those referenced with <code>@JkInject("path")</code>
     * in its KBeans.
     */
    public List<JkRunbase> getInjectedRunbases() {
        Path masterRelativePath = this.relBaseDir();
        return MASTER.runbaseGraph().getInjectedRunbases(masterRelativePath.toString());
    }

    /**
     * Returns the child runbases of this runbase, as declared with the <code>_jeka.child-bases</code> property.
     * This method can only be invoked on the parent runbase.
     *
     * @throws IllegalStateException if invoked on another runbase than the parent one.
     */
    public List<JkRunbase> getChildRunbases() {
        AssertUtils.state(MASTER.getBaseDir().equals(this.getBaseDir()),
                "%s", LOAD_CHILDREN_ON_PARENT_ONLY);
        List<JkRunbase> result = runbaseGraph().getChildren();
        JkLog.debug("Child runbases of %s are: %s", this.baseDir, result.stream().map(JkRunbase::getBaseDir).collect(Collectors.toList()));
        return result;
    }

    /**
     * Returns the child runbase located at the specified path.
     * This method can only be invoked on the parent runbase.
     *
     * @param name The path of the child runbase, relative to the parent base directory.
     * @return The child runbase, or an empty optional if there is none.
     * @throws IllegalStateException if invoked on another runbase than the parent one.
     */
    public Optional<JkRunbase> findChildRunbase(String name) {
        AssertUtils.state(MASTER.getBaseDir().equals(this.getBaseDir()),
                "%s", LOAD_CHILDREN_ON_PARENT_ONLY);
        return runbaseGraph().findRunbase(name);
    }

    /**
     * Loads the KBean of the specified class in every child runbase, as {@link #load(Class)} does.
     * This method can only be invoked on the parent runbase.
     *
     * @param beanClass The class of the KBean to load.
     * @return The KBeans loaded, one per child runbase.
     * @throws IllegalStateException if invoked on another runbase than the parent one.
     */
    public <T extends KBean> List<T> loadChildren(Class<T> beanClass) {
        AssertUtils.state(MASTER.getBaseDir().equals(this.getBaseDir()),
                "%s", LOAD_CHILDREN_ON_PARENT_ONLY);
        return getChildRunbases().stream().map(runBase -> runBase.load(beanClass)).collect(Collectors.toList());
    }

    /**
     * Returns the KBeans of the specified class present in the child runbases, as {@link #find(Class)} does.
     * Child runbases where the KBean is absent are skipped.
     * This method can only be invoked on the parent runbase.
     *
     * @param beanClass The class of the KBean to find.
     * @throws IllegalStateException if invoked on another runbase than the parent one.
     */
    public <T extends KBean> List<T> findChildren(Class<T> beanClass) {
        AssertUtils.state(MASTER.getBaseDir().equals(this.getBaseDir()),
                "findChildren() can only be called on the parent runbase.");
        return getChildRunbases().stream()
                .map(runBase -> runBase.find(beanClass))
                .filter(Optional::isPresent)
                .map(Optional::get)
                .collect(Collectors.toList());
    }

    /**
     * Returns the properties of this runbase. By order of precedence: system properties, environment variables,
     * the <code>jeka.properties</code> files of the base directory and its ancestors, then the global
     * properties file.
     */
    public JkProperties getProperties() {
        return this.properties;
    }

    /**
     * Returns the base directory of this runbase.
     */
    public Path getBaseDir() {
        return baseDir;
    }

    /**
     * Returns the {@link ProjectKBean} or the {@link JekasrcKBean} of this runbase, as a {@link JkBuildable}.<p>
     * This method never returns <code>null</code>: the KBean class is chosen by {@link #getBuildableKBeanClass()},
     * and the KBean is loaded if it is not yet.
     */
    public JkBuildable getBuildable() {
        Class<? extends KBean> clazz = getBuildableKBeanClass();
        JkBuildable.Supplier buidableSupplier = (JkBuildable.Supplier) load(clazz);
        return buidableSupplier.asBuildable();
    }

    /**
     * Returns the class of the KBean that builds this runbase: {@code ProjectKBean.class} if a
     * <code>ProjectKBean</code> is present, otherwise {@code JekasrcKBean.class} if a <code>JekasrcKBean</code>
     * is present, otherwise {@code ProjectKBean.class} if the base directory has a <code>src</code> folder,
     * otherwise {@code JekasrcKBean.class}. Never returns <code>null</code>.
     */
    public Class<? extends KBean> getBuildableKBeanClass() {
        if (isKBeanClassPresent(ProjectKBean.class)) {
            return ProjectKBean.class;
        }
        if (isKBeanClassPresent(JekasrcKBean.class)) {
            return JekasrcKBean.class;
        }
        if (Files.isDirectory(this.getBaseDir().resolve("src"))) {
            return ProjectKBean.class;
        }
        return JekasrcKBean.class;
    }


    /**
     * Registers an extra clean action to run when the <code>--clean</code> option is specified.
     * KBeans such as the Node.js one use it to clean folders outside <code>jeka-output</code>.
     * <p>
     * This method must be called from a KBean <code>init()</code> method, otherwise the engine does not take
     * it into account.
     *
     * @param name The name of the action, displayed in logs.
     * @param runnable The clean action.
     */
    public void registerCleanAction(String name, Runnable runnable) {
        cleanActions.append(name, runnable);
    }

    void setDependencyResolver(JkDependencyResolver resolverArg) {
        dependencyResolver = resolverArg;
    }

    void setClasspath(JkPathSequence pathSequence) {
        this.classpath = pathSequence;
    }

    void setKbeanResolution(KBeanResolution kbeanResolution) {
        this.kbeanResolution = kbeanResolution;
    }

    void setExportedClassPath(JkPathSequence exportedClassPath) {
        this.exportedClasspath = exportedClassPath;
    }

    void setExportedDependencies(JkDependencySet exportedDependencies) {
        this.exportedDependencies = exportedDependencies;
    }

    void setFullDependencies(JkDependencySet fullDependencies) {
        this.fullDependencies = fullDependencies;
    }

    void init(KBeanAction.Container cmdLineActionContainer, boolean master) {

        // Kept for the child bases, which may be created before this method ends
        if (master) {
            this.masterCmdLineActions = cmdLineActionContainer;
        }

        // Add default KBean
        Class<? extends KBean> defaultKBeanClass = kbeanResolution.findDefaultBeanClass();

        if (BehaviorSettings.INSTANCE.adminMode) {
            runbaseGraph = RunbaseGraph.ofAdmin(this);
        } else if (master) {
            graphOwner = true;
            graphDefaultKBeanClass = defaultKBeanClass;
        }

        if (LogSettings.INSTANCE.inspect) {
            startInitTask(master);
        }

        // Add default kbean
        KBeanAction.Container actions = cmdLineActionContainer;
        actions = actions.withKBeanInitialization(defaultKBeanClass);

        // Remove Kbean explicitly disabled
        List<String> kbeansToExclude = kbeansToExclude();
        if (master) {
            kbeansToExclude = keepKBeansNamedOnCmdLine(kbeansToExclude, cmdLineActionContainer);
        }
        actions = actions.withoutAnyOfKBeanClasses(kbeansToExclude);

        // With '-cb=<child>', the command line may name KBeans existing only in that child: the parent skips them
        String childBaseFilter = childBaseFilter();
        if (master && childBaseFilter != null && !childBaseFilter.equals(".")) {
            actions = actions.withOnlyKBeanClasses(kbeanResolution.allKbeanClassNames);
        }

        if (JkLog.isDebug()) {
            logDebugActions(actions);
        }

        // Needed for find() and inject values at instantiation time
        this.cmdLineActions = actions;

        JkLog.debugStartTask("Register KBeans");

        // Discover classes to initialize
        List<Class<? extends KBean>> initialClasses = actions.findInvolvedKBeanClasses();
        this.kbeansActivatedInProps = kbeansToInitFromProps();
        initialClasses.addAll(this.kbeansActivatedInProps);
        initialClasses = initialClasses.stream().distinct().collect(Collectors.toList());
        InitClassesResolver initClassesResolver = InitClassesResolver.of(this, initialClasses);
        List<Class<? extends KBean>> classesToInit = initClassesResolver.getClassesToInitialize();

        // Register pre-initializers from classes to initialize
        // KBeans will be pre-initialized at instantiation time
        this.preInitializer = PreInitializer.of(classesToInit);

        // Initialize KBeans then register their post-initializers
        for (Class<? extends KBean> beanClass : classesToInit) {
            KBean kbean = loadInternal(beanClass);
            this.postInitializer.addPostInitializerCandidate(kbean);
        }

        if (LogSettings.INSTANCE.inspect) {
            logInitialization(classesToInit);
        }
        initialized = true;

        // Child bases are initialized after the KBeans of the parent, so that they can inject them,
        // unless a KBean of the parent already asked for them in its init(), as with 'findChildren()'
        runbaseGraph();

        postInitialize(initClassesResolver.getClassesToInitialize());
        JkLog.debugEndTask();
        if (LogSettings.INSTANCE.inspect) {
            JkLog.endTask();
        }
    }

    private void startInitTask(boolean master) {
        if (master) {
            JkLog.startTask("init-" + JkAnsi.of().fg(JkAnsi.Color.MAGENTA).a("main").reset() + "-base");
        } else {
            JkLog.startTask("init-child-runbase " +
                    JkAnsi.of().fg(JkAnsi.Color.MAGENTA).a(getRelativeBaseDirName()).reset());
        }
    }

    private void logDebugActions(KBeanAction.Container actions) {
        JkLog.debug("Initialize Runbase with \n" + actions.toColumnText());
        JkLog.debug("Default KBean class name: " + kbeanResolution.defaultKbeanClassName);
        JkLog.debug("All KBean classes: \n  " + String.join("\n  ", kbeanResolution.allKbeanClassNames));
        JkLog.debug("All local KBean classes: " + String.join("\n  ", kbeanResolution.localKBeanClassNames));
    }

    // Logs the KBeans to initialize, their pre-initialization and initialization, for --inspect
    private void logInitialization(List<Class<? extends KBean>> classesToInit) {
        String classNames = classesToInit.stream()
                .map(KBean::name)
                .collect(Collectors.joining(", "));
        JkLog.info("KBeans to initialize: ");
        if (!classesToInit.isEmpty()) {
            JkLog.info("    " + classNames);
        }

        // Log KBean Pre-initialization
        List<KBean> preInitializedKBeans = preInitializer.getPreInitializedKbeans();
        if (!preInitializedKBeans.isEmpty()) {
            JkLog.info("KBeans pre-initialisation:");
            final TwoColumnsText preInitializeText = TwoColumnsText.of(18, 120);
            for (KBean kbean : preInitializedKBeans) {
                preInitializer.getInitializerNamesFor(kbean.getClass()).forEach(name -> {
                    String kbeanName = KBean.name(kbean.getClass());
                    preInitializeText.add("    " + kbeanName, name);
                });
            }
            JkLog.info(preInitializeText.toString());
        }

        // Log KBean initialization
        JkLog.info("KBeans Initialization:");
        if (!preInitializedKBeans.isEmpty()) {
            JkLog.info(this.effectiveActions.toColumnText()
                    .setSeparator(" | ")
                    .setMarginLeft("   | ")
                    .toString());
        }
    }

    private void postInitialize(List<Class<? extends KBean>> classesToInit) {
        boolean inspect = LogSettings.INSTANCE.inspect;
        if (inspect) {
            JkLog.info("KBeans post-initialisation:");
        }
        TwoColumnsText postInitializeText = TwoColumnsText.of(18, 120);
        for (Class<? extends KBean> beanClass : classesToInit) {
            KBean kbean = beans.get(beanClass.getName());
            List<String> initializerNames = postInitializer.apply(kbean);
            initializerNames.forEach(name -> postInitializeText.add("    " + KBean.name(beanClass), name));
        }
        if (inspect && !postInitializeText.toString().trim().isEmpty()) {
            JkLog.info(postInitializeText.toString());
        }
    }

    void assertValid() {
        AssertUtils.state(dependencyResolver != null, "Dependency resolver can't be null.");
    }

    void run(KBeanAction.Container actionContainer, boolean master) {

        // Guard if '-cb=" is activated
        String childBaseFilter = childBaseFilter();


        List<KBeanAction.Container> splitContainers = actionContainer.splitByKBean();
        final boolean needSplit;
        if (master && !runbaseGraph().declaresChildren()) {
            needSplit = false;
        } else {
            if (master) {
                announceChildBases(childBaseFilter);
            }
            needSplit = splitContainers.size() > 1;
        }

        if (needSplit) {
            actionContainer.splitByKBean().forEach(splitContainer -> {
                JkLog.info(JkAnsi.of().fg(JkAnsi.Color.BLUE).a("Running KBean methods: ").reset().toString()
                        + splitContainer.toCmdLineRun());
                runUnit(splitContainer, master);
            });
        } else {
            runUnit(actionContainer, master);
        }
    }

    // Lists the child bases to run, or checks that the '-cb=' filter matches one of them
    private void announceChildBases(String childBaseFilter) {
        List<JkRunbase> childRunbases = new LinkedList<>(runbaseGraph().getChildren());
        if (childBaseFilter == null) {
            int threadCount = parallelThreadCount();
            String mode = threadCount > 1 && childRunbases.size() > 1
                    ? "in parallel (" + threadCount + " threads)" : "in sequence";
            String msg = JkAnsi.of().fg(JkAnsi.Color.BLUE).a("Run child bases " + mode + ":").reset().toString();
            JkLog.info("%s %n    %s", msg, childRunbases.stream()
                    .map(JkRunbase::getRelativeBaseDirName).collect(Collectors.joining("\n    ")));
            JkLog.info("    *parent base*");
            return;
        }
        List<String> allRelPaths = childRunbases.stream()
                .map(JkRunbase::getRelativeBaseDirName)
                .map(JkRunbase::withSlashes)
                .collect(Collectors.toList());

        // Otherwise, nothing would run, and the command would succeed
        if (!childBaseFilter.equals(".") && !allRelPaths.contains(childBaseFilter)) {
            if (!BehaviorSettings.INSTANCE.forceMode) {
                throw new JkException("No child base found at location %s. Declared child bases are %s. "
                        + "Use --force to only warn.", childBaseFilter, allRelPaths);
            }
            JkLog.warn("No child base found at location %s. Declared child bases are %s",
                    childBaseFilter, allRelPaths);
        }
    }

    private void runUnit(KBeanAction.Container actionContainer, boolean master) {

        // Guard if '-cb=" is activated
        String childBaseFilter = childBaseFilter();

        KBeanAction.Container runActions = actionContainer;

        if (master && runbaseGraph().declaresChildren()) {  // We are in a parent runbase

            // Run child runbases
            // -- We remove from child actions, parent local KBeans
            KBeanAction.Container childActions = runActions
                    .withoutAnyOfKBeanClasses(kbeanResolution.localKBeanClassNames);
            List<JkRunbase> childRunbases = filteredChildRunbases(childBaseFilter);
            checkNoKBeanClassClash(childRunbases, runActions, childBaseFilter);
            runChildBases(childRunbases, childActions);

            // Guard on -cb= option
            if (childBaseFilter != null && !childBaseFilter.equals(".")) {
                JkLog.verbose("Parent base filtered on %s, skip main base", childBaseFilter);
                return;
            }

            // For parent runbase, we only keep the actions for KBeans that has been initialized
            List<String> initializedClasses = this.beans.values().stream()
                    .map(Object::getClass)
                    .map(Class::getName)
                    .collect(Collectors.toList());
            runActions = runActions.withOnlyKBeanClasses(initializedClasses);
            if (runActions.toList().isEmpty()) {
                JkLog.verbose("run-parent-base: -skipped-");
                return;
            }
            JkLog.startTask("run-" + JkAnsi.of().fg(JkAnsi.Color.MAGENTA).a("parent").reset()
                    + "-base " + runActions.toCmdLineRun());
        }

        if (cleanActions.getSize() > 0 && BehaviorSettings.INSTANCE.cleanOutput && !cleanActionsExecuted) {
            JkLog.verbose("Run extra-clean actions");
            cleanActions.run();
            cleanActionsExecuted = true;
        }

        for (KBeanAction kBeanAction : runActions.findInvokes()) {
            KBean bean = load(kBeanAction.beanClass);
            ReflectUtils.invoke(bean, kBeanAction.method());
        }
        if (master && runbaseGraph().declaresChildren()) {
            JkLog.endTask();
        }
    }

    /*
     * A KBean class of a child's jeka-src named as one of this parent's can't be loaded: both share a classloader, so
     * the child would run the parent's class. Its actions are not run in the child: a child selected with '-cb='
     * fails, the others are warned.
     */
    private void checkNoKBeanClassClash(List<JkRunbase> childRunbases, KBeanAction.Container actions,
                                        String childBaseFilter) {
        boolean childSelected = childBaseFilter != null && !childBaseFilter.equals(".");
        for (JkRunbase child : childRunbases) {
            List<String> clashes = kbeanClassClashes(child, actions);
            if (clashes.isEmpty()) {
                continue;
            }
            String parentName = getRelativeBaseDirName().isEmpty() ? "." : getRelativeBaseDirName();
            String message = String.format("KBean class %s is defined in the jeka-src of both '%s' and '%s': they "
                    + "share a classloader, so the one of '%s' can't be loaded, and is not run there. Rename it.",
                    String.join(", ", clashes), parentName, child.getRelativeBaseDirName(), child.getRelativeBaseDirName());
            if (childSelected) {
                throw new JkException(message);
            }
            JkLog.warn(message);
        }
    }

    // The KBean classes of the child named as one of this parent's, and run by the specified actions
    private List<String> kbeanClassClashes(JkRunbase child, KBeanAction.Container actions) {
        if (child.kbeanResolution == null) {
            return List.of();
        }
        return child.kbeanResolution.localKBeanClassNames.stream()
                .filter(kbeanResolution.localKBeanClassNames::contains)
                .filter(className -> !actions.withOnlyKBeanClasses(List.of(className)).findInvokes().isEmpty())
                .toList();
    }

    // The child runbases, filtered by the '-cb=' option if any
    private List<JkRunbase> filteredChildRunbases(String childBaseFilter) {
        List<JkRunbase> childRunbases = new LinkedList<>(runbaseGraph().getChildren());
        if (childBaseFilter == null) {
            return childRunbases;
        }
        for (ListIterator<JkRunbase> it = childRunbases.listIterator(); it.hasNext(); ) {
            JkRunbase childBase = it.next();
            String relPath = withSlashes(childBase.getRelativeBaseDirName());
            if (!childBaseFilter.equals(relPath)) {
                JkLog.verbose("Child base filtered on %s, skip child base %s", childBaseFilter, relPath);
                it.remove();
            }
        }
        return childRunbases;
    }

    // Runs the child bases in sequence, or in parallel if asked and there is more than one
    private void runChildBases(List<JkRunbase> childRunbases, KBeanAction.Container childActions) {
        int threadCount = parallelThreadCount();
        if (threadCount <= 1 || childRunbases.size() <= 1) {
            childRunbases.forEach(runbase -> runChildBase(runbase, childActions));
            return;
        }
        runChildBasesInParallel(childRunbases, childActions, threadCount);
    }

    /*
     * Each child base starts once the child bases it depends on are done, and logs to its own buffer, displayed as
     * one block when it ends: the logs of the child bases are not interleaved.
     */
    private void runChildBasesInParallel(List<JkRunbase> childRunbases, KBeanAction.Container childActions,
                                         int threadCount) {
        Map<JkRunbase, JkLogBuffer> logBuffers = new HashMap<>();
        childRunbases.forEach(runbase -> logBuffers.put(runbase, JkLogBuffer.of()));
        ParallelScheduler<JkRunbase> scheduler = new ParallelScheduler<>(threadCount, RunbaseGraph::getDependencies);
        Set<String> running = Collections.synchronizedSet(new LinkedHashSet<>());
        AtomicInteger doneCount = new AtomicInteger();
        int total = childRunbases.size();
        boolean animationAccepted = JkLog.isAcceptAnimation();

        // One line for all the bases, instead of their own animations, which would be written in the other blocks
        JkProgressLine.start(() -> {
            synchronized (running) {
                return String.format("%s/%s child bases done, running: %s", doneCount.get(), total,
                        String.join(", ", running));
            }
        });
        JkLog.setAcceptAnimation(false);
        // Tests and some tools write to System.out and System.err directly
        try (JkLogBuffer.SystemStreamsRoute ignored = JkLogBuffer.routeSystemStreams()) {
            scheduler.run(childRunbases, runbase -> {
                String relPath = runbase.getRelativeBaseDirName();
                JkLogBuffer logBuffer = logBuffers.get(runbase);
                running.add(relPath);
                logBuffer.activate();
                try {
                    runChildBase(runbase, childActions);
                } catch (RuntimeException | Error e) {  //NOSONAR logged in the block of the base, then thrown again
                    JkLog.error("Child base %s failed: %s", relPath, e.getMessage());
                    throw e;
                } finally {
                    System.out.flush();  // NOSONAR: flushes the routed console streams into the buffer
                    System.err.flush();  // NOSONAR
                    logBuffer.deactivate();
                    running.remove(relPath);
                    doneCount.incrementAndGet();
                    logBuffer.flush();
                }
            });
        } finally {
            JkProgressLine.stop();
            JkLog.setAcceptAnimation(animationAccepted);
            List<JkRunbase> cancelled = scheduler.getCancelled();
            if (!cancelled.isEmpty()) {
                JkLog.warn("Child bases not run, because another one failed: %s", cancelled.stream()
                        .map(JkRunbase::getRelativeBaseDirName).collect(Collectors.joining(", ")));
            }
        }
    }

    /*
     * The number of threads running the child bases: 1 runs them in sequence. Set by '--parallel' and the
     * 'jeka.parallel' property of this base.
     */
    int parallelThreadCount() {
        String value = properties.get(JkConstants.JEKA_PARALLEL_PROP);
        value = value == null ? "" : value.trim();
        int processors = Runtime.getRuntime().availableProcessors();
        if (value.isEmpty() || value.equalsIgnoreCase("false")) {
            return BehaviorSettings.INSTANCE.parallel ? processors : 1;
        }
        if (value.equalsIgnoreCase("true")) {
            return processors;
        }
        try {
            return Math.max(1, Integer.parseInt(value));
        } catch (NumberFormatException e) {
            throw new JkException("Property %s=%s is invalid: expecting true, false or a number of threads.",
                    JkConstants.JEKA_PARALLEL_PROP, value);
        }
    }

    // The runbases injected with @JkInject in the KBeans of this one
    Set<JkRunbase> getRunbasesInjectedByAnnotation() {
        return Collections.unmodifiableSet(runbasesInjectedByAnnotation);
    }

    private static void runChildBase(JkRunbase runbase, KBeanAction.Container childActions) {
        String relPath = runbase.getRelativeBaseDirName();
        KBeanAction.Container runChildActions = childActions.withoutAnyOfKBeanClasses(runbase.kbeansToExclude());
        if (!runChildActions.toList().isEmpty()) {
            String msgPrefix = "run-child-base " + JkAnsi.of().fg(JkAnsi.Color.MAGENTA).a(relPath).reset();
            JkLog.startTask(msgPrefix + " " + runChildActions.toCmdLineRun());
            runbase.run(runChildActions, false);
            JkLog.endTask();
        } else if (JkLog.isVerbose()) {
            String msgPrefix = "run-child-base " + JkAnsi.of().fg(JkAnsi.Color.MAGENTA).a(relPath);
            JkLog.verbose(msgPrefix + " -skipped-");
        }
    }

    // The field values set on the command line of the master runbase, to inject in the KBeans of the child bases
    static KBeanAction.Container masterCmdLineFieldValues() {
        KBeanAction.Container result = new KBeanAction.Container();
        if (MASTER == null || MASTER.masterCmdLineActions == null) {
            return result;
        }
        result.addAll(MASTER.masterCmdLineActions.toList().stream()
                .filter(action -> action.type == KBeanAction.Action.SET_FIELD_VALUE)
                .collect(Collectors.toList()));
        return result;
    }

    // inject values in fields from command-line and properties.
    List<KBeanAction> injectValuesFromCmdLine(KBean bean) {
        List<KBeanAction> actions = this.cmdLineActions.findSetValues(bean.getClass());
        actions.forEach(action -> setValue(bean, action.member, action.value));
        return actions;
    }

    boolean isInitialized() {
        return initialized;
    }

    /*
     * Returns the runbase located at the specified path, relative to this one. It can be invoked on any runbase.
     * The target runbase is created if needed, because a child can be initialized prior the module it injects.
     */
    // Creates the runbase graph on first use, so that a KBean of the parent can reach the child bases from its init()
    private RunbaseGraph runbaseGraph() {
        if (runbaseGraph == null && graphOwner) {
            AssertUtils.state(!creatingGraph,
                    "The child bases of %s are requested while they are being created.", baseDir);
            creatingGraph = true;
            try {
                runbaseGraph = RunbaseGraph.of(graphDefaultKBeanClass, this);
            } finally {
                creatingGraph = false;
            }
        }
        return runbaseGraph;
    }

    JkRunbase getInjectedRunbase(String relPath) {
        Path targetBaseDir = baseDir.toAbsolutePath().resolve(relPath).normalize();
        AssertUtils.state(this == MASTER || MASTER.isInitialized()
                        || !targetBaseDir.equals(MASTER.getBaseDir().toAbsolutePath().normalize()),
                "@JkInject(\"%s\") in '%s' targets the parent runbase, which is not initialized yet: " +
                        "a KBean of the parent injects this base, which injects the parent back.", relPath, baseDir);
        AssertUtils.state(Files.isDirectory(targetBaseDir),
                "@JkInject(\"%s\") in '%s' mentions a directory that does not exist.", relPath, baseDir);
        JkRunbase result = RunbaseGraph.getOrCreateRunbase(targetBaseDir);
        runbasesInjectedByAnnotation.add(result);
        return result;
    }

    KBean getBean(Class<?> kbeanClass) {
        return beans.get(kbeanClass.getName());
    }

    KBeanInitStore getInitStore() {
        return new KBeanInitStore(
                kbeanResolution.defaultKbeanClassName,
                new LinkedList<>(this.beans.keySet())
        );
    }

    @Override
    public String toString() {
        return String.format("JkRunbase{ baseDir=%s, beans=%s }", relBaseDir(), beans.keySet());
    }

    /*
     * The '-cb' value, with '/' separators: it is compared to relative paths whatever the OS, so that
     * 'plugins/p1' and 'plugins\\p1' both work on Windows. Null if not set.
     */
    static String childBaseFilter() {
        String value = BehaviorSettings.INSTANCE.childBase;
        if (value == null) {
            return null;
        }
        String result = withSlashes(value.trim());
        while (result.length() > 1 && result.endsWith("/")) {
            result = result.substring(0, result.length() - 1);
        }
        return result;
    }

    private static String withSlashes(String path) {
        return path.replace('\\', '/');
    }

    /**
     * Returns the base directory of this runbase, relative to the master base directory when possible.
     */
    public String getRelativeBaseDirName() {
        return PathUtils.relativizeIfPossible(MASTER.getBaseDir().toAbsolutePath().normalize(),
                baseDir.toAbsolutePath()).toString();
    }

    /**
     * Returns <code>true</code> if the force mode (<code>--force</code>) is enabled. This mode ignores
     * jeka-src compilation and dependency resolution failures.
     */
    public boolean isForceMode() {
        return BehaviorSettings.INSTANCE.forceMode;
    }

    static void setMaster(JkRunbase runbase) {
        MASTER = runbase;
    }

    private <T extends KBean> T instantiateKBean(Class<T> beanClass) {

        // Record the instantiation to allow visual tracking of initialization activity.
        this.effectiveActions.add(KBeanAction.ofInitialization(beanClass));

        // Warn when the plugin holding this KBean declares that it doesn't work with the running JeKa
        JkJekaVersionRanges.checkCompatibility(beanClass);

        CURRENT.set(this);
        T bean = ReflectUtils.newInstance(beanClass);
        CURRENT.remove();

        // This way KBeans are registered in the order they have been requested for instantiation,
        // and not the order they have finished to be instantiated.
        this.beans.put(beanClass.getName(), bean);

        // Inject values annotated with raw @JkInject
        Injects.injectAnnotatedFields(bean);

        // Apply the defaultProvider defined in method annotated with @JkDefaultProvider
        this.preInitializer.accept(bean);

        // We must inject fields after instance creation cause in the KBean
        // constructor, fields of child classes are not yet initialized.
        this.effectiveActions.addAll(injectValuesFromProps(bean));
        this.effectiveActions.addAll(injectValuesFromCmdLine(bean));

        try {
            bean.init();
        } catch (RuntimeException | IllegalAccessError e) {
            if (!BehaviorSettings.INSTANCE.forceMode) {
                throw e;
            }
            JkLog.warn("Can't instantiate bean %s due to %s.", beanClass.getName(), e.getMessage());
        }
        return bean;
    }

    private <T extends KBean> T loadInternal(Class<T> beanClass) {
        AssertUtils.argument(beanClass != null, "KBean class cannot be null.");
        T result = (T) beans.get(beanClass.getName());
        if (result == null) {
            String relBaseDir = relBaseDir().toString();
            String subBaseLabel = relBaseDir.isEmpty() ? "" : "[" + relBaseDir + "]";
            JkLog.debugStartTask("Instantiate KBean %s %s", beanClass.getName(), subBaseLabel);
            result = this.instantiateKBean(beanClass);
            JkLog.debugEndTask();
        }
        return result;
    }

    // True if the KBean is involved in the command line, activated in properties or already loaded
    private boolean isKBeanClassPresent(Class<? extends KBean> beanClass) {
        if (cmdLineActions.findInvolvedKBeanClasses().contains(beanClass) ||
                this.kbeansActivatedInProps.contains(beanClass)) {
            return true;
        }
        return beans.values().stream()
                .map(Object::getClass)
                .anyMatch(beanClass::equals);
    }

    private Path relBaseDir() {
        Path result = PathUtils.relativizeIfPossible(Paths.get("").toAbsolutePath(), baseDir);
        if (result.getFileName() == null || result.getFileName().toString().isEmpty()) {
            result = Paths.get(".");
        }
        return result;
    }

     private static void setValue(Object target, String propName, Object value) {
        BeanUtils.setValue(target, propName, value);
     }

    /*
     * Note: sys props cannot be resolved at command-line parsing time,
     * cause beans may be loaded at init or exec time.
     */
    private List<KBeanAction> injectValuesFromProps(KBean kbean) {

        Class<? extends KBean> kbeanClass = kbean.getClass();
        List<KBeanAction> result = new LinkedList<>();
        JkBeanDescription desc = JkBeanDescription.of(kbeanClass, true);

        List<String> propNames = BeanUtils.extractKBeanPropertyNamesFromProps(kbeanClass, this.properties);
        List<JkBeanDescription.BeanField> beanFields = BeanUtils.enhanceWithMultiValues(desc.beanFields, propNames);

        // Looked up by name once for all: a KBean of a multi-module build is injected in each module
        Map<String, JkBeanDescription.BeanField> beanFieldsByName = new HashMap<>();
        beanFields.forEach(beanField -> beanFieldsByName.putIfAbsent(beanField.name, beanField));
        List<String> acceptedNames = new LinkedList<>(KBean.acceptedNames(kbeanClass));
        acceptedNames.addAll(KBeanFormerNames.of(kbeanClass));  // @JkFormerNames, warned in validateKBeanProps
        if (kbeanClass.getName().equals(kbeanResolution.defaultKbeanClassName)) {
            acceptedNames.add("");
        }

        CommandLine commandLine = new CommandLine(PicocliCommands.optionsOfKBeanDesc(desc, propNames));
        commandLine.setDefaultValueProvider(optionSpec ->
                getDefaultFromProps(optionSpec, kbeanClass, beanFieldsByName, acceptedNames));
        // Values come from properties only, so they can't be confused with a method or a field name
        commandLine.setAllowSubcommandsAsOptionParameters(true);
        commandLine.setAllowOptionsAsOptionParameters(true);
        commandLine.parseArgs();
        Map<String, CommandLine.Model.OptionSpec> optionsByName = new HashMap<>();
        commandLine.getCommandSpec().options()
                .forEach(optionSpec -> optionsByName.putIfAbsent(optionSpec.longestName(), optionSpec));

        for (JkBeanDescription.BeanField beanField : beanFields) {
            CommandLine.Model.OptionSpec optionSpec = optionsByName.get(beanField.name);
            Object value = optionSpec.getValue();
            if (value != null) {  // cannot set "null" on non-primitive
                setValue(kbean, beanField.name, value);
            }
            result.add(KBeanAction.ofSetValue(kbeanClass, beanField.name, value, "properties"));

        }
        return result;
    }

    private String getDefaultFromProps(CommandLine.Model.ArgSpec argSpec,
                                       Class<? extends KBean> kbeanClass,
                                       Map<String, JkBeanDescription.BeanField> beanFieldsByName,
                                       List<String> acceptedNames) {
        CommandLine.Model.OptionSpec optionSpec = (CommandLine.Model.OptionSpec) argSpec;

        JkBeanDescription.BeanField beanField = beanFieldsByName.get(optionSpec.longestName());
        if (beanField == null) {
            throw new IllegalStateException("Cannot find field " + optionSpec.longestName()
                    + " in bean " + kbeanClass.getName());
        }

        // from the property, env var or sys prop named with @JkPropValue
        if (beanField.injectedPropertyName != null) {
            String injectedValue = properties.get(beanField.injectedPropertyName);
            if (injectedValue != null) {
                return injectedValue;
            }
        }


        // from property names formatted as '@kbeanName.field.name='
        for (String acceptedName : acceptedNames) {
            String candidateProp = propNameForField(acceptedName, beanField.name);
            String value = this.properties.get(candidateProp);
            if (value != null) {
                return value;
            }
        }

        // from bean value instantiation*
        return null;
    }

    private List<Class<? extends KBean>> kbeansToInitFromProps() {
        List<String> kbeanClassNames = properties.getAllStartingWith(PROP_KBEAN_PREFIX, false).keySet().stream()
                .filter(key -> !key.contains("."))
                .filter(key -> {
                    String propName = PROP_KBEAN_PREFIX + key;
                    String value = Objects.requireNonNullElse(properties.get(propName), "").trim();
                    return !PROP_KBEAN_OFF.equals(value);
                })
                .map(key -> kbeanResolution.findKbeanClassName(key))
                .filter(Optional::isPresent)
                .map(Optional::get)
                .collect(Collectors.toList());
        List<Class<? extends KBean>> actions = new LinkedList<>();
        for (String className : kbeanClassNames) {
            try {
                Class<? extends KBean> kbeanClass =
                        (Class<? extends KBean>) JkClassLoader.ofCurrent().get().loadClass(className);
                actions.add(kbeanClass);
            } catch (ClassNotFoundException e) {
                throw new IllegalStateException("Cannot load KBean class " + className + " from base '"
                        + this.getRelativeBaseDirName() + "'", e);
            }
        }
        return actions;
    }

    private List<String> kbeansToExclude() {
        return properties.getAllStartingWith(PROP_KBEAN_PREFIX, false).keySet().stream()
                .filter(key -> !key.contains("."))
                .filter(key -> {
                    String propName = PROP_KBEAN_PREFIX + key;
                    String value = Objects.requireNonNullElse(properties.get(propName), "").trim();
                    return PROP_KBEAN_OFF.equals(value);
                })
                .map(key -> kbeanResolution.findKbeanClassName(key))
                .filter(Optional::isPresent)
                .map(Optional::get)
                .collect(Collectors.toList());
    }

    // In a standalone runbase, a KBean named on the command line runs even if it is 'off' in the properties.
    // A parent runbase keeps it excluded, so that it runs only in the child bases.
    private List<String> keepKBeansNamedOnCmdLine(List<String> kbeansToExclude,
                                                  KBeanAction.Container cmdLineActionContainer) {
        List<String> namedOnCmdLine = cmdLineActionContainer.findInvolvedKBeanClasses().stream()
                .map(Class::getName)
                .filter(kbeansToExclude::contains)
                .collect(Collectors.toList());
        if (namedOnCmdLine.isEmpty() || BehaviorSettings.INSTANCE.adminMode
                || !RunbaseGraph.getChildBaseProps(baseDir, properties).isEmpty()) {
            return kbeansToExclude;
        }
        namedOnCmdLine.forEach(className -> JkLog.warn(
                "KBean '%s' is 'off' in the properties, but runs because the command line names it.",
                KBean.name(className)));
        return kbeansToExclude.stream()
                .filter(className -> !namedOnCmdLine.contains(className))
                .collect(Collectors.toList());
    }

    private static String propNameForField(String kbeanName, String fieldName) {
        return PROP_KBEAN_PREFIX + kbeanName + "." + fieldName;
    }

}
