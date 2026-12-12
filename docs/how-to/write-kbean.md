---
description: "Write a KBean, run and debug it from the IDE, and package KBeans as a plugin."
---

# Write a KBean or a Plugin

A KBean is a Java class extending `KBean`: see [Core Concepts](../concepts/index.md#kbeans). A plugin is a jar of
KBeans; base mode is well suited to develop one (see [Build in Base Mode](../tutorials/build-base.md)). The annotations
and naming rules are in the [KBeans reference](../reference/kbeans.md).

## Write a KBean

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
