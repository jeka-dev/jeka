---
description: "Set up IntelliJ IDEA or Eclipse for a JeKa build, and run KBeans from the IDE."
---

# IDE Setup

`jeka intellij: sync` and `jeka eclipse: sync` generate the IDE metadata from the build: run them after changing
dependencies. See the [IntelliJ KBean](../reference/kbeans-intellij.md) and [Eclipse KBean](../reference/kbeans-eclipse.md).
To debug a KBean, see [Run or Debug a KBean from the IDE](write-kbean.md#run-or-debug-a-kbean-from-the-ide).

## Run KBeans from IntelliJ

The [IntelliJ Jeka Plugin](https://plugins.jetbrains.com/plugin/24505-jeka) enables invoking KBean methods directly from the IDE, 
either from the code editor or the project explorer tool window.

## Sync the IDE without ProjectKBean or BaseKBean

[`ProjectKBean`](../reference/kbeans-project.md) and [`BaseKBean`](../reference/kbeans-base.md) provide IDE synchronization out-of-the-box, but you may prefer not to use them.

If you use a different structure to build your project, simply let your `KBean` implement `JkIdeSupportSupplier` and implement its `getJavaIdeSupport()` method to provide the information necessary to generate IDE metadata files.

For synchronization, just execute `jeka intellij: sync` as usual.
