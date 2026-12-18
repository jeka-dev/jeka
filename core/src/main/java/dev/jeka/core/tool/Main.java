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

import dev.jeka.core.internal.system.ConsoleSpinner;
import dev.jeka.core.internal.system.BusyIndicator;
import dev.jeka.core.internal.system.AnsiConsoleSupport;
import dev.jeka.core.api.depmanagement.JkDependencySet;
import dev.jeka.core.api.depmanagement.JkRepo;
import dev.jeka.core.api.depmanagement.JkRepoProperties;
import dev.jeka.core.api.depmanagement.JkRepoSet;
import dev.jeka.core.api.depmanagement.resolution.JkInternalDependencyResolver;
import dev.jeka.core.api.file.JkPathSequence;
import dev.jeka.core.api.java.JkClassLoader;
import dev.jeka.core.api.system.*;
import dev.jeka.core.internal.text.TwoColumnsText;
import dev.jeka.core.internal.utils.PathUtils;
import dev.jeka.core.internal.utils.StringUtils;
import dev.jeka.core.internal.utils.SystemUtils;
import dev.jeka.core.internal.utils.TimeUtils;
import dev.jeka.core.tool.CommandLine.Model.CommandSpec;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Entry point of the <code>jeka</code> command line.
 */
public class Main {

    private static final String MAVEN_CLASSIFIER_OS_PROP = "maven.classifier.os";
    private static final String LIST_MARGIN = "   | ";

    /**
     * Runs JeKa with the specified command-line arguments. The base directory is given by the
     * <code>jeka.current.basedir</code> system property, set by the shell script, or is the working directory.
     */
    public static void main(String[] args) {

        // Get the code base directory sent by script shell
        String basedirProp = System.getProperty("jeka.current.basedir");
        Path workingDir = Paths.get("");
        Path baseDir = basedirProp == null ? workingDir : Paths.get(basedirProp);
        if (baseDir.startsWith(workingDir)) {
            baseDir = workingDir.relativize(baseDir);
        }
        run(baseDir, args);
    }

    /**
     * Releases the build run last by {@link #run(Path, String...)} in this JVM: its engine, runbases and KBeans,
     * and closes its classloader, so its jar files are no longer open (nor locked, on Windows). Call it once the
     * returned runbase is no longer used, e.g. in a JVM running many builds. The runbase and the KBeans of the
     * released build must not be used afterward. Does nothing if no build is kept.
     *
     * @throws IllegalStateException if called while a build is running.
     * @deprecated Use {@link JkInit#release()}. This method will no longer be public in a future release.
     */
    @Deprecated
    public static void release() {
        Engines.releaseAndCloseRun();
    }

    /**
     * Runs JeKa in the specified base directory with the specified command-line arguments, then returns the
     * master runbase. This method calls {@link System#exit(int)} on failure, and when the arguments only ask for
     * help or documentation.
     * <p>
     * The build stays in memory (engine, runbases, KBeans, classloader) so that the returned runbase can be used,
     * until the next call on another base directory or with other arguments, or until {@link #release()}.
     *
     * @deprecated Use {@link JkInit#runbase(boolean, String...)} or {@link JkInit#kbean(Class, String...)}.
     * This method will no longer be public in a future release.
     */
    @Deprecated
    public static JkRunbase exec(Path baseDir, String ...args) {
        return run(baseDir, args);
    }

