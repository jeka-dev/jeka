---
description: "Which KBeans JeKa initializes, the steps of their initialization, which value of a field wins, and when pre-init and post-init methods run."
---

# KBean Lifecycle

JeKa first initializes the KBeans a command needs, then runs the methods of the command line. This page explains the
order of these steps, so that you know which value a field gets and when your code runs. To use these hooks, see
[Customize a Build in Java](../how-to/customize-build.md).

## Which KBeans Are Initialized

When a command starts, JeKa initializes:

- the [default KBean](index.md#default-kbean);
- the KBeans named on the command line, such as `docker` in `jeka project: pack docker: build`;
- the KBeans named with `@<kbean>=on` in the properties, such as `@project=on`. Prefer it in `jeka.properties`, for every run;
  on the command line, name the KBean instead: `jacoco:` does the same as `-D@jacoco=on`.

Then it inspects these KBean classes to find the KBeans they need, and initializes them too:

- the KBeans taken as parameter by a method annotated with `@JkPostInit(required = true)`;
- the KBean classes returned by a static method annotated with `@JkRequire`.

In a multi-module build, a runbase with `@<kbean>=off` (as `_@project=off` in a parent) is left out of the methods of
that KBean on the command line. In a standalone runbase, the command line wins: a KBean with `@<kbean>=off` that the
command line names is initialized and runs as usual, and JeKa logs a `WARN` saying that the KBean is `off` in the
properties, but runs because the command line names it. A KBean with `@<kbean>=off` that another KBean needs is still
initialized: only the `@JkPreInit` and `@JkPostInit` methods it declares for other KBeans are left out. Those that
other KBeans declare for it still apply.

In this example, initializing `Custom` (as default KBean, or with `@custom=on`) also initializes `maven`, and the
KBean that builds the runbase, returned by `getBuildableKBeanClass()`: `project` or `jekasrc` if the command line, an
`@<kbean>=on` property or an initialized KBean already involves one of them, otherwise `project` when the runbase has a `src` folder, `jekasrc` when not.

```java title="jeka-src/Custom.java"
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

## How a KBean Is Initialized

Each KBean goes through these steps, in this order:

1. **Instantiation**: JeKa calls its no-argument constructor. Fields have their declared value.
2. **Pre-initialization**: the `@JkPreInit` methods that other KBeans declare for it run. They are `static`, as the
   KBean declaring them may not exist yet. Only those of KBeans that are going to be initialized apply: the default
   KBean, those named on the command line, those named with `@<kbean>=on`, and those required.
3. **Injection**: the fields annotated with `@JkInject` receive the other KBeans they ask for.
4. **Properties**: the `@<kbean>.<field>=` properties set its fields.
5. **Command line**: the `<field>=<value>` arguments of the command line set its fields.
6. **`init()`**: its own initialization code runs. Fields have their final value here.

Once all the KBeans are initialized, the **post-initialization** runs: the `@JkPostInit` methods that KBeans declare for
other KBeans receive these, fully initialized.

```mermaid
sequenceDiagram
    participant RB as Runbase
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

Then JeKa runs the methods of the command line, in the order given.

## Which Value Wins

For a field of a KBean, each step overrides the previous one:

| Source | Example | Use it for |
|---|---|---|
| Declared value | `public String name = "World";` | The default of the KBean |
| `@JkPreInit` of another KBean | `projectKBean.test.progress = PLAIN;` | A default of your build, that users can still override |
| Property | `@project.test.progress=BAR` | The setting of a project |
| Command line | `jeka project: test test.progress=BAR` | A setting for one run |
| `@JkPostInit` of another KBean | `projectKBean.project.compilation.addJavaCompilerOptions(...)` | Configuration that must apply, whatever the settings |

`@JkPostInit` methods run last: a value they set wins over properties and the command line. Use them to configure
objects, such as the `JkProject` of the `project` KBean, and `@JkPreInit` to change defaults.

In this example, `Build` applies its methods when it is initialized: as the default KBean of `jeka-src`, or with
`@build=on`. If `jeka.properties` sets `jeka.kbean.default=project`, add `@build=on`.

```java title="jeka-src/Build.java"
import dev.jeka.core.api.testing.JkTestProcessor;
import dev.jeka.core.tool.JkPostInit;
import dev.jeka.core.tool.JkPreInit;
import dev.jeka.core.tool.KBean;
import dev.jeka.core.tool.builtins.project.ProjectKBean;

class Build extends KBean {

    // A default: 'test.progress=BAR' on the command line still overrides it
    @JkPreInit
    private static void preInit(ProjectKBean projectKBean) {
        projectKBean.test.progress = JkTestProcessor.JkProgressStyle.PLAIN;
    }

    // Always applies: runs once project is initialized
    @JkPostInit(required = true)
    private void postInit(ProjectKBean projectKBean) {
        projectKBean.project.compilation.addJavaCompilerOptions("-Xlint:unchecked");
    }
}
```

## KBeans Loaded Later

A method can load a KBean that is not initialized yet, with `load(NativeKBean.class)`. JeKa initializes it on the spot,
with the same steps, including the `@JkPreInit` methods of the KBeans already initialized, then applies the
`@JkPostInit` methods registered for it, and returns it. `find(NativeKBean.class)` returns an `Optional`, empty if the
KBean is not initialized yet.

```mermaid
sequenceDiagram
    participant AK as A KBean
    participant RB as Runbase
    participant IT as Instantiater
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

## Runbases and KBeans

There is one runbase per base directory, and one instance of each KBean class per runbase. In a multi-module build,
each child base is a runbase with its own KBeans: a KBean reaches those of another runbase with `@JkInject("./foo")`
(see [Multi-Module Builds](../how-to/multi-module.md)).

```mermaid
classDiagram
    class JkRunbase {
        +Path baseDir
        +KBean defaultKBean
        +JkProperties properties
        +KBean load()
        +KBean find()
        +List getKBeans()
    }

    class KBean {
        +JkRunbase runbase
    }

    JkRunbase "1" <--> "0..*" KBean
    JkRunbase --> "0..*" BaseDir: Imported Base Dirs (multi-modules)

    note for BaseDir "Represents the base directory of another runbase in a multi-module build."
```
