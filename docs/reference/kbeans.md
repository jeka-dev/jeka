# KBeans

A KBean is a class that exposes commands and settings to the command line: see
[Core Concepts](../concepts/index.md#kbeans). This page lists the rules for writing them; to start, see
[Write a KBean or a Plugin](../how-to/write-kbean.md).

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

To add KBeans of other jars (plugins) to the classpath, see [Plugins](plugins.md).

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

See [Multi-Modules](../how-to/multi-module.md) for more details.
