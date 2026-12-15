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
2. **The environment**, as `my.prop` or `MY_PROP`: upper case, with `_` for `.` and `-` (`MY_DASH_KEY` gives
   `my-dash.key`).
3. **`jeka.local.properties`** at the root of the build, for your local, uncommitted values (see
   [Local Values](#local-values-jekalocalproperties)).
4. **`jeka.properties`** in the base directory.
5. **`jeka.properties` in the parent directories**, nearest first (see [Inheritance](#inheritance-between-directories)).
6. **`global.properties`** in `~/.jeka` (or in `JEKA_USER_HOME`), for the settings of your machine.

So a value in `jeka.properties` is the project's default, and the command line or the environment overrides it for one
run:

```bash
jeka project: pack -Djeka.java.version=25
```

Keep in `jeka.properties` what the project needs to build (versions, KBean settings), in `global.properties`
what depends on the machine or the user for all projects (repositories, local JDK paths), and in
`jeka.local.properties` what is yours for this project only (credentials, local paths).

`jeka --inspect` lists the properties defined in the files, with the file they come from. When an environment
variable overrides one of them, it shows that value, with the source `Environment Variables`. `-D` values are not
shown: the table may show a value that a `-D` overrides for this run. In a KBean, read a property with `getRunbase().getProperties().get("my.prop")`.

!!! note
    The launcher script reads a few properties before JeKa starts (`jeka.version`, `jeka.java.version`,
    `jeka.java.distrib`, `jeka.jdk.X`...). In the environment, it only recognizes their exact name (`jeka.version`),
    not the upper case form.

## Local Values: jeka.local.properties

`jeka.local.properties` holds the values of one build that are yours only and must not be committed: a repository
password, a local path, a KBean setting you change for your own runs.

```properties title="jeka.local.properties"
jeka.repos.publish.password=${MY_REPO_PASSWORD}
@project.test.skip=true
```

- **One file per build**, next to the root `jeka.properties`: the root is the topmost directory of the chain of
  `jeka.properties` files (see [Inheritance](#inheritance-between-directories)). Its values apply to every module of the
  build, whether JeKa runs from the root, from a module directory or with `-cb=`. A standalone project reads the one of
  its own directory. A `jeka.local.properties` placed elsewhere is ignored (`--verbose` logs a warning).
- **It wins over every `jeka.properties`** of the build, and loses to the command line and the environment.
- **Same format as `jeka.properties`**: `${...}` references, `@kbean.field=value`, and the `_` prefix (the value then
  applies to the root base only). Its own references can use the command line, the environment, its other values and
  `global.properties`; a `jeka.properties` can reference its values.
- **Keep it out of Git**: the `.gitignore` written by `base: scaffold` and `project: scaffold` contains
  `*.local.properties`.
- The launcher script reads it too, for the properties it needs before JeKa starts (`jeka.version`,
  `jeka.java.version`...).

`jeka --inspect` shows the file as the source of its values, and masks those of secret keys (`password`, `token`,
`secret`...), as for the other files.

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

With no inherited value, that is when the parent directory has no `jeka.properties`, `+my.prop` is read as `my.prop`.

See [Multi-Module Builds](../how-to/multi-module.md) for complete examples.

## Interpolation

A value can reference another property with `${...}`:

```properties title="jeka.properties"
my.repo=https://repo.example.com
jeka.repos.download=${my.repo}/maven
```

The referenced property is searched in the `-D` options, the environment, `jeka.local.properties`, the
`jeka.properties` files and `global.properties`. In `jeka.properties` and `jeka.local.properties`, a reference to
an undefined property makes every run fail, except the admin commands (`jeka app: list`...), even when nothing reads
the property that holds it. In `global.properties`, it fails only the commands that read that property, and a
repository credential (`jeka.repos.<name>.username`, `.password`, `.headers.<name>`) holding one is ignored, with a
warning. JeKa 0.11.81 and older fail every command run in a project on it.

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

To use the JDKs already installed on your machine instead of downloading them, declare them in `global.properties`
with `jeka setup: importJdks`: see [Import Installed JDKs](../reference/kbeans-setup.md#import-installed-jdks).

JeKa needs Java 21 or higher. A project can compile for an older version: see
[Java Version](../tutorials/build-projects.md#java-version).