    /*
     * Runs JeKa in the specified base directory and returns the master runbase, kept in memory until the next run
     * or Engines.releaseAndCloseRun(). Calls System.exit(int) on failure and when only help is asked.
     * Used by main(), JkInit and tests, in this JVM: the caller gets the live runbase, which a separate process
     * could not give (see JekaExec for running a build in a separate process).
     */
    static JkRunbase run(Path baseDir, String ...args) {

        long startTime = System.currentTimeMillis();

        // Create the global.properties file if not present
        PathUtils.createFileSafely(JkLocator.getGlobalPropertiesFile());

        setPlatformProperties();

        CmdLineArgs cmdArgs = new CmdLineArgs(args);

        // Must run before anything can resolve a dependency (e.g. AnsiConsoleSupport fetching Jansi on Windows), so that
        // the dependency engine settings (offline mode, update policy) apply to it.
        applyDependencyEngineSettings(baseDir, cmdArgs);

        if (cmdArgs.isNoAnsi()) {
            JkAnsi.setEnabled(false);
            System.setProperty("picocli.ansi", "false");
        }

        // Need to setup a default log decorator to display verbose messages when installing Jansi
        JkLog.setDecorator(JkLog.Style.INDENT);

        // Install Jansi emulator for Windows. AnsiConsoleSupport does nothing on other platforms.
        if (SystemUtils.IS_WINDOWS) {
            AnsiConsoleSupport.of().systemInstall();
        }

        exitIfCodeGiven(helpOrVersionExitCode(cmdArgs));

        // Interpolate command line with values found in properties
        final JkProperties props;
        final CmdLineArgs interpolatedArgs;
        try {
            props = PropertiesHandler.constructProperties(baseDir, cmdArgs.containsAdminKBeans());
            interpolatedArgs = cmdArgs.interpolated(props).withoutShellArgs();
        } catch (RuntimeException e) {  // properties may be invalid
            handleGenericThrowable(e);
            AnsiConsoleSupport.of().systemUninstall();
            System.exit(1);
            throw e;  // never reached, needed by the compiler
        }

        Engine engine = null;

        try {

            // first, parse options only
            PicocliMainCommand mainCommand = new PicocliMainCommand();
            CommandLine commandLine = new CommandLine(CommandSpec.forAnnotatedObject(mainCommand));
            commandLine.parseArgs(interpolatedArgs.withOptionsOnly().get());
            LogSettings.INSTANCE = mainCommand.logSettings();
            BehaviorSettings.INSTANCE = mainCommand.behaviorSettings();
            if (interpolatedArgs.containsAdminKBeans()) {
                BehaviorSettings.setAdminMode();
            }
            JkDependencySet dependencies = mainCommand.dependencies();

            // setup logging
            setupLogging(baseDir, interpolatedArgs.get());

            // Instantiate the Engine
            JkRepoSet downloadRepos = JkRepoProperties.of(props).getDownloadRepos();
            Engines.startRun(baseDir, args);  // releases the build previously run in this JVM, if any
            engine = Engine.of(true, baseDir, downloadRepos, dependencies);

            // Compile jeka-src and resolve the dependencies and kbeans
            // Using rocket emoji cause issue because it is caused on 2 chars, but when
            // erasing line, there is one excessive back-delete.

            KBeanResolution kBeanResolution = resolveKBeans(engine, props);
            Engine.ClasspathSetupResult classpathSetupResult = engine.getClasspathSetupResult();
            Engines.registerMaster(engine);
            JkLog.debug("Found KBeans : %s" , String.join("\n  ", kBeanResolution.allKbeanClassNames));

            // log-debug engine classpath resolutions
            logAllEnginesClasspath(engine);

            // Augment current classloader with resolved deps and compiled classes
            AppendableClassloader augmentedClassloader = new AppendableClassloader(classpathSetupResult.runClasspath);
            Engines.setContextClassLoader(augmentedClassloader);

            exitIfCodeGiven(globalDocExitCode(cmdArgs, engine, kBeanResolution, props));
            String docKbeanName = cmdArgs.kbeanDoc("--doc");
            if (docKbeanName != null) {           // when jeka kbean: doc, should run in force mode
                BehaviorSettings.setForceMode();
            }

            // Validate KBean properties
            if (!BehaviorSettings.INSTANCE.forceMode) {
                validateKBeanProps(props, kBeanResolution.allKbeanClassNames);
            }

            // Parse command line to get action beans
            KBeanAction.Container actionContainer = CmdLineParser.parse(
                    interpolatedArgs.withoutOptions(),
                    cmdLineKBeanResolution(engine, props, kBeanResolution));

            if (LogSettings.INSTANCE.inspect) {
                logRuntimeInfoEngineCommands(actionContainer);
            }

            // Init runbase
            JkRunbase runbase = engine.getOrCreateRunbase(actionContainer, true);

            exitIfCodeGiven(kbeanDocExitCode(cmdArgs, engine, docKbeanName));

            // Run
            engine.run();
            if (JkLocator.isJekaProject(baseDir)) {
                runbase.getInitStore().store(baseDir);  // Store init state in file for external tools, in case we are in a jeka project.
            }

            logOutro(startTime);

        } catch (CommandLine.ParameterException e) {
            printParameterError(e);
            System.exit(1);
        } catch (Throwable t) {
            handleGenericThrowable(t);
            System.exit(1);
        } finally {
            AnsiConsoleSupport.of().systemUninstall();
        }
        Engines.endRun();
        return engine.getRunbase();
    }

