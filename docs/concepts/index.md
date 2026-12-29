---
description: "The few concepts behind JeKa: runbases, KBeans and their methods and fields, the command line, jeka-src, project and jeka-src modes, plugins."
---

# Core Concepts

JeKa has few concepts: a runbase, the KBeans that run in it, and the properties that configure them. This page explains
them; the other pages assume you know them.

## What Happens When You Run `jeka`

```mermaid
graph LR
    cmd["jeka project: test pack"] --> script["Launcher script<br/>picks the JeKa and JDK versions,<br/>downloads them if needed"]
    script --> engine["JeKa engine<br/>reads properties,<br/>compiles jeka-src"]
    engine --> init["Initializes<br/>the KBeans"]
    init --> run["Runs the methods<br/>test, then pack"]
```

1. The `jeka` script (or `jeka.ps1` on Windows) reads `jeka.version` and `jeka.java.version` from the properties,
   downloads that JeKa and that JDK if they are not in `~/.jeka/cache`, and starts JeKa on that JDK.
2. JeKa reads the [properties](properties.md) of the current directory, resolves the dependencies of `jeka-src`, and
   compiles it.
3. It creates and initializes the KBeans involved, in a defined order: see [KBean Lifecycle](kbean-lifecycle.md).
4. It runs the methods of the command line, in the order given.

## Runbase

A *runbase* is a directory JeKa runs in: a directory with a `jeka.properties` file, a `jeka-src` folder, or both. It
plays the part of a Maven or Gradle project directory. Its path is the *base directory*.

JeKa runs in the current directory, or in the one given with `-r`, a path or a Git URL. Each runbase has its own
properties, KBeans and classpath. It writes in two folders of the base directory:

- `jeka-output`: what the build produces (classes, JARs, reports). `--clean` (`-c`) deletes it.
- `.jeka-work`: the local cache of the runbase, git-ignored, such as the compiled classes of `jeka-src`. It survives
  `--clean`; only `--clean-work` (`-cw`) deletes it. Your KBeans and plugins can cache files there too: see
  [Skip work when inputs are unchanged](../reference/api-files.md#skip-work-when-inputs-are-unchanged).

A runbase can declare *child bases* with the `_jeka.child-bases` property: this is how JeKa builds
[multi-module projects](../how-to/multi-module.md).

What is shared by all runbases lives in `~/.jeka` (or in `JEKA_USER_HOME` if set): the downloaded JDKs, JeKa
distributions and Maven artifacts in `cache` (or in `JEKA_CACHE_DIR` if set), the user's `global.properties`, and the
installed applications in `apps`.

## KBeans

A *KBean* is a Java class that extends `KBean`. It is the unit of behavior of JeKa: the build of a project, a Docker
image, an IDE synchronization, and your own scripts are all KBeans.

- Its public void methods without arguments are *methods* you run from the command line.
- Its public fields are *fields* you set from the command line or in properties.
- `@JkDoc` on the class, its methods and fields documents them in `jeka --doc`.

```java title="jeka-src/Greeting.java"
import dev.jeka.core.tool.JkDoc;
import dev.jeka.core.tool.KBean;

@JkDoc("Displays greeting messages")
public class Greeting extends KBean {

    @JkDoc("Name of the person to greet")
    public String name = "Bob";

    @JkDoc("Prints a hello message")
    public void hello() {
        System.out.println("Hello " + name + "!");
    }
}
```

```bash
jeka greeting: hello name=Alice
```

The name of a KBean is its class name with a lowercase first letter, without the `KBean` suffix: `Greeting` is
`greeting`, `ProjectKBean` is `project`.

There is one instance of each KBean class per runbase. JeKa creates it: your code never calls `new` on a KBean, it gets
other KBeans with `load(ProjectKBean.class)` or `@JkInject`. Fields are not yet set in the constructor: initialization
code goes in the `init()` method. See [KBean Lifecycle](kbean-lifecycle.md).

KBeans come from two places:

- **`jeka-src`**: the KBeans of the runbase, compiled by JeKa.
- **The classpath**: the KBeans bundled with JeKa (`project`, `jekasrc`, `docker`, `maven`, `intellij`...) and those of
  [plugins](../reference/plugins.md).

### Default KBean

The methods and fields given before any KBean name go to the *default KBean*:

```bash
jeka hello name=Alice     # same as 'jeka greeting: hello name=Alice' when greeting is the default KBean
```

The default KBean is the one named by the `jeka.kbean.default` property or the `--kbean` option, otherwise the first
KBean found in `jeka-src` (root classes before those in packages, then in alphabetical order). Projects often set
`jeka.kbean.default=project`, so that `jeka test pack` means `jeka project: test pack`.

### Admin KBeans

`app` and `setup` are *admin KBeans*: they work on your JeKa installation, not on the current directory. When a
command line contains one, JeKa runs in *admin mode*: it doesn't compile `jeka-src`, doesn't resolve dependencies,
ignores child bases, and reads no `jeka.properties` file, only the system properties, the environment and
`global.properties`.

```bash
jeka app: install repo=cowsay@demo   # install an application
jeka setup: editGlobalProps          # edit ~/.jeka/global.properties
```

Don't mix admin KBeans with other KBeans in one command: the others would run in admin mode too.

## Command Line

A command line lists KBeans, each followed by its methods and fields:

```bash
jeka project: test pack test.fork=false intellij: sync
```

- `project:` and `intellij:` name KBeans. Methods and fields belong to the KBean named just before them.
- `test` and `pack` are methods: they run in the order given.
- `test.fork=false` is a field of `project`, set before any method runs. A dot reaches a field of a nested object.
- Options start with `-`, such as `--clean` or `-Dmy.prop=value`, and can be anywhere.

See [Command Line](../reference/command-line.md) for the options.

## Properties

Properties are `key=value` settings, read from `jeka.properties`, the command line, the environment and
`~/.jeka/global.properties`. JeKa reads standard properties (`jeka.java.version`, `jeka.classpath`...), and properties
starting with `@` configure KBeans:

```properties title="jeka.properties"
# JDK running JeKa and compiling the code
jeka.java.version=21
# Initialize the project KBean on every run
@project=on
# Set its pack.jarType field
@project.pack.jarType=FAT
```

The `jeka.properties` of a directory inherits from those of its parent directories. See
[Properties and Their Resolution](properties.md).

## jeka-src

`jeka-src` holds Java code that JeKa compiles before running: KBeans, and the classes they use. You don't run a build
to compile it, and an IDE synchronized with `jeka intellij: sync` sees it as regular code.

Its dependencies are declared in the code, with `@JkDep("group:name:version")` on any class, or in the `jeka.classpath`
property. The `dev.jeka.core.api` classes of JeKa, the [Build Library](../reference/api-intro.md), are always
available.

## Project Mode and jeka-src Mode

JeKa builds an application or a library in two ways.

| | Project mode | Jeka-src mode |
|---|---|---|
| KBean | [`project`](../reference/kbeans-project.md) | [`jekasrc`](../reference/kbeans-jekasrc.md) |
| Code | `src/main/java`, `src/test/java`, as Maven and Gradle | All in `jeka-src`; tests and build code in its `_dev` package |
| Dependencies | `jeka.project.deps` file | `@JkDep` annotations |
| Fits | Most projects, multi-module builds, Maven users | Small applications, tools and plugins, between a script and a project |
| Tutorial | [Build a Java Project](../tutorials/build-projects.md) | [Build in jeka-src Mode](../tutorials/build-jekasrc.md) |

Both compile, test, package, run, and publish; both work with the `docker`, `native`, `maven` and `intellij` KBeans.

## Plugins

A plugin is a jar of KBeans, published on Maven Central like any library. Add it to the classpath with the
`jeka.classpath` property or the `-cp` option, then use its KBeans:

```properties title="jeka.properties"
jeka.classpath=dev.jeka:jacoco-plugin
@jacoco=on
```

`jeka.classpath` makes the `jacoco` KBean available. `@jacoco=on` initializes it on every run: the KBean then plugs itself
into the build, here to measure the coverage of the tests. Without this line, name it on the command line to initialize it
for one run: `jeka project: test jacoco:`.

Plugins released with JeKa need no version: they take the one of JeKa. See [Plugins](../reference/plugins.md).
