# KBeans

_KBean_ is the central concept of the execution engine. _KBeans_ are classes with declared executable methods.  
There is only one _KBean_ instance per _KBean_ class in any given Jeka base directory.

_KBean_ classes share the following characteristics:

* They extend the `KBean` class.
* They may declare `public void` methods without arguments. All these methods can be invoked from the command line.
* They may declare `public` fields _(also known as KBean properties)_. These field values can be injected from the command line.  
  Additionally, they can have non-public fields annotated with `@JkDoc`.
* They must provide a no-argument constructor.
* They may override the `init()` method.
* They must be instantiated by the execution engine and not by user code.

## Simple Example

The following KBean exposes the `hello` and `bye` methods. The rendering can be configured 
through `name` and `uppercase` attributes.

```java title="jeka-src/Greeting.java"
import dev.jeka.core.tool.JkDoc;
import dev.jeka.core.tool.KBean;

@JkDoc("Displays greeting messages")
public class Greeting extends KBean {

    public String name = "Bob";

    @JkDoc("If true, the message is shown in upper case.")
    public boolean uppercase;

    @JkDoc("Prints a hello message.")
    public void hello() {
        System.out.println(formatMessage("Hello " + name + "!"));
    }
    
    public void bye() {
        System.out.println(formatMessage("Goodbye " + name + "!"));
    }

    private String formatMessage(String message) {
        return uppercase ? message.toUpperCase() : message;
    }
}
```
To execute a method from the command line, run the following example:
```bash
jeka hello name=Alice uppercase=true
```
To show help for this KBean, run:
```bash
jeka greeting: --doc
```
This will display:
```text
Displays greeting messages.

Fields
      name=<String>   No description.
                        Default: Bob
      uppercase       If true, the message is shown in upper case.
                        Default: false
Methods
  bye    No Description.
  hello  Prints a hello message.
```

## Location

KBeans can exist as source code in the local project *jeka-src* folder (at the root or in any package), or 
as a class in the JeKa classpath.

**Multiple KBeans in jeka-src**

Many KBeans may coexist in a single *jeka-src* directory. In this case, use KBean names to specify 
which bean to invoke, for example:

```bash
jeka greeting: hello bye other: foo
```
In the above example, three methods from two distinct KBeans are invoked.

**Classpath KBeans**

JeKa bundles a collection of KBeans for building projects, creating Docker images, performing Git operations, and more.

- [Project KBean](kbeans-project.md): The standard KBean for building JVM-based projects.
- [Base KBean](kbeans-base.md): For building simpler JVM-based projects without a standard Maven/Gradle layout.
- [Bundle KBean](kbeans-bundle.md): For creating self-contained applications and installers.
- [Maven KBean](kbeans-maven.md): For publishing artifacts to Maven repositories.
- [Docker KBean](kbeans-docker.md): For creating Docker images.
- [Native KBean](kbeans-native.md): For compiling code to native executables.
- [App KBean](kbeans-app.md): For installing/uninstalling applications locally. _(Admin KBean)_
- [Git KBean](kbeans-git.md): For performing Git operations.
- [IntelliJ KBean](kbeans-intellij.md): For generating IntelliJ IDEA project files.
- [Eclipse KBean](kbeans-eclipse.md): For generating Eclipse project files.
- [Setup KBean](kbeans-setup.md): For global JeKa configuration. _(Admin KBean)_

For example, running:
```bash
jeka project: compile
```
will compile the source code located in the `src/main/java` directory, using dependencies specified in the `jeka.project.deps` file.

To display the documentation for the `project` KBean, run:
```bash
jeka project: --doc
```

To list all available KBeans in the classpath, execute:
```bash
jeka --doc
```

**Admin KBeans**

_Admin KBeans_ are special KBeans designed to operate independently of the current project structure.
They run in _admin mode_, which means:

- No compilation of the *jeka-src* directory is performed
- No dependency resolution is executed
- No child modules are traversed in multi-module projects
- *jeka.properties* files are ignored. Only system properties, environment variables and *global.properties* are read.