    private static void setPlatformProperties() {
        if (SystemUtils.IS_WINDOWS) {
            System.setProperty(JkConstants.JEKA_PLATFORM_OS, "windows");
            System.setProperty(MAVEN_CLASSIFIER_OS_PROP, "windows");
        } else if (SystemUtils.IS_MACOS) {
            System.setProperty(JkConstants.JEKA_PLATFORM_OS, "mac");
            System.setProperty(MAVEN_CLASSIFIER_OS_PROP, "osx");
        } else if (SystemUtils.IS_LINUX) {
            System.setProperty(JkConstants.JEKA_PLATFORM_OS, "linux");
            System.setProperty(MAVEN_CLASSIFIER_OS_PROP, "linux");
        }
        SystemUtils.Processor processor = SystemUtils.getProcessor();
        if (processor != null) {
            System.setProperty(JkConstants.JEKA_PLATFORM_ARCH, processor.getArch().getLabel());
            System.setProperty("maven.classifier.arch", processor.toMavenArch());
        }
    }

    // Handles --help and --version. It needs to be fast and safe: only loads KBeans found in current classpath
    // Exits the JVM with the specified code, if any
    private static void exitIfCodeGiven(Integer exitCode) {
        if (exitCode != null) {
            AnsiConsoleSupport.of().systemUninstall();
            System.exit(exitCode);
        }
    }

    // Prints the help or the version if requested, and returns the exit code; null if nothing is requested
    static Integer helpOrVersionExitCode(CmdLineArgs cmdArgs) {
        if (cmdArgs.isUsageHelpRequested()) {
            PicocliHelp.printUsageHelp(System.out);
            return 0;
        }
        if (cmdArgs.isVersionHelpRequested()) {
            PicocliHelp.printVersionHelp(System.out);
            return 0;
        }
        return null;
    }

    // Compiles jeka-src and resolves the dependencies and KBeans
    private static KBeanResolution resolveKBeans(Engine engine, JkProperties props) {

        // Using rocket emoji cause issue because it is caused on 2 chars, but when
        // erasing line, there is one excessive back-delete.
        ConsoleSpinner.of("Booting JeKa...").run(engine::resolveKBeans);
        if (LogSettings.INSTANCE.inspect) {
            logRuntimeInfoBase(engine, props);
        }
        KBeanResolution kBeanResolution = engine.getKbeanResolution();
        if (!kBeanResolution.compilationSuccess && BehaviorSettings.INSTANCE.forceMode) {
            JkLog.warn("Compilation jeka-src failed. Running in best effort (force mode).");
        }
        return kBeanResolution;
    }

    // Handles 'jeka --doc-plugins' and 'jeka --doc'. Returns the KBean name of 'jeka kbean: --doc', if any.
    // Handles 'jeka --doc-plugins' and 'jeka --doc': returns the exit code, or null if not requested
    static Integer globalDocExitCode(CmdLineArgs cmdArgs, Engine engine, KBeanResolution kBeanResolution,
                                     JkProperties props) {
        if (cmdArgs.isDocPluginsRequested()) {
            PicocliHelp.printPluginsHelp(kBeanResolution.allKbeanClassNames, System.out);
            return 0;
        }
        String docKbeanName = cmdArgs.kbeanDoc("--doc");
        if (docKbeanName != null && StringUtils.isBlank(docKbeanName)) {
            PicocliHelp.printCmdHelp(
                    engine.resolveClassPaths().runClasspath,
                    kBeanResolution,
                    props,
                    System.out);
            return 0;
        }
        return null;
    }

    // Handles 'jeka kbean: --doc' and 'jeka kbean: --doc-md'
    // Handles 'jeka kbean: --doc' and 'jeka kbean: --doc-md': returns the exit code, or null if not requested
    static Integer kbeanDocExitCode(CmdLineArgs cmdArgs, Engine engine, String docKbeanName) {
        if (docKbeanName != null) {
            return performDocKBean(engine, docKbeanName) ? 0 : 1;
        }
        String docMdKbeanName = cmdArgs.kbeanDoc("--doc-md");
        if (!StringUtils.isBlank(docMdKbeanName)) {
            return performDocMdKBean(engine, docMdKbeanName) ? 0 : 1;
        }
        return null;
    }

