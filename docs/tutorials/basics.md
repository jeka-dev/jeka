---
description: "Learn JeKa by writing Java scripts: run methods, set fields, choose the JDK, use a library, and make several KBeans work together."
---

# Write and Run Java Scripts

In this tutorial, you write Java scripts that run from the command line, without a build. On the way, you learn what
KBeans are, how to configure them, and how they work together: what every JeKa build relies on. It takes about 20
minutes.

You need the `jeka` command: see [Installation](../installation.md).

## Create a Script

Create an empty directory, go into it, and generate a script:

```bash
mkdir scripts && cd scripts
jeka jekasrc: scaffold
```

JeKa creates:

```text
.
├── jeka-src
│   └── Script.java      <- Java code run by JeKa
├── jeka.properties      <- JeKa and JDK versions, settings
├── jeka, jeka.ps1       <- Launcher scripts, to run without JeKa installed
├── .gitignore           <- Ignores jeka-output and .jeka-work
└── .jeka-work           <- Generated work files (git-ignored)
```

```java title="jeka-src/Script.java"
import dev.jeka.core.tool.JkDoc;
import dev.jeka.core.tool.KBean;

// Declare script dependencies using @JkDep("groupId:moduleId:version")
// or using JBang '//DEPS groupId:moduleId:version' comment style
@JkDoc("Minimalist script for demo purpose.")
class Script extends KBean {

    @JkDoc("Person to whom the greeting is intended")
    public String name = "World";

    @JkDoc("Print greeting on console")
    public void hello() {
        String greetings = "Hello " + name + " !";
        System.out.println(greetings);
    }

}
```

`Script` extends `KBean`: JeKa runs its public void methods, and lets you set its public fields.

## Run a Method

```bash
jeka hello
```

```text
Hello World !
```

The first run downloads the JeKa and JDK versions set in `jeka.properties`, and compiles `jeka-src`. The installed
`jeka` command hands over to the version pinned in `jeka.properties`; `./jeka` does the same on a machine without
JeKa.

Set the `name` field on the command line:

```bash
jeka hello name=JeKa
```

```text
Hello JeKa !
```

## Add a Method

Add a `hi` method inside the `Script` class, after `hello()`:

```java title="jeka-src/Script.java"
    @JkDoc("Print a short greeting")
    public void hi() {
        System.out.println("Hi " + name + " !");
    }
```

```bash
jeka hi name=Ana
```

```text
Hi Ana !
```

JeKa saw that `jeka-src` changed, and compiled it again: there is no build step to run. Any public method returning
`void`, without arguments, is a method you can run.

`@JkDoc` texts document the KBean. List its methods and fields:

```bash
jeka --doc
```

```text
Default KBean script: Script
Description  : Minimalist script for demo purpose.

Fields
      name=<String>   Person to whom the greeting is intended.
Methods
  hello  Print greeting on console.
  hi     Print a short greeting.
...
```

The rest of the output lists the KBeans bundled with JeKa, under *Standard KBeans*.

## Choose the JDK

The scaffold set the JDK in `jeka.properties` (`jeka.java.version=25`). Change it to 21:

```properties title="jeka.properties"
jeka.java.version=21
```

```bash
jeka --inspect
```

Among other details, `--inspect` shows the JDK now running the script, downloaded first if it was not yet:

```text
Java Version       : 21.0.10, Eclipse Adoptium
```

