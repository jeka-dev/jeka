---
description: "The few concepts behind JeKa: base directories (runbases), KBeans, the command line, jeka-src, project and base modes."
---

# Core Concepts

JeKa has few concepts. Knowing them is enough to read any JeKa build.

## Runbase

A *runbase* is a directory that JeKa runs in: a directory with a `jeka.properties` file or a `jeka-src` directory.
It is the equivalent of a Maven or Gradle project directory. JeKa runs in the current directory, or in the one
given with `-r` (a local path or a Git URL). A runbase has its own [properties](properties.md), its own KBeans and
its own classpath.

A runbase can declare child runbases (`_jeka.child-bases`): this is how JeKa builds
[multi-module projects](../how-to/multi-module.md).

## KBeans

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

JeKa creates and initializes KBeans in a defined order: see [KBean Lifecycle](kbean-lifecycle.md). The rules are in the [KBeans reference](../reference/kbeans.md).

### Admin KBeans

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

## Command Line

A command line lists KBeans, each followed by the methods to run and the fields to set:

```bash
jeka project: test pack test.fork=false intellij: sync
```

Methods and fields belong to the KBean mentioned just before them. Those given without KBean go to the *default
KBean*. See [Command Line](../reference/command-line.md).

## jeka-src

The `jeka-src` directory holds Java code that JeKa compiles before running: KBeans, and the classes they use.
Its dependencies are declared with `@JkDep` annotations or the `jeka.classpath` property.

## Project Mode and Base Mode

JeKa builds Java code in two ways:

- **Project mode**, with the [`project` KBean](../reference/kbeans-project.md): the layout of Maven and Gradle
  (`src/main/java`, `src/test/java`), dependencies in `jeka.project.deps`. See
  [Build a Java Project](../tutorials/build-projects.md).
- **Base mode**, with the [`base` KBean](../reference/kbeans-base.md): all the code, application and tests, in
  `jeka-src`, dependencies in `@JkDep` annotations. It sits between a script and a project. See
  [Build in Base Mode](../tutorials/build-base.md).

## Plugins

A plugin is a jar of KBeans, added to the classpath with `jeka.classpath` or `-cp`. See [Plugins](../reference/plugins.md).