    private static void printParameterError(CommandLine.ParameterException e) {
        BusyIndicator.stop();
        String errorTxt = JkAnsi.of().fg(JkAnsi.Color.RED).a("ERROR: ").reset().toString();
        CommandLine commandLine = e.getCommandLine();
        commandLine.getErr().println(errorTxt + e.getMessage());

        String suggestTxt = JkAnsi.of().a("Try ")
                .fg(JkAnsi.Color.YELLOW).a("jeka --doc ").reset()
                .a("to see available commands and parameters")
                .toString();
        if (e.getMessage().startsWith("Unknown option")) {
            suggestTxt = JkAnsi.of().a("Try ")
                    .fg(JkAnsi.Color.YELLOW).a("jeka --help ").reset()
                    .a("to see available options")
                    .toString();
        }
        commandLine.getErr().println(suggestTxt);
        if (LogSettings.INSTANCE.stackTrace) {
            e.printStackTrace(commandLine.getErr());
        }
    }

    static void displayRuntimeInfo(Path baseDir, String[] cmdLine) {
        TwoColumnsText txt = TwoColumnsText.of(18, 150);
        txt.add("Working Directory", System.getProperty("user.dir"));
        txt.add("Base Directory", baseDir);
        txt.add("Command Line",  String.join(" ", Arrays.asList(cmdLine)));
        txt.add("Console Detected", SystemUtils.CONSOLE != null);
        txt.add("Java Home",  System.getProperty("java.home"));
        txt.add("Java Version", System.getProperty("java.version") + ", " + System.getProperty("java.vendor"));
        txt.add("Jeka Version",  JkInfo.getJekaVersion());

        if ( embedded(JkLocator.getJekaHomeDir().normalize())) {
            txt.add("Jeka Home", Paths.get(JkConstants.JEKA_BOOT_DIR).normalize() + " ( embedded !!! )");
        } else {
            txt.add("Jeka Home", JkLocator.getJekaHomeDir().normalize());
        }
        txt.add("Jeka User Home", JkLocator.getJekaUserHomeDir().toAbsolutePath().normalize());
        txt.add("Jeka Cache Dir",  JkLocator.getCacheDir().toAbsolutePath().normalize());
        JkProperties properties = PropertiesHandler.constructRunbaseProperties(Paths.get(""));
        txt.add("Download Repos", JkRepoProperties.of(properties).getDownloadRepos().getRepos().stream()
                .map(JkRepo::getUrl).collect(Collectors.toList()));
        JkLog.info(txt.toString());
    }

    private static final List<String> DEPENDENCY_ENGINE_PROPERTIES = List.of(
            JkInternalDependencyResolver.ENGINE_PROPERTY,
            JkInternalDependencyResolver.OFFLINE_PROPERTY,
            JkInternalDependencyResolver.UPDATE_POLICY_PROPERTY);

    /*
     * Copies the dependency engine settings to system properties, so they apply to the whole run.
     * '-Dxxx=yyy' and '-D xxx=yyy' command-line options win over jeka.properties, as for other system properties.
     * Invalid properties are ignored here: they are reported later, when the properties are fully constructed.
     */
    static void applyDependencyEngineSettings(Path baseDir, CmdLineArgs cmdArgs) {
        applySystemPropertyOptions(cmdArgs);
        JkProperties props;
        try {
            props = PropertiesHandler.constructProperties(baseDir, cmdArgs.containsAdminKBeans());
        } catch (RuntimeException e) {
            return;
        }
        for (String name : DEPENDENCY_ENGINE_PROPERTIES) {
            String value = props.get(name);
            if (value != null && System.getProperty(name) == null) {
                System.setProperty(name, value);
            }
        }
    }

