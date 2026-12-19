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

package dev.jeka.core.api.java;

import dev.jeka.core.api.file.JkPathSequence;
import dev.jeka.core.api.system.JkAbstractProcess;
import dev.jeka.core.internal.utils.AssertUtils;
import dev.jeka.core.internal.utils.PathUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Properties;


/**
 * Offers a fluent interface for launching Java processes. By default, the <code>java</code> command of the
 * running JDK is used. The proxy system properties of the running JVM are passed to the process.
 *
 * @author Jerome Angibaud
 * <p>
 * Mutable: a build-structure object, configured in place with its <code>set…</code> and <code>add…</code> methods,
 * which return this object (see {@linkplain dev.jeka.core.api the rule of the API}).
 */
public class JkJavaProcess extends JkAbstractProcess<JkJavaProcess> {

    /**
     * Home directory of the running JDK.
     */
    public static final Path CURRENT_JAVA_HOME = Paths.get(System.getProperty("java.home"));

    /**
     * Directory holding the executables of the running JDK.
     */
    public static final Path CURRENT_JAVA_EXEC_DIR = CURRENT_JAVA_HOME.resolve("bin");

    private static final List<String> PROXY_PROPS = List.of(
            "http.proxyHost",
            "http.proxyPort",
            "https.proxyHost",
            "https.proxyPort",
            "http.nonProxyHosts",
            "java.net.useSystemProxies");

    private boolean inheritSystemProperties = false;

    /**
     * Creates a process running the <code>java</code> command of the running JDK, with no argument.
     */
    protected JkJavaProcess() {
        super();
        this.addParams(CURRENT_JAVA_EXEC_DIR.resolve("java").toString());
    }

    /**
     * Creates a copy of the specified process.
     */
    protected JkJavaProcess(JkJavaProcess other) {
        super(other);
        this.inheritSystemProperties = other.inheritSystemProperties;
    }

    private JkJavaProcess setJdkHome(Path jdkHome) {
        this.removeParam(CURRENT_JAVA_EXEC_DIR.resolve("java").toString());
        this.addParamsAt(0, jdkHome.resolve("bin").resolve("java").toString());
        return this;
    }

    /**
     * Creates a process launching the current JDK java command on the specified class.
     */
    public static JkJavaProcess ofJava(String className) {
        AssertUtils.argument(className != null, "className cannot be null");
        return new JkJavaProcess().addParams(className);
    }

    /**
     * Creates a process launching the java command of the specified JDK on the specified class.
     */
    public static JkJavaProcess ofJavaFromJdk(Path jdkHome, String className) {
        AssertUtils.argument(className != null, "className cannot be null");
        return new JkJavaProcess()
                .setJdkHome(jdkHome)
                .addParams(className);
    }

    /**
     * Creates a process launching the current JDK java command to execute the specified jar.
     * @param className The main class to run, or <code>null</code> to use the one declared in the jar manifest.
     */
    public static JkJavaProcess ofJavaJar(Path jar, String className) {
        return new JkJavaProcess().addParams("-jar", jar.toString(), className);
    }

    /**
     * Creates a process executing the specified jar with the java command of the specified Java home.
     * @param className The main class to run, or <code>null</code> to use the one declared in the jar manifest.
     */
    public static JkJavaProcess ofJavaJarFromJdk(Path javaHome, Path jar, String className) {
        return new JkJavaProcess()
                .setJdkHome(javaHome)
                .addParams("-jar", jar.toString(), className);
    }

    /**
     * Creates a process launching the current JDK java command to execute the specified jar.
     * This method assumes that a main method is specified in the jar manifest.
     */
    public static JkJavaProcess ofJavaJar(Path jar) {
        return ofJavaJar(jar, (String) null);
    }

    /**
     * Creates a process executing the specified jar with the java command of the specified JDK home.
     * The main class is the one declared in the jar manifest.
     *
     * @param jdkHomeDir the home directory of the JDK running the jar
     * @param jar     the jar to execute
     */
    public static JkJavaProcess ofJavaJarFromJdk(Path jdkHomeDir, Path jar) {
        return ofJavaJarFromJdk(jdkHomeDir, jar, null);
    }

    /**
     * Adds the specified Java agent to the command line.
     * @param agentOption The options passed to the agent. Can be <code>null</code>.
     * @throws IllegalArgumentException if the agent file does not exist or is a directory.
     */
    public JkJavaProcess addAgent(Path agentLib, String agentOption) {
        AssertUtils.argument(agentLib != null,"agentLib can't be null.");
        AssertUtils.argument(Files.exists(agentLib),"%s", "agentLib " + agentLib + " not found.");
        AssertUtils.argument(Files.isRegularFile(agentLib),"%s", "agentLib "
                + agentLib + " is a directory, should be a file.");
        // Absolute: the process may run in another working folder
        String arg = "-javaagent:" + agentLib.toAbsolutePath().normalize();
        if (agentOption != null) {
            arg = arg + "=" + agentOption;
        }
        return addParamsAt(1, arg);
    }

    /**
     * Adds the specified Java options to the command line.
     * Java options are the parameters placed before the class (or jar) to run, such as <code>-Xmx1g</code>.
     */
    public JkJavaProcess addJavaOptions(Collection<String> options) {
        return addParamsAt(1, options);
    }

    /**
     * Adds the specified Java options to the command line if the given condition is true.
     * @see #addJavaOptions(Collection)
     */
    public JkJavaProcess addJavaOptionsIf(boolean condition, String... options) {
        if (condition) {
            return addJavaOptions(options);
        }
        return this;
    }

    /**
     * Adds the specified java options to the command line.
     * @see #addJavaOptions(Collection)
     */
    public JkJavaProcess addJavaOptions(String... options) {
        return this.addJavaOptions(Arrays.asList(options));
    }

    /**
     * Adds the <code>-cp</code> option with the specified classpath.
     */
    public JkJavaProcess setClasspath(Iterable<Path> paths) {
        if (paths == null) {
            throw new IllegalArgumentException("Classpath can't be null.");
        }
        final JkPathSequence classpath = JkPathSequence.of(PathUtils.disambiguate(paths));
        return this.addJavaOptions("-cp", classpath.toPath());
    }

    /**
     * Adds a system property (<code>-Dkey=value</code>) to the command line.
     */
    public JkJavaProcess addSystemProperty(String key, String value) {
        addParamsAt(1, "-D" + key + "=" + value);
        return this;
    }

    /**
     * Sets whether the process inherits the system properties of the running JVM. Properties already
     * passed explicitly are not overridden.
     */
    public JkJavaProcess setInheritSystemProperties(boolean inheritSystemProperties) {
        this.inheritSystemProperties = inheritSystemProperties;
        return this;
    }

    /**
     * Returns a copy of this process.
     */
    @Override
    public JkJavaProcess copy() {
        return new JkJavaProcess(this)
                .setInheritSystemProperties(this.inheritSystemProperties);
    }

    @Override
    protected void customizeCommand() {
        Properties props = System.getProperties();
        for (Object key : props.keySet()) {
            String name = (String) key;
            String prefix = "-D" + name + "=";
            if (getParams().stream().anyMatch(parameter -> parameter.startsWith(prefix))) {
                continue;
            }
            if (inheritSystemProperties || PROXY_PROPS.contains(name)) {
                this.addSystemProperty(name, props.getProperty(name));
            }
        }
    }

}
