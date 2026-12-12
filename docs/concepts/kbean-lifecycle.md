---
description: "Which KBeans JeKa initializes, in which order, and when pre-init and post-init methods run."
---

# KBean Lifecycle

JeKa creates and initializes KBeans before running the methods of the command line. To use these hooks, see
[Customize a Build in Java](../how-to/customize-build.md).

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

The `require(JkRunbase)` method will be invoked to know which KBean should be initialized too (either [`ProjectKBean`](../reference/kbeans-project.md) or [`BaseKBean`](../reference/kbeans-base.md).)

## Pre-initialize KBeans

The `preInit` methods are invoked before the KBean is instantiated; therefore, they must be declared as `static`.  
These methods are applied to the target KBean immediately after it is instantiated but before it is initialized.  
This means they are executed prior to the injection of properties or command-line values.

The sole purpose of `preInit` methods is to provide default values, which can later be overridden by properties or command-line arguments.  
They should not perform further configuration, as the target KBean has not yet been fully initialized when these methods are invoked.

## Post-initialize KBeans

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