    /*
     * Sets the '-Dxxx=yyy' and '-D xxx=yyy' options as system properties, before the jeka.properties files are read,
     * so that their '${xxx}' references and the settings read early (e.g. repositories) see them. Picocli sets them
     * again, once the command line is interpolated.
     */
    static void applySystemPropertyOptions(CmdLineArgs cmdArgs) {
        String[] args = cmdArgs.withoutShellArgs().withOptionsOnly().get();
        int i = 0;
        while (i < args.length) {
            String arg = args[i];
            i++;
            if (arg.equals("-D") && i < args.length) {   // picocli also accepts '-D xxx=yyy'
                applySystemPropertyDefinition(args[i]);
                i++;
            } else if (arg.startsWith("-D")) {
                applySystemPropertyDefinition(arg.substring(2));
            }
        }
    }

    // As picocli does for '-D': 'name=value', or 'name' alone for an empty value
    private static void applySystemPropertyDefinition(String definition) {
        int index = definition.indexOf('=');
        String name = index < 0 ? definition : definition.substring(0, index);
        if (name.isEmpty()) {
            return;
        }
        System.setProperty(name, index < 0 ? "" : definition.substring(index + 1));
    }

    private static boolean embedded(Path jarFolder) {
        if (!Files.exists(bootDir())) {
            return false;
        }
        return PathUtils.isSameFile(bootDir(), jarFolder);
    }

    private static Path bootDir() {
        return Paths.get(JkConstants.JEKA_BOOT_DIR);
    }

    // This class should lies outside PicocliMainCommand to be referenced inn annotation
    static class VersionProvider implements CommandLine.IVersionProvider {

        @Override
        public String[] getVersion() throws Exception {
            return new String[] {JkInfo.getJekaVersion()};
        }

    }

    private static void setupLogging(Path baseDir, String[] cmdLine) {
        LogSettings logSettings = LogSettings.INSTANCE;
        JkLog.setLogOnlyOnStdErr(logSettings.logOnStderr);
        JkLog.setDecorator(logSettings.style);

        if (logSettings.inspect) {
            displayRuntimeInfo(baseDir, cmdLine);
        }
        if (logSettings.quiet) {
            JkLog.setVerbosity(JkLog.Verbosity.MUTE);
        } else if (logSettings.debug) {
            JkLog.setVerbosity(JkLog.Verbosity.DEBUG);
        } else if(logSettings.verbose) {
            JkLog.setVerbosity(JkLog.Verbosity.VERBOSE);
        }

        // By default, log working animation when working dir = base dir (this mean that we are not
        // invoking a tool packaged with JeKa.
        Path workingDir = Paths.get("").toAbsolutePath();
        boolean logAnimation = baseDir.toAbsolutePath().normalize().equals(workingDir);
        if (logSettings.animation != null) {
            logAnimation = logSettings.animation;
        }
        JkLog.setAcceptAnimation(logAnimation);
        JkLog.setShowTaskDuration(logSettings.duration);

    }

    private static void displayDuration(long startTs) {
        System.out.println("\nTotal Duration \u23F1 " + TimeUtils.formatMillis(System.currentTimeMillis() - startTs));
    }

    /*
     * With '-cb=<child>', the command line applies to the KBeans of this child, as when running from its
     * directory: they may exist only there. An undeclared child keeps the KBeans of the base, and fails later.
     */
    static KBeanResolution cmdLineKBeanResolution(Engine engine, JkProperties props,
                                                          KBeanResolution baseResolution) {
        String childBase = JkRunbase.childBaseFilter();
        if (childBase == null || childBase.equals(".") || BehaviorSettings.INSTANCE.adminMode) {
            return baseResolution;
        }
        Path baseDir = engine.baseDir.toAbsolutePath().normalize();
        Path childDir = baseDir.resolve(childBase).normalize();
        List<Path> declaredChildDirs = RunbaseGraph.getChildBaseProps(baseDir, props).stream()
                .map(path -> path.toAbsolutePath().normalize())
                .collect(Collectors.toList());
        if (!declaredChildDirs.contains(childDir)) {
            if (!declaredChildDirs.isEmpty() && !BehaviorSettings.INSTANCE.forceMode) {
                List<String> declared = declaredChildDirs.stream()
                        .map(path -> baseDir.relativize(path).toString().replace('\\', '/'))
                        .collect(Collectors.toList());
                throw new JkException("No child base found at location %s. Declared child bases are %s. "
                        + "Use --force to only warn.", childBase, declared);
            }
            return baseResolution;
        }
        Engine childEngine = Engines.get(childDir);
        KBeanResolution childResolution = childEngine.resolveKBeans();
        AppendableClassloader.append(childEngine.getClasspathSetupResult().runClasspath);
        return childResolution;
    }