JeKa automatically enters admin mode when at least one admin KBean is specified on the command line.

Currently, JeKa includes two admin KBeans:

- **app**: For installing, updating, and managing applications globally
- **setup**: For global JeKa configuration tasks

Examples:
```bash
# Install an application (runs in admin mode)
jeka app: install repo=cowsay@demo

# Configure global JeKa settings (runs in admin mode)
jeka setup: editGlobalProps
```

!!! note
    Do not mix admin KBeans with regular KBeans in a single command: regular KBeans would run in admin mode too,
    without `jeka-src` KBeans, child modules and *jeka.properties* settings. Execute them in separate commands.

KBeans can be added to the classpath like any third-party dependency.  
This can be done by setting the `jeka.classpath` property in the `jeka.properties` file as follows:
```properties
jeka.classpath=dev.jeka:springboot-plugin   dev.jeka:openapi-plugin:0.11.8-1
```

KBeans can also be included directly in the source code using the `@JkDep` annotation:
```java
import dev.jeka.core.tool.JkDep;
import dev.jeka.core.tool.KBean;

@JkDep("dev.jeka:springboot-plugin")
@JkDep("dev.jeka:openapi-plugin:0.11.8-1")
class Custom extends KBean {
}
```

Additionally, KBeans can be dynamically added from the command line like this:
```bash
jeka --classpath=dev.jeka:openapi-plugin:0.11.8-1 openapi: --doc
```

