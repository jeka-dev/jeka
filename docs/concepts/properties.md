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
2. **The environment**, as `my.prop` or `MY_PROP`: upper case, with `_` for `.` and `-`.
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

!!! note
    The launcher script reads a few properties before JeKa starts (`jeka.version`, `jeka.java.version`,
    `jeka.java.distrib`, `jeka.jdk.X`...). In the environment, it only recognizes their exact name (`jeka.version`),
    not the upper case form.

## Inheritance Between Directories

The `jeka.properties` of a directory inherits the properties of the `jeka.properties` of its parent directory, which
inherits from its own parent, up to the first directory without a `jeka.properties` file.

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

See [Multi-Module Builds](../how-to/multi-module.md) for complete examples.

## Interpolation

A value can reference another property with `${...}`:

```properties title="jeka.properties"
my.repo=https://repo.example.com
jeka.repos.download=${my.repo}/maven
```

The referenced property is searched in all the sources above, so `jeka.properties` can reference a property defined in
`global.properties` or the environment. A reference to an undefined property fails.

## Properties That Configure KBeans

A property starting with `@` targets a KBean:

| Property | Effect |
|---|---|
| `@project=on` | Initializes the `project` KBean on every run, even when the command line doesn't name it. |
| `@project=off` | Disables it in this runbase, even when the command line names it. A multi-module parent sets `_@project=off` so that `jeka project: pack` builds its child bases only. |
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