    private static void logRuntimeInfoBase(Engine engine, JkProperties props) {
        JkLog.info(TwoColumnsText.of(18, 150)
                .add("Default KBean", engine.resolveKBeans().defaultKbeanClassName)
                .toString());
        JkLog.info("Properties         :");
        JkLog.info(props.toColumnText(30, 90, !JkLog.isVerbose())
                .setMarginLeft(LIST_MARGIN)
                .setSeparator(" | ").toString());
        JkPathSequence cp = engine.getClasspathSetupResult().runClasspath;
        JkLog.info("Jeka Classpath     :");
        cp.forEach(entry -> JkLog.info(LIST_MARGIN + entry));
    }

    private static void logRuntimeInfoEngineCommands(KBeanAction.Container actionContainer) {
        JkLog.info("Command Line       :");
        JkLog.info(actionContainer.toColumnText()
                .setSeparator(" | ")
                .setMarginLeft(LIST_MARGIN)
                .toString());
    }

    private static void logOutro(long start) {
        if (LogSettings.INSTANCE.duration) {
            displayDuration(start);
        }
    }

    private static void handleGenericThrowable(Throwable t) {
        BusyIndicator.stop();
        JkLog.restoreToInitialState();
        String txt = CommandLine.Help.Ansi.AUTO.string("@|red ERROR: |@" + errorMessage(t));
        System.err.println(txt);
        if (isUndefinedReference(t)) {

            // A configuration error: --inspect would fail the same way, and it's not a bug
            System.err.println(undefinedReferenceHint(errorMessage(t)));
        } else {
            String suggestTxt = CommandLine.Help.Ansi.AUTO.string("You can investigate using @|yellow --verbose|@, " +
                    "@|yellow --debug|@, @|yellow --stacktrace|@, @|yellow --doc|@ , @|yellow --inspect|@ " +
                    "or @|yellow -ls=DEBUG|@ options.");
            System.err.println(suggestTxt);
            System.err.println("If this originates from a bug, please report the issue at: " +
                    "https://github.com/jeka-dev/jeka/issues");
        }

        if (shouldPrintExceptionDetails()) {
            printException(t);
        }
    }

    // Non-private for testing. jeka.local.properties doesn't see the values of the jeka.properties files.
    static String undefinedReferenceHint(String errorMessage) {
        if (errorMessage != null && errorMessage.contains(JkConstants.LOCAL_PROPERTIES_FILE + ")")) {
            return "Define it, as an environment variable, a -D option, in jeka.local.properties or in "
                    + "global.properties (the values of jeka.properties are not visible from jeka.local.properties), "
                    + "or remove the reference.";
        }
        return "Define it, as an environment variable, a -D option or in a property file, or remove the reference.";
    }

    // Non-private for testing. True for a '${...}' reference to an undefined property, as JkProperties reports it.
    static boolean isUndefinedReference(Throwable t) {
        for (Throwable current = t; current != null; current = current.getCause()) {
            String message = current.getMessage();
            if (current instanceof IllegalArgumentException && message != null
                    && message.matches("(?s)Property '.*' references '\\$\\{.*\\}' which is not defined.*")) {
                return true;
            }
        }
        return false;
    }

    // Non-private for testing
    static String errorMessage(Throwable t) {
        if (t.getMessage() != null) {
            String errClassName = (t instanceof Error) ? t.getClass().getName() + " " : "";
            return errClassName + t.getMessage();
        }

        // As ExceptionInInitializerError, which has no message but a cause
        String result = t.getClass().getName();
        Throwable cause = t.getCause();
        if (cause != null) {
            result = result + " caused by " + cause.getClass().getName()
                    + (cause.getMessage() == null ? "" : ": " + cause.getMessage());
        }
        return result;
    }

    private static boolean shouldPrintExceptionDetails() {
        return LogSettings.INSTANCE.verbose || LogSettings.INSTANCE.debug || LogSettings.INSTANCE.stackTrace;
    }

    private static void printException(Throwable e) {
        System.err.println();
        System.err.println("=============================== Stack Trace =============================================");
        e.printStackTrace(System.err);
        System.err.flush();
        System.err.println("=========================================================================================");
    }

