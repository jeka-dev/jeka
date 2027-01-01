---
description: "Build several modules together: lay them out, share settings and dependency versions, run commands on all modules, in parallel, or on one, and share build code."
---

# Multi-Module Builds

A multi-module build is a parent directory that declares child bases, each one a runbase with its own
`jeka.properties`. Commands run on the parent run on every child. The inheritance of properties is explained in
[Properties and Their Resolution](../concepts/properties.md#inheritance-between-directories).

## Lay Out the Modules

A multi-module project in JeKa consists of:

- A **parent directory** that contains the configuration and dependencies shared across all modules, and declares the location of **child modules**.
- Multiple **child modules**, which are independent or interdependent within the project.

Example:
```
project-root
├── jeka.properties
├── jeka-src (optional)
├── module-1
│   ├── jeka.properties
│   ├── jeka.project.deps
│   ├── src
│   │   ├── main
│   │   └── test
│   └── ...
├── module-2
│   ├── jeka.properties
│   ├── jeka.project.deps
│   ├── src
│   │   ├── main
│   │   └── test
│   └── ...
└── module-Xxxx ...
```
To be recognized as a parent project, the *jeka.properties* file must specify the `_jeka.child-bases` property 
indicating where the child modules are located.

You can set it as `_jeka.child-bases=module1, module2, ...` or `_jeka.child-bases=*`.  
If you use `*`, Jeka will scan child directories and include any with a Jeka structure.

It's also possible to use hierarchical structures such as:
```
parent-project
├── jeka.properties
├── jeka-src (optional)
├── core
│   ├── jeka.properties
│   ├── jeka.project.deps
│   ├── src
│   │   ├── main
│   │   └── test
│   └── ...
└─── plugins
     ├── jeka.properties
     ├── jeka.project.deps
     ├── plugin-common
     │   ├── jeka.project.deps
     │   ├── jeka.properties
     │   └── src
     ├── plugin-1
     │   ├── jeka.project.deps
     │   ├── jeka.properties
     │   └── src
     ├── plugin-2
     │   ├── jeka.project.deps
     │   ├── jeka.properties
     │   └── src
     └── ...
```

!!! warning
    Each intermediate directory must contain a *jeka.properties* file, even empty, as *plugins/jeka.properties* here. 
    Otherwise, inheritance stops there: *plugin-1* would get no property from the root, and would be published without the right version.

## Configure the Parent

```properties title="jeka.properties"
# Define Java version for all modules
jeka.java.version=21

# specify location of child modules
_jeka.child-bases=core, plugins/*

# Parent module does not contain a JVM project
_@project=off

# Common settings for child modules containing a JVM project
@project.compilation.compilerOptions=-parameters
@project.pack.javadocOptions=-notimestamp

# Enable Git-based versioning for Maven (needs a Git repository with at least one commit)
@maven.pub.gitVersioning.enable=true

# Parent module Maven-specific settings: publish a BOM listing the child modules
_@maven.pub.moduleId=dev.jeka:bom
_@maven.pub.parentBom=true
```

Child modules inherit the properties of the parent `jeka.properties`, except those prefixed with `_`.

## Configure a Child

```properties title="core/jeka.properties"
# The child module defines a JVM project with specific settings
@project=on
@project.pack.mainClass=dev.jeka.core.tool.Main
+@project.compilation.compilerOptions=-Xlint:none

# Module ID, required in every child when the parent publishes a BOM
@project.moduleId=dev.jeka:jeka-core
```

A property prefixed with `+` is appended to the inherited value: here, the compiler gets `-parameters -Xlint:none`.

## Run a Command on All Modules

When executing a JeKa command on a parent project, the specified actions are delegated to all child modules, then to the parent one.

If a module is not concerned with a given KBean, it should declare it in its `jeka.properties` file, as `@project=off`.

If we run the following command on the above example:

```shell
jeka project: pack maven: publish
```
This will first run the `project: pack` method on all child modules. Parent module won't execute these actions 
because it disables the `project` KBean (`_@project=off`).

Then the `maven: publish` action is invoked on all child modules and the parent module as it configures this KBean explicitly (`_@maven.pub.parentBom=true`).

If a child module is not concerned by a specific KBean, it should be explicitly disabled (e.g. `@maven=off`).
This could be the case if *plugin-common* should not be published as a Maven artifact.

## Run the Modules in Parallel

Add `--parallel` to run the child bases at the same time, one thread per processor:

```shell
jeka project: test pack --parallel
```

To set the number of threads, or to make it the default, set `jeka.parallel` in the parent `jeka.properties`
(`-Djeka.parallel=2` works too):

```properties title="jeka.properties"
jeka.parallel=2
```

- A child base starts once the child bases it depends on are done: the paths in its `jeka.project.deps`, and the
  runbases it injects with `@JkInject`. The parent runs last.
- Only the methods run in parallel: JeKa first initializes every child base in sequence. With several KBeans, as in
  `jeka project: pack maven: publish`, `project: pack` runs on all child bases, then `maven: publish`.
- `-cb=` works as without `--parallel`.
- When a child base fails, those not started yet are skipped, those running finish, and the build fails with the
  first error.

The log of each child base is printed as one block when it ends, with the usual style, including what its tests and
processes write to the console. On a terminal, one line shows the child bases running.

!!! warning
    Child bases running together share the JeKa JVM. Tests running in it (`@project.test.fork=false`) run one child
    base at a time; forked tests, the default, run in parallel. Code that changes the JVM state, as system
    properties or `System.setOut`, affects the other child bases. Output of threads a child base didn't create,
    as those of a shared pool, is printed outside its block.

## Run a Command on One Module

If you need to run some Jeka command for a child module, you have 2 options:

1. Use `-cb` (alias `--child-base`) option
   ```shell
   jeka -cb=plugins/plugin-1 project: test pack
   ```
   The value is a path relative to the parent, with `/` or `\` on any OS. If it is not a declared child base,
   the command fails; add `--force` to only get a warning.
   The command applies to the KBeans of the child, as when run from its directory, including KBeans
   defined only in its `jeka-src`.
   Give the KBeans of a child's `jeka-src` names the parent's `jeka-src` doesn't use: both share a classloader, so
   the child's class can't be loaded. `-cb=<child>` then fails, and a command run from the parent warns and runs
   the parent's KBean only:
   ```text
   KBean class Show is defined in the jeka-src of both '.' and 'module-a': they share a classloader, so the one of 'module-a' can't be loaded, and is not run there. Rename it.
   ```
   Running the command from the child directory (option 2) is not affected. JeKa 0.11.81 and older skip the child's
   KBean without a message.

2. Execute actions from child module directory:
   ```shell
   cd plugins/plugin-1
   jeka project: test pack
   ```
   This approach works well, but code in `jeka-src` declared in parent module won't be taken into account.

## Share Dependency Versions

In a multi-module project, we often need to define centrally the versions of the libraries we want to use across all
the modules.

Example:
```ini title="plugins/jeka.project.deps"
[version]
com.google.guava:guava:33.4.7-jre
org.projectlombok:lombok:1.18.38
org.junit:junit-bom:5.12.2@pom  # Use versions defined in this BOM
```

Child module `jeka.project.deps` files inherit the `version` section from the parent directory's `jeka.project.deps`, if present.

Module interdependency can be defined using the module's relative path.

```ini title="plugins/plugin-1/jeka.project.deps"
[compile]
../plugin-common 
com.google.guava:guava

[compile-only]
org.projectlombok:lombok

[processor]
org.projectlombok:lombok

[test]
org.junit.jupiter:junit-jupiter
org.junit.platform:junit-platform-launcher
```

A command on a module first compiles the modules it depends on, and updates their jar, when their sources changed. For the
modules producing a fat jar, or a Spring Boot one, this jar is a regular one until the next `project: pack`.

## Share Build Code between Modules

You may need to share build code between multiple modules.  
This is easy to do using the `@JkDep` annotation, which lets you import code from another module.

**Example:**

Let’s say there’s a central set of dependencies in the `jeka-src` folder of the `plugin-common` module.  
These dependencies can be defined as constants in a class, like a `PluginCommon` class, so they can be reused in other modules.

```java title="plugins/plugin-common/jeka-src/PluginCommon.java"
import dev.jeka.core.api.depmanagement.JkDependencySet;

class PluginCommon {

    static final JkDependencySet LOG_LIBS = JkDependencySet.of()
            .and("ch.qos.logback:logback-classic:1.5.18")
            .and("org.slf4j:slf4j-api:2.0.17");
    
}
```

We can reuse the code in `jeka-src` of plugin-1 module, for instance, as below:

```java title="plugins/plugin-1/jeka-src/Plugin1Custom.java"
import dev.jeka.core.api.depmanagement.JkDependencySet;
import dev.jeka.core.tool.JkDep;
import dev.jeka.core.tool.KBean;

@JkDep("../plugin-common")
class Plugin1Custom extends KBean {

    private JkDependencySet logLibs = PluginCommon.LOG_LIBS;
    
}
```
The specified path is relative to the module declaring the annotation.

## Call the KBeans of Other Modules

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
