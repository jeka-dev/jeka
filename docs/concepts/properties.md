---
description: "Where JeKa reads properties, which one wins, how jeka.properties files inherit from parent directories, and how JeKa selects the JDK."
---

# Properties and Their Resolution

Properties are the `key=value` settings of JeKa: tool versions, repositories, credentials, KBean fields. This page
explains where JeKa reads them and which value wins. The standard properties are listed in the
[Properties reference](../reference/properties.md).

## Where Properties Come From

For each property, JeKa takes the first value found, in this order:

1. **The command line**, as `-Dmy.prop=value`.
2. **The environment**, as `my.prop` or `MY_PROP`: upper case, with `_` for `.`. For a name containing `-`, use the
   exact name: `MY_DASH_KEY` doesn't give `my-dash.key`.
3. **`jeka.properties`** in the base directory.
4. **`jeka.properties` in the parent directories**, nearest first (see [Inheritance](#inheritance-between-directories)).
5. **`global.properties`** in `~/.jeka` (or in `JEKA_USER_HOME`), for the settings of your machine.

So a value in `jeka.properties` is the project's default, and the command line or the environment overrides it for one
run:

```bash
jeka project: pack -Djeka.java.version=25
```

Keep in `jeka.properties` what the project needs to build (versions, KBean settings), and in `global.properties`
what depends on the machine or the user: repositories, credentials, local JDK paths.

`jeka --inspect` lists the properties defined in the files, with the file they come from. When an environment
variable overrides one of them, it shows that value, with the source `Environment Variables`. `-D` values are not
shown: the table may show a value that a `-D` overrides for this run. In a KBean, read a property with `getRunbase().getProperties().get("my.prop")`.

!!! note
    The launcher script reads a few properties before JeKa starts (`jeka.version`, `jeka.java.version`,
    `jeka.java.distrib`, `jeka.jdk.X`...). In the environment, it only recognizes their exact name (`jeka.version`),
    not the upper case form.

## Inheritance Between Directories

A runbase inherits the properties of the `jeka.properties` of its parent directory, which inherits from its own
parent, up to the first directory without a `jeka.properties` file. This holds for a runbase with only `jeka-src`, and
no `jeka.properties` of its own.

```text
parent
├── jeka.properties        <- jeka.java.version=21
└── module-a
    └── jeka.properties    <- inherits jeka.java.version=21
```

A directory without `jeka.properties` stops the inheritance: in a deep hierarchy, put a `jeka.properties` file, even
empty, in each intermediate directory.

Two prefixes change how a property is inherited:

| Prefix | Example | Effect |
|---|---|---|
| `_` | `_jeka.child-bases=core, plugins/*` | Applies to this directory only: child directories don't inherit it. |
| `+` | `+jeka.classpath=dev.jeka:jacoco-plugin` | Appended to the inherited value, separated by a space, instead of replacing it. |

The prefix is not part of the name: read `_my.prop` and `+my.prop` as `my.prop`.

!!! warning
    A `+` property is ignored, without warning, when the runbase inherits from no `jeka.properties`, that is when
    its parent directory has none, even if a higher directory has one. The key is then kept as is, with its `+`, and
    has no effect. In a standalone runbase, write the key without `+`.

See [Multi-Module Builds](../how-to/multi-module.md) for complete examples.

## Interpolation

A value can reference another property with `${...}`:

```properties title="jeka.properties"
my.repo=https://repo.example.com
jeka.repos.download=${my.repo}/maven
```

The referenced property is searched in the environment, the `jeka.properties` files and `global.properties`. A `-D`
value is used when it overrides a property defined in one of them, but a property defined only with `-D` can't be
referenced: pass it as an environment variable instead. A reference to an undefined property makes every run fail,
except the admin commands (`jeka app: list`...), even when nothing reads the property that holds it.

A reference is resolved from the file that contains it and its parents, plus the environment and `-D` overrides. A
child `jeka.properties` that redefines the referenced key doesn't change it. With `my.ref=${my.prop}-ref` in a parent
file, a child setting `my.prop=mid` still sees the parent's value of `my.prop` in `my.ref`: redefine `my.ref` in the
child too.

## Properties That Configure KBeans

A property starting with `@` targets a KBean:

| Property | Effect |
|---|---|
| `@project=on` | Initializes the `project` KBean on every run, even when the command line doesn't name it. |
| `@project=off` | In a multi-module build, keeps this runbase out of the `project:` methods of the command line: a parent sets `_@project=off` so that `jeka project: pack` builds its child bases only. In a standalone runbase, the command line wins: a KBean it names is initialized and runs, and JeKa logs a `WARN` saying it is `off` in the properties. A KBean needed by another KBean is still initialized; only the `@JkPreInit` and `@JkPostInit` methods it declares for other KBeans are left out. |
| `@project.version=1.0.0` | Sets the `version` field of the `project` KBean. |
| `@project.pack.jarType=FAT` | Sets a field of a nested object, `pack.jarType`. |

A field set on the command line wins over the property, as it is injected after:

```bash
jeka project: pack pack.jarType=REGULAR
```

When a property names a KBean or a field that doesn't exist, JeKa logs a warning, or fails with `--strict`.

## JDK Selection

The JDK running JeKa, and compiling `jeka-src`, is selected as follows:

1. If the `JEKA_JDK_HOME` environment variable is set, JeKa uses this JDK.
2. If `jeka.java.version` is set (for example `21` or `25`):
    - JeKa uses the JDK of the `jeka.jdk.<version>` property if set (for example `jeka.jdk.21=/opt/jdk-21`);
    - otherwise, it takes it from `~/.jeka/cache/jdks`, downloading it first if needed. `jeka.java.distrib` chooses the
      distribution, `temurin` by default.
3. If no version is set:
    - JeKa uses the JDK of `JAVA_HOME` if set;
    - otherwise, it takes JDK 21 from the cache, downloading it first if needed.

JeKa needs Java 21 or higher. A project can compile for an older version: see
[Java Version](../tutorials/build-projects.md#java-version).
