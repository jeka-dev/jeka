---
description: "Write a KBean, document it, run and debug it from the IDE, package KBeans as a plugin others add to their classpath, and share build conventions across projects."
---

# Write a KBean or a Plugin

A KBean is a Java class extending `KBean` (see [Core Concepts](../concepts/index.md#kbeans)); a plugin is a jar of
KBeans that builds add to their classpath. The rules for methods, fields and names are in the
[KBeans reference](../reference/kbeans.md).

## Write a KBean

Put the class in `jeka-src`. Public void methods without arguments are commands, public fields are settings, and
`@JkDoc` documents both:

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

```bash
jeka greeting: hello name=Alice uppercase=true
```

```text
HELLO ALICE!
```

A boolean field given without value is set to `true`: `uppercase` alone is the same as `uppercase=true`.

## Document It

`jeka greeting: --doc` shows the `@JkDoc` texts:

```text
KBean greeting: Greeting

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

`jeka greeting: --doc-md` prints the same as Markdown, to paste into a README. `@JkDocUrl` on the class adds a link to
online documentation in the output of `--doc`.

## Run or Debug a KBean from the IDE

_KBean_ methods can also be launched or debugged in an IDE by invoking the `dev.jeka.core.tool.Main` method and passing the corresponding command-line arguments.

**Example:**  
Invoking the `dev.jeka.core.tool.Main` method with arguments `project:` and `compile` will instantiate the `ProjectKBean` class and invoke its `compile` method.

!!! warning
    Ensure that the _main_ method is launched with the **module directory** set as the **working directory**.  
    In IntelliJ, the default working directory is the _project directory_, which may cause issues.

    To update IntelliJ defaults:  
    - Navigate to **Run | Edit Configurations... | Application | Working Directory**  
    - Set the value to `$MODULE_DIR$`.

With the [JeKa plugin for IntelliJ](https://plugins.jetbrains.com/plugin/24505-jeka), run or debug KBean methods from
the editor gutter instead.

## Create a Plugin

A plugin is a library: build it in jeka-src mode or project mode. Generate one with:

```bash
jeka jekasrc: scaffold scaffold.kind=PLUGIN       # or 'project: scaffold scaffold.kind=PLUGIN'
```

```text
.
├── jeka-src
│   ├── org/example/MyPlugin.java    <- The KBean of the plugin
│   ├── META-INF/jeka-kbeans         <- Declares the KBeans of the plugin
│   └── _dev                         <- Build and sample code, never in the plugin JAR
│       ├── Custom.java              <- Module id, version, compatible JeKa versions
│       └── samples/Sample1.java
└── jeka.properties
```

The scaffolded `_dev/Custom.java` sets the module id and the version, in Java: there, `@jekasrc.moduleId` in
`jeka.properties` would be overridden. The version, `<JeKa version>-0`, is not a SNAPSHOT: publishing it a second
time fails.

With `project: scaffold scaffold.kind=PLUGIN`, the KBean is `src/main/java/your/basepackage/XxxxxKBean.java`,
`META-INF/jeka-kbeans` is in `src/main/resources`, and `jeka-src/Custom.java` sets the module id and a SNAPSHOT
version with `project.setModuleId("your.org:plugin-name").setVersion("0.0.1-SNAPSHOT")`. It also creates
`jeka.project.deps` and `breaking_versions.txt`. `jeka-src/Custom.java` puts the JeKa JAR on the compile classpath,
as a file: it is not written to the POM, so don't declare `jeka-core` in `jeka.project.deps`. In the steps below, edit `jeka-src/Custom.java`, and publish with
`jeka project: pack maven: publishLocal`.

To try the plugin from another project, before publishing it to a remote repository:

1. The scaffolded `MyPlugin` has no command yet. Add one to `jeka-src/org/example/MyPlugin.java`:
   ```java
   public void hi() {
       System.out.println("Hi from my plugin");
   }
   ```
2. In `jeka-src/_dev/Custom.java`, set your module id and a SNAPSHOT version:
   ```java
   jekasrcKBean.setModuleId("org.example:my-plugin");
   jekasrcKBean.setVersion("1.0.0-SNAPSHOT");
   ```
3. Publish it in the JeKa local repository:
   ```bash
   jeka jekasrc: pack maven: publishLocal
   ```
4. In the other project, add it to the classpath. The JeKa local repository is searched by default:
   ```properties title="jeka.properties"
   jeka.classpath=org.example:my-plugin:1.0.0-SNAPSHOT
   # At least the jeka.java.version of the plugin project
   jeka.java.version=25
   ```
   Then `jeka myPlugin: --doc` lists `hi`, and `jeka myPlugin: hi` runs it.

The plugin is compiled for the `jeka.java.version` of the plugin project: a project running JeKa on an older JDK fails
with `UnsupportedClassVersionError`, on every command. Set, in that project, a `jeka.java.version` at least as high as
the plugin's, as above, or build the plugin with a lower `jeka.java.version`.

To publish it for others, see [Package and Publish](publish.md). Users then add it with
`jeka.classpath=<group>:<name>:<version>`.

## Share Build Conventions

A plugin can hold the build conventions of your organization, and the steps of its pipeline, so that each project
gets them without copying build code. Write a KBean that configures the other KBeans, with `@JkPreInit` and
`@JkPostInit` methods (see [KBean Lifecycle](../concepts/kbean-lifecycle.md)), and brings the plugins it needs with
`@JkDep`:

```java title="jeka-src/org/acme/Convention.java"
@JkDep("dev.jeka:springboot-plugin")
@JkDep("dev.jeka:jacoco-plugin")
public class Convention extends KBean {

    @JkPreInit
    private static void preInit(ProjectKBean projectKBean) {
        projectKBean.gitVersioning.enable = true;
    }

    @JkPostInit
    private void postInit(ProjectKBean projectKBean) {
        projectKBean.project.e2eTest.add("smoke-test", this::smokeTest);
    }

    private void smokeTest() {
        // ...
    }
}
```

Publish it as any plugin ([Create a Plugin](#create-a-plugin)). A project then adopts the conventions with two lines:

```properties title="jeka.properties"
jeka.classpath=org.acme:build-conventions:1.0.0
@convention=on
```

`@convention=on` initializes the KBean on every run, so that its methods configure the build before any command runs.
A convention compiled with a JeKa version brings the plugins of that version: publish one release of it per JeKa
version your projects use.

Examples: [demo-build-conventions](https://github.com/jeka-dev/demo-build-conventions) defines a convention for
Spring Boot applications with a ReactJS front-end, SonarQube analysis and end-to-end tests, and
[demo-build-conventions-consumer](https://github.com/jeka-dev/demo-build-conventions-consumer) is a project that uses
it.

## Declare the KBeans of a Plugin

A jar provides KBeans to JeKa only if it lists them in a `META-INF/jeka-kbeans` file. The format is the one of
`META-INF/services` files: UTF-8 text, one fully qualified class name per line; `#` starts a comment and blank lines
are ignored.

```text
# KBeans provided by this plugin
com.example.jeka.FooKBean
com.example.jeka.BarKBean
```

Put this file in the resources of the plugin: `src/main/resources/META-INF/jeka-kbeans` for a project with a Maven
layout, `jeka-src/META-INF/jeka-kbeans` for a plugin built with the `jekasrc` KBean. Plugins created with
`jekasrc: scaffold scaffold.kind=PLUGIN` or `project: scaffold scaffold.kind=PLUGIN` have it already.

- A KBean of a jar without this file is not found, even if the jar is on the JeKa classpath.
- A plugin can't replace a KBean of JeKa core: if a jar declares a KBean having the name of a core KBean (as
  `project`, `jekasrc` or `git`), JeKa fails and names the class and the jar.
- `FAT` and `SHADE` jars keep only the `META-INF/jeka-kbeans` of the packed project: the files of its dependencies
  are dropped, so that a plugin doesn't expose the KBeans of its dependencies.

!!! note
    Plugins built for JeKa versions that scanned the classpath have no `META-INF/jeka-kbeans` file: add it, and raise
    the lowest JeKa version the plugin is compatible with (`Jeka-Lowest-Compatible-Version`) to the first JeKa version
    reading it.

    The breaking versions file of a plugin (`Jeka-Breaking-Change-Url`) can't warn the users of such a release: JeKa
    checks the compatibility of a plugin when it creates one of its KBeans, and it never finds the KBeans of a jar
    without `META-INF/jeka-kbeans`. These users get `No KBean named '<kbean>' found in classpath` when they run a
    method or `jeka <kbean>: --doc`, or a `WARN` for an `@<kbean>=on` property.

## Declare the JeKa Versions a Plugin Works With

A plugin declares the lowest JeKa version it works with, and the URL of a file listing the JeKa versions that broke
it, in its manifest. The scaffolded `_dev/Custom.java` does it:

```java title="jeka-src/_dev/Custom.java"
jekasrcKBean.manifestCustomizers.append(
        JkJekaVersionRanges.manifestCustomizer(JkInfo.getJekaVersion(),
                "https://raw.githubusercontent.com/my-org/my-plugin/master/breaking_versions.txt"));
```

The breaking versions file has a line `<plugin version> : <JeKa version>` per break, meaning that this plugin version
and the older ones don't work with this JeKa version and the newer ones:

```text title="breaking_versions.txt"
1.2.1 : 0.11.60
```

When a KBean of the plugin is created, JeKa reads the file (cached one day), and logs a warning if the running JeKa
version breaks the plugin. Nothing is checked for SNAPSHOT versions.

## Rename a KBean Without Breaking Its Users

Rename the class, and list the former names with `@JkFormerNames`, so that the builds using them keep working:

```java title="src/main/java/com/example/jeka/FooKBean.java"
import dev.jeka.core.tool.JkFormerNames;
import dev.jeka.core.tool.KBean;

@JkFormerNames("fooTool")
public class FooKBean extends KBean {
    ...
}
```

Update the class name in `META-INF/jeka-kbeans`. A former name is accepted wherever the KBean name is: on the command
line (`jeka fooTool: run`), in properties (`@fooTool.version=2`, `@fooTool=on`) and in `jeka.kbean.default`. JeKa then
logs a warning:

```text
WARN: KBean name 'fooTool' is deprecated: use 'foo' instead.
```

Former names don't show in `jeka --doc`, and the current name of another KBean wins over them. Keep them for a few
releases, then remove them. Java code using the former class (`load(FooToolKBean.class)`) doesn't compile anymore:
mention the rename in the release notes.