Everyone running this directory gets the same JDK, whatever is installed on their machine. To use a JDK you already
have, see [JDK Selection](../concepts/properties.md#jdk-selection).

## Use a Library

Declare a Maven dependency with `@JkDep`, and use it. Replace the content of `Script.java` with:

```java title="jeka-src/Script.java"
import com.github.lalyos.jfiglet.FigletFont;
import dev.jeka.core.tool.JkDep;
import dev.jeka.core.tool.JkDoc;
import dev.jeka.core.tool.KBean;

@JkDep("com.github.lalyos:jfiglet:0.0.9")
@JkDoc("Minimalist script for demo purpose.")
class Script extends KBean {

    @JkDoc("Person to whom the greeting is intended")
    public String name = "World";

    @JkDoc("Print greeting on console")
    public void hello() {
        System.out.println("Hello " + name + " !");
    }

    @JkDoc("Print a short greeting")
    public void hi() {
        System.out.println("Hi " + name + " !");
    }

    @JkDoc("Print the greeting as an ASCII-art banner")
    public void banner() throws Exception {
        System.out.println(FigletFont.convertOneLine("Hi " + name));
    }
}
```

```bash
jeka banner
```

JeKa resolves the library and its dependencies from Maven Central, then prints `Hi World` as an ASCII-art banner.
If you use IntelliJ IDEA, run `jeka intellij: sync` to add the library to the IDE classpath.

To import a BOM, use local JARs, or declare dependencies in `jeka.properties`, see
[Dependencies and Repositories](../how-to/dependencies.md).

## Add a Second KBean

Add another class to `jeka-src`:

```java title="jeka-src/Build.java"
import dev.jeka.core.tool.JkDoc;
import dev.jeka.core.tool.KBean;

@JkDoc("Build tasks of this directory.")
class Build extends KBean {

    public void foo() {
        System.out.println("Method 'foo()' is running.");
    }
}
```

```bash
jeka foo
```

```text
Method 'foo()' is running.
```

`jeka foo` names no KBean: it runs on the *default KBean*, which is the first KBean found in `jeka-src`, in
alphabetical order. `Build` now comes before `Script`, so `jeka hello` fails:

```text
ERROR: Unmatched argument at index 0: 'hello'
Try jeka --doc to see available commands and parameters
```

Name the KBean before its methods: its class name, with a lowercase first letter.

```bash
jeka script: hello
```

Or choose the default KBean in `jeka.properties`:

```properties title="jeka.properties"
jeka.kbean.default=script
```

`jeka hello` works again, and `Build` methods need their prefix: `jeka build: foo`. `jeka --doc` lists `build` at
the end, under *Other KBeans*, and `jeka build: --doc` details it.

## Set Defaults in Properties

A property `@<kbean>.<field>` sets a field of a KBean. Add to `jeka.properties`:

```properties title="jeka.properties"
@script.name=Everybody
```

```bash
jeka hello
```

```text
Hello Everybody !
```

The command line still wins: `jeka hello name=Ana` prints `Hello Ana !`. See
[Properties and Their Resolution](../concepts/properties.md).

## Make KBeans Work Together

A KBean can configure another one. This is how build code customizes the `project` KBean, and how plugins work. Add a
`@JkPostInit` method to `Build`, taking the KBean to configure as parameter:

```java title="jeka-src/Build.java"
import dev.jeka.core.tool.JkDoc;
import dev.jeka.core.tool.JkPostInit;
import dev.jeka.core.tool.KBean;

@JkDoc("Build tasks of this directory.")
class Build extends KBean {

    public void foo() {
        System.out.println("Method 'foo()' is running.");
    }

    @JkPostInit
    private void postInit(Script script) {
        script.name = "Mates";
    }
}
```

```bash
jeka hello build:
```

```text
Hello Mates !
```

`build:` names the `build` KBean without running any method: JeKa initializes it, and its `postInit` method receives
the `script` KBean, already initialized, before `hello` runs. Without `build:`, `jeka hello` still prints
`Hello Everybody !`: `build` is not initialized.

To initialize `build` on every run, add to `jeka.properties`:

```properties title="jeka.properties"
@build=on
```

Now `jeka hello` prints `Hello Mates !`, and so does `jeka hello name=Zed`: `@JkPostInit` methods run after the command
line values are set, so they win. [KBean Lifecycle](../concepts/kbean-lifecycle.md) explains the order, and how to set
a default that users can still override.

## Use Other KBeans

JeKa bundles KBeans to build projects, create Docker images, sync IDEs, and more. `jeka --doc` lists them under *Standard KBeans*.
Plugins add more: each is a jar of KBeans, published on Maven Central. Add one to the classpath with `-cp`:

```bash
jeka -cp=dev.jeka:jacoco-plugin jacoco: --doc
```

```text
KBean jacoco: dev.jeka.plugins.jacoco.JacocoKBean

Run unit tests with Jacoco agent coverage test tool.
```

`jeka --doc-plugins` lists the official plugins. To add a plugin for good, set `jeka.classpath=dev.jeka:jacoco-plugin`
in `jeka.properties`: this makes the `jacoco` KBean available. In a project, you would also add `@jacoco=on` to
initialize it on every run, as `@build=on` above. Here it would change nothing: `jacoco` configures the tests of the
`project` KBean, and this directory has none (see [Build a Java Project](build-projects.md)).
See [Plugins](../reference/plugins.md).

## Next Steps

- [Build in jeka-src Mode](build-jekasrc.md): turn `jeka-src` into an application or a library, with tests and a JAR.
- [Build a Java Project](build-projects.md): a project with the layout of Maven and Gradle.
- [Customize a Build in Java](../how-to/customize-build.md): more on KBeans configuring each other.
- [Add Commands and Change Defaults in Java](../how-to/custom-commands.md): commands calling other KBeans.
- [Core Concepts](../concepts/index.md): what you just used, explained.