JeKa doesn't scan the jars of its classpath: each jar declares the KBeans it provides (see
[Declaring the KBeans of a Plugin](#declaring-the-kbeans-of-a-plugin)). The KBeans of `jeka-src` are found without
declaration.

!!! tip
    Execute `jeka --doc-plugins` to list the official plugins (coverage, SonarQube, Spring Boot, Kotlin...), with their
    KBean name, Maven coordinate and documentation URL. `jeka --doc` only lists the KBeans already on the classpath.
    The list comes from [official-plugins.properties](https://github.com/jeka-dev/jeka/blob/master/core/src/main/java/dev/jeka/core/tool/official-plugins.properties).

## Declaring the KBeans of a Plugin

A jar provides KBeans to JeKa only if it lists them in a `META-INF/jeka-kbeans` file. The format is the one of
`META-INF/services` files: UTF-8 text, one fully qualified class name per line; `#` starts a comment and blank lines
are ignored.

```text
# KBeans provided by this plugin
com.example.jeka.FooKBean
com.example.jeka.BarKBean
```

Put this file in the resources of the plugin: `src/main/resources/META-INF/jeka-kbeans` for a project with a Maven
layout, `jeka-src/META-INF/jeka-kbeans` for a plugin built with the `base` KBean. Plugins created with
`base: scaffold scaffold.kind=PLUGIN` or `project: scaffold scaffold.kind=PLUGIN` have it already.

- A KBean of a jar without this file is not found, even if the jar is on the JeKa classpath.
- A plugin can't replace a KBean of JeKa core: if a jar declares a KBean having the name of a core KBean (as
  `project`, `base` or `git`), JeKa fails and names the class and the jar.
- `FAT` and `SHADE` jars keep only the `META-INF/jeka-kbeans` of the packed project: the files of its dependencies
  are dropped, so that a plugin doesn't expose the KBeans of its dependencies.

!!! note
    Plugins built for JeKa versions that scanned the classpath have no `META-INF/jeka-kbeans` file: add it, and raise
    the lowest JeKa version the plugin is compatible with (`Jeka-Lowest-Compatible-Version`) to the first JeKa version
    reading it.

    The breaking versions file of a plugin (`Jeka-Breaking-Change-Url`) can't warn the users of such a release: JeKa
    checks the compatibility of a plugin when it creates one of its KBeans, and it never finds the KBeans of a jar
    without `META-INF/jeka-kbeans`. These users only get `No KBean found`, or a `WARN` for an `@<kbean>=on` property.

## Official Plugins

Official plugins are KBeans published on Maven Central, under the `dev.jeka` group. Add one to the classpath as shown above,
then activate its KBean in `jeka.properties` (e.g. `@jacoco=on`) or invoke it from the command line (e.g. `jacoco: --doc`).

Plugins released with JeKa take the version of the JeKa running them: no version is needed.

| KBean | Coordinate | Use |
|---|---|---|
| [`jacoco`](https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.jacoco) | `dev.jeka:jacoco-plugin` | Test code coverage with JaCoCo (HTML/XML reports). |
| [`sonarqube`](https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.sonarqube) | `dev.jeka:sonarqube-plugin` | Static analysis and quality gate with SonarQube. |
| [`springboot`](https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.springboot) | `dev.jeka:springboot-plugin` | Build Spring Boot applications (bootable jars, scaffolding). |
| [`kotlin`](https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.kotlin) | `dev.jeka:kotlin-plugin` | Compile Kotlin sources in a project. |
| [`nodeJs`](https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.nodejs) | `dev.jeka:nodejs-plugin` | Build and test a Node.js application inside a project. |
| [`protobuf`](https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.protobuf) | `dev.jeka:protobuf-plugin` | Compile Protocol Buffers (.proto) files. |
| [`nexus`](https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.nexus) | `dev.jeka:nexus-plugin` | Close and release staging repositories on Nexus (OSSRH) after publishing. |
| [`centralportal`](https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.centralportal) | `dev.jeka:centralportal-plugin` | Publish to Maven Central via Central Portal. |
| [`gradle`](https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.gradle) | `dev.jeka:gradle-plugin` | Run Gradle builds from JeKa, as the `maven` KBean does for Maven. |
| [`jib`](https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.jib) | `dev.jeka:jib-plugin` | Build container images without a Docker daemon, with Jib (registry, Docker or tar file). |
| [`osgi`](https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.osgi) | `dev.jeka:osgi-plugin` | Make the jar an OSGi bundle: bundle headers computed with bnd. |

Plugins maintained in their own repository need a version, as `dev.jeka:openapi-plugin:<version>`:

| KBean | Coordinate | Use |
|---|---|---|
| [`openapi`](https://github.com/jeka-dev/openapi-plugin) | `dev.jeka:openapi-plugin` | Generate code from OpenAPI definitions. |
| [`javafx`](https://github.com/jeka-dev/javafx-plugin) | `dev.jeka:javafx-plugin` | Build and run JavaFX applications. |
| [`findbugs`](https://github.com/jeka-dev/findbugs-plugin) | `dev.jeka:findbugs-plugin` | Run SpotBugs static analysis on compiled bytecode. |
| [`checkstyle`](https://github.com/jeka-dev/checkstyle-plugin) | `dev.jeka:checkstyle-plugin` | Check Java code style with Checkstyle (XML/HTML reports, violation threshold). |
| [`pitest`](https://github.com/jeka-dev/pitest-plugin) | `dev.jeka:pitest-plugin` | Mutation testing with PIT (pitest), with mutation score and coverage thresholds. |

`jeka --doc-plugins` prints the same list, and marks the plugins already on the classpath.

## KBean Methods

A _KBean method_ is a specific method defined in a KBean class, designed to be executable from the command line interface. For successful recognition as a _command_, the method must adhere to the following criteria:

* It must be designated as `public`.
* It must be an instance method, not static or abstract.
* It must not require any arguments upon invocation.
* It must not return any value, as indicated by a `void` return type.

## KBean Fields

A _KBean field_ is a `public` instance field of a KBean class. Its value can be injected from the command line or from a property file.  
Additionally, it can be a non-public field annotated with `@JkDoc`.

Fields can be annotated with `@JkPropValue("my.prop.name")` to inject the value of a _property_ into the field.

We can also inject value using `jeka.properties` file.

The accepted field types are listed [here](https://picocli.info/#_built_in_types).

On the command line, a value is set with `name=value`, e.g. `project: version=1.0`. A boolean field without value
is set to `true`: `project: test.skip` is the same as `project: test.skip=true`.

_KBean fields_ can also represent nested composite objects. See the example in the `ProjectKBean#pack` [field](https://github.com/jeka-dev/jeka/blob/master/core/src/main/java/dev/jeka/core/tool/builtins/project/ProjectKBean.java).

## Naming KBeans

To be referenced conveniently, _KBeans_ can be identified by specific names. For any given _KBean_ class, the accepted names are:

1. Fully qualified class name.
2. Uncapitalized simple class name (e.g., `myBuild` matches `org.example.MyBuild`).
3. Uncapitalized simple class name without the `KBean` suffix (e.g., `project` matches `dev.jeka.core.tool.builtins.project.ProjectKBean`).

!!! tip
    Execute `jeka --doc` at the root of a project to display the _KBeans_ available on the _Jeka classpath_.

## Document KBeans

_KBean_ classes, methods, and attributes can include the `@JkDoc` annotation to provide self-documentation.  
The text from these annotations is displayed when running the command:
```shell
jeka <kbeanName>: --doc
```
To display documentation for the default KBean, simply run:
```shell
jeka --doc
```

Use the `@JkDocUrl` annotation to indicate that a KBean has online documentation.
This URL will be displayed in the output of the `--doc` command.

To document your KBean, you can use the following command:
```shell
jeka <kbeanName>: --doc-md
```
This command generates a markdown-formatted document of the specified KBean.
You can copy and paste the output directly into your online documentation.

## Invoke KBeans

### From the Command Line

_KBean_ methods can be executed directly from the command line using the syntax:

```shell
jeka <kbeanName>: [methodName...] [attributeName=xxx...]
```

**Example:** 
```shell
jeka project: info pack test.fork=false pack.jarType=FAT sonarqube: run
```

You can call multiple methods and set multiple fields in a single command.
    

### From IntelliJ Jeka Plugin

The [IntelliJ Jeka Plugin](https://plugins.jetbrains.com/plugin/24505-jeka) enables invoking KBean methods directly from the IDE, 
either from the code editor or the project explorer tool window.

### From a Plain IDE Setup

_KBean_ methods can also be launched or debugged in an IDE by invoking the `dev.jeka.core.tool.Main` method and passing the corresponding command-line arguments.

**Example:**  
Invoking the `dev.jeka.core.tool.Main` method with arguments `project:` and `compile` will instantiate the `ProjectKBean` class and invoke its `compile` method.

!!! warning
    Ensure that the _main_ method is launched with the **module directory** set as the **working directory**.  
    In IntelliJ, the default working directory is the _project directory_, which may cause issues.

    To update IntelliJ defaults:  
    - Navigate to **Run | Edit Configurations... | Application | Working Directory**  
    - Set the value to `$MODULE_DIR$`.


## Default KBean

When invoking Kbean methods or fields, we generally specify to which KBean this applies:

Examples:
```shell
jeka project: pack
jeka myBean: foo bar=1
```

If the target KBean is the *default KBean*, then we don't need to mention the KBean name.

By default, the *default KBean* is the first KBean found in *jeka-src* dir: root classes come first, then those in packages, in alphabetical order. For instance, if you have a single KBean 
`MyBean` in *jeka-src*, then you can invoke directly the methods and fields as following:
```shell
jeka foo bar=1
```
If you need to invoke methods of other KBean, in between, you can use the `:` symbol as:
```shell
jeka project: pack : foo bar=1
```
The above example invokes the `ProjectKBean#pack` method, then the  `MyBean#foo` method.

You can select a specific default KBean, by setting the following property in *jeka.properties* or as command-line argument:
```properties
jeka.kbean.default=project
```

You can also mention the default KBean using `--kbean=` option.

The default KBean always participates in the runbase initialisation.

Project builds frequently use this setting, as it shortens the command line and encourages using the standard 
`ProjectKBean` methods.

## KBean Initialization

During startup, JeKa initializes these KBeans:

- The default KBean
- KBeans specified with `@myKbean=on` in *jeka.properties*

After identifying these initial KBeans, JeKa performs a discovery phase to find additional KBeans that need initialization:

- KBeans referenced as parameters in methods annotated with `@JkPostInit(required = true)`
- KBeans returned by static methods annotated with `@JkRequire`

This discovery mechanism allows dynamic addition of KBeans to the initialization list.

**Example:**

If you have a `Custom` KBean located in the *jeka-src* directory, its class will be inspected under two conditions:

1. It is set as the default KBean
2. It is enabled with `@custom=on` in the *jeka.properties* file

Then it will be inspected to discover other KBeans to initialize.

```java
import dev.jeka.core.tool.JkPostInit;
import dev.jeka.core.tool.JkRequire;
import dev.jeka.core.tool.JkRunbase;
import dev.jeka.core.tool.KBean;
import dev.jeka.core.tool.builtins.tooling.maven.MavenKBean;

class Custom extends KBean {

    @JkRequire
    private static Class<? extends KBean> require(JkRunbase runbase) {
        return runbase.getBuildableKBeanClass();
    }

    @JkPostInit(required = true)
    private void postInit(MavenKBean mavenKBean) {
    }
}
```

In this example, the `MavenKBean` will be included in the initialized KBeans.

The `require(JkRunbase)` method will be invoked to know which KBean should be initialized too (either [`ProjectKBean`](kbeans-project.md) or [`BaseKBean`](kbeans-base.md).)


## Invoke KBean from another KBean

### Using @JkInject

```java title="jeka-src/Build.java"
import dev.jeka.core.tool.JkDoc;
import dev.jeka.core.tool.JkInject;
import dev.jeka.core.tool.KBean;
import dev.jeka.core.tool.builtins.project.ProjectKBean;
import dev.jeka.core.tool.builtins.tooling.maven.MavenKBean;

@JkDoc("A simple example to illustrate KBean concept.")
class Build extends KBean {

    @JkInject
    private ProjectKBean projectKBean;
    
    @JkInject
    private MavenKBean mavenKBean;

    @JkDoc("Clean, compile, test, create jar files, and publish them.")
    public void packPublish() {
        projectKBean.clean();
        projectKBean.test();
        projectKBean.pack();
        mavenKBean.publishLocal();
    }

}
```
Both `ProjectKBean` and `MavenKBean` are created and injected into the `Build` KBean during initialization.

Publishing needs a module ID and a version. Set them, then run `jeka build: packPublish`:
```properties title="jeka.properties"
@project.moduleId=org.example:my-lib
@project.version=1.0.0-SNAPSHOT
```

### Using #load and #find methods

As we saw earlier, you can dynamically retrieve a `KBean` using the `KBean#load(Class)` method.  
This method forces the initialization of the `KBean` if it is not already present.  
It is useful when you need a specific `KBean` only within certain methods.

```java
import dev.jeka.core.tool.JkDoc;
import dev.jeka.core.tool.builtins.tooling.nativ.NativeKBean;

@JkDoc("Compiles application to native executable")
public void createNativeExec() {
    load(NativeKBean.class).compile();
}

```

On the other hand, the `KBean#find(Class)` method returns an `Optional<? extends KBean>`,  
which is empty if the specified `KBean` is not initialized.  
This is helpful for performing conditional tasks based on the presence of a `KBean`.

```java
import dev.jeka.core.tool.builtins.tooling.docker.DockerKBean;

public void cleanup() {
    find(DockerKBean.class).ifPresent(dockerKBean -> {
        // Do something
    });
}
```

## Configure a Kbean from another KBean.

Whether you want to create a JeKa plugin or simply configure a build, the approach is the same: 
create a `KBean` and configure an existing one.

For example, to configure a build, you can create a `Build` class as follows:

```java title="jeka-src/Build.java"
import dev.jeka.core.api.depmanagement.JkTransitivity;
import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.api.testing.JkTestProcessor;
import dev.jeka.core.tool.JkPostInit;
import dev.jeka.core.tool.JkPreInit;
import dev.jeka.core.tool.KBean;
import dev.jeka.core.tool.builtins.project.ProjectKBean;
import dev.jeka.core.tool.builtins.tooling.maven.MavenKBean;

class Build extends KBean {

    public boolean skipIT;

    @JkPreInit
    private static void preInit(ProjectKBean projectKBean) {
        projectKBean.test.progress = JkTestProcessor.JkProgressStyle.PLAIN;
    }

    @JkPostInit(required = true)
    private void postInit(ProjectKBean projectKBean) {
        JkProject project = projectKBean.project;
        project.flatFacade.dependencies.compile
                .add("com.google.guava:guava:33.3.1-jre")
                .add("org.openjfx:javafx-base:21");
        project.flatFacade.dependencies.test
                .add("org.junit.jupiter:junit-jupiter:5.8.1");
        project.flatFacade
                .addTestExcludeSuffixIf(skipIT, "IT");
    }

    @JkPostInit
    private void postInit(MavenKBean mavenKBean) {

        // Customize the published pom dependencies
        mavenKBean.getPublication().customizeDependencies(deps -> deps
                .withTransitivity("com.google.guava:guava", JkTransitivity.RUNTIME)
                .minus("org.openjfx:javafx-base")
        );
    }

}
```
This KBean defines a `Build` class that customizes the `project` and `maven` KBeans. 

### Pre-initialize KBeans

The `preInit` methods are invoked before the KBean is instantiated; therefore, they must be declared as `static`.  
These methods are applied to the target KBean immediately after it is instantiated but before it is initialized.  
This means they are executed prior to the injection of properties or command-line values.

The sole purpose of `preInit` methods is to provide default values, which can later be overridden by properties or command-line arguments.  
They should not perform further configuration, as the target KBean has not yet been fully initialized when these methods are invoked.

### Post-initialize KBeans

The `postInit` methods are invoked only if their respective `KBean` is fully initialized. 
This occurs after its properties and command-line values have been injected, and its `init()` method has been executed.

As they run last, values set in `postInit` methods win over properties and command-line values. Use `preInit` for values 
that the user should be able to override.

The `required = true` attribute means that the KBean project must be instantiated by JeKa, if not already setup.

For example, when executing `jeka project: pack`, the `ProjectKBean` will be initialized with the settings provided by 
command-line arguments and `@project...=` properties defined in the *jeka.properties* file. 
The instance will then be passed to the `postInit` method before invoking the `pack` method.

When executing `jeka maven: publish`, the `project` KBean will be implicitly loaded and configured, 
followed by the same process for the `maven` KBean, before invoking the `publish` method.

## Lifecycle

Before Kbean methods are executed, Kbeans are configured as described in the detailed sequence:

```mermaid
sequenceDiagram
    participant RB as Run Base
    participant IN as Init class resolver
    participant IT as Instantiater
    participant KB as KBean
    participant PR as Pre-initializer
    participant PO as Post-initializer
    participant RK as Registered KBeans

    RB->>IN:  Discover classes to init
    RB->>PR:  Register pre-init methods
    RB->>IT:  Instantiate classes to init
    IT->>KB:  New
    IT->>RK:  Register Kbean instance
    IT->>PR:  Pre-initialise KBean
    IT->>KB:  Inject fields annotated with @JkInject
    IT->>KB:  Inject values from properties
    IT->>KB:  Inject values from Command-line
    IT->>KB:  Init()
    IT->>PO:  Register KBean post-init methods
    RB->>PO:  Post-initialize all initialized KBeans
```

### Post initialisation.

Once all the KBeans have been initialized, KBean methods can invoke already initialized KBeans or load extra ones.

```mermaid
sequenceDiagram
    participant AK as A KBean
    participant RB as Run Base
    participant IT as Instantiater
    participant KB as KBean
    participant PR as Pre-initializer
    participant PO as Post-initializer
    participant RK as Registered KBeans

    AK->>RB:  Load a KBean 
    RB->>RK:  Find if KBean is already instantiated
    RB-->>AK:  Returns Kbean instance if found
    RB->>IT:  Initialise KBean
    IT->>RK:  Register KBean
    RB->>PO:  Register KBean post-init methods
    RB->>PO:  Post-initialize all initialized KBeans
    RB-->>AK: done
```

```mermaid
classDiagram
    class JkRunBase {
        +Path baseDir
        +KBean initKBean
        +KBean defaultKBean
        +JkProperties properties
        +List dependencies
  
        +KBean load()
        +KBean find()
        +List getKBeans()
        
    }

    class KBean {
        +JkRunbase runbase
    }

    JkRunBase "1" <--> "0..*" KBean
    JkRunBase --> "0..*" BaseDir: Imported Base Dirs (multi-modules)

    note for JkRunBase "There is only one JkRunBase per base folder.<br/>The base folder is the project root.<br/>In multi-module projects, usually one JkRunBase exists per module."
    note for BaseDir "This class doesn’t exist. It represents the base directory <br/>of another runbase in a multi-module project."

```



## Multi-Project setup

In multi-module projects, use `@JkInject` with the relative path of a module to access its KBeans.

```java
import dev.jeka.core.tool.JkDoc;
import dev.jeka.core.tool.JkInject;
import dev.jeka.core.tool.KBean;
import dev.jeka.core.tool.builtins.project.ProjectKBean;
import dev.jeka.core.tool.builtins.tooling.maven.MavenKBean;

import java.util.List;

@JkDoc("A simple example to illustrate KBean concept.")
public class MasterBuild extends KBean {

    @JkInject("./foo")
    ProjectKBean fooProject;

    @JkInject("./bar")
    ProjectKBean barProject;

    @JkDoc("For all sub-modules: clean, compile, create jar files, and publish them.")
    public void buildAll() {
        List.of(fooProject, barProject).forEach(projectKBean -> {
            projectKBean.clean();
            projectKBean.pack();
            MavenKBean mavenKBean = projectKBean.load(MavenKBean.class);
            mavenKBean.publishLocal();
        });
    }
}
```
In this example, JeKa initializes KBeans from the sub-modules *./foo* and *./bar*, then injects them into the `MasterBuild` KBean.

!!! tip
    Ensure that the imported _KBean_ uses `KBean#getBaseDir` for handling file paths. This practice ensures safe execution from any working directory.

We can create or load a KBean on the fly using the `KBean#load` method.
This means we only need to declare one KBean per sub-module.

Another option is to inject `JkRunbase` and make all calls through it:

```java
import dev.jeka.core.tool.JkDoc;
import dev.jeka.core.tool.JkInject;
import dev.jeka.core.tool.JkRunbase;
import dev.jeka.core.tool.KBean;
import dev.jeka.core.tool.builtins.project.ProjectKBean;
import dev.jeka.core.tool.builtins.tooling.maven.MavenKBean;

import java.util.List;

@JkDoc("A simple example to illustrate KBean concept.")
public class MasterBuild extends KBean {

    @JkInject("./foo")
    JkRunbase foo;

    @JkInject("./bar")
    JkRunbase bar;

    @JkDoc("For all sub-modules: clean, compile, create jar files, and publish them.")
    public void buildAll() {
        List.of(foo, bar).forEach(runbase -> {
            ProjectKBean projectKBean = runbase.load(ProjectKBean.class);
            projectKBean.clean();
            projectKBean.pack();
            MavenKBean mavenKBean = runbase.load(MavenKBean.class);
            mavenKBean.publishLocal();
        });
    }
}
```

When the parent declares its modules with `_jeka.child-bases`, use `JkRunbase#loadChildren` to get the KBeans of all child modules:

```java
import dev.jeka.core.tool.JkDoc;
import dev.jeka.core.tool.builtins.project.ProjectKBean;
import dev.jeka.core.tool.builtins.tooling.maven.MavenKBean;

@JkDoc("For all child modules: compile, create jar files, and publish them.")
public void buildAll() {
    getRunbase().loadChildren(ProjectKBean.class).forEach(ProjectKBean::pack);
    getRunbase().loadChildren(MavenKBean.class).forEach(MavenKBean::publish);
}
```
`JkRunbase#findChildren` does the same, limited to the child modules where the KBean is already initialized.

After changing injected modules, run `jeka intellij: sync` or `jeka eclipse: sync` to refresh IDE metadata.

See [Multi-Modules](multi-modules.md) for more details.