    static void validateKBeanProps(JkProperties props, List<String> allKbeanClassNames) {
        Set<String> propNames = props.getAllStartingWith("@", false).keySet();
        for (String propName : propNames) {
            String beanName = propName.contains(".") ?
                    StringUtils.substringBeforeFirst(propName, ".") : propName;
            String kbeanClassName = allKbeanClassNames.stream()
                    .filter(kbeanClazz -> KBean.nameMatches(kbeanClazz, beanName))
                    .findFirst().orElse(null);
            if (kbeanClassName == null) {
                warnOrFailInStrictMode("Property '@" + propName + "' does not match to any KBean. " +
                        "Execute `jeka --doc' to see available KBeans.");
            } else if (propName.contains(".")) {
                String fieldName = StringUtils.substringAfterFirst(propName, ".");
                Class<? extends KBean> kbeanClass = JkClassLoader.ofCurrent().load(kbeanClassName);
                if (!JkBeanDescription.of(kbeanClass, true).isContainingField(fieldName)) {
                    warnOrFailInStrictMode("Property '@" + propName + "' does not match any field in "
                            + beanName + " KBean. Execute 'jeka " + beanName + ": --doc' to see available fields.");
                }
            }
        }
    }

    private static void warnOrFailInStrictMode(String msg) {
        if (BehaviorSettings.INSTANCE.strict) {
            throw new IllegalStateException(msg);
        }
        JkLog.warn(msg);
    }

   static boolean performDocKBean(Engine engine, String kbeanDoc) {
        KBeanResolution kBeanResolution = engine.getKbeanResolution();
        engine.getRunbase().setKbeanResolution(kBeanResolution);
        boolean isDefaultKBean = "-default-".equals(kbeanDoc) && kBeanResolution.defaultKbeanClassName != null;
        String kbean = isDefaultKBean ? kBeanResolution.defaultKbeanClassName : kbeanDoc;
        boolean found = PicocliHelp.printKBeanHelp(
                engine.resolveClassPaths().runClasspath,
                kBeanResolution.allKbeanClassNames,
                kbean,
                engine.getRunbase(),
                System.out);
        if (!found) {
            String msg = String.format("No KBean named '%s' found in classpath. Execute `%s` to see available KBeans.",
                    kbean, JkAnsi.colorize(JkAnsi.Color.YELLOW, "jeka --doc"));
            // Don't know why but printf() does not show anything here
            System.out.println(msg);
        }
        return found;
    }

    static boolean performDocMdKBean(Engine engine, String kbeanName) {
        if (StringUtils.isBlank(kbeanName)) {
            System.err.println("You must specify a KBean name as in 'jeka project: --doc-md'.");
            return false;
        }
        KBeanResolution kBeanResolution = engine.getKbeanResolution();
        engine.getRunbase().setKbeanResolution(kBeanResolution);
        String kbeanClassName = kBeanResolution.allKbeanClassNames.stream()
                .filter(clazzName -> KBean.nameMatches(clazzName, kbeanName))
                .findFirst().orElse(null);
        if (kbeanClassName == null) {
            System.err.printf("No KBean named '%s' found in classpath. Execute 'jeka --doc' to see available KBeans.%n",
                    kbeanName);
            return false;

        }
        ClassLoader classLoader = PicocliHelp.helpClassLoader(engine.resolveClassPaths().runClasspath);
        Class<? extends KBean> defaultKBeanClass = JkClassLoader.of(classLoader).load(kbeanClassName);
        String mdDoc = JkBeanDescription.of(defaultKBeanClass, false).toMdContent().toString();
        System.out.println(mdDoc);
        return true;
    }

    private static void logAllEnginesClasspath(Engine engine) {
        if (LogSettings.INSTANCE.debug) {
            List<Engine> engines = new ArrayList<>();
            engines.add(engine);
            engines.addAll(engine.getClasspathSetupResult().subEngines);
            for (Engine subEngine : engines) {
                JkLog.debug("Engine " + subEngine.baseDir);
                JkLog.debug("Run classpath:");
                JkLog.debug(subEngine.getClasspathSetupResult().runClasspath.toPathMultiLine("       "));
                JkLog.debug("KBean classpath:");
                JkLog.debug(subEngine.getClasspathSetupResult().kbeanClasspath.toPathMultiLine("       "));
                JkLog.debug("");
            }
        }
    }

}
