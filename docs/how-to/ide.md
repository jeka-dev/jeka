---
description: "Synchronize IntelliJ IDEA or Eclipse with a JeKa build, put jeka-src in its own module, and run KBeans from the IDE."
---

# IDE Setup

JeKa generates the IDE metadata from the build: source folders, JDK and dependencies, `jeka-src` included. Run the
sync again after changing dependencies. The settings are in the [IntelliJ KBean](../reference/kbeans-intellij.md) and
[Eclipse KBean](../reference/kbeans-eclipse.md) references.

## Sync IntelliJ IDEA

```bash
jeka intellij: sync
```

It writes the `.iml` file of the module, and adds it to `.idea/modules.xml` (created if missing). If IntelliJ doesn't show the directory as a module yet, run
`jeka intellij: initProject`, which also creates the `.idea` project files.

The `.iml` refers to the jars of JeKa's cache through the `JEKA_CACHE_DIR` IntelliJ path variable, as in
`jar://$JEKA_CACHE_DIR$/maven-repo/...`, so that it is the same on every machine. If IntelliJ reports it as an
undefined path variable, define it in *Settings > Appearance & Behavior > Path Variables*, with the path of the JeKa
cache (`~/.jeka/cache` by default). To write absolute paths instead, set `@intellij.useVarPath=false` in
`jeka.properties`.

The [JeKa plugin for IntelliJ](https://plugins.jetbrains.com/plugin/24505-jeka) syncs for you, completes
`jeka.properties` and `jeka.project.deps`, and runs KBean methods from the editor gutter or the project tool window.

## Sync Eclipse

```bash
jeka eclipse: sync
```

It writes the `.classpath` and `.project` files.

## Put jeka-src in Its Own IntelliJ Module

By default, `jeka intellij: sync` declares `jeka-src` as a test source folder of the module. To give it a module of
its own (experimental), as when the project is also built by Maven or Gradle:

```properties title="jeka.properties"
@intellij.splitModule=true
```

## Debug a KBean

See [Run or Debug a KBean from the IDE](write-kbean.md#run-or-debug-a-kbean-from-the-ide).

## Sync a Build Not Made with the project or jekasrc KBean

The `project` and `jekasrc` KBeans give the sync what it needs. A KBean building code its own way can do the same:
implement `JkIdeSupportSupplier` and its `getJavaIdeSupport()` method, then run `jeka intellij: sync` as usual.
